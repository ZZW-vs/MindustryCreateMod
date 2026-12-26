package zzw.content.units.entities;

import arc.math.Angles;
import arc.math.geom.Vec2;
import arc.util.Time;
import arc.util.Tmp;
import mindustry.entities.units.WeaponMount;
import mindustry.gen.UnitEntity;
import zzw.content.units.anticheat.EndCheatState;

/**
 * End 阵营飞行单位实体 (PU132 EndComp 完整移植, 运行态收敛到 {@link EndCheatState})。
 *
 * <p>★ 仅用于 End 阵营飞行单位 (enigma / voidVessel / chronos / opticaecus);
 * End 阵营腿单位 (ravager / desolation) 用 {@link EndGroundUnit} (extends LegsUnit)。</p>
 *
 * <p>★ 防作弊机制与 {@link EndGroundUnit} 完全一致 (共用 {@link EndCheatState}):
 * 多槽位无敌帧 / 单次伤害上限 / 抗性累积 / 超量曲线衰减 / 台账即权威血量 /
 * 台账 ≤ 0 触发复活或真死 / 死亡拒绝 / 原版击退 / 怒气加速移动与转向。</p>
 */
public class EndLegsUnit extends UnitEntity implements zzw.content.Factionc{

    /** 防作弊运行态 (PU132 EndComp, 组合持有)。 */
    protected final EndCheatState cheat = new EndCheatState();

    /**
     * ★ 大激光锁定剩余时间 (秒)。
     *
     * <p>发射大激光 (OppressionLaserBulletType) 期间, 由充能状态或激光子弹每帧刷新;
     * 大于 0 时本帧禁止移动和转向, 表现与压迫者大招一致 (虚空容器使用)。</p>
     */
    public float laserLock = 0f;
    /** 锁定开始时的朝向 (锁定期间固定不变, 使激光方向保持不变) */
    private float lockRotation = 0f;
    /** 是否正处于大激光锁定状态 (用于记录进入锁定瞬间的朝向) */
    private boolean lockActive = false;

    /** 派系 (FactionMeta 按单位类型登记, End 单位统一为 end 派系)。 */
    @Override
    public zzw.content.Faction faction(){
        return zzw.content.FactionMeta.map(type);
    }

    public static EndLegsUnit create(){
        return new EndLegsUnit();
    }

    @Override
    public void add(){
        if(added) return;
        super.add();
        cheat.add(this);
        // 登记进全局防作弊管理器 (PU132 Unity.antiCheat.addUnit)
        zzw.util.AntiCheat.addUnit(this);
    }

    @Override
    public void update(){
        // ★ 大激光充能期间锁定 (与压迫者大招一致): 充能中时刷新锁定, 禁止移动/转向
        if(mounts != null){
            for(WeaponMount mount : mounts){
                if(mount.charging && mount.weapon != null
                    && mount.weapon.bullet instanceof zzw.content.units.bullets.OppressionLaserBulletType){
                    laserLock = 5f;
                    break;
                }
            }
        }
        boolean laserLocked = laserLock > 0f;
        if(laserLocked){
            // 进入锁定瞬间记录朝向, 锁定期间保持不变 (激光方向固定)
            if(!lockActive){
                lockRotation = rotation;
                lockActive = true;
            }
            vel.setZero();
            laserLock = Math.max(0f, laserLock - Time.delta);
        }

        // 防作弊更新 (PU132 EndComp.update 插在 super.update 之前)
        int result = cheat.update(this);
        if(result == EndCheatState.FATAL){
            super.kill();
            return;
        }

        super.update();

        // ★ super.update() 后再次锁定 (控制器可能在本帧改了速度/朝向)
        if(laserLocked){
            vel.setZero();
            rotation = lockRotation;
        }
        if(laserLock <= 0f && lockActive) lockActive = false;

        // 台账仍 > 0 时让显示血量重新跟随台账
        if(cheat.trueHealth() > 0f) cheat.syncHealth(this);
    }

    /** 伤害: 完全替换原版, 走 PU132 防作弊管线, 只扣台账。 */
    @Override
    public void damage(float amount){
        int result = cheat.damage(this, amount);
        if(result == EndCheatState.FATAL) super.kill();
    }

    /** 穿甲伤害转普通伤害 (PU132 EndComp.damagePierce): 防止穿甲弹绕过防作弊判定。 */
    @Override
    public void damagePierce(float amount, boolean withEffect){
        float pre = hitTime;
        damage(amount);
        if(!withEffect) hitTime = pre;
    }

    @Override
    public void heal(float amount){
        super.heal(amount);
        cheat.heal(this);
    }

    @Override
    public void destroy(){
        if(cheat.denyDeath(this)) return;
        super.destroy();
    }

    @Override
    public void kill(){
        if(cheat.denyDeath(this)) return;
        super.kill();
    }

    @Override
    public void remove(){
        // 复活只走 kill()/destroy() 的 denyDeath 分支; remove() 只做真实死亡清理
        cheat.release(this);
        super.remove();
    }

    /** 击退: 按原版恢复 (抗性压制 + 超量平方衰减 + 限幅), 见 {@link EndCheatState#impulse}。 */
    @Override
    public void impulse(float ix, float iy){
        cheat.impulse(this, ix, iy);
    }

    /** 怒气加速移动 (PU132: speedMultiplier *= aggression + 1)。 */
    @Override
    public float floorSpeedMultiplier(){
        return super.floorSpeedMultiplier() * (cheat.aggression() + 1f);
    }

    /** 怒气加速转向 (PU132 EndComp.rotateMove)。 */
    @Override
    public void rotateMove(Vec2 vec){
        moveAt(Tmp.v2.trns(rotation, vec.len()));

        if(!vec.isZero()){
            rotation = Angles.moveToward(rotation, vec.angle(),
                type.rotateSpeed * (cheat.aggression() + 1f) * Math.max(Time.delta, 1f));
        }
    }

    /** 当前怒气倍率 (供渲染/调试使用)。 */
    public float aggression(){
        return cheat.aggression();
    }

    /** 台账血量 (供 UI/调试使用, 只读)。 */
    public float trueHealth(){
        return cheat.trueHealth();
    }
}
