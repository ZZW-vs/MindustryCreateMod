package zzw.content.units.entities;

import arc.math.Angles;
import arc.math.geom.Vec2;
import arc.util.Time;
import arc.util.Tmp;
import mindustry.gen.LegsUnit;
import zzw.content.units.ZEntityRegister;
import zzw.content.units.anticheat.EndCheatState;

/**
 * End 阵营腿单位实体 (PU132 EndComp 完整移植, 运行态收敛到 {@link EndCheatState})。
 *
 * <p>★ 与 {@link EndLegsUnit} 的区别: 本类 {@code extends LegsUnit}
 * (v158 起腿单位必须用 LegsUnit 作为 constructor, 否则 {@code UnitType.drawLegs}
 * 里 {@code unit instanceof Legsc} 为 false → 不画腿), 用于 ravager / desolation;
 * {@link EndLegsUnit} {@code extends UnitEntity}, 用于 End 阵营飞行单位。</p>
 *
 * <p>★ 防作弊机制 (PU132 EndComp):</p>
 * <ul>
 *   <li>多槽位无敌帧 + 单次伤害上限 + 抗性累积 + 超量伤害曲线衰减;</li>
 *   <li>台账 ({@code trueHealth}) 为唯一权威血量, 显示血量每帧跟随台账;</li>
 *   <li>台账 ≤ 0 → 复活 (回充 25% + 怒气 4 倍速 10 秒 + 120t 无敌帧) 或真死;</li>
 *   <li>死亡拒绝 (kill/destroy) + 吉退按原版恢复 (抗性压制后施加);</li>
 *   <li>怒气同时加速移动: 速度 ×(aggression+1), 转向速度 ×(aggression+1)。</li>
 * </ul>
 */
public class EndGroundUnit extends LegsUnit implements zzw.content.Factionc{

    /** 防作弊运行态 (PU132 EndComp, 组合持有)。 */
    protected final EndCheatState cheat = new EndCheatState();

    /** 派系 (FactionMeta 按单位类型登记, End 单位统一为 end 派系)。 */
    @Override
    public zzw.content.Faction faction(){
        return zzw.content.FactionMeta.map(type);
    }

    /** 工厂方法 (UnitType.constructor 用)。 */
    public static EndGroundUnit create(){
        return new EndGroundUnit();
    }

    /** 返回注册的 classId (绕过 v154.3 的 checkEntityMapping 检查)。 */
    @Override
    public int classId(){
        return ZEntityRegister.classId(EndGroundUnit.class);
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
        // 防作弊更新 (PU132 EndComp.update 插在 super.update 之前)
        int result = cheat.update(this);
        if(result == EndCheatState.FATAL){
            // 复活额度用尽 / 已被封印: 走原版死亡链
            super.kill();
            return;
        }

        super.update();

        // super.update() 可能改动 health: 台账仍 > 0 时让显示血量重新跟随台账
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
        // 复活只走 kill()/destroy() 的 denyDeath 分支; remove() 时实体已被引擎移出
        // 实体组, 这里再拒绝死亡会留下不在世界里的"幽灵单位"。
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
