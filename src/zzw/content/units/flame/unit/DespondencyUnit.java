package zzw.content.units.flame.unit;

import mindustry.entities.EntityCollisions.SolidPred;
import zzw.content.units.ZEntityRegister;
import zzw.content.units.entities.EndGroundUnit;

/**
 * 消沉单位实体 (移植自 flame.unit.DespondencyUnit)。
 *
 * <p>★ 形态: 与 FO 原版一致 —— 八足蜘蛛形态 + 低空飞行表现
 * (UnitType 侧 flying/hovering/lowAltitude/legCount=8)。</p>
 *
 * <p>★ 越地形机制 (与 FO 原版逐行对齐):</p>
 * <ul>
 *   <li>{@link #solidity()} 返回 null —— 不参与任何地块/建筑碰撞,
 *       可以直接跨过高墙、悬崖、深水和虚空 (引擎在这种"无碰撞"实体上
 *       根本不会做 {@code canPassOn()} 判定, 也就不会触发
 *       "站在实心地块上 → 秒杀"的逻辑);</li>
 *   <li>{@link #isGrounded()} 恒为 true —— 引擎仍按地面单位处理索敌、
 *       块碰撞回调与死亡结算, 不会因为 {@code flying=true} 变成
 *       只能被对空武器命中的空中目标。</li>
 * </ul>
 * <p>这两点缺一不可: 只设 flying 而不解除碰撞, 表现就是"贴着地面飞、
 * 但被墙挡住"的伪空军。</p>
 *
 * <p>★ 血量体系: 生命值走 End 防作弊台账 (单次上限 / 抗性 / 曲线扣减);
 * 另外保留 FO 原版单次受击硬上限 {@code maxHealth / 220},
 * 避免被单发高伤子弹秒杀。</p>
 *
 * <p>★ 复活: 按用户要求不再复活 (reviveLimit = 0)。</p>
 */
public class DespondencyUnit extends EndGroundUnit{
    /** FO 原版单次伤害上限系数: 每次最多扣 {@code health / 220}。 */
    private static final float HIT_CAP_DIVISOR = 220f;

    public static DespondencyUnit create(){
        return new DespondencyUnit();
    }

    @Override
    public int classId(){
        return ZEntityRegister.classId(DespondencyUnit.class);
    }

    /**
     * FO 原版: 恒定按地面单位处理。
     *
     * <p>默认实现是 {@code elevation < 0.001f}, 而消沉是 flying 类型
     * (elevation 恒为 1), 不覆写就会被判定为空中目标: 地面武器打不到、
     * 只吃对空火力, 与 FO 原版观感不符。</p>
     */
    @Override
    public boolean isGrounded(){
        return true;
    }

    /**
     * FO 原版: 不参与地块碰撞 —— 这是"越过地形"的根本机制。
     *
     * <p>{@link mindustry.gen.LegsUnit} 默认 {@code solidity()} 返回
     * {@code EntityCollisions::legsSolid}, 移动会被墙体/深水/悬崖挡住,
     * 且站在实心地块上会被引擎按"卡在实心方块里"直接秒杀。</p>
     */
    @Override
    public SolidPred solidity(){
        return null;
    }

    /**
     * 单次伤害硬上限 (FO 原版机制)。
     *
     * <p>把入参先钳到 {@code maxHealth / 220}, 再交给 End 防作弊扣血:
     * 既保留 End 的台账/抗性/曲线, 又保证任何单发子弹都不可能直接清空血条。</p>
     */
    @Override
    public void damage(float amount){
        if(Float.isNaN(amount) || Float.isInfinite(amount) || amount <= 0f) return;

        float cap = maxHealth / HIT_CAP_DIVISOR;
        if(cap > 0f) amount = Math.min(amount, cap);

        super.damage(amount);
    }
}
