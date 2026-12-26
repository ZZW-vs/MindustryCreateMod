package zzw.content.units.entities;

import zzw.content.units.ZEntityRegister;
import zzw.content.units.effects.WormDecal;

import arc.graphics.g2d.Draw;
import arc.math.Angles;
import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.util.Tmp;
import arc.util.Time;
import arc.util.Log;
import arc.util.io.Reads;
import arc.util.io.Writes;
import mindustry.ai.UnitStance;
import mindustry.ai.types.CommandAI;
import mindustry.gen.Unit;
import mindustry.gen.UnitEntity;
import mindustry.entities.Effect;
import mindustry.content.Fx;

/**
 * 分段虫子单位的头部 Entity
 *
 * 设计: 借鉴 PU132 WormDefaultUnit, 适配 154.3 原生 API
 * - 头部 (本类) 持有 segments[] 数组 (段身列表)
 * - 段身是 SegmentUnitEntity, 由头部直接控制位置
 * - 血量分布: 头部和所有段身共享血量
 *
 * 不使用 @EntityDef 注解, 不需要 Segmentc 接口
 *
 * ★ 重要: 重写 classId() 返回 UnitEntity 的 classId, 避开 v154.3 的 checkEntityMapping 检查 ★
 * 这让我们不需要 @EntityDef 注解处理器
 */
public class SegmentWormEntity extends UnitEntity implements zzw.content.Factionc {

    /** 派系 (FactionMeta 按单位类型登记: arcnelidia→imber / catenapede→plague / devourer→end)。 */
    @Override
    public zzw.content.Faction faction(){
        return zzw.content.FactionMeta.map(type);
    }


    /** 工厂方法 (UnitType.constructor 用) */
    public static SegmentWormEntity create() {
        return new SegmentWormEntity();
    }

    /** 返回注册的 classId (绕过 v154.3 的 checkEntityMapping 检查) */
    @Override
    public int classId() {
        return ZEntityRegister.classId(SegmentWormEntity.class);
    }

    /**
     * ★ 头部碰撞: 与非相邻段身(index >= 2)碰撞, 与相邻段身(0,1)不碰撞
     *   - 防止头部穿过身体 (用户问题: 头可以穿过身体)
     *   - 与第0段不碰撞避免头部和最前段身推挤抖动
     *   - 与第1段不碰撞因为它离头部近, 容易触发碰撞抖动
     */
    @Override
    public boolean collides(mindustry.gen.Hitboxc other) {
        if (other instanceof SegmentUnitEntity seg && seg.head == this) {
            // 头部与非相邻段身碰撞 (index >= 2), 相邻段身(index 0,1)不碰撞
            return seg.segmentIndex >= 2;
        }
        return super.collides(other);
    }

    /**
     * 是否处于待机状态 (无目标且无命令, 应静止)
     * ★ v154.3 玩家队伍用 CommandAI 不用 WormAI, 所以不能依赖 WormAI.isIdle
     *
     * 三种 controller 情况:
     *   1. Player (玩家进入单位): isPlayer()=true, 不静止
     *   2. CommandAI (玩家选中单位但不进入, 玩家队伍默认): 用 targetPos 移动, 不是 target
     *      → 用 hasCommand() (public, = targetPos != null) 判断, 有命令=玩家在指挥移动, 不静止
     *   3. AIController (敌方/刷怪, 如 FlyingAI/GroundAI): 用 target 字段, target==null=待机
     *      target 是 protected, 用反射访问
     *
     * ★ 关键修复: 之前只检查 target==null, 但 CommandAI 用 targetPos 不用 target
     *   导致玩家给单位下令移动时 (target==null 但 targetPos!=null) 被误判为待机, vel 被清零
     */
    public boolean isIdle() {
        if (isPlayer()) return false;
        mindustry.entities.units.UnitController c = controller();
        if (c instanceof mindustry.ai.types.CommandAI cmd) {
            return !cmd.hasCommand();
        }
        // ★ 手机端兼容: AIController.target 反射在混淆环境下可能失败
        //   使用 hasTarget() 方法替代反射, 如果没有该方法则返回 false (保守策略, 不静止)
        if (c instanceof mindustry.entities.units.AIController ai) {
            try {
                // 优先尝试 hasTarget() 方法 (v154.3 AIController 有此方法)
                java.lang.reflect.Method m = ai.getClass().getMethod("hasTarget");
                m.setAccessible(true);
                return !((Boolean) m.invoke(ai));
            } catch (Throwable e1) {
                // fallback: 尝试反射 target 字段
                try {
                    java.lang.reflect.Field f = mindustry.entities.units.AIController.class.getDeclaredField("target");
                    f.setAccessible(true);
                    Object t = f.get(ai);
                    return t == null;
                } catch (Throwable e2) {
                    // 手机端混淆环境: 无法获取 target, 返回 false (保守策略, 不静止)
                    // 这样不会因为判断错误而导致单位异常静止
                    return false;
                }
            }
        }
        return false;
    }

    /**
     * ★ 大招是否激活 (充能期间 + 射击期间)
     * 只有 SegmentConfig.freezeOnUlt=true 的单位 (仅 oppression) 才生效
     * - 检查 mount.charging (充能前摇) 或 mount.bullet != null (持续射击中)
     * - devourer/arcnelidia 等不受影响
     */
    public boolean isUltActive() {
        if (mounts == null) return false;
        SegmentConfig cfg = configs.get(type != null ? type.name : "");
        if (cfg == null || !cfg.freezeOnUlt) return false;
        for (mindustry.entities.units.WeaponMount mount : mounts) {
            if (mount.weapon != null && mount.weapon.continuous
                && (mount.bullet != null || mount.charging)) {
                return true;
            }
        }
        return false;
    }

    /**
     * ★ 大招期间的减速倍率 (PU132 OppressionComp.updateLaserSpeed)。
     *
     * <p>PU132 原版为减速到 7.5%; 本项目按用户要求改为在大招期间
     * <b>完全锁定</b>移动与转向 (见 {@link #update()})。此方法保留给
     * 需要读取配置的代码使用, 不再参与实际速度计算。</p>
     */
    public float ultSpeedMultiplier() {
        if (!isUltActive()) return 1f;
        SegmentConfig cfg = type != null ? configs.get(type.name) : null;
        return cfg != null ? cfg.ultSpeedMultiplier : 0.075f;
    }

    /** 大招锁定时的固定朝向 (进入锁定时记录一次) */
    protected float ultLockRotation = 0f;
    /** 是否正处于大招锁定状态 */
    protected boolean ultLocked = false;

    /** 段身列表 (顺序: 头部后方第一段到最后一段) */
    public SegmentUnitEntity[] segments = new SegmentUnitEntity[0];
    /** 段身位置缓存 (PU132 segments[], 用于物理模拟) */
    protected Vec2[] segPositions;
    /** 段身速度 (PU132 segmentVelocities[], 让段身有惯性) */
    protected Vec2[] segVelocities;
    /** 段身朝向 (PU132 segmentUnits[i].rotation, 每段独立朝向, 用于约束算法) */
    protected float[] segRotations;
    /** 头部移动轨迹点 (段身延迟跟随用, PU132 老式延迟跟随模式)
     *  长度 = 段数 * 8, 环形数组, pathIndex 是当前写入位置 */
    protected Vec2[] pathPoints;
    protected int pathIndex = 0;
    /** 段身朝向相对父段的最大角度差 (度, PU132 angleLimit)
     *  调小 = 段身更硬 (转向幅度小), 调大 = 段身更软 (转向幅度大)
     *  PU132 原版默认 30f */
    public float angleLimit = 30f;
    /** 段身间距 (PU132 segmentOffset) */
    public float segmentSpacing = 23f;
    /** 段身阻力 (PU132 drag, 速度传播模式下用)
     *  PU132 原版 0.007f */
    public float segmentDrag = 0.007f;
    /** 关节强度 (PU132 jointStrength, 0~1)
     *  越大 = 段身越快被拉回理想位置 = 越硬
     *  PU132 原版默认 1f (WormComp), WormDefaultUnit 用 0.08f
     *  我们用 WormComp 式约束, 所以默认 1f */
    public float jointStrength = 1f;
    /** 拉回力传播段数 (PU132 segmentCast)
     *  每段的拉回力会传播到后面 segmentCast 段, 越靠后力越小
     *  越大 = 段身之间越连贯, 不容易打结
     *  PU132 原版默认 4 */
    public int segmentCast = 4;
    /** 角度物理平滑 (PU132 anglePhysicsSmooth, 0~1)
     *  0 = 完全硬限制 (clampedAngle), 1 = 完全平滑
     *  越大 = 转向越平滑, 但越容易超角度
     *  PU132 原版默认 0f */
    public float anglePhysicsSmooth = 0f;
    /** 防止角度漂移 (PU132 preventDrifting)
     *  静止时使用段身自身朝向而非 angleTo, 避免 atan2 精度问题导致缓慢漂移
     *  PU132 原版默认 false */
    public boolean preventDrifting = false;
    /** 头部偏移 (PU132 headOffset, 第0段身相对头部的额外偏移)
     *  正数 = 第0段身离头部更远
     *  PU132 原版默认 0f */
    public float headOffset = 0f;
    /** 血量分布速率 (PU132 healthDistribution) */
    public float healthDistributionRate = 0.1f;
    /** 血量分布效率 (受伤降低, 慢慢恢复, PU132 healthDistributionEfficiency) */
    protected float healthDistributionEfficiency = 1f;
    /** 段身伤害缩放 (PU132 segmentDamageScl, splittable 模式下有效)
     *  段身受伤害时, 血量减少 amount × segmentDamageScl
     *  越大 = 段身越脆, 越容易死亡分裂
     *  默认 6f (PU132 UnityUnitType 默认值), toxobyte 8f, catenapede 12f */
    public float segmentDamageScl = 6f;
    /** 弹幕同步范围 (PU132 barrageRange)
     *  当头部被玩家控制且正在射击时, 段身在 barrageRange 范围内会复制头部 aimX/aimY 齐射
     *  PU132 默认 150f, devourer 240f */
    public float barrageRange = 150f;

    /** 再生间隔 (PU132 regenTime, 单位 tick, 0=不再生)
     *  每 regenTime tick 长出一节新尾部段身, 期间会扣血 (health/段数/2)
     *  PU132 toxobyte 原值: 15*60f = 900 tick (15秒长一节)
     *  默认 0: 不启用再生 */
    public float regenTime = 0f;
    /** 段身数上限 (PU132 maxSegments, 达到上限后停止再生)
     *  toxobyte 原值 25, arcnelidia 不启用再生 */
    public int maxSegments = 0;
    /** 当前再生计时器 (累加 Time.delta, 达到 regenTime 后重置) */
    protected float repairTime = 0f;
    /** 分裂后的短暂冷却 (tick): 防止同一次高伤 AOE 打死多节时连续拆出多个新个体 */
    protected float splitCooldown = 0f;
    /** 每秒回血 (SegmentConfig.healPerSecond, 0=不回血) */
    public float healPerSecond = 0f;
    /** 是否启用轻微晃动 (arcnelidia=true 轻微晃动, toxobyte=false 完全静止)
     *  借鉴 v154.3 UnitComp.wobble(), 但振幅更小 (0.02f vs 原版 0.05f) */
    public boolean wobbleEnabled = false;
    /** 是否启用分裂 (PU132 splittable, 段身有独立血量, 死亡时虫子分裂) */
    public boolean splittable = false;
    /** 是否启用链式合并 (PU132 chainable, 两条同类型虫子靠近时合并) */
    public boolean chainable = false;
    /** ★ 段身死亡时是否禁止分裂出新虫
     *  false: PU132 原版行为 (中段死亡 → 后半段变成新虫)
     *  true: 只移除死亡段, 尾部重新衔接, 由 regenTime 慢慢补回 (不会复制 BOSS) */
    public boolean preventSplit = false;
    /** 链式合并扫描计时器 (每 5 秒扫描一次附近尾部虫子) */
    protected float chainScanTimer = 0f;
    /** 分裂音效 (PU132 默认 Sounds.door) */
    public static arc.audio.Sound splitSound = null;
    /** 链式合并音效 (PU132 默认 Sounds.door) */
    public static arc.audio.Sound chainSound = null;

    /** 贴图前缀缓存 (type.name + "-", 用于快速查找段身贴图) */
    protected String texturePrefix = null;

    // ===== 防作弊系统 (移植自 PU132 EndWormUnit) =====
    /** 真实血量 (防止被外部代码直接修改 health 秒杀) */
    protected float lastHealth = 0f;
    /** 防作弊数据是否已完成首次初始化 (区分首次出生与重新 add)。 */
    protected boolean cheatInitialized = false;
    /** 已使用的复活次数 (达到 reviveLimit 后走正常死亡)。 */
    protected int revivesUsed = 0;
    /** "受伤过快"统计: 窗口起点与窗口内累计原始伤害。 */
    protected float fastDamageStart = 0f, fastDamage = 0f;

    /** 复活次数上限: 读取单位配置, 再受全局硬上限 5 限制。 */
    protected int reviveLimit() {
        if (type instanceof zzw.content.type.UnityUnitType u) {
            return Math.min(u.reviveLimit, zzw.content.units.anticheat.EndCheatVars.MAX_REVIVES);
        }
        return 0;
    }
    /** 抗性 (仅对单次超量伤害生效, 缓慢衰减, PU132 EndWormUnit.immunity) */
    protected float immunity = 1f;
    /** 流氓伤害抗性 (受击递增, 缓慢衰减, PU132 EndWormUnit.rogueDamageResist) */
    protected float rogueDamageResist = 1f;
    /** 台账上限 (PU132 EndWormUnit.lastMaxHealth: 单次伤害上限按它计算) */
    protected float lastMaxHealth = 0f;
    /** 无敌帧计时 (PU132 EndWormUnit.invTime: 未满 30 tick 完全免伤) */
    protected float invTime = 0f;

    /** 液压装饰 (WormDecal), 按头部 type.name 查找 (仅 oppression 有, 其他单位为 null) */
    public static final arc.struct.ObjectMap<String, WormDecal> wormDecals = new arc.struct.ObjectMap<>();

    /** 段身配置 (在 Z_Units.load 中注册, 支持多个分段单位) */
    public static class SegmentConfig {
        public final mindustry.type.UnitType segmentType;
        public final int count;
        public final float spacing;
        /** 再生间隔 (0=不再生, toxobyte=15*60f) */
        public final float regenTime;
        /** 段身数上限 (0=不限制, 与 regenTime 配合使用) */
        public final int maxSegments;
        /** 是否启用轻微晃动 (arcnelidia=true, toxobyte=false) */
        public final boolean wobble;
        /** 是否启用分裂 (PU132 splittable, 段身有独立血量, 死亡时虫子分裂)
         *  true: 段身独立承受伤害, 中间段身死亡时后半段变成新虫子
         *  false: 段身伤害转移给头部 (默认) */
        public final boolean splittable;
        /** 是否启用链式合并 (PU132 chainable, 两条同类型虫子靠近时合并)
         *  true: 头部每 5 秒扫描附近尾部虫子, 合并成更长虫子
         *  false: 不合并 (默认) */
        public final boolean chainable;
        /** ★ 段身死亡时是否禁止分裂出新虫 (构造后按单位单独设置, 默认 false)
         *  false: PU132 原版行为 (中段死亡 → 后半段变成新虫)
         *  true: 只移除死亡段, 尾部重新衔接, 由 regenTime 补回 (不会复制 BOSS) */
        public boolean preventSplit = false;
        /** 段身朝向相对父段的最大角度差 (度, PU132 angleLimit)
         *  调小 = 段身更硬 (转向幅度小), 调大 = 段身更软 (转向幅度大)
         *  PU132 toxobyte 30f, arcnelidia 默认 25f */
        public final float angleLimit;
        /** 段身伤害缩放 (PU132 segmentDamageScl, splittable 模式下有效)
         *  段身受到伤害时, 血量减少 amount × segmentDamageScl
         *  越大 = 段身越脆, 越容易死亡分裂
         *  toxobyte 原版 8f, catenapede 原版 12f */
        public final float segmentDamageScl;
        /** 血量分布速率 (PU132 healthDistribution)
         *  默认 0.1f, catenapede 原版 0.15f */
        public final float healthDistribution;
        /** 关节强度 (PU132 jointStrength, 0~1)
         *  越大 = 段身越快被拉回理想位置 = 越硬
         *  默认 1f (WormComp式约束) */
        public final float jointStrength;
        /** 拉回力传播段数 (PU132 segmentCast)
         *  越大 = 段身越连贯, 不容易打结
         *  默认 4 */
        public final int segmentCast;
        /** 角度物理平滑 (PU132 anglePhysicsSmooth, 0~1)
         *  默认 0f (硬限制) */
        public final float anglePhysicsSmooth;
        /** 防止角度漂移 (PU132 preventDrifting)
         *  默认 false */
        public final boolean preventDrifting;
        /** 头部偏移 (PU132 headOffset)
         *  默认 0f */
        public final float headOffset;
        /** 弹幕同步范围 (PU132 barrageRange)
         *  默认 150f, devourer 240f */
        public final float barrageRange;
        /** 段身武器分组大小 (PU132 segmentWeapons 的每组武器数)
         *  0 或负数 = 不分组 (所有段身绘制所有武器)
         *  oppression: 2 (6个武器分3组, 每组2个, 尾部空组)
         *  devourer: 0 (不分组, 所有段身绘制所有武器)
         *  arcnelidia/toxobyte/catenapede: 0 (单武器) */
        public final int segmentWeaponGroupSize;
        /** 大招期间是否锁定移动和旋转 (只有 oppression=true)
         *  true: 当 continuous 武器正在充能(mount.charging)或射击(mount.bullet!=null)时,
         *         清零 vel 并锁定 rotation, 使单位完全静止
         *  false: devourer/arcnelidia 等不受影响, 开大招时仍可移动 */
        public final boolean freezeOnUlt;
        /** 每秒回血 (0=不回血)
         *  压迫者: 250, 吞噬者: 120, 电弧虫: 10, 吸血虫: 10, toxobyte: 5 */
        public float healPerSecond;
        /** 受到伤害倍率 (1.0=正常, 0.9=减伤10%, 0.8=减伤20%)
         *  吞噬者: 0.9, 压迫者: 0.8 */
        public float damageMultiplier = 1f;
        /** 大招期间速度倍率 (1.0=正常, 0.12=只剩12%)
         *  压迫者: 0.12 */
        public float ultSpeedMultiplier = 0.075f;

        public SegmentConfig(mindustry.type.UnitType t, int c, float s) {
            this(t, c, s, 0f, 0, false, false, false);
        }
        public SegmentConfig(mindustry.type.UnitType t, int c, float s, float regenTime, int maxSegments) {
            this(t, c, s, regenTime, maxSegments, false, false, false);
        }
        public SegmentConfig(mindustry.type.UnitType t, int c, float s, float regenTime, int maxSegments, boolean wobble) {
            this(t, c, s, regenTime, maxSegments, wobble, false, false);
        }
        public SegmentConfig(mindustry.type.UnitType t, int c, float s, float regenTime, int maxSegments, boolean wobble, boolean splittable, boolean chainable) {
            this(t, c, s, regenTime, maxSegments, wobble, splittable, chainable, 30f);
        }
        public SegmentConfig(mindustry.type.UnitType t, int c, float s, float regenTime, int maxSegments, boolean wobble, boolean splittable, boolean chainable, float angleLimit) {
            this(t, c, s, regenTime, maxSegments, wobble, splittable, chainable, angleLimit, 6f);
        }
        public SegmentConfig(mindustry.type.UnitType t, int c, float s, float regenTime, int maxSegments, boolean wobble, boolean splittable, boolean chainable, float angleLimit, float segmentDamageScl) {
            this(t, c, s, regenTime, maxSegments, wobble, splittable, chainable, angleLimit, segmentDamageScl, 0.1f);
        }
        public SegmentConfig(mindustry.type.UnitType t, int c, float s, float regenTime, int maxSegments, boolean wobble, boolean splittable, boolean chainable, float angleLimit, float segmentDamageScl, float healthDistribution) {
            this(t, c, s, regenTime, maxSegments, wobble, splittable, chainable, angleLimit, segmentDamageScl, healthDistribution, 1f);
        }
        public SegmentConfig(mindustry.type.UnitType t, int c, float s, float regenTime, int maxSegments, boolean wobble, boolean splittable, boolean chainable, float angleLimit, float segmentDamageScl, float healthDistribution, float jointStrength) {
            this(t, c, s, regenTime, maxSegments, wobble, splittable, chainable, angleLimit, segmentDamageScl, healthDistribution, jointStrength, 4);
        }
        public SegmentConfig(mindustry.type.UnitType t, int c, float s, float regenTime, int maxSegments, boolean wobble, boolean splittable, boolean chainable, float angleLimit, float segmentDamageScl, float healthDistribution, float jointStrength, int segmentCast) {
            this(t, c, s, regenTime, maxSegments, wobble, splittable, chainable, angleLimit, segmentDamageScl, healthDistribution, jointStrength, segmentCast, 0f);
        }
        public SegmentConfig(mindustry.type.UnitType t, int c, float s, float regenTime, int maxSegments, boolean wobble, boolean splittable, boolean chainable, float angleLimit, float segmentDamageScl, float healthDistribution, float jointStrength, int segmentCast, float anglePhysicsSmooth) {
            this(t, c, s, regenTime, maxSegments, wobble, splittable, chainable, angleLimit, segmentDamageScl, healthDistribution, jointStrength, segmentCast, anglePhysicsSmooth, false);
        }
        public SegmentConfig(mindustry.type.UnitType t, int c, float s, float regenTime, int maxSegments, boolean wobble, boolean splittable, boolean chainable, float angleLimit, float segmentDamageScl, float healthDistribution, float jointStrength, int segmentCast, float anglePhysicsSmooth, boolean preventDrifting) {
            this(t, c, s, regenTime, maxSegments, wobble, splittable, chainable, angleLimit, segmentDamageScl, healthDistribution, jointStrength, segmentCast, anglePhysicsSmooth, preventDrifting, 0f);
        }
        public SegmentConfig(mindustry.type.UnitType t, int c, float s, float regenTime, int maxSegments, boolean wobble, boolean splittable, boolean chainable, float angleLimit, float segmentDamageScl, float healthDistribution, float jointStrength, int segmentCast, float anglePhysicsSmooth, boolean preventDrifting, float headOffset) {
            this(t, c, s, regenTime, maxSegments, wobble, splittable, chainable, angleLimit, segmentDamageScl, healthDistribution, jointStrength, segmentCast, anglePhysicsSmooth, preventDrifting, headOffset, 150f);
        }
        public SegmentConfig(mindustry.type.UnitType t, int c, float s, float regenTime, int maxSegments, boolean wobble, boolean splittable, boolean chainable, float angleLimit, float segmentDamageScl, float healthDistribution, float jointStrength, int segmentCast, float anglePhysicsSmooth, boolean preventDrifting, float headOffset, float barrageRange) {
            this(t, c, s, regenTime, maxSegments, wobble, splittable, chainable, angleLimit, segmentDamageScl, healthDistribution, jointStrength, segmentCast, anglePhysicsSmooth, preventDrifting, headOffset, barrageRange, 0);
        }
        public SegmentConfig(mindustry.type.UnitType t, int c, float s, float regenTime, int maxSegments, boolean wobble, boolean splittable, boolean chainable, float angleLimit, float segmentDamageScl, float healthDistribution, float jointStrength, int segmentCast, float anglePhysicsSmooth, boolean preventDrifting, float headOffset, float barrageRange, int segmentWeaponGroupSize) {
            this(t, c, s, regenTime, maxSegments, wobble, splittable, chainable, angleLimit, segmentDamageScl, healthDistribution, jointStrength, segmentCast, anglePhysicsSmooth, preventDrifting, headOffset, barrageRange, segmentWeaponGroupSize, false);
        }
        public SegmentConfig(mindustry.type.UnitType t, int c, float s, float regenTime, int maxSegments, boolean wobble, boolean splittable, boolean chainable, float angleLimit, float segmentDamageScl, float healthDistribution, float jointStrength, int segmentCast, float anglePhysicsSmooth, boolean preventDrifting, float headOffset, float barrageRange, int segmentWeaponGroupSize, boolean freezeOnUlt) {
            segmentType = t; count = c; spacing = s;
            this.regenTime = regenTime; this.maxSegments = maxSegments;
            this.wobble = wobble; this.splittable = splittable; this.chainable = chainable;
            this.angleLimit = angleLimit;
            this.segmentDamageScl = segmentDamageScl;
            this.healthDistribution = healthDistribution;
            this.jointStrength = jointStrength;
            this.segmentCast = segmentCast;
            this.anglePhysicsSmooth = anglePhysicsSmooth;
            this.preventDrifting = preventDrifting;
            this.headOffset = headOffset;
            this.barrageRange = barrageRange;
            this.segmentWeaponGroupSize = segmentWeaponGroupSize;
            this.freezeOnUlt = freezeOnUlt;
            this.healPerSecond = 0f;
        }
    }
    /** 按 UnitType.name 注册的段身配置 (key = 头部名字, 如 "arcnelidia" / "toxobyte") */
    public static final java.util.Map<String, SegmentConfig> configs = new java.util.HashMap<>();

    /** 旧静态字段 (向后兼容, 优先用 configs Map) */
    public static mindustry.type.UnitType defaultSegmentType = null;
    public static int defaultSegmentCount = 5;
    public static float defaultSegmentSpacing = 23f;

    /** 段身是否已创建 (兜底: add() 没触发就在 update() 里创建) */
    private boolean segmentsCreated = false;

    /** ★ 存档读入的段身数量 (-1 = 未读档, 0+ = 按此数量重建段身)
     *  PU132 WormDefaultUnit.read/write: 保存 segmentUnits.length 防止读档时重建完整虫子
     *  v158 调用顺序: read() → add(), 所以 add() 时可读取此值 */
    private int savedSegmentCount = -1;

    /** 上一帧速度 (PU132 lastVelocityC, 用于段身速度平滑) */
    protected final Vec2 lastVelocityC = new Vec2();
    /** 上上帧速度 (PU132 lastVelocityD, 用于 3 帧平均) */
    protected final Vec2 lastVelocityD = new Vec2();

    /** ★ 已开启"追击目标"姿态的那个 CommandAI 实例
     *  (记录实例而非 boolean: 玩家接管/退出单位时 CommandAI 会被换成新实例, 需要对新实例重新开启) */
    protected mindustry.ai.types.CommandAI pursuitStanceApplied = null;

    @Override
    public void update() {
        // ★ 大招期间完全锁定 (oppression): 充能/射击时既不能移动也不能转向,
        //   保证主激光方向固定。进入锁定时记录朝向, 之后每帧强制还原。
        boolean ultLock = isUltActive();
        if (ultLock) {
            if (!ultLocked) {
                ultLockRotation = rotation;
                ultLocked = true;
            }
            vel.setZero();
        } else {
            ultLocked = false;
        }

        // PU132 WormDefaultUnit.update L71-72: 保存速度历史 (用于 updateSegmentVLocal 3 帧平均)
        lastVelocityD.set(lastVelocityC);
        lastVelocityC.set(vel);

        // ★ 允许health低于lastHealth（不再强制回滚），但防止NaN/Infinity作弊
        if (Float.isNaN(health) || Float.isInfinite(health)) {
            health = lastHealth;
        }
        if (endCheat) {
            // ★ End 虫 (PU132 EndWormUnit.update): 台账为权威血量,
            //   - 显示血量低于台账时按台账补回 (被作弊清零/秒杀时回溯);
            //   - 台账上限与显示上限互为备份;
            //   - 台账 > 0 时不允许停留在死亡状态。
            if (lastHealth > health) health = Math.min(lastHealth, maxHealth);
            if (lastMaxHealth > maxHealth || Float.isNaN(maxHealth)) maxHealth = lastMaxHealth;
            if (lastHealth > 0 && revivesUsed < reviveLimit() && !zzw.util.PurgeSeal.isSealed(this)) dead = false;
        } else {
            // 普通多节虫保持旧同步 (它们没有独立台账)
            lastHealth = health;
        }
        lastMaxHealth = Math.max(lastMaxHealth, maxHealth);

        super.update();

        // ★ 防秒杀: 抗性衰减 + 无敌帧推进 (PU132 EndWormUnit.update)
        invTime += Time.delta;
        immunity = Math.max(1f, immunity - (Time.delta / 2f));
        rogueDamageResist = Math.max(1f, rogueDamageResist - Time.delta);

        // ★ 玩家队伍自动追击 (修复"索敌后只在原地面对目标却不动"):
        //   v159 中 playerControllable + 玩家队伍 的单位用的是 CommandAI (不是 aiController 的 WormAI),
        //   而 CommandAI 在"无命令但有索敌目标"时只走 faceTarget() 分支 → 只转向不移动。
        //   vanilla 用 UnitStance.pursueTarget 姿态解决: 开了它, CommandAI 每帧都会
        //   commandTarget(target) 把索敌目标设为命令坐标, 单位就会主动飞过去并攻击。
        //   只设置一次, 之后交给玩家/游戏逻辑, 避免每帧覆盖玩家手动取消的姿态。
        if (controller() instanceof CommandAI cmd && cmd != pursuitStanceApplied) {
            if (!cmd.hasStance(UnitStance.pursueTarget)) {
                cmd.setStance(UnitStance.pursueTarget);
            }
            // 记录实例: 之后交给玩家/游戏逻辑, 不再每帧覆盖玩家手动切换的姿态
            pursuitStanceApplied = cmd;
        }

        // ★ 待机静止: super.update() 后检查
        // ★ 关键修复: super.update() 前不清零 vel, 否则会抵消 AI 上一帧设置的速度
        //   导致单位永远无法有效加速移动
        //   只在 super.update() 后确认真的待机时才清零 vel
        if (isIdle()) {
            vel.setZero();
        }

        // ★ 大招期间锁定 2: super.update() 后再次清零速度并还原朝向
        //   (AI/物理可能在本帧改了 vel/rotation, 必须在最后压回去)
        if (ultLock) {
            vel.setZero();
            rotation = ultLockRotation;
        }

        // ★ 兜底: 如果 add() 没创建段身, 在第一次 update() 时创建 ★
        if (!segmentsCreated) {
            SegmentConfig cfg = type != null ? configs.get(type.name) : null;
            if (cfg != null) {
                try {
                    // 缓存贴图前缀 (兜底路径)
                    if (type != null && texturePrefix == null) texturePrefix = type.name + "-";
                    segmentSpacing = cfg.spacing;
                    regenTime = cfg.regenTime;
                    healPerSecond = cfg.healPerSecond;
                    maxSegments = cfg.maxSegments;
                    wobbleEnabled = cfg.wobble;
                    splittable = cfg.splittable;
                    chainable = cfg.chainable;
                    preventSplit = cfg.preventSplit;
                    angleLimit = cfg.angleLimit;
                    segmentDamageScl = cfg.segmentDamageScl;
                    healthDistributionRate = cfg.healthDistribution;
                    jointStrength = cfg.jointStrength;
                    segmentCast = cfg.segmentCast;
                    anglePhysicsSmooth = cfg.anglePhysicsSmooth;
                    preventDrifting = cfg.preventDrifting;
                    headOffset = cfg.headOffset;
                    barrageRange = cfg.barrageRange;
                    // ★ 读档时用 savedSegmentCount, 新建时用 cfg.count (PU132 addSegments=false 模式)
                    int count = savedSegmentCount >= 0 ? savedSegmentCount : cfg.count;
                    createSegments(count, cfg.segmentType);
                    segmentsCreated = true;
                } catch (Throwable t) {
                    Log.err("[头部] 段身创建失败", t);
                    segmentsCreated = true;
                }
            } else if (defaultSegmentType != null) {
                // 旧路径 (向后兼容)
                try {
                    segmentSpacing = defaultSegmentSpacing;
                    int count = savedSegmentCount >= 0 ? savedSegmentCount : defaultSegmentCount;
                    createSegments(count, defaultSegmentType);
                    segmentsCreated = true;
                } catch (Throwable t) {
                    Log.err("[头部] 旧路径创建失败", t);
                    segmentsCreated = true;
                }
            }
        }

        // 初始化位置/速度/朝向数组
        if (segPositions == null || segPositions.length != segments.length) {
            segPositions = new Vec2[segments.length];
            segVelocities = new Vec2[segments.length];
            segRotations = new float[segments.length];
            for (int i = 0; i < segments.length; i++) {
                segPositions[i] = new Vec2(x, y);
                segVelocities[i] = new Vec2();
                segRotations[i] = rotation;
            }
        }

        // ★★★ PU132 原版段身跟随算法 ★★★
        // 核心流程:
        // 1. updateSegmentVLocal(): 速度传播 - 每段继承前一段速度
        // 2. updateSegmentsLocal(): 约束修正 - 先按速度移动, 再拉回理想位置
        //
        // 这样段身会沿着头部走过的路径移动, 有自然的延迟和惯性效果

        // 1. 速度传播: 让段身继承前一段速度
        updateSegmentVLocal(lastVelocityC);

        // 2. 约束修正: 按速度移动后, 将段身拉回理想位置
        updateSegmentsLocal();

        // 血量分布效率恢复 (PU132 WormDefaultUnit.update L74)
        healthDistributionEfficiency = Mathf.clamp(healthDistributionEfficiency + (arc.util.Time.delta / 160f));

        // 血量分布: 每段单独计算 (3 邻居局部平均, PU132 WormDefaultUnit.distributeHealth L179-202)
        // ★ splittable=true 时段身有独立血量, 不进行血量分布 (PU132 WormComp.update L249-258)
        if (healthDistributionRate > 0 && !splittable) {
            for (int i = 0; i < segments.length; i++) {
                distributeHealth(i);
            }
        }

        // 分裂冷却: 只用于抑制"同一瞬间多节死亡"造成的重复拆分, 不影响正常分裂
        if (splitCooldown > 0f) splitCooldown -= arc.util.Time.delta;

        // ★ 被动回血 (SegmentConfig.healPerSecond): 按秒结算, 回满即停
        if (healPerSecond > 0f && !dead && health < maxHealth) {
            heal(healPerSecond * arc.util.Time.delta);
        }

        // ★ 再生 (PU132 WormDefaultUnit.update L81-94, regenTime > 0 时启用)
        if (regenAvailable()) {
            repairTime += arc.util.Time.delta;
            if (repairTime >= regenTime) {
                // PU132 原版: 由尾节承担生长代价 (尾节血量减半, 新节继承该血量),
                // 不再按段数对头部造成伤害, 避免再生反过来触发头部受击/防作弊。
                // ★ 段身被打光时头部本身就是"尾节", 原版同样由它承担一次减半代价。
                if (segments.length > 0) {
                    SegmentUnitEntity regenTail = segments[segments.length - 1];
                    if (regenTail != null) {
                        regenTail.health = Math.max(1f, regenTail.health / 2f);
                    }
                } else {
                    health = Math.max(1f, health / 2f);
                }
                addSegment();
                repairTime = 0f;
                // 明确的再生完成反馈: 新尾节处绿色愈合波
                SegmentUnitEntity grownTail = segments.length > 0 ? segments[segments.length - 1] : null;
                if (grownTail != null) {
                    mindustry.content.Fx.heal.at(grownTail.x, grownTail.y);
                    mindustry.gen.Sounds.healWave.at(grownTail.x, grownTail.y);
                }
            }
        }

        // ★ 轻微晃动 (arcnelidia 启用, toxobyte 不启用)
        // 借鉴 v154.3 UnitComp.wobble(): 振幅 0.05f, 这里用 0.02f 更轻微
        if (wobbleEnabled) {
            x += Mathf.sin(arc.util.Time.time + (id % 10) * 12f, 25f, 0.02f) * arc.util.Time.delta * elevation;
            y += Mathf.cos(arc.util.Time.time + (id % 10) * 12f, 25f, 0.02f) * arc.util.Time.delta * elevation;
        }

        // ★ 链式合并扫描 (PU132 WormComp.updatePost L341-350, 每 5 秒扫描一次)
        if (chainable && segments.length > 0) {
            chainScanTimer += arc.util.Time.delta;
            if (chainScanTimer >= 300f) {  // 5 秒
                chainScanTimer = 0f;
                tryChainMerge();
            }
        }
    }

    /** 是否可再生 (PU132 WormDefaultUnit.regenAvailable L97-99)
     *  需 regenTime > 0, 段数未达上限 */
    public boolean regenAvailable() {
        return regenTime > 0f && segments.length < maxSegments;
    }

    /** 添加新段身 (PU132 WormDefaultUnit.addSegment L336-368, 简化版)
     *  在尾部追加一个新段身, 扩展所有数组 */
    public void addSegment() {
        int oldLen = segments.length;
        int newLen = oldLen + 1;

        // 先确定段身类型: 空链时依次回退到配置段身 / 旧静态默认值
        mindustry.type.UnitType segType = oldLen > 0 && segments[oldLen - 1] != null
            ? segments[oldLen - 1].type : null;
        if (segType == null) {
            SegmentConfig cfg = type != null ? configs.get(type.name) : null;
            if (cfg != null) segType = cfg.segmentType;
        }
        if (segType == null) segType = defaultSegmentType;
        if (segType == null) return;

        SegmentUnitEntity[] oldSegs = segments;
        Vec2[] oldPos = segPositions;
        Vec2[] oldVel = segVelocities;
        float[] oldRot = segRotations;

        segments = new SegmentUnitEntity[newLen];
        segPositions = new Vec2[newLen];
        segVelocities = new Vec2[newLen];
        segRotations = new float[newLen];

        for (int i = 0; i < oldLen; i++) {
            segments[i] = oldSegs[i];
            segPositions[i] = oldPos[i];
            segVelocities[i] = oldVel[i];
            segRotations[i] = oldRot[i];
        }

        // 空链时以头部为基准, 保证整条段身被打光后仍能从尾部重新长出来
        float baseX = oldLen > 0 ? oldPos[oldLen - 1].x : x;
        float baseY = oldLen > 0 ? oldPos[oldLen - 1].y : y;
        float baseRot = oldLen > 0 ? oldRot[oldLen - 1] : rotation;
        Vec2 baseVel = oldLen > 0 ? oldVel[oldLen - 1] : vel;
        // 分裂模式下新节继承尾节当前血量 (PU132: unit.health = 尾节血量)
        float baseHealth = oldLen > 0 && oldSegs[oldLen - 1] != null ? oldSegs[oldLen - 1].health : health;

        if (oldLen > 0 && segments[oldLen - 1] != null) {
            segments[oldLen - 1].isTail = false;
        }

        SegmentUnitEntity newSeg = (SegmentUnitEntity) segType.create(team);

        Vec2 newPos = new Vec2();
        newPos.trns(baseRot + 180f, segmentSpacing).add(baseX, baseY);

        newSeg.set(newPos.x, newPos.y);
        newSeg.rotation = baseRot;
        newSeg.head = this;
        newSeg.segmentIndex = oldLen;
        newSeg.isTail = true;
        newSeg.texturePrefix = type.name + "-";
        newSeg.elevation = elevation;
        // ★ 不再用头部血量覆盖新段血量:
        //   非分裂模式每帧会同步 health = head.health, 无需在此设置;
        //   分裂模式(独立血量)必须保留 segmentType 自己的血量, 否则新段只有残余头部血量
        newSeg.dead = false;
        newSeg.add();

        // 分裂模式: 新节继承尾节血量 (原版生长代价); 非分裂模式由 update 与头部同步
        if (splittable) newSeg.health = Mathf.clamp(baseHealth, 1f, newSeg.maxHealth);

        segPositions[oldLen] = newPos;
        segVelocities[oldLen] = new Vec2(baseVel);
        segRotations[oldLen] = baseRot;
        segments[oldLen] = newSeg;
    }

    /**
     * ★ 防秒杀 damage (移植自 PU132 EndWormUnit.damage L103-113, v160 手感优化)
     *
     * <p>★ 用户反馈 End 单位"打不动", 原版三层防护的问题:</p>
     * <ul>
     *   <li>无敌帧 <b>15 tick</b>: 高射速武器 0.25 秒内只有 1 发生效, DPS 被硬压到 1/4</li>
     *   <li>单次上限 <b>剩余血量 1%</b>: 大威力单发也被砍掉 99%</li>
     *   <li>任何伤害都会叠加抗性, 打得越久越打不动</li>
     * </ul>
     *
     * <p>★ 新规则 (仍保留防秒杀):</p>
     * <ul>
     *   <li>取消无敌帧: 每一发子弹都正常结算</li>
     *   <li>单次上限 = max(2000, 剩余血量 5%): 正常武器伤害全额生效</li>
     *   <li>只有超出上限的"超量伤害"(作弊/秒杀)才被 clamp, 并转化为抗性</li>
     * </ul>
     */
    @Override
    public void damage(float amount) {
        // ★ 普通多节虫 (arcnelidia/toxobyte/catenapede): 无 End 防作弊, 走原版伤害路径
        if (!endCheat) {
            super.damage(amount);
            return;
        }
        // ★ 伤害减免 (End 虫: devourer/oppression)
        SegmentConfig cfg = type != null ? configs.get(type.name) : null;
        if (cfg != null && cfg.damageMultiplier != 1f) {
            amount *= cfg.damageMultiplier;
        }
        if (Float.isNaN(amount) || Float.isInfinite(amount) || amount <= 0f) return;

        // ★ 30 tick 无敌帧 (PU132 EndWormUnit.damage: invTime < 30f 完全免伤)
        if (invTime < 30f) return;
        invTime = 0f;

        // ★ 受伤过快判定 (记忆/台账介入): 1 秒窗口内累计原始伤害超过最大生命 15% 的部分,
        //   按 50% 额外压入真实血量台账, 让爆发/持续高 DPS 更快耗尽"隐藏血量", 避免无脑硬复活。
        if (Time.time - fastDamageStart > zzw.content.units.anticheat.EndCheatVars.FAST_DAMAGE_WINDOW) {
            fastDamageStart = Time.time;
            fastDamage = 0f;
        }
        fastDamage += amount;
        float fastThreshold = maxHealth * zzw.content.units.anticheat.EndCheatVars.FAST_DAMAGE_RATIO;
        if (fastDamage > fastThreshold) {
            float fastExtra = Math.min(amount, fastDamage - fastThreshold)
                    * zzw.content.units.anticheat.EndCheatVars.FAST_DAMAGE_LEDGER_PENALTY;
            if (fastExtra > 0f) {
                lastHealth = Math.max(lastHealth - fastExtra, 0f);
                zzw.content.units.anticheat.EndHealthLedger.put(this, lastHealth);
            }
        }

        // ★ 单次上限 (PU132 EndWormUnit.damage):
        //   上限 = max(220, 台账上限/700); 实际伤害 = clamp(伤害/immunity/rogueDamageResist, 0, 上限);
        //   超过上限×1.5 的部分按平方累积免疫, 同时流氓伤害抗性递增 (越打越硬)。
        if (lastMaxHealth <= 0f) lastMaxHealth = maxHealth;
        float max = Math.max(220f, lastMaxHealth / 700f);
        float trueDamage = Mathf.clamp(amount / immunity / rogueDamageResist, 0f, max);
        rogueDamageResist += 1.5f;
        max *= 1.5f;
        immunity += (float)Math.pow(Math.max(amount - max, 0f) / max, 2f) * 2f;

        // ★ 只扣台账, 显示血量随后同步台账 (台账即权威血量)
        hitTime = 1f;
        lastHealth -= trueDamage;
        if (lastHealth < 0f) lastHealth = 0f;
        zzw.content.units.anticheat.EndHealthLedger.put(this, lastHealth);
        health = Mathf.clamp(lastHealth, 0f, maxHealth);

        // ★ 血量分布效率: 按"本次伤害占最大血量的比例"衰减, 不再是一下子清零
        healthDistributionEfficiency = Mathf.clamp(
            healthDistributionEfficiency - amount / Math.max(1f, maxHealth) * 300f);

        // ★ 台账 ≤ 0 的瞬间触发复活 / 真死 (不依赖显示血归零)
        if (lastHealth <= 0f && !reviveCheat()) super.kill();
    }

    /** 治疗同步回内部台账 (End 虫), 保证被动回血不会让台账落后于显示血量 */
    @Override
    public void heal(float amount) {
        super.heal(amount);
        if (endCheat) {
            lastHealth = Math.max(lastHealth, health);
            zzw.content.units.anticheat.EndHealthLedger.put(this, lastHealth);
        }
    }

    /**
     * ★ 复活 (移植自 PU132 EndWormUnit.kill/destroy + 用户的 End 复活口径)。
     *
     * <p>台账回充到 {@code maxHealth * 25%} + 红色蓄力特效 + 抗性提升;
     * 复活额度用尽或被 {@link zzw.util.PurgeSeal} 封印时返回 false, 调用方走原版死亡链。</p>
     */
    protected boolean reviveCheat(){
        // ★ 终局炮台封印: 被湮灭时不走任何复活逻辑
        if (zzw.util.PurgeSeal.isSealed(this)) return false;
        if (revivesUsed >= reviveLimit()) return false;

        revivesUsed++;
        immunity += 100f;
        float reviveHp = maxHealth * zzw.content.units.anticheat.EndCheatVars.REVIVE_HEAL_RATIO;
        lastHealth = reviveHp;
        zzw.content.units.anticheat.EndHealthLedger.put(this, lastHealth);
        health = Mathf.clamp(reviveHp, 0f, maxHealth);
        fastDamage = 0f;
        fastDamageStart = 0f;
        hitTime = 1f;
        dead = false;
        // ★ 清掉死亡瞬间遗留的速度与武器状态, 避免复活后原地抽搐/疯狂开火
        vel.setZero();
        for (mindustry.entities.units.WeaponMount wm : mounts) {
            if (wm == null) continue;
            wm.reload = wm.weapon != null ? wm.weapon.reload : 0f;
            wm.heat = 0f;
            wm.warmup = 0f;
            wm.charge = 0f;
            wm.recoil = 0f;
            wm.side = false;
            wm.shoot = false;
            wm.charging = false;
            wm.bullet = null;
        }
        zzw.content.units.effects.SpecialFx.endDeny.at(x, y, rotation, this);
        return true;
    }

    /**
     * ★ 死亡拒绝 (移植自 PU132 EndWormUnit.kill/destroy)
     * 台账 > 0 或复活额度未用尽时拒绝死亡并复活
     */
    @Override
    public void kill(){
        if (endCheat) {
            lastHealth = zzw.content.units.anticheat.EndHealthLedger.get(this, lastHealth);
            if (reviveCheat()) return;
        }
        // 真实死亡: 台账清零并注销
        lastHealth = 0f;
        if (endCheat) zzw.content.units.anticheat.EndHealthLedger.put(this, 0f);
        super.kill();
    }

    /**
     * ★ 死亡拒绝 + 销毁段身
     * 台账 > 0 或复活额度未用尽时拒绝死亡 (PU132 EndWormUnit.destroy)
     * 真正死亡时销毁所有段身 (PU132 WormDefaultUnit.destroy, 简化版)
     */
    @Override
    public void destroy() {
        if (endCheat) {
            lastHealth = zzw.content.units.anticheat.EndHealthLedger.get(this, lastHealth);
            if (reviveCheat()) return;
        }
        lastHealth = 0f;
        if (endCheat) zzw.content.units.anticheat.EndHealthLedger.put(this, 0f);
        super.destroy();
        // 销毁所有段身
        for (SegmentUnitEntity seg : segments) {
            if (seg == null || !seg.isAdded()) continue;
            seg.head = null;
            float shake = seg.hitSize / 3f;
            Fx.explosion.at(seg);
            Effect.shake(shake, shake, seg);
            type.deathSound.at(seg);
            seg.remove();
        }
    }

    /**
     * ★ 存档写入 (PU132 WormDefaultUnit.write L462-478 简化版)
     *
     * PU132 原版完整保存每段位置/朝向/类型/血量, v158 简化为只保存段身数量:
     * - 读档时按保存数量 createSegments() 重建段身 (位置由算法计算)
     * - 这样修复"读档后段身重置成完整"的问题:
     *   原本3个头无段身 → 保存 segments.length=0 → 读档创建0段身 → 不重建
     *
     * v158 调用顺序: read() → add() → update()
     * - read() 中读取 savedSegmentCount, 但 type 此时可能未设置 (TypeIO.readUnit 在 super.read 中调用)
     * - add() 中根据 savedSegmentCount 创建对应数量段身
     */
    @Override
    public void write(Writes write) {
        super.write(write);
        // 写出当前段身数量
        write.i(segments.length);
        // 写出 splittable 标志 (PU132 原版, 用于未来扩展保存段身独立血量)
        write.bool(splittable);
        // 写出再生计时器 (PU132 原版)
        write.f(repairTime);
    }

    /**
     * ★ 存档读取 (PU132 WormDefaultUnit.read L418-458 简化版)
     *
     * v158 UnitEntity.read(Reads) 不带 revision 参数 (与 Building.read 不同)
     * v158 调用顺序: read() → add() → update()
     * - read() 中读取 savedSegmentCount, 但 type 此时可能未设置 (TypeIO.readUnit 在 super.read 中调用)
     * - add() 中根据 savedSegmentCount 创建对应数量段身
     */
    @Override
    public void read(Reads read) {
        super.read(read);
        savedSegmentCount = read.i();
        boolean savedSplittable = read.bool();
        splittable = savedSplittable;
        repairTime = read.f();
    }

    /** 获取段身 (index=-1 表示头部自己, PU132 WormDefaultUnit.getSegment L204-208) */
    protected Unit getSegment(int index) {
        if (index < 0) return this;
        if (index >= segments.length) return null;
        return segments[index];
    }

    /**
     * 3 邻居局部血量平均 (PU132 WormDefaultUnit.distributeHealth L179-202)
     * 对 index 段身, 取 (index-1, index, index+1) 三段做平均
     * index=-1 时表示头部自己 (与第 0 段一起平均)
     */
    protected void distributeHealth(int index) {
        if (dead || health <= 0f) return;  // 头部已死亡时不进行血量分布
        int idx = 0;
        float mHealth = 0f;
        float mMaxHealth = 0f;
        for (int i = -1; i <= 1; i++) {
            Unit seg = getSegment(index + i);
            if (seg == null) break;
            mHealth += seg.health;
            mMaxHealth += seg.maxHealth;
            idx++;
        }
        if (idx == 0) return;
        mMaxHealth /= idx;
        mHealth /= idx;
        for (int i = -1; i <= 1; i++) {
            Unit seg = getSegment(index + i);
            if (seg == null) break;
            if (!Mathf.equal(seg.health, mHealth, 0.001f)) {
                seg.health = Mathf.lerpDelta(seg.health, mHealth, healthDistributionRate * healthDistributionEfficiency);
            }
            if (!Mathf.equal(seg.maxHealth, mMaxHealth, 0.001f)) {
                seg.maxHealth = Mathf.lerpDelta(seg.maxHealth, mMaxHealth, healthDistributionRate * healthDistributionEfficiency);
            }
        }
    }

    /**
     * 限制角度到 relative ± range 范围内 (154.3 Angles.clampRange 等价实现)
     * 直接限制段身真实朝向相对父段, 从根源避免超过 90° 脱节
     */
    protected static float clampRange(float angle, float relative, float range) {
        if (range >= 180f) return angle;
        float diff = angleDistSigned(angle, relative);
        if (Math.abs(diff) > range) {
            float target = diff > 0 ? relative + range : relative - range;
            return target % 360f;
        }
        return angle;
    }

    /**
     * 速度传播: 让段身继承前一段速度 (PU132 WormDefaultUnit.updateSegmentVLocal L101-124)
     *
     * 每段速度 = max(前一段速度, 自己速度, 头部 3 帧平均速度)
     * 方向 = 段身 → 前一段 (跟在头部后面)
     */
    protected void updateSegmentVLocal(Vec2 vec) {
        int len = segments.length;
        for (int i = 0; i < len; i++) {
            Vec2 seg = segPositions[i];
            Vec2 segV = segVelocities[i];
            segV.limit(type.speed);

            // 方向: 段身指向前一段 (i=0 时指向头部)
            float angleB = i != 0
                ? Angles.angle(seg.x, seg.y, segPositions[i - 1].x, segPositions[i - 1].y)
                : Angles.angle(seg.x, seg.y, x, y);
            // 速度大小: 取前一段速度 (i=0 时取头部上一帧速度)
            float velocity = i != 0 ? segVelocities[i - 1].len() : vec.len();

            // 头部 3 帧速度平均
            Tmp.v1.set(vel).add(vec).add(lastVelocityD).scl(1f / 3f);

            // 真实速度 = 三者最大值
            float trueVel = Math.max(Math.max(velocity, segV.len()), Tmp.v1.len());
            Tmp.v1.trns(angleB, trueVel);
            segV.add(Tmp.v1);
            segV.setLength(trueVel);

            // ★ 不同步到段身实体 vel
            // 原因: VelComp.update() 会根据 vel 移动段身位置,
            //   然后 updateSegmentsLocal 又重置位置, 造成每帧抖动
            // segVelocities 是内部物理模拟用的, 段身实体 vel 保持为零
            // segments[i].vel.set(segV);

            // ★ 速度衰减 (PU132 WormDefaultUnit.updateSegmentsLocal L142/L160)
            //   防止 segVelocities 无限增长导致抖动
            segV.scl(Mathf.clamp(1f - (segmentDrag * arc.util.Time.delta)));
        }
    }

    /**
     * 约束修正: 完全照搬 PU132 WormComp.updatePost 算法 (L299-351)
     *
     * PU132 原版核心流程:
     * 1. 遍历段身链, last = 上一段 (从头部开始)
     * 2. 计算理想位置 = 上一段后方 (segmentOffset/2 + offset) 处
     * 3. 计算 angTo = 段身指向理想位置的角度
     *    - preventDrifting 且静止时用自身朝向, 避免 atan2 精度问题
     * 4. 角度平滑: rotation = angTo - (差值 * (1 - anglePhysicsSmooth))
     * 5. 段身沿自身朝向移动 = 上一段的 deltaLen
     * 6. 计算拉回向量 = (段身位置 + 段身朝向*segmentOffset/2) - 理想位置
     *    - 拉回力 = 向量 * jointStrength * Time.delta
     * 7. 拉回力传播到后面 segmentCast 段, scl = cast / segmentCast
     * 8. 更新 last 为当前段, 继续下一段
     */
    protected void updateSegmentsLocal() {
        float segmentOffset = segmentSpacing / 2f;
        int len = segments.length;
        if (len == 0) return;

        // PU132: last = 头部, 从头部开始遍历
        Unit last = this;

        for (int i = 0; i < len; i++) {
            Vec2 seg = segPositions[i];
            SegmentUnitEntity segU = segments[i];

            // ★ Step 1: 计算理想位置 (上一段后方 segmentOffset + offset 处)
            float offset = (last == this) ? headOffset : 0f;
            Tmp.v1.trns(last.rotation + 180f, segmentOffset + offset).add(last);

            // ★ Step 2: 计算 angTo (段身指向理想位置的角度)
            // PU132: preventDrifting 且静止时用自身朝向
            float rdx = segU.deltaX - last.deltaX;
            float rdy = segU.deltaY - last.deltaY;
            float angTo;
            if (!preventDrifting || (last.deltaLen() > 0.001f && (rdx * rdx) + (rdy * rdy) > 0.00001f)) {
                angTo = Angles.angle(segU.x, segU.y, Tmp.v1.x, Tmp.v1.y);
            } else {
                angTo = segU.rotation;
            }

            // ★ Step 3: 角度平滑 (PU132 原版公式)
            // rotation = angTo - (差值 * (1 - anglePhysicsSmooth))
            float angleDiff = angleDistSigned(angTo, last.rotation, angleLimit);
            segU.rotation = angTo - (angleDiff * (1f - anglePhysicsSmooth));

            // ★ Step 4: 段身沿自身朝向移动 = 上一段的 deltaLen (PU132 原版)
            Tmp.v3.trns(segU.rotation, last.deltaLen());
            segU.trns(Tmp.v3.x, Tmp.v3.y);
            seg.set(segU.x, segU.y);

            // ★ Step 5: 计算拉回向量 (PU132 原版)
            Tmp.v2.trns(segU.rotation, segmentOffset).add(seg).sub(Tmp.v1);
            Tmp.v2.scl(Mathf.clamp(jointStrength * arc.util.Time.delta));

            // ★ Step 6: 拉回力传播到后面 segmentCast 段 (PU132 原版逻辑, 适配数组)
            // scl = cast / segmentCast → 越靠前力越大
            int cast = segmentCast;
            int idx = i;
            while (cast > 0 && idx < len) {
                float scl = cast / (float) segmentCast;
                segments[idx].set(segments[idx].x - (Tmp.v2.x * scl), segments[idx].y - (Tmp.v2.y * scl));
                segments[idx].updateLastPosition();
                segPositions[idx].set(segments[idx].x, segments[idx].y);
                idx++;
                cast--;
            }

            // ★ Step 7: 同步到 Vec2 位置 (用于 draw 等)
            seg.set(segU.x, segU.y);

            // 血量分布 (★ 仅非分裂模式: 分裂模式段身拥有独立血量,
            //   若仍做邻居平均会把受伤段身瞬间"回血", 导致段身永远打不死 → 再生失效)
            if (!splittable && healthDistributionRate > 0) distributeHealth(i);

            // ★ Step 8: 更新 last 为当前段, 继续下一段
            last = segU;
        }
    }

    // ==================== PU132 角度工具方法 (Utils.java) ====================

    /** 带符号角度差 (PU132 Utils.angleDistSigned 第177行)
     *  返回 a 相对 b 的角度差, 范围 -180~180 */
    private static float angleDistSigned(float a, float b) {
        a += 360f;
        a %= 360f;
        b += 360f;
        b %= 360f;
        float d = Math.abs(a - b) % 360f;
        int sign = (a - b >= 0f && a - b <= 180f) || (a - b <= -180f && a - b >= -360f) ? 1 : -1;
        return (d > 180f ? 360f - d : d) * sign;
    }

    /** 带符号角度差, 超过 start 才返回差值 (PU132 Utils.angleDistSigned 第187行)
     *  用于头部/前一段朝向调整: 超过 angleLimit 才转 */
    private static float angleDistSigned(float a, float b, float start) {
        float dst = angleDistSigned(a, b);
        if (Math.abs(dst) > start) {
            return dst > 0 ? dst - start : dst + start;
        }
        return 0f;
    }

    /** 限制角度差 (PU132 Utils.clampedAngle 第200行)
     *  将 angle 限制在 relative ± limit 范围内
     *  用于段身朝向: 不能相对前一段转超过 angleLimit */
    // private static float clampedAngle(float angle, float relative, float limit) {
    //     if (limit >= 180f) return angle;
    //     if (limit <= 0f) return relative;
    //     float dst = angleDistSigned(angle, relative);
    //     if (Math.abs(dst) > limit) {
    //         float val = dst > 0 ? dst - limit : dst + limit;
    //         return (angle - val) % 360f;
    //     }
    //     return angle;
    // }

    /** 重写 remove(): 确保所有段身也被移除 (借鉴 PU132 WormDefaultUnit.remove L270-276)
     *  ★ 防秒杀: lastHealth > 0 时拒绝移除 (PU132 EndWormUnit.remove L72-85) */
    @Override
    public void remove() {
        // ★ 复活只允许发生在 kill()/destroy() 的拒绝分支。
        //   旧实现在 remove() 里 return 拒绝移除, 此时引擎已把实体移出 Groups,
        //   会留下幽灵头部(段身仍在、头部却不在世界), 与 EndGroundUnit 的修复一致。
        if (endCheat) lastHealth = zzw.content.units.anticheat.EndHealthLedger.get(this, lastHealth);
        lastHealth = 0f;
        if (endCheat) zzw.content.units.anticheat.EndHealthLedger.remove(this);
        super.remove();
        for (SegmentUnitEntity seg : segments) {
            if (seg != null && seg.isAdded()) {
                seg.head = null;
                seg.remove();
            }
        }
    }

    /** 重写 clipSize(): 让镜头边缘能看到整条虫子 (借鉴 PU132 WormDefaultUnit.clipSize L216-218) */
    @Override
    public float clipSize() {
        if (segments.length == 0) return super.clipSize();
        return segments.length * segmentSpacing * 2f;
    }

    // 注: v154.3 中影子由 UnitType.draw() 内部自动调用 drawShadow(unit)
    //    段身 flying=true 会自动画影子, 不需要重写 drawShadow() (UnitEntity 也没有此方法)
    //    段身 type.region 在 SegmentUnitEntity.draw() 中切换为 segment/tail 贴图,
    //    影子会用切换后的贴图, 与头部影子一起由 UnitType 自动绘制

    /** 段身死亡通知 (由 SegmentUnitEntity.kill 调用)
     *  ★ 分裂逻辑 (PU132 WormComp.remove L397-424):
     *  - splittable=true 且中间段身死亡: 后半段创建为新虫子
     *  - splittable=true 且尾部段身死亡: 直接移除尾部
     *  - splittable=false: 伤害已转移给头部, 段身死亡只移除自己
     *  ★ preventSplit=true: 不分裂, 中间段死亡后把死段从链条里摘掉, 后续段重新衔接,
     *    再由 regenTime 补回 (仅 BOSS 单位使用, 避免复制出第二个满血 BOSS)。
     *  ★ 分裂冷却: 同一瞬间多节死亡时只允许拆分一次, 其余按普通摘除处理 */
    public void onSegmentDied(SegmentUnitEntity seg) {
        // 头部已死亡时不再分裂/重组, 避免死亡瞬间拆出独立小虫
        if (dead || !isAdded()) return;
        int deadIdx = -1;
        for (int i = 0; i < segments.length; i++) {
            if (segments[i] == seg) { deadIdx = i; break; }
        }
        if (deadIdx < 0) return;

        // ★ 分裂 (PU132 WormComp.remove): 中间段身死亡时后半段成为新个体。
        //   splitMode 决定该单位是否允许分裂; canSplit 额外受短冷却保护, 防止一次
        //   AOE 同帧打死多节时连续拆出多个新个体 (重复拆分)。
        boolean splitMode = splittable && !preventSplit;
        boolean canSplit = splitMode && splitCooldown <= 0f && deadIdx < segments.length - 1;

        if (canSplit) {
            // 后半段段身 [deadIdx+1, end)
            int tailLen = segments.length - deadIdx - 1;
            SegmentUnitEntity[] tailSegs = new SegmentUnitEntity[tailLen];
            Vec2[] tailPos = new Vec2[tailLen];
            Vec2[] tailVel = new Vec2[tailLen];
            float[] tailRot = new float[tailLen];
            for (int i = 0; i < tailLen; i++) {
                tailSegs[i] = segments[deadIdx + 1 + i];
                tailPos[i] = segPositions[deadIdx + 1 + i];
                tailVel[i] = segVelocities[deadIdx + 1 + i];
                tailRot[i] = segRotations[deadIdx + 1 + i];
            }
            // 创建新头部 (与原头部同类型)
            try {
                SegmentWormEntity newHead = (SegmentWormEntity) type.create(team);
                // 新头部直接坐在原后半段第一节的位置与朝向上, 不做任何跳位,
                // 保证分裂瞬间两截是连续分开而不是瞬移
                newHead.set(tailSegs[0].x, tailSegs[0].y);
                newHead.rotation = tailRot[0];
                newHead.elevation = elevation;
                newHead.segmentsCreated = true;  // 跳过自动创建段身
                newHead.splittable = true;
                newHead.chainable = chainable;
                newHead.segmentSpacing = segmentSpacing;
                newHead.regenTime = regenTime;
                newHead.maxSegments = maxSegments;
                newHead.wobbleEnabled = wobbleEnabled;
                newHead.add();
                // ★ 原版分裂时"后半段第一节即成为新头" (PU132: wc.head(child)):
                //   这里让新头部取代该节, 不再保留同位置的段身实体,
                //   否则新头与首节重叠、站位与血量都会重复计算。
                SegmentUnitEntity absorbedHeadSegment = tailSegs[0];
                int remain = tailLen - 1;
                SegmentUnitEntity[] remainSegs = new SegmentUnitEntity[remain];
                Vec2[] remainPos = new Vec2[remain];
                Vec2[] remainVel = new Vec2[remain];
                float[] remainRot = new float[remain];
                for (int i = 0; i < remain; i++) {
                    remainSegs[i] = tailSegs[i + 1];
                    remainPos[i] = tailPos[i + 1];
                    remainVel[i] = tailVel[i + 1];
                    remainRot[i] = tailRot[i + 1];
                }
                newHead.segments = remainSegs;
                newHead.segPositions = remainPos;
                newHead.segVelocities = remainVel;
                newHead.segRotations = remainRot;
                for (int i = 0; i < remain; i++) {
                    remainSegs[i].head = newHead;
                    remainSegs[i].segmentIndex = i;
                    remainSegs[i].isTail = (i == remain - 1);
                }
                // 速度连续过渡: 新头部继承后半段第一节的速度, 不从 0 起步
                newHead.vel.set(tailVel[0]);
                // 血量按原版"孩子节成为新头"的规则: 取后半段第一节的血量,
                // 不额外复制一个满血个体
                newHead.health = Mathf.clamp(absorbedHeadSegment.health, 1f, newHead.maxHealth);
                newHead.lastHealth = newHead.health;
                // 被新头部取代的首节退出场景 (原版中它本身就充当新头)
                absorbedHeadSegment.head = null;
                absorbedHeadSegment.remove();
                // 两半都进入短暂冷却, 防止连续拆分
                splitCooldown = 30f;
                newHead.splitCooldown = 30f;
                // 播放分裂音效
                if (splitSound != null) splitSound.at(this);
            } catch (Throwable t) {
                Log.err("[分裂] 创建新头部失败", t);
            }
        } else if (splitMode && splitSound != null) {
            // 尾部段身死亡 / 冷却中的补充死亡: 不分裂, 仅播放音效
            splitSound.at(this);
        }

        // 从当前头部列表中移除死段及后半段 (分裂时后半段已转移给新头部)
        int newLen = canSplit ? deadIdx : 0;
        if (!canSplit) {
            // 非分裂 / 冷却中: 保留所有存活段身 (死段被摘掉, 后续段自动衔接)
            for (SegmentUnitEntity s : segments) {
                if (s != null && s != seg && s.isAdded() && !s.dead) newLen++;
            }
        }
        SegmentUnitEntity[] newSegs = new SegmentUnitEntity[newLen];
        Vec2[] newPos = new Vec2[newLen];
        Vec2[] newVel = new Vec2[newLen];
        float[] newRot = new float[newLen];
        int idx = 0;
        if (canSplit) {
            // 分裂模式: 只保留死段之前的段身 [0, deadIdx)
            for (int i = 0; i < deadIdx; i++) {
                if (segments[i] != null && segments[i].isAdded() && !segments[i].dead) {
                    newSegs[idx] = segments[i];
                    newPos[idx] = segPositions[i];
                    newVel[idx] = segVelocities[i];
                    newRot[idx] = segRotations[i];
                    newSegs[idx].segmentIndex = idx;
                    newSegs[idx].isTail = (idx == newLen - 1);
                    idx++;
                }
            }
        } else {
            // 非分裂模式: 保留所有存活段身
            for (int i = 0; i < segments.length; i++) {
                if (segments[i] != null && segments[i] != seg && segments[i].isAdded() && !segments[i].dead) {
                    newSegs[idx] = segments[i];
                    newPos[idx] = segPositions[i];
                    newVel[idx] = segVelocities[i];
                    newRot[idx] = segRotations[i];
                    newSegs[idx].segmentIndex = idx;
                    newSegs[idx].isTail = (idx == newLen - 1);
                    idx++;
                }
            }
        }
        // 统计与拷贝之间若发生状态变化, 裁掉尾部空槽, 避免后续遍历 NPE
        if (idx != newLen) {
            newSegs = java.util.Arrays.copyOf(newSegs, idx);
            newPos = java.util.Arrays.copyOf(newPos, idx);
            newVel = java.util.Arrays.copyOf(newVel, idx);
            newRot = java.util.Arrays.copyOf(newRot, idx);
            if (idx > 0) newSegs[idx - 1].isTail = true;
        }
        segments = newSegs;
        segPositions = newPos;
        segVelocities = newVel;
        segRotations = newRot;
    }

    /**
     * 链式合并扫描 (PU132 WormComp.updatePost L341-350)
     * 每 5 秒扫描附近, 找到同类型尾部虫子合并
     */
    protected void tryChainMerge() {
        if (maxSegments > 0 && segments.length >= maxSegments) return;  // 已达上限
        if (segments.length == 0) return;
        // 扫描头部前方 segmentSpacing/2 范围内的同类型尾部虫子
        mindustry.entities.Units.nearby(team, x, y, segmentSpacing * 2f, u -> {
            if (!(u instanceof SegmentWormEntity)) return;
            SegmentWormEntity other = (SegmentWormEntity) u;
            if (other == this) return;
            if (other.type != type) return;  // 同类型
            if (other.segments.length == 0) return;  // 对方有段身
            // 对方尾部段身
            SegmentUnitEntity otherTail = other.segments[other.segments.length - 1];
            // 距离检查
            if (!within(otherTail, segmentSpacing * 1.2f)) return;
            // 总段数检查
            int totalLen = segments.length + other.segments.length;
            if (maxSegments > 0 && totalLen >= maxSegments) return;
            // 合并: 把对方的段身追加到自己后面
            mergeFrom(other);
        });
    }

    /**
     * 把 other 的所有段身合并到自己后面 (PU132 WormComp.connect L62-81)
     * 合并后 other 头部移除 (段身全部转移给 this)
     */
    public void mergeFrom(SegmentWormEntity other) {
        int myLen = segments.length;
        int otherLen = other.segments.length;
        int newLen = myLen + otherLen;

        SegmentUnitEntity[] newSegs = new SegmentUnitEntity[newLen];
        Vec2[] newPos = new Vec2[newLen];
        Vec2[] newVel = new Vec2[newLen];
        float[] newRot = new float[newLen];

        // 复制自己的段身
        for (int i = 0; i < myLen; i++) {
            newSegs[i] = segments[i];
            newPos[i] = segPositions[i];
            newVel[i] = segVelocities[i];
            newRot[i] = segRotations[i];
        }
        // 追加 other 的段身
        for (int i = 0; i < otherLen; i++) {
            SegmentUnitEntity s = other.segments[i];
            newSegs[myLen + i] = s;
            newPos[myLen + i] = other.segPositions[i];
            newVel[myLen + i] = other.segVelocities[i];
            newRot[myLen + i] = other.segRotations[i];
            s.head = this;  // 段身归属改为 this
            s.segmentIndex = myLen + i;
            s.isTail = (myLen + i == newLen - 1);  // 最后一节是尾部
        }
        // 旧尾部的 isTail 改为 false (不再是尾部)
        if (myLen > 0) {
            newSegs[myLen - 1].isTail = false;
        }
        segments = newSegs;
        segPositions = newPos;
        segVelocities = newVel;
        segRotations = newRot;

        // 移除 other 头部 (段身已转移, other 不再持有段身)
        other.segments = new SegmentUnitEntity[0];
        other.segPositions = null;
        other.segVelocities = null;
        other.segRotations = null;
        other.remove();

        // 播放合并音效
        if (chainSound != null) chainSound.at(this);
    }

    /** 创建段身 (在 add() 时调用一次) */
    public void createSegments(int count, mindustry.type.UnitType segmentType) {
        segments = new SegmentUnitEntity[count];
        segPositions = new Vec2[count];
        segVelocities = new Vec2[count];
        segRotations = new float[count];
        
        // 初始化路径点数组: 长度 = 段数 * 8 (足够所有段身延迟跟随)
        pathPoints = new Vec2[count * 8];
        for (int i = 0; i < pathPoints.length; i++) {
            pathPoints[i] = new Vec2(x, y);
        }

        // ★ PU132 原版做法: 段身初始展开成扇形 (WormComp.add L454-468)
        //   每段角度 = rotation + angleLimit + i * angleLimit
        //   位置 = 前一段后方 segmentOffset 处
        //   这样初始就是自然的展开状态, 不需要靠碰撞弹开
        float[] rot = {rotation + angleLimit};
        Tmp.v1.trns(rot[0] + 180f, segmentSpacing + headOffset).add(this);

        for (int i = 0; i < count; i++) {
            // PU132 原版: 段身初始位置和朝向
            float segX = Tmp.v1.x;
            float segY = Tmp.v1.y;
            float angle = rot[0];

            // 用 segmentType 创建段身 (SegmentUnitEntity 实例)
            SegmentUnitEntity seg = (SegmentUnitEntity) segmentType.create(team);
            seg.set(segX, segY);
            seg.rotation = angle;
            seg.head = this;
            seg.segmentIndex = i;
            seg.isTail = (i == count - 1);
            seg.texturePrefix = type.name + "-";
            seg.add();

            segments[i] = seg;
            segPositions[i] = new Vec2(seg.x, seg.y);
            segVelocities[i] = new Vec2();
            segRotations[i] = angle;

            // 计算下一段的位置 (PU132 原版逻辑)
            rot[0] += angleLimit;
            Tmp.v2.trns(rot[0] + 180f, segmentSpacing);
            Tmp.v1.add(Tmp.v2);
        }
    }

    /** ★ End 防作弊门控: 仅当 UnitType 配置了 antiCheatType 时启用 (死亡拒绝/伤害上限)。
     * 普通 End 多节虫 = false, End 虫 (devourer/oppression) = true */
    protected boolean endCheat = false;

    @Override
    public void add() {
        super.add();
        // 缓存贴图前缀
        if (type != null) texturePrefix = type.name + "-";
        // 读取 End 防作弊配置 (PU132: 只有 @FactionDef("end") 的多节虫有 Endc 组件)
        endCheat = type instanceof zzw.content.type.UnityUnitType u && u.antiCheatType != null;
        if (!cheatInitialized) {
            revivesUsed = 0;
            fastDamageStart = 0f;
            fastDamage = 0f;
            invTime = 0f;
            cheatInitialized = true;
            if (type != null) lastHealth = type.health;
        } else if (endCheat) {
            // ★ 重新加入世界: 从台账恢复, 不在 add() 里回满血 / 重置复活次数
            lastHealth = zzw.content.units.anticheat.EndHealthLedger.get(this, lastHealth);
        }
        // ★ 防秒杀: 初始化真实血量 (PU132 EndWormUnit.setType)
        if (!endCheat && lastHealth <= 0f && type != null) {
            lastHealth = type.health;
        }
        if (endCheat) {
            if (lastMaxHealth <= 0f) lastMaxHealth = maxHealth > 0f ? maxHealth : type.health;
            // 写入模组内部哈希台账, 外部清零字段后仍可回溯
            zzw.content.units.anticheat.EndHealthLedger.put(this, lastHealth);
        }
        // 在头部被添加到世界时创建段身 (优先用 configs Map, 否则用旧静态字段)
        if (!segmentsCreated && segments.length == 0) {
            SegmentConfig cfg = type != null ? configs.get(type.name) : null;
            if (cfg != null) {
                segmentSpacing = cfg.spacing;
                regenTime = cfg.regenTime;
                healPerSecond = cfg.healPerSecond;
                maxSegments = cfg.maxSegments;
                wobbleEnabled = cfg.wobble;
                splittable = cfg.splittable;
                chainable = cfg.chainable;
                preventSplit = cfg.preventSplit;
                angleLimit = cfg.angleLimit;
                segmentDamageScl = cfg.segmentDamageScl;
                healthDistributionRate = cfg.healthDistribution;
                jointStrength = cfg.jointStrength;
                segmentCast = cfg.segmentCast;
                anglePhysicsSmooth = cfg.anglePhysicsSmooth;
                preventDrifting = cfg.preventDrifting;
                headOffset = cfg.headOffset;
                barrageRange = cfg.barrageRange;
                try {
                    // ★ 读档时用 savedSegmentCount, 新建时用 cfg.count (PU132 addSegments=false 模式)
                    int count = savedSegmentCount >= 0 ? savedSegmentCount : cfg.count;
                    createSegments(count, cfg.segmentType);
                    segmentsCreated = true;
                } catch (Throwable t) {
                    Log.err("[头部] 段身创建失败", t);
                    segmentsCreated = true;
                }
            } else if (defaultSegmentType != null) {
                segmentSpacing = defaultSegmentSpacing;
                try {
                    int count = savedSegmentCount >= 0 ? savedSegmentCount : defaultSegmentCount;
                    createSegments(count, defaultSegmentType);
                    segmentsCreated = true;
                } catch (Throwable t) {
                    Log.err("[头部] 旧路径创建失败", t);
                    segmentsCreated = true;
                }
            }
        }
    }

    /**
     * ★ 头部绘制: 先画头部, 再统一绘制所有段身 (还原 PU132 UnityUnitType.drawBody L640-681)
     *
     * PU132 原版架构:
     * - WormSegmentUnit.add() 不加入 Groups.draw (L61 注释掉)
     * - WormSegmentUnit.draw() 为空方法 (L397-399)
     * - 段身渲染由头部 UnityUnitType.drawBody() 驱动:
     *   float z = Draw.z();  // 头部 z
     *   for(int i = 0; i < segmentUnits.length; i++){
     *       Draw.z(z - (i + 1f) / 10000f);  // 段身 z 递减
     *       segmentUnits[i].drawBody();
     *       drawWeapons(segmentUnits[i]);
     *   }
     *
     * ★ z 层级 (头部在最上方):
     * - 头部 z = flyingLayer (由 super.draw() → UnitType.draw 设置)
     * - 段身 0 z = flyingLayer - 1/10000 (紧贴头部下方, 最高段身)
     * - 段身 1 z = flyingLayer - 2/10000
     * - ...
     * - 段身 n-1 z = flyingLayer - n/10000 (最低, 尾部)
     * - 覆盖: 头部 > 段身0 > 段身1 > ... > 尾部
     *
     * ★ 关键: 段身必须由头部在同一 draw() 调用中绘制
     *   Mindustry 的 Draw 批处理在不同 entity 的 draw() 之间会 flush,
     *   z-sorting 只在同一 flush 内生效, 跨 entity 的 z 值不会被正确排序
     *   所以段身不能在 Groups.draw 中自己绘制, 必须由头部统一绘制
     */
    @Override
    public void draw() {
        // ★ 先绘制头部 (UnitType.draw 设置 z = flyingLayer, 绘制头部 body/cell/weapons)
        super.draw();

        // ★ 绘制段身影子 (还原 PU132 WormSegmentUnit.drawShadow L388-394)
        // 段身不在 Groups.draw 中, 不会自动画影子, 需由头部统一绘制
        // ★ 不能用 seg.type.drawShadow(seg): 那依赖段身类型的 shadowRegion(=图标生成期的
        //   fullIcon 剪影), 而段身贴图在 atlas 中带 mod 前缀, 段身类型的 region 在 load()
        //   阶段查不到 → fullIcon 无效 → 影子不渲染 (arcnelidia 段身无影子的根因)
        // ★ PU132 原版做法: 直接用段身/尾段贴图剪影 + Pal.shadow 色 + shadowTX/TY 偏移
        // ★ 关键: 画影子前必须设 Draw.z(Layer.darkness), 否则影子画在 flyingLayer
        //   会盖在段身贴图之上
        if (segments.length > 0) {
            Draw.z(mindustry.graphics.Layer.darkness);
            float shadowTX = mindustry.type.UnitType.shadowTX,
                  shadowTY = mindustry.type.UnitType.shadowTY;
            for (int i = 0; i < segments.length; i++) {
                SegmentUnitEntity seg = segments[i];
                if (seg != null && seg.isAdded() && !seg.dead && seg.type != null) {
                    // 段身贴图 (与 drawBody 同一套查找逻辑: 尾段用 tail, 其余用 segment)
                    String p = seg.texturePrefix;
                    String modP = "create-" + p;
                    String base = seg.isTail ? "tail" : "segment";
                    arc.graphics.g2d.TextureRegion region = findRegion(p + base, modP + base);
                    if (!region.found()) region = seg.type.region;
                    if (!region.found()) continue;

                    // PU132 L391: e = max(elevation, type.visualElevation)
                    // 段身 update() 不跑 super, elevation 可能停留在 0, 用飞行高度 1f 兜底
                    float e = Math.max(seg.elevation, seg.type.flying ? 1f : 0f);
                    Draw.color(mindustry.graphics.Pal.shadow);
                    Draw.rect(region, seg.x + shadowTX * e, seg.y + shadowTY * e, seg.rotation - 90f);
                }
            }
            Draw.color();
        }

        // ★ 头部绘制完后, 统一绘制所有段身 (借鉴 PU132 UnityUnitType.drawBody L656-681)
        if (segments.length > 0) {
            float baseZ = type.flyingLayer;
            for (int i = 0; i < segments.length; i++) {
                SegmentUnitEntity seg = segments[i];
                if (seg != null && seg.isAdded() && !seg.dead) {
                    // ★ z 递减: 段身 0 最高 (紧贴头部), 段身 n-1 最低 (尾部)
                    Draw.z(baseZ - (i + 1f) / 10000f);
                    seg.drawBody();
                }
            }
        }

        // ★ 再生建造动画 (参考 PU132 UnityUnitType.drawBody 第670-675行 + UnitSpawnAbility.draw)
        if (regenAvailable() && segments.length > 0) {
            SegmentUnitEntity tail = segments[segments.length - 1];
            if (tail != null && tail.isAdded()) {
                arc.util.Tmp.v1.trns(tail.rotation + 180f, segmentSpacing).add(tail);
                float sx = arc.util.Tmp.v1.x, sy = arc.util.Tmp.v1.y;

                String p = texturePrefix != null ? texturePrefix : "arcnelidia-";
                String modP = "create-" + p;
                arc.graphics.g2d.TextureRegion tailRegion = findRegion(p + "tail", modP + "tail");

                float progress = repairTime / regenTime;
                float drawZ = type.flyingLayer - (segments.length + 2f) / 10000f;

                Draw.draw(drawZ, () -> {
                    float pulse = 0.6f + 0.4f * Mathf.sin(repairTime / 10f);
                    float radius = 6f + pulse * 8f;
                    Draw.color(mindustry.graphics.Pal.accent, pulse * 0.5f);
                    arc.graphics.g2d.Lines.stroke(2f * pulse);
                    arc.graphics.g2d.Lines.circle(sx, sy, radius);

                    float scanY = Mathf.lerp(-radius, radius, progress);
                    Draw.alpha(pulse * 0.7f);
                    arc.graphics.g2d.Lines.stroke(1.5f);
                    arc.graphics.g2d.Lines.line(sx - radius, sy + scanY, sx + radius, sy + scanY);

                    Draw.reset();

                    if (tailRegion.found()) {
                        mindustry.graphics.Drawf.construct(
                            sx, sy,
                            tailRegion,
                            tail.rotation - 90f,
                            progress,
                            1f,
                            repairTime
                        );
                    }
                });
            }
        }
    }

    /** 查找贴图: 先试 name, 找不到再试 prefixedName (与 SegmentUnitEntity 相同逻辑) */
    private static arc.graphics.g2d.TextureRegion findRegion(String name, String prefixedName) {
        arc.graphics.g2d.TextureRegion r = arc.Core.atlas.find(name);
        if (r.found()) return r;
        return arc.Core.atlas.find(prefixedName);
    }
}
