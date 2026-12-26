package zzw.content.units.entities;

import arc.math.Mathf;
import arc.util.Time;
import mindustry.gen.Groups;
import mindustry.gen.UnitEntity;
import zzw.content.units.anticheat.EndCheatState;

/**
 * 隐形单位基类 (移植自 PU132 EndInvisibleUnit)。
 *
 * <p>隐身条件与 PU132 一致: 血量高于 50%、未开火、未被敌方靠近/瞄准、且
 * 攻击后已静默 {@link #fadeDelay} tick → 渐隐到不可见。防作弊运行态
 * (台账/无敌帧/抗性/复活) 复用 {@link EndCheatState}。</p>
 *
 * <p>★ 与 PU132 的差异 (v160 引擎限制, 非选择): PU132 的真隐身是把单位
 * {@code Groups.unit.remove()} 移出实体组。v160.1 起单位<b>不再登记在
 * {@code Groups.all}</b> (见 Logic.updateEntities: {@code Groups.all.update()} 只更新
 * 非单位实体, 单位由 {@code Groups.unit.update()} 单独更新), 一旦移出 Groups.unit:</p>
 * <ul>
 *   <li>不再被 update (完全冻结) —— 需要每帧外部泵;</li>
 *   <li>不再被存档 (SaveVersion 只写 Groups.all + Groups.unit);</li>
 *   <li>不计入 {@code state.enemies} / 胜负判定;</li>
 *   <li>而且渲染走 {@code Groups.draw.draw(...)} —— 移出 Groups.unit 并不会隐藏它。</li>
 * </ul>
 * <p>因此真隐身在本引擎上等于"冻结 + 丢档 + 可见", 无法使用;
 * 本类退回 PU132 的隐身<b>表现层</b> (alpha 渐变, 由 UnitType 侧按 alphaLerp 绘制)
 * 并保留全部"被发现即现身"的扫描逻辑。</p>
 */
public class EndInvisibleUnit extends UnitEntity implements zzw.content.Factionc{

    /** 防作弊运行态 (PU132 EndComp, 组合持有)。 */
    protected final EndCheatState cheat = new EndCheatState();

    /** PU132 InvisibleComp.disabledTime 初值 120f: 出生后 2 秒内保持现身 */
    private float disabledTime = 120f;
    private float invFrame = 0f;
    private float alphaLerp = 0f;
    private float scanInterval = 0f;
    /** 敌方子弹扫描计时 (PU132: 隐身时每 5t 检测一次) */
    private float bulletScan = 0f;

    public boolean isInvisible = false;

    /** 攻击结束后保持现身的时间 (tick)。计时结束后才开始渐隐 (用户要求, 默认 3 秒) */
    public float fadeDelay = 3f * 60f;
    /** 现身保持计时器 */
    protected float revealTimer = 0f;

    /** 派系 (FactionMeta 按单位类型登记, End 单位统一为 end 派系)。 */
    @Override
    public zzw.content.Faction faction(){
        return zzw.content.FactionMeta.map(type);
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
            super.kill();
            return;
        }

        super.update();
        if(cheat.trueHealth() > 0f) cheat.syncHealth(this);

        invFrame += Time.delta;
        disabledTime = Math.max(disabledTime - Time.delta, 0f);

        // PU132: 隐身状态下每 5t 检测一次擦过本体的敌方子弹, 被瞄准时提前现身
        bulletScan += Time.delta;
        if(alphaLerp > 0.5f && bulletScan >= 5f){
            bulletScan = 0f;
            float hs = hitSize();
            Groups.bullet.intersect(x - hs / 2f, y - hs / 2f, hs, hs, b -> {
                if(b.team() != team()) disabledTime = 1.2f * 60f;
            });
        }

        // 扫描附近敌人/敌方建筑, 距离过近则现身 (PU132 InvisibleComp)
        scanInterval += Time.delta;
        if(scanInterval >= 30f){
            scanInterval = 0f;
            float size = hitSize() * 3f;
            final boolean[] near = {false};
            Groups.unit.intersect(x - size, y - size, size * 2f, size * 2f, u -> {
                if(u.team() != team() && Mathf.within(x, y, u.x, u.y, hitSize() * 3f)){
                    near[0] = true;
                }
            });
            if(!near[0]){
                // ★ v160 的 Groups.build 是 spatial=false 实体组 (内部 QuadTree 为 null),
                //   调用 intersect() 会直接 NPE, 这里按矩形范围手动遍历建筑。
                for(mindustry.gen.Building b : Groups.build){
                    if(b == null || b.block == null || b.team == team()) continue;
                    float pad = b.block.size * 4f;
                    if(Math.abs(b.x - x) <= size + pad && Math.abs(b.y - y) <= size + pad){
                        near[0] = true;
                        break;
                    }
                }
            }
            if(near[0]) disabledTime = 1.2f * 60f;
        }

        // 隐身判定: 血量高 + 不在攻击 + 没有 disabled
        // ★ 攻击后延迟变透明 (用户要求): 停火后保持现身 fadeDelay tick 再开始渐隐
        boolean attacking = isShooting();
        if(attacking){
            revealTimer = fadeDelay;
        }else{
            revealTimer = Math.max(revealTimer - Time.delta, 0f);
        }

        if(!attacking && health > maxHealth / 2f && disabledTime <= 0f && revealTimer <= 0f){
            alphaLerp = Mathf.lerpDelta(alphaLerp, 1f, 0.1f);
        }else{
            alphaLerp = Mathf.lerpDelta(alphaLerp, 0f, 0.1f);
        }
        isInvisible = alphaLerp > 0.5f;
    }

    /** 伤害: 走 PU132 防作弊管线 (台账权威), 受击后强制现身一段时间。 */
    @Override
    public void damage(float amount){
        if(Float.isNaN(amount) || Float.isInfinite(amount) || amount <= 0f) return;
        disabledTime = Math.max(disabledTime, 1.4f * 60f);
        int result = cheat.damage(this, amount);
        if(result == EndCheatState.FATAL) super.kill();
    }

    /** 穿甲伤害转普通伤害 (PU132 EndComp.damagePierce)。 */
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

    /** 击退: 按原版恢复 (抗性压制 + 超量平方衰减 + 限幅)。 */
    @Override
    public void impulse(float ix, float iy){
        cheat.impulse(this, ix, iy);
    }

    /** 怒气加速移动 (PU132: speedMultiplier *= aggression + 1)。 */
    @Override
    public float floorSpeedMultiplier(){
        return super.floorSpeedMultiplier() * (cheat.aggression() + 1f);
    }

    public float getAlphaLerp(){
        return alphaLerp;
    }

    /** 当前怒气倍率 (供渲染/调试使用)。 */
    public float aggression(){
        return cheat.aggression();
    }

    /** 台账血量 (供 UI/调试使用, 只读)。 */
    public float trueHealth(){
        return cheat.trueHealth();
    }

    // ===== 供子类 (ApocalypseUnit) 使用的受保护访问器 =====

    /** @return 无敌帧计时 (PU132 InvisibleComp.invFrame) */
    protected float getInvFrame(){
        return invFrame;
    }

    /** 重置无敌帧 (PU132: invFrame = 0f) */
    protected void resetInvFrame(){
        invFrame = 0f;
    }

    /**
     * 台账 + 显示血量同时扣减 (PU132 AntiCheatBase.overrideAntiCheatDamage):
     * 用于优先级无敌帧扣血 (绕过常规伤害路径)。
     *
     * @param v 要扣除的血量
     */
    protected void subtractHealthRaw(float v){
        cheat.subtract(this, v);
    }

    /**
     * 仅扣减台账 (PU132 ApocalypseUnit.damage: lastHealth -= trueAmount),
     * 显示血量由台账跟随 (见 {@link #settleDamage()})。
     *
     * @param v 要从台账中扣除的值
     */
    protected void subtractLastHealth(float v){
        cheat.subtract(this, v);
    }

    /**
     * 台账 ≤ 0 时的复活/真死判定; 返回 FATAL 时子类必须走原版死亡链。
     *
     * @return {@link EndCheatState#NONE} / {@link EndCheatState#REVIVED} / {@link EndCheatState#FATAL}
     */
    protected int settleDamage(){
        return cheat.settle(this);
    }

    /**
     * 绕过子类防作弊覆写, 直接调用 Mindustry 原版扣血
     * (原版路径: 护甲/护盾修正 + health 扣减 + 血量≤0 触发 kill)。
     *
     * @param amount 原始伤害
     */
    protected void damageMindustry(float amount){
        super.damage(amount);
    }
}
