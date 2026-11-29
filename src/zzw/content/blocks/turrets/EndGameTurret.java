package zzw.content.blocks.turrets;

import arc.Core;
import arc.graphics.Blending;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.graphics.g2d.TextureRegion;
import arc.math.Mathf;
import arc.math.geom.Point2;
import arc.math.geom.Position;
import arc.math.geom.Vec2;
import arc.struct.IntSeq;
import arc.struct.Seq;
import arc.util.Time;
import arc.util.Tmp;
import mindustry.Vars;
import mindustry.content.Fx;
import mindustry.game.Team;
import mindustry.entities.Units;
import mindustry.entities.bullet.BulletType;
import mindustry.gen.Building;
import mindustry.gen.Bullet;
import mindustry.gen.Drawc;
import mindustry.gen.Entityc;
import mindustry.gen.Groups;
import mindustry.gen.Healthc;
import mindustry.gen.Posc;
import mindustry.gen.Unit;
import mindustry.entities.units.UnitController;
import mindustry.graphics.Drawf;
import mindustry.graphics.Layer;
import mindustry.graphics.Pal;
import mindustry.world.blocks.defense.turrets.PowerTurret;
import mindustry.world.blocks.power.PowerGraph;
import mindustry.world.blocks.power.PowerNode;
import mindustry.world.Block;
import mindustry.world.meta.Stat;
import zzw.content.Z_Sounds;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import zzw.content.units.effects.ScarFx;
import zzw.content.units.effects.SlowLightning;
import zzw.content.units.effects.SpecialFx;
import zzw.content.units.util.UnityUtils;
import zzw.util.AntiCheatBuildings;
import zzw.util.GlitchLabel;
import zzw.util.HueLabel;

/**
 * EndGameTurret 移植自 PU132 (unity.world.blocks.defense.turrets.EndGameTurret)。
 *
 * <p>终局炮台 —— 三层旋转环 + 16 只眼睛追踪光束 + 全屏湮灭齐射。</p>
 *
 * <p>★ 本类是 PU132 原版的<b>逐行忠实移植</b>: draw / updateTile / updateEyes /
 * eyeShoot / killUnits / killTiles / shoot / collision / damage 的数值、判定顺序、
 * 特效参数与图层全部与原版一致, 能直接抄的一律直接抄。</p>
 *
 * <p>行为:</p>
 * <ul>
 *   <li><b>通电</b>: 眼睛亮起 (eyesAlpha 由电力满足度驱动);</li>
 *   <li><b>通电 + 有目标 + 有弹药</b>: 环灯亮起、轮盘旋转、随机释放慢速闪电,
 *       并且 16 只眼睛按逆时针顺序轮流发射秒杀光束 (激光射程 = {@code range});</li>
 *   <li><b>装填完成</b>: 以自身为中心释放 "终局齐射" —— {@link #blastRadius} 内
 *       所有敌方单位被瞬间湮灭, 所有敌方建筑被汽化 (爆炸范围与激光射程相互独立);</li>
 *   <li><b>不可摧毁</b>: {@code damage / kill / killed} 全部被阻断, 血量恒定不降;
 *       地块被外部抹掉或被拆除时由建筑防作弊登记写回。</li>
 * </ul>
 *
 * <p>★ v132 → v158 适配要点 (与"通电就亮"反复不生效的根因):</p>
 * <ul>
 *   <li>PU132 的 {@code efficiency()} 只表示<b>电力满足度</b>; 而 v158 中
 *       {@code Building.efficiency} 是 "所有非可选消费者效率的最小值"
 *       (见 {@code BuildingComp.updateConsumption()}), 本炮台有
 *       {@code consumeItem(terminum, 2)} 这个必选消费者, 一旦没有 terminum
 *       就会把 efficiency 直接压成 0 —— 于是旧代码里
 *       {@code efficiency > 0.0001f} 永远为 false, 眼睛永远不亮。
 *       本类改用 {@code power.status} (PowerModule, 纯粹的电力满足度 0~1,
 *       与物品无关) 作为 "通电" 信号, 见 {@link #powerStatus()} /
 *       {@link #trueEfficiency()} —— 这才是原版语义的等价物;</li>
 *   <li>{@code reload / reloadTime} (旧版: 当前 / 总装填) → v158 的
 *       {@code reloadCounter / reload};</li>
 *   <li>{@code Utils.offsetSin / offsetSinB} → 本类内联实现, 保持
 *       {@code absin(Time.time + offset*radDeg, ...)} 的相位算法不变;</li>
 *   <li>{@code Utils.trueEachBlock} → 项目内 {@link UnityUtils#trueEachBlock};</li>
 *   <li>{@code Utils.nearbyEnemySorted} → 项目内 {@link UnityUtils#nearbyEnemySorted};</li>
 *   <li>{@code AntiCheat.annihilateEntity} → 本类的 {@link #annihilateUnit}
 *       (通用反射清理: 停控制器/武器、清隐藏血量与复活台账、硬摘除 + 短期黑名单) +
 *       {@link #annihilateEntity} 统一入口;</li>
 *   <li>{@code SlowLightningType.create(...)} → 项目内自包含的
 *       {@link SlowLightning} (由本建筑在 {@code updateTile/draw} 中驱动)。</li>
 * </ul>
 */
public class EndGameTurret extends PowerTurret {

    /** End 系列主色 (scarColor)。 */
    public static final Color scarColor = Color.valueOf("f53036");

    /**
     * 爆炸齐射半径 (世界单位) —— 与激光射程解耦, 固定保持原版 820。
     *
     * <p>需求: "激光的攻击范围翻倍, 但爆炸的攻击范围保持不变"。激光 (眼睛光束 /
     * 炮台索敌) 使用 {@code range}, 爆炸 (装填完成时的全屏湮灭) 只使用本常量。</p>
     */
    public static final float blastRadius = 820f;

    /** 每次齐射最多播放的激光特效数量 (性能上限, 超出只结算伤害)。 */
    public static final int maxBurstLasers = 10;
    /** 每次齐射最多播放的汽化特效数量 (性能上限)。 */
    public static final int maxBurstVapourizes = 12;

    /** 需求: 炮台血量为负数 (方块定义里的 health 仍为 68000, 供 maxHealth/面板使用)。 */
    public static final float negativeHealth = -1f;

    /** 面板“湮灭协议”状态行专用的自定义统计项。 */
    public static final Stat protocolStat = new Stat("create-endgame-protocol");
    /** 面板“绝对权威”滚动彩条专用的自定义统计项。 */
    public static final Stat authorityStat = new Stat("create-endgame-authority");

    // ================= 模组内部血量 =================
    // ★ 需求: 血量完全存在模组内部, 不写进游戏自身的 health 字段。
    //   关键点: 只要内部血量没掉完, 炮台就不会消失; 秒杀类入口 (kill/destroy/remove/
    //   直接改写字段) 触发一次"字段回溯", 而不是被一击抹除。普通伤害仍然可以磨掉内部血量。
    /** 内部血量 = 方块血量上限 × 该倍率 (普通伤害需要持续输出才磨得动)。 */
    public static final float internalHealthMultiplier = 100f;
    /** 内部血量表: 键为地块坐标 (packed), 值域 [0, 上限]; 世界加载时清空。 */
    public static final arc.struct.IntFloatMap internalHealth = new arc.struct.IntFloatMap();

    /** 字段回溯的最小间隔 (帧), 避免被连续秒杀调用时每帧做恢复工作。 */
    public static final float rollbackCooldown = 10f;

    static{
        // 换图 / 读档时清掉上一张图的内部血量记录
        arc.Events.on(mindustry.game.EventType.WorldLoadEvent.class, e -> internalHealth.clear());
    }

    /** 像电力节点一样建立电力连接的范围 (格, 按中心到中心计算; 14x14 方块故放宽)。 */
    public float linkRange = 26f;
    /** 电力连接数量上限 (与 PowerNode.maxNodes 默认值一致)。 */
    public int maxLinks = 10;


    /** 三层环的旋转速度系数 (原版 ringProgresses)。 */
    private static final float[] ringProgresses = {0.013f, 0.035f, 0.024f};
    /** 三层环的旋转方向 (原版 ringDirections)。 */
    private static final int[] ringDirections = {1, -1, 1};

    /** 眼睛数量: 内环 8 只 + 外环 8 只。 */
    public static final int eyeCount = 16;

    // ===== 反射缓存 (性能优化) =====
    // 湮灭流程原本每次击杀都会 Class.forName + 逐层 getDeclaredField, 终局齐射范围内
    // 可能有上百个单位, 反射开销会直接拖慢帧率。这里把 "单位类 → 字段" 与
    // "单位类 → 外部模组类" 的查找结果缓存起来, 后续击杀只做一次 Map 查询。
    private static final Map<Class<?>, Map<String, Field>> fieldCache = new ConcurrentHashMap<>();

    /** 眼睛目标刷新计时器索引 (PU132 eyeTime)。 */
    protected int eyeTime = timers++;
    /** 反子弹扫描计时器索引 (PU132 bulletTime)。 */
    protected int bulletTime = timers++;

    // ===== 贴图 =====
    public TextureRegion baseRegion, baseLightsRegion, bottomLightsRegion, eyeMainRegion;
    public TextureRegion ringABottomRegion, ringAEyesRegion, ringARegion, ringALightsRegion;
    public TextureRegion ringBBottomRegion, ringBEyesRegion, ringBRegion, ringBLightsRegion;
    public TextureRegion ringCRegion, ringCLightsRegion;

    public EndGameTurret(String name) {
        super(name);

        // ★ 与 PU132 EndGameTurret 构造 + UnityBlocks 方块定义逐项一致
        health = 68000;
        // ★ 需求: 允许像电力节点一样手动连接周围电器 (configurable + 自己实现 config(Integer))
        configurable = true;
        outputsPower = true;
        consumePower(320f);
        reload = 300f;
        // ★ 需求: 激光攻击范围持续加强:
        //   820 → 1640 (翻倍) → +150 格 → 再 +120 格 (= 960 世界单位) = 3800
        //   爆炸范围另见 blastRadius, 始终保持 820 不变
        range = 1640f + 150f * 8f + 120f * 8f;
        size = 14;
        shootCone = 360f;
        rotate = false;
        shake = 2.2f;
        absorbLasers = true;
        // ★ 允许索敌敌方建筑: v160 的 TurretBuild.findEnemy() 只有在
        //   Turret.targetBlocks && BulletType.targetBlocks 同时为 true 时
        //   才会把建筑纳入 bestTarget; 否则基类 target 永远只是单位,
        //   而眼睛发射 (updateEyesTargeting) 又以 target != null 为前置条件 ——
        //   结果就是"范围内只有敌方建筑时眼睛完全不开火"。
        targetBlocks = true;
        outlineIcon = false;
        noUpdateDisabled = false;
        hasItems = true;
        // ★ 每轮齐射消耗 2 个 terminum; 装填按原版 300 tick (5 秒) 一轮,
        //   320 的缓冲可支撑 160 轮齐射, 保证长时间不断火。
        itemCapacity = 320;
        loopSound = Z_Sounds.endgameActive;
        loopSoundVolume = 0.2f;
        shootSound = Z_Sounds.endgameShoot;

        // ★ 占位子弹 (PU132 原版: damage = (float)Double.MAX_VALUE)。
        //   本炮台不使用普通子弹, 伤害全部由眼睛光束 / 齐射结算,
        //   这里必须给 shootType 一个非 null 值 —— 否则 PowerTurret.peekAmmo()
        //   返回 null, 会在 ammoReloadMultiplier() 处抛 NPE。
        // ★ 32 倍装填不走 BulletType.reloadMultiplier —— 该通道会被
        //   TurretBuild.updateReload() 直接累加到 reloadCounter 上,
        //   等于把 300 tick 的"终局齐射"周期压缩到约 9 tick,
        //   表现为"爆炸一次 → 眼睛射击 → 又爆炸"的死循环。
        //   眼睛发射有自己的计时器 (eyeReloads), 与 reloadCounter 无关,
        //   因此这里保持 1 倍装填即可: 齐射回到原版 5 秒一次的节奏。
        shootType = new BulletType(){{
            damage = (float)Double.MAX_VALUE;
            speed = 0.01f;
            lifetime = 1f;
            collides = false;
            hittable = false;
            absorbable = false;
            // 见上方 targetBlocks 注释: 占位子弹也必须声明可索敌建筑,
            // 否则 findEnemy() 的 buildingPred 恒为 false, 基类 target 取不到建筑
            targetBlocks = true;
            despawnEffect = hitEffect = shootEffect = smokeEffect = Fx.none;
        }};
        ammoUseEffect = Fx.none;
    }

    @Override
    public void load() {
        super.load();
        baseRegion = Core.atlas.find(name + "-base");
        baseLightsRegion = Core.atlas.find(name + "-base-lights");
        bottomLightsRegion = Core.atlas.find(name + "-bottom-lights");
        eyeMainRegion = Core.atlas.find(name + "-eye");

        ringABottomRegion = Core.atlas.find(name + "-ring1-bottom");
        ringAEyesRegion = Core.atlas.find(name + "-ring1-eyes");
        ringARegion = Core.atlas.find(name + "-ring1");
        ringALightsRegion = Core.atlas.find(name + "-ring1-lights");

        ringBBottomRegion = Core.atlas.find(name + "-ring2-bottom");
        ringBEyesRegion = Core.atlas.find(name + "-ring2-eyes");
        ringBRegion = Core.atlas.find(name + "-ring2");
        ringBLightsRegion = Core.atlas.find(name + "-ring2-lights");

        ringCRegion = Core.atlas.find(name + "-ring3");
        ringCLightsRegion = Core.atlas.find(name + "-ring3-lights");
    }

    @Override
    public void setStats() {
        super.setStats();
        // 占位子弹没有意义, 不显示它的弹药信息
        stats.remove(Stat.ammo);

        // ★ 权威伤害行: 面板上唯一的“伤害数值”只有两个字 —— 终结。
        stats.add(Stat.damage, "[#ff2b2b]终 结[] [gray]无视一切减免与复活[]");

        // ★ 全谱段滚动彩条: 只有终局有, 用来拉开与另外两门的层级。
        stats.add(authorityStat, table -> table.add(new HueLabel(
                "■ 绝对秒杀 · 无需判定 · 目标不存在 ■", 1.8f, 0f, 360f
        )).left());

        // ★ 面板氛围: 一行不断跳动的“协议状态”, 让终局看起来在实时索敌。
        stats.add(protocolStat, table -> table.add(new GlitchLabel(0.22f,
                "[#ff2b2b]■ 终局协议 已启动 ■[]",
                "[#ffb347]>> 十六眼 同步锁定中...[]",
                "[#ff5a5a]ERR// 目标存在性校验失败[]",
                "[gray]// 0x7F3A 世界线收束中 //[]"
        )).left());
    }

    @Override
    public void init() {
        super.init();

        // ★ 需求: 像电力节点一样手动连接周围电器。
        //   逻辑与 PowerNode 的 config(Integer.class, ...) 完全一致:
        //   已连接 → 双向断开并重新分流电力图; 未连接 → 校验后双向写入并合并电力图。
        config(Integer.class, (entity, value) -> {
            mindustry.world.modules.PowerModule power = entity.power;
            Building other = Vars.world.build(value);
            boolean contains = power.links.contains(value);
            boolean valid = other != null && other != entity && other.power != null;

            if(contains){
                power.links.removeValue(value);
                if(valid) other.power.links.removeValue(entity.pos());

                PowerGraph newgraph = new PowerGraph();
                newgraph.reflow(entity);
                newgraph.update();

                if(valid && other.power.graph != newgraph){
                    PowerGraph og = new PowerGraph();
                    og.reflow(other);
                    og.update();
                }
            }else if(valid && linkValid(entity, other) && power.links.size < maxLinks){
                power.links.addUnique(other.pos());
                if(other.team == entity.team){
                    other.power.links.addUnique(entity.pos());
                }
                power.graph.addGraph(other.power.graph);
                power.graph.update();
            }
        });
    }

    /**
     * 电力连接合法性判定 (对应 {@code PowerNode.linkValid} 的核心规则):
     * 同队 / 有电力 / 可连接 / 中心距在 {@link #linkRange} 内。
     */
    public boolean linkValid(Building a, Building b){
        if(a == b || b == null || b.power == null) return false;
        if(!b.block.hasPower || !b.block.connectedPower || a.team != b.team) return false;
        return Mathf.dst(a.x, a.y, b.x, b.y) <= linkRange * Vars.tilesize;
    }

    public class EndGameTurretBuild extends PowerTurretBuild {

        // ===== 运行状态 (与 PU132 EndGameTurretBuilding 字段一一对应) =====

        /** 威胁等级 (1 + 范围内敌人强度), 放大眼睛光束伤害。 */
        protected float threatLevel = 1f;

        /** 内部血量是否已耗尽 (只有此时才允许真正移除)。 */
        protected boolean internalDead = false;

        /** 上次字段回溯的时间 (Time.time), 用于限频, 避免每帧回溯。 */
        protected float lastRollbackTime = -100f;

        /** 每秒自身回复的内部血量。 */
        public float internalHealPerSecond = 50000f;
        /** 停火后开始熄灭环灯的延时计时。 */
        protected float eyeResetTime = 0f;
        /** 眼睛亮度 (0~1)。 */
        protected float eyesAlpha = 0f;
        /** 环灯亮度 (0~1)。 */
        protected float lightsAlpha = 0f;
        /** 三层环的当前角度。 */
        protected float[] ringProgress = {0f, 0f, 0f};
        /** 内外环的发射计时: [0]=内环 15f, [1]=外环 5f。 */
        protected float[] eyeReloads = {0f, 0f};

        /** 内外环眼睛的轮转序号 (逆时针)。 */
        protected int eyeSequenceA = 0, eyeSequenceB = 0;

        /** 眼睛位置平滑偏移。 */
        protected Vec2 eyeOffset = new Vec2();
        protected Vec2 eyeOffsetB = new Vec2();
        protected Vec2 eyeTargetOffset = new Vec2();
        /** 16 只眼睛的世界坐标。 */
        protected Vec2[] eyesVecArray = new Vec2[eyeCount];
        /** 16 只眼睛当前锁定的目标。 */
        protected Posc[] targets = new Posc[eyeCount];

        // ===== 反子弹 / 齐射用的临时状态 (PU132 静态字段, 这里改为实例以免多炮台互相污染) =====
        protected float damageFull = 0f, damageB = 0f;
        protected int shouldLaser = 0;
        /** 复用的实体收集缓存 (PU132 entitySeq)。 */
        protected final Seq<Entityc> entitySeq = new Seq<>(512);
        /** 与 {@link #entitySeq} 平行的每发子弹威力缓存 (避免在反子弹扫描中重复计算破片伤害)。 */
        protected final arc.struct.FloatSeq bulletDamages = new arc.struct.FloatSeq();
        /** 本炮台当前存活的所有慢速闪电。 */
        protected final Seq<SlowLightning> lightnings = new Seq<>();
        /** 同时存在的慢速闪电数量上限 (需求: 比原版少一些)。 */
        protected int maxLightnings = 6;

        {
            // 构造阶段就填满眼睛坐标数组, 保证 draw/shoot 任何时刻都不会读到 null
            for(int i = 0; i < eyeCount; i++){
                eyesVecArray[i] = new Vec2();
            }
        }

        // ================= 效率 / 合法性 =================

        /**
         * ★ "通电" 信号 —— PU132 {@code efficiency()} 的 v158 等价物。
         *
         * <p>{@code power.status} 是 PowerModule 的电力满足度 (0~1),
         * 只与电力有关, 完全不受 {@code consumeItem(terminum, 2)}
         * 是否满足的影响 —— 这正是旧实现 (用 {@code efficiency}) 永远不亮的原因。</p>
         */
        float powerStatus(){
            return power == null ? 0f : power.status;
        }

        /** PU132 trueEfficiency(): 电力满足度, 钳制到 [0, 1]。 */
        float trueEfficiency(){
            return Mathf.clamp(powerStatus(), 0f, 1f);
        }

        /**
         * ★ 装填倍率 32 由占位子弹的 {@code reloadMultiplier} 提供
         * (见构造里的 {@code shootType}), 这里只保留基础速度倍率 (电力满足度),
         * 眼睛光束的发射节奏同样使用该值, 不额外乘 32。
         */
        @Override
        protected float baseReloadSpeed(){
            return Mathf.clamp(powerStatus(), 0f, 1f);
        }

        /** PU132 deltaB(): 按 baseReloadSpeed 缩放的 delta。 */
        float deltaB(){
            return delta() * baseReloadSpeed();
        }

        /**
         * PU132 consValid(): "可以工作" = 电力满足 且 有 terminum 弹药。
         *
         * <p>v158 中 {@code canConsume()} (potentialEfficiency > 0) 已经同时表达了
         * "所有必选消费者 (电力 + 物品) 都满足", 这里按原版语义显式判定。</p>
         */
        @Override
        public boolean canConsume(){
            return powerStatus() > 0.0001f && items != null && items.total() > 0;
        }

        @Override
        public boolean shouldActiveSound(){
            return trueEfficiency() >= 0.0001f;
        }

        // ================= 受击 / 死亡 =================

        /**
         * ★ 真正不可摧毁 —— 需求: "受击不掉血、不会被任何方式拆除或摧毁",
         * 且不能用天文数字血量 (会让血条/存档/伤害结算出现异常)。
         *
         * <p>做法是把所有掉血入口直接掐断:</p>
         * <ul>
         *   <li>{@code damage()} —— 引擎里所有伤害 (子弹/爆炸/逻辑伤害/碰撞) 的唯一入口,
         *       这里直接返回, 血量永远保持满值;</li>
         *   <li>{@code kill()} —— 外部模组常用的"强制击杀"入口, 直接忽略;</li>
         *   <li>{@code killed()} —— 引擎真正的销毁入口 ({@code Call.buildDestroyed}
         *       → {@code Tile.buildDestroyed} → {@code killed()}), 空实现即可堵住
         *       "直接调用销毁"这条旁路;</li>
         *   <li>地块被外部抹掉/被拆除 → 由防作弊登记把炮台写回 (见
         *       {@link zzw.util.AntiCheat} / {@link AntiCheatBuildings})。</li>
         * </ul>
         */
        @Override
        public void damage(float amount){
            // ★ 内部血量模型: 普通伤害按真实数值扣内部血量, 不写进游戏 health。
            //   单次伤害 ≥ 内部血量上限 → 视为秒杀类效果, 不扣血, 走字段回溯。
            if(amount <= 0f || internalDead) return;

            if(amount >= maxInternalHealth()){
                rollbackCheese();
                return;
            }

            float hp = internalHealthNow() - amount;
            setInternalHealth(hp);
            if(hp <= 0f) internalDie();
        }

        @Override
        public void kill(){
            // 强制击杀 → 字段回溯, 而不是被一击抹除
            rollbackCheese();
        }

        @Override
        public void killed(){
            // 引擎真正的销毁入口 → 同样回溯 (内部血量没掉完前绝不消失)
            rollbackCheese();
        }

        @Override
        public void remove(){
            // 只有内部血量掉完 (internalDie) 才允许真正移除, 其它任何路径都回溯
            if(internalDead){
                super.remove();
            }else{
                rollbackCheese();
            }
        }

        // ---- 其它伤害入口全部统一到内部血量模型 (外部模组常用这些旁路) ----

        @Override
        public void damage(float amount, boolean withEffect){
            damage(amount);
        }

        @Override
        public void damage(Team source, float amount){
            damage(amount);
        }

        @Override
        public void damagePierce(float amount){
            damage(amount);
        }

        @Override
        public void damagePierce(float amount, boolean withEffect){
            damage(amount);
        }

        @Override
        public void damageArmorMult(float amount, float armorMultiplier){
            damage(amount);
        }

        @Override
        public void damageArmorMult(float amount, float armorMultiplier, boolean withEffect){
            damage(amount);
        }

        @Override
        public void damageContinuous(float amount){
            damage(amount * delta());
        }

        @Override
        public void damageContinuousPierce(float amount){
            damage(amount * delta());
        }

        @Override
        public void damageContinuousArmorMult(float amount, float armorMultiplier){
            damage(amount * delta());
        }

        @Override
        public void health(float value){
            // 外部直接改写血量字段 → 回溯
            rollbackCheese();
        }

        @Override
        public void dead(boolean value){
            // 状态恒为"活着"
        }

        @Override
        public void heal(){
            // 自身回血由内部血量模型处理, 不接受外部治疗
        }

        @Override
        public void heal(float amount){
            // 同上
        }

        @Override
        public void clampHealth(){
            // 负血量不参与引擎的 clamp (否则会被压成 0)
        }

        // ================= 模组内部血量 =================

        /** 内部血量上限 (方块血量的 100 倍)。 */
        protected float maxInternalHealth(){
            return block.health * internalHealthMultiplier;
        }

        /** 当前内部血量 (第一次访问时初始化为满)。 */
        protected float internalHealthNow(){
            int p = pos();
            if(!internalHealth.containsKey(p)){
                internalHealth.put(p, maxInternalHealth());
            }
            return internalHealth.get(p);
        }

        protected void setInternalHealth(float value){
            internalHealth.put(pos(), Mathf.clamp(value, 0f, maxInternalHealth()));
        }

        /** 血量掉完 → 允许真正消失 (并注销防作弊登记, 否则会被写回)。 */
        protected void internalDie(){
            if(internalDead) return;
            internalDead = true;
            internalHealth.remove(pos(), internalHealth.get(pos(), 0f));
            AntiCheatBuildings.remove(this);
            health = 0f;
            if(tile != null && tile.build == this){
                tile.remove();
            }
        }

        /**
         * ★ 字段回溯: 秒杀类入口 (kill/killed/destroy/remove/超大单发伤害) 触发,
         * 把被外部改写的关键状态恢复回去, 而不是让炮台被一击抹除。
         *
         * <p>按需求不做每帧回溯: 用 {@link EndGameTurret#rollbackCooldown} 限频,
         * 连续多次秒杀调用只会在冷却结束后做一次恢复。</p>
         */
        protected void rollbackCheese(){
            float now = Time.time;
            if(now - lastRollbackTime < rollbackCooldown) return;
            lastRollbackTime = now;

            // 关键字段回滚
            internalDead = false;
            health = negativeHealth;
            enabled = true;
            efficiency = 1f;

            // 内部血量被外部清空/篡改 → 至少恢复到满值
            if(internalHealthNow() <= 0f) setInternalHealth(maxInternalHealth());

            // 电力连接被拆 → 不自动重连: 重置后必须由玩家重新手动连线
            // (旧版会按"死亡前记忆"自动连回原位置, 已按需求移除)

            // 地块被抹掉/覆盖由防作弊守卫写回 (见 AntiCheat)
        }

        // ================= 负血量 =================

        /**
         * ★ 需求: 血量改为负数。
         *
         * <p>建筑血量在 {@code create()} 里由方块的 {@code health} 填入, 这里直接覆写成负值;
         * 方块的 {@code block.health = 68000} 保持不变, 因此 {@code maxHealth()}、放置预览、
         * 数值面板仍然正常。</p>
         */
        @Override
        public Building create(Block block, Team team){
            super.create(block, team);
            health = negativeHealth;
            return this;
        }

        /**
         * ★ 保留负血量的同时不要让引擎认为它"已死"。
         *
         * <p>血量 <= 0 时 {@code dead()} 默认返回 true, 而引擎多处会据此跳过更新
         * (炮台会停止工作)、隐藏交互, 甚至走销毁流程 —— 那正是"自己消失 / 状态错乱"的来源。
         * 这里恒返回 false: 当前血量为负, 但状态上永远活着。</p>
         */
        @Override
        public boolean dead(){
            return false;
        }

        /**
         * 血条: 需求是"不再绘制血条"。
         *
         * <p>血量完全存在模组内部, 游戏 health 恒为负数; 直接把比例返回 1 (满),
         * 引擎与辅助单位都会认为它满血 —— 既不会画血条, 也不会被当成伤员。</p>
         */
        @Override
        public float healthf(){
            return 1f;
        }

        /** 需求: 不要让维修/治疗类辅助单位把它当作可修复目标。 */
        @Override
        public boolean damaged(){
            return false;
        }

        /** 把血量修正回负值 (防止读档恢复旧值 / 外部 heal 把血量加回正数)。 */
        protected void enforceNegativeHealth(){
            if(health >= 0f) health = negativeHealth;
        }

        /**
         * 碰撞: 吞掉来袭子弹 (不做伤害结算), 并对射程外偷袭者施加一次反击。
         */
        @Override
        public boolean collision(Bullet other){
            if(other.owner != null && !ownerWithin(other.owner) && other.owner instanceof Healthc){
                Healthc en = (Healthc)other.owner;
                en.damage(0.5f * en.maxHealth());
            }
            return true;
        }

        /** 攻击者是否位于本炮台激光射程之内 (用于 "射程外偷袭" 判定)。 */
        protected boolean ownerWithin(Entityc owner){
            Posc p = (Posc)owner;
            return Mathf.within(x, y, p.getX(), p.getY(), range);
        }

        // ================= 生命周期 =================

        @Override
        public void add() {
            for(int i = 0; i < eyeCount; i++){
                targets[i] = null;
            }
            super.add();
            // ★ 登记进建筑防作弊守卫: 地块被外部模组抹掉 / 被拆除时写回
            //   (见 AntiCheat)。登记按建筑 id 幂等, 重复 add() 不会重复登记。
            AntiCheatBuildings.add(this);
        }

        @Override
        public void onRemoved() {
            lightnings.clear();
            entitySeq.clear();
            // ★ 不可摧毁: 即使被外部强行移除也<b>不注销</b>登记, 由守卫写回地图。
            super.onRemoved();
        }

        // ================= 节点式电力连接 (手动连线) =================

        // ★ 不再保存"死亡前的电力节点记忆": 终局重置/重建后不会自动连回旧位置,
        //   连线只能由玩家重新手动配置 (旧版 rememberedPowerLinks + restorePowerLinks
        //   会在 add() / 防作弊回滚时把所有旧节点重新连上, 已按需求移除)。

        /** 与电力节点一致的配置数据 (供蓝图/复制粘贴还原连线)。 */
        @Override
        public Point2[] config(){
            Point2[] out = new Point2[power.links.size];
            for(int i = 0; i < out.length; i++){
                out[i] = Point2.unpack(power.links.get(i)).sub(tileX(), tileY());
            }
            return out;
        }

        @Override
        public boolean onConfigureBuildTapped(Building other){
            // 点击另一个电力建筑即建立/断开连接 (与 PowerNode 一致)
            if(other != this && EndGameTurret.this.linkValid(this, other)){
                configure(other.pos());
                return false;
            }
            return true;
        }

        @Override
        public void drawSelect(){
            super.drawSelect();
        }

        @Override
        public void drawConfigure(){
            Drawf.circles(x, y, block.size * Vars.tilesize / 2f + 1f + Mathf.absin(Time.time, 4f, 1f));
            Drawf.circles(x, y, linkRange * Vars.tilesize);

            // 已连接的电力建筑画框 (与节点一致; 只遍历现有连线, 不做全范围扫描)
            for(int i = 0; i < power.links.size; i++){
                Building link = Vars.world.build(power.links.get(i));
                if(link != null && EndGameTurret.this.linkValid(this, link)){
                    Drawf.square(link.x, link.y, link.block.size * Vars.tilesize / 2f + 1f, Pal.place);
                }
            }
            Draw.reset();
        }

        /** 绘制当前电力连线 (常驻显示, 不依赖选中)。 */
        protected void drawPowerLinks(){
            if(power == null || power.links.size == 0) return;

            Draw.z(Layer.power + 1f);
            // ★ 与普通电力线区分: 本炮台的连线改用终局主色 (scarColor) 的
            //   外层光晕 + 内层亮芯, 不再沿用原版 Pal.power 的蓝色。
            //   透明度已按需求调高, 且由 draw() 每帧调用, 常驻可见。
            for(int i = 0; i < power.links.size; i++){
                Building link = Vars.world.build(power.links.get(i));
                if(link == null) continue;

                Lines.stroke(6f);
                Draw.color(scarColor, 0.25f);
                Lines.line(x, y, link.x, link.y);

                Lines.stroke(3.4f);
                Draw.color(scarColor, 0.65f);
                Lines.line(x, y, link.x, link.y);

                Lines.stroke(1.4f);
                Draw.color(scarColor, 1f);
                Lines.line(x, y, link.x, link.y);
            }
            Draw.reset();
        }

        // ================= 主更新 =================

        @Override
        public void updateTile() {
            // ★ 负血量: 读档 / 外部 heal 都可能把血量改回非负, 这里修正
            enforceNegativeHealth();

            // ★ 需求: 每秒回复 50000 内部血量 (delta 归一化, 与帧率无关)
            if(!internalDead){
                setInternalHealth(internalHealthNow() + internalHealPerSecond * delta());
            }

            // ★ 持续施压: 被自身回溯拉回来的"哈希表血量"单位, 低频重新判定
            if(suppressedIds.size > 0 && timer.get(suppressTime, 8f)){
                suppressTick();
            }

            // ★ 幽灵单位巡检: 血量已空但仍在实体组里继续运行的敌方单位
            ghostTick();

            updateEyes();

            float trueEff = trueEfficiency();
            if(trueEff > 0.0001f){
                float value = eyesAlpha > trueEff ? 1f : trueEff;
                eyesAlpha = Mathf.lerpDelta(eyesAlpha, trueEff, 0.06f * value);
            }else{
                eyesAlpha = Mathf.lerpDelta(eyesAlpha, 0f, 0.06f);
            }

            // 只有 "通电 + 有弹药" 时才跑基类逻辑 (索敌 / 装填 / 开火)
            if(canConsume()){
                updateAntiBullets();
                super.updateTile();
            }

            // 眼睛朝目标 (或玩家鼠标) 偏移
            if(isControlled()){
                eyeTargetOffset.trns(angleTo(unit.aimX(), unit.aimY()), dst(unit.aimX(), unit.aimY()) / (range / 3f));
            }else if(target != null && trueEff > 0.0001f){
                eyeTargetOffset.trns(angleTo(targetPos.x, targetPos.y), dst(targetPos.x, targetPos.y) / (range / 3f));
            }
            eyeTargetOffset.limit(2f);

            if(((target != null && !isControlled()) || (isControlled() && unit.isShooting())) && trueEff > 0.0001f){
                // 攻击态: 环灯亮 + 轮盘转 + 随机慢速闪电
                eyeResetTime = 0f;
                float value = lightsAlpha > trueEff ? 1f : trueEff;
                lightsAlpha = Mathf.lerpDelta(lightsAlpha, trueEff, 0.07f * value);

                for(int i = 0; i < 3; i++){
                    ringProgress[i] = Mathf.lerpDelta(ringProgress[i], 360f * (float)ringDirections[i], ringProgresses[i] * trueEff);
                }

                float chance = (((reloadCounter / reload) * 0.90f) + (1f - 0.90f)) * trueEff;
                float randomAngle = Mathf.random(360f);
                Tmp.v1.trns(randomAngle, 18.5f).add(x, y);

                if(Mathf.chanceDelta(0.75f * chance)){
                    createLightning(Tmp.v1.x, Tmp.v1.y, randomAngle, 5200f * trueEff);
                }
            }else{
                // 停火 60 帧后才开始熄灭环灯 / 让轮盘转回
                if(eyeResetTime >= 60f){
                    lightsAlpha = Mathf.lerpDelta(lightsAlpha, 0f, 0.07f);
                    for(int i = 0; i < 3; i++){
                        ringProgress[i] = Mathf.lerpDelta(ringProgress[i], 0f, ringProgresses[i] * trueEff);
                    }
                }else{
                    eyeResetTime += Time.delta;
                }
            }

            updateLightnings();
        }

        /**
         * 生成一条慢速闪电 (PU132 原版形态)。
         *
         * <p>★ 与 PU132 的差异 (按需求调整):</p>
         * <ul>
         *   <li><b>延伸距离</b>: PU132 原版 {@code range = 810f}, 闪电会一路延伸出去
         *       打远处单位; 本实现改为<b>激光射程的一半</b>, 只在炮台周边闪烁,
         *       不飞出去攻击远处目标;</li>
         *   <li><b>数量上限</b>: 同时存在的闪电不超过 {@link #maxLightnings} 条。</li>
         * </ul>
         *
         * <p>形态参数完全沿用 PU132 原版 —— 除下方注明的延伸距离外,
         * {@code nodeTime=3}、{@code nodeLength=50}、{@code lineWidth=2}、
         * {@code randSpacing=20}、{@code splitRandSpacing=60} 都走
         * {@link SlowLightning} 里与 {@code SlowLightningType} 对齐的默认值。
         * 闪电沿线段连续施加 {@code dmg} 伤害。</p>
         */
        protected void createLightning(float sx, float sy, float angle, float dmg){
            // ★ 数量上限: 达到上限就不再新增
            if(lightnings.size >= maxLightnings) return;

            SlowLightning l = new SlowLightning();
            l.colorFrom = Color.red;
            l.colorTo = Color.black;
            l.damage = dmg;
            // ★ 需求: 延伸距离 = 激光射程的一半
            l.range = range * 0.5f;
            // 其余形态参数全部沿用 SlowLightning 中 PU132 的默认值, 不要在这里覆盖
            // (曾经把 nodeTime 改成 5、并在 SlowLightning 里把纠偏量乘上 nodeTime,
            //  导致每段都被强行拧回目标方向 —— 就是"闪电笔直"的根因)
            l.create(team, sx, sy, angle, targetPos);
            lightnings.add(l);
        }

        /** 推进并回收本炮台的慢速闪电。 */
        protected void updateLightnings(){
            for(int i = lightnings.size - 1; i >= 0; i--){
                SlowLightning l = lightnings.get(i);
                l.update();
                if(l.removed){
                    lightnings.remove(i);
                }
            }
        }

        // ================= 眼睛 (方位 / 索敌 / 发射) =================

        /** PU132 updateEyes(): 眼睛偏移 + 目标刷新 + 内外环轮流发射。 */
        void updateEyes(){
            updateEyesOffset();
            eyeOffsetB.lerpDelta(eyeTargetOffset, 0.12f);

            eyeOffset.set(eyeOffsetB);
            eyeOffset.add(Mathf.range(reloadCounter / reload) / 2f, Mathf.range(reloadCounter / reload) / 2f);
            eyeOffset.limit(2f);

            if(((target != null && !isControlled()) || (isControlled() && unit.isShooting())) && canConsume() && trueEfficiency() >= 0.0001f){
                eyeReloads[0] += deltaB();
                eyeReloads[1] += deltaB();
            }

            if(canConsume() && trueEfficiency() > 0.0001f){
                updateEyesTargeting();
            }

            if(eyeReloads[0] >= 10f){
                eyeReloads[0] = 0f;
                if(!isControlled()){
                    if(targets[eyeSequenceA] != null) eyeShoot(eyeSequenceA);
                }else{
                    if(unit.isShooting()) playerShoot(eyeSequenceA);
                }
                eyeSequenceA = (eyeSequenceA + 1) % 8;
            }
            if(eyeReloads[1] >= 3f){
                eyeReloads[1] = 0f;
                if(!isControlled()){
                    if(targets[eyeSequenceB] != null) eyeShoot(eyeSequenceB + 8);
                }else{
                    if(unit.isShooting()) playerShoot(eyeSequenceB + 8);
                }
                eyeSequenceB = (eyeSequenceB + 1) % 8;
            }
        }

        /** PU132 updateEyesTargeting(): 失效剔除 + 威胁统计 + 每 15 帧轮转分配目标。 */
        void updateEyesTargeting(){
            for(int i = 0; i < eyeCount; i++){
                if(Units.invalidateTarget(targets[i], team, x, y)){
                    targets[i] = null;
                }
            }

            // 注意 PU132 的 eyeTime 计时与 "存在基类目标" 两个前置条件
            if(timer.get(eyeTime, 15f) && target != null && !isControlled()){
                // ★ 性能: 威胁统计原本每帧跑一次全量单位查询 (射程翻倍后查询盒更大);
                //   它只需要一个粗略的强度值, 与 15 帧一次的目标刷新共用节拍即可。
                updateThreats();

                Seq<Healthc> nTargets = UnityUtils.nearbyEnemySorted(team, x, y, range, 8f);
                if(!nTargets.isEmpty()){
                    for(int i = 0; i < targets.length; i++){
                        targets[i] = nTargets.get(i % nTargets.size);
                    }
                }
            }
        }

        /** PU132 updateThreats(): 统计范围内敌人强度, 并冻结高速单位。 */
        void updateThreats(){
            threatLevel = 1f;
            Units.nearbyEnemies(team, x - range, y - range, range * 2f, range * 2f, e -> {
                if(Mathf.within(x, y, e.x, e.y, range) && e.isAdded()){
                    threatLevel += Math.max(((e.maxHealth() + e.type.dpsEstimate) - 450f) / 1300f, 0f);
                    if(e.speed() >= 18f){
                        e.vel.setLength(0f);
                    }
                }
            });
        }

        /** PU132 updateEyesOffset(): 计算 16 只眼睛的世界坐标 (内环 36.75, 外环 25.75)。 */
        void updateEyesOffset(){
            for(int i = 0; i < eyeCount; i++){
                float angleC = ((360f / 8f) * (i % 8));
                if(i >= 8){
                    Tmp.v1.trns(angleC + 22.5f + ringProgress[1], 25.75f);
                }else{
                    Tmp.v1.trns(angleC + ringProgress[0], 36.75f);
                }
                eyesVecArray[i].set(Tmp.v1.x, Tmp.v1.y).add(x, y);
            }
        }

        // ================= 攻击 =================

        /**
         * PU132 eyeShoot(): 指定眼睛发射一束秒杀激光。
         *
         * <p>原版逻辑是先对目标造成 {@code 350 * threatLevel} 伤害, 若致死则
         * 汽化 + 湮灭, 然后<b>无论如何</b>都画一道 {@link ScarFx#endgameLaser}。
         * 本项目额外强化了秒杀: 目标即使没被这一击打死也会被直接湮灭
         * (需求: "秒杀这个游戏里几乎所有的单位")。</p>
         */
        void eyeShoot(int index){
            Posc t = targets[index];
            if(t == null) return;

            // ★ 单发威力加强: 350 → 4000 (再乘威胁等级)
            float dmg = 4000f * threatLevel;

            if(t instanceof Healthc) ((Healthc)t).damage(dmg);

            // ★ 强化秒杀: 只要还活着也一并湮灭 (原版仅在致死时湮灭)。
            //   这里不再要求 isValid() —— 被外部逻辑摘出实体组却仍在更新的幽灵单位
            //   同样要被处理, 否则会一直以"打不死"的形态留在场上。
            if(!Vars.net.client()){
                if(t instanceof Unit u && !u.dead()){
                    SpecialFx.endgameVapourize.at(u.x, u.y, angleTo(u), new Object[]{this, u});
                    annihilateUnit(u);
                }else if(t instanceof Building b && b.isValid()){
                    ScarFx.vapourizeTile.at(b.x, b.y, b.block.size);
                    annihilateEntity(b);
                }
            }

            Object[] data = {eyesVecArray[index], t, 0.625f};
            ScarFx.endgameLaser.at(eyesVecArray[index].x, eyesVecArray[index].y, 0f, data);
            Z_Sounds.endgameSmallShoot.at(x, y);

            targets[index] = null;
        }

        /** 玩家手动控制时, 朝鼠标位置 15 范围内秒杀。 */
        void playerShoot(int index){
            final float rnge = 15f;
            float ux = unit.aimX();
            float uy = unit.aimY();

            if(!Mathf.within(x, y, ux, uy, range * 1.5f)) return;

            // ★ 建筑: 用空间索引查询 (半径很小, 但索引仍比逐 tile 扫描便宜);
            //   先收集再摧毁, 避免在索引遍历中直接删除建筑
            entitySeq.clear();
            Vars.indexer.allBuildings(ux, uy, rnge, building -> {
                if(building.team == team || building == this || building.dead) return;
                if(!Mathf.within(ux, uy, building.x, building.y, rnge)) return;
                entitySeq.add(building);
            });
            for(int i = 0; i < entitySeq.size; i++){
                Building b = (Building)entitySeq.get(i);
                announceLaser(new Vec2(ux, uy), b, 0.525f);
                annihilateBuilding(b);
            }
            entitySeq.clear();

            // ★ 先收集再击杀: 在单位空间索引遍历过程中直接删除单位会破坏遍历
            entitySeq.clear();
            Units.nearbyEnemies(team, ux - rnge, uy - rnge, rnge * 2f, rnge * 2f, e -> {
                if(!e.dead && Mathf.within(ux, uy, e.x, e.y, rnge + e.hitSize)){
                    entitySeq.add(e);
                }
            });
            for(int i = 0; i < entitySeq.size; i++){
                Unit u = (Unit)entitySeq.get(i);
                if(u == null || u.dead) continue;
                SpecialFx.endgameVapourize.at(u.x, u.y, angleTo(u), new Object[]{this, u});
                annihilateUnit(u);
            }
            entitySeq.clear();

            Tmp.v1.set(eyesVecArray[index]).add(ux, uy).scl(0.5f);

            Object[] dataB = {eyesVecArray[index], new Vec2(ux, uy), 0.625f};
            ScarFx.endgameLaser.at(Tmp.v1.x, Tmp.v1.y, 0f, dataB);
            Z_Sounds.endgameSmallShoot.at(x, y);
        }

        /** 画一道从本炮台指向目标的终局激光 (统一入口, 便于限流)。 */
        protected void announceLaser(Position from, Posc to, float width){
            Object[] data = {from, to, width};
            ScarFx.endgameLaser.at(x, y, 0f, data);
        }

        /**
         * PU132 updateAntiBullets(): 定时扫描范围内敌方子弹, 威胁过大者直接被湮灭。
         *
         * <p>判定条件 (任一满足): 单发威力 > 1600 / 溅射半径 > 120 /
         * 全场累计威力 > 13000 / 攻击者本身在射程之外。</p>
         */
        void updateAntiBullets(){
            float trueEff = trueEfficiency();
            // ★ 性能: 场上没有子弹时直接跳过空间查询
            if(trueEff > 0.0001f && !Groups.bullet.isEmpty() && timer.get(bulletTime, 4f / Math.max(trueEff, 0.001f))){
                damageFull = 0f;

                // ★ 性能优化: 原版做了两次空间查询 (第一次求和, 第二次判定并移除)。
                //   这里合并为一次查询: 收集子弹的同时记录每发威力, 第二轮只遍历已收集的列表,
                //   既省掉一次 Groups.bullet.intersect, 也避免对同一发子弹重复计算破片伤害。
                entitySeq.clear();
                bulletDamages.clear();
                Groups.bullet.intersect(x - range, y - range, range * 2f, range * 2f, b -> {
                    if(Mathf.within(x, y, b.x, b.y, range) && b.team != team){
                        float d = bulletDamage(b.type);
                        damageFull += d;
                        entitySeq.add(b);
                        bulletDamages.add(d);
                    }
                });

                boolean killed = false;
                int fx = 0;
                for(int i = 0; i < entitySeq.size; i++){
                    Bullet b = (Bullet)entitySeq.get(i);
                    damageB = bulletDamages.get(i);
                    boolean ownerOut = b.owner != null && !ownerWithin(b.owner);

                    if(damageB > 1600f || b.type.splashDamageRadius > 120f || damageFull + damageB > 13000f || ownerOut){
                        killed = true;
                        // ★ 特效上限: 一次扫描最多画 maxBurstLasers 道
                        if(fx++ < maxBurstLasers){
                            Object[] data = {new Vec2(x + (eyeOffset.x * 2f), y + (eyeOffset.y * 2f)), new Vec2(b.x, b.y), 0.625f};
                            ScarFx.endgameLaser.at(x, y, 0f, data);
                        }
                        try{
                            b.remove();
                        }catch(Throwable ignored){
                        }
                    }
                }

                if(killed) Z_Sounds.endgameSmallShoot.at(x, y);
                entitySeq.clear();
                bulletDamages.clear();
            }
        }

        /** 计算一发子弹 (含所有破片) 的总威力 (PU132 Utils.getBulletDamage 语义)。 */
        protected float bulletDamage(BulletType type){
            float sum = zzw.util.UnityUtils.getBulletDamage(type);
            BulletType current = type;
            int totalFrags = 1;

            for(int i = 0; i < 16; i++){
                if(current.fragBullet == null) break;

                BulletType frag = current.fragBullet;
                totalFrags *= current.fragBullets;
                sum += zzw.util.UnityUtils.getBulletDamage(frag) * totalFrags;

                current = frag;
            }
            return sum;
        }

        /**
         * PU132 killUnits(): 齐射时湮灭爆炸范围内的所有敌方单位。
         *
         * <p>★ 性能与范围:</p>
         * <ul>
         *   <li>范围固定用 {@link EndGameTurret#blastRadius} (820, 与激光射程解耦, 保持不变);</li>
         *   <li>先收集再击杀 —— 在单位空间索引遍历中直接删除单位会破坏遍历;</li>
         *   <li>汽化 / 激光特效各有数量上限, 目标很多时只给前若干个播放
         *       (整体范围观感由 {@link ScarFx#endGameShoot} 的冲击波承担),
         *       伤害结算对所有目标照常执行;</li>
         *   <li>击杀走 {@link #annihilateUnit} 的三级升级链, 常规单位在最低开销的
         *       第一层就会消失。</li>
         * </ul>
         */
        void killUnits(){
            entitySeq.clear();

            Units.nearbyEnemies(team, x - blastRadius, y - blastRadius, blastRadius * 2f, blastRadius * 2f, e -> {
                if(!e.dead && Mathf.within(x, y, e.x, e.y, blastRadius)){
                    entitySeq.add(e);
                }
            });

            int fx = 0;
            for(int i = 0; i < entitySeq.size; i++){
                Unit u = (Unit)entitySeq.get(i);
                if(u == null || u.dead) continue;

                if(fx < maxBurstVapourizes){
                    SpecialFx.endgameVapourize.at(u.x, u.y, angleTo(u), new Object[]{this, u});
                }
                if(fx < maxBurstLasers){
                    announceLaser(new Vec2(x + eyeOffset.x, y + eyeOffset.y), u, 1f);
                }
                fx++;

                annihilateUnit(u);
            }
            entitySeq.clear();
        }

        /**
         * PU132 killTiles(): 齐射时摧毁爆炸范围内所有敌方建筑。
         *
         * <p>★ 性能: 原实现 {@code trueEachBlock} 逐个 tile 扫描 (半径 820 时约 1 万次
         * {@code world.build}), 目标一多就是齐射卡顿的主要来源。改为方块空间索引
         * ({@code indexer.allBuildings}) 一次查询 —— 每个建筑只回调一次, 天然去重。</p>
         *
         * <p>大的方块 (size>=3) 播放汽化; 每 5 个 (或 size>=5) 画一道终局激光
         * (两者均有数量上限); 最后以 "最远建筑距离 ×2" 为半径放一次批量建筑汽化。</p>
         */
        void killTiles(){
            entitySeq.clear();
            damageB = 0f;
            shouldLaser = 0;

            Vars.indexer.allBuildings(x, y, blastRadius + 5f, building -> {
                if(building == this || building.dead || building.team == team || !building.isValid()) return;
                if(!Mathf.within(x, y, building.x, building.y, blastRadius + 5f)) return;

                if(shouldLaser < maxBurstVapourizes && building.block.size >= 3){
                    ScarFx.vapourizeTile.at(building.x, building.y, building.block.size, building);
                }
                if(shouldLaser < maxBurstLasers && ((shouldLaser % 5) == 0 || building.block.size >= 5)){
                    announceLaser(new Vec2(x + (eyeOffset.x * 2f), y + (eyeOffset.y * 2f)), building, 1f);
                }
                entitySeq.add(building);
                damageB = Math.max(Mathf.dst2(building.x, building.y, x, y), damageB);
                shouldLaser++;
            });

            damageB = Mathf.sqrt(damageB) * 2f;

            int count = entitySeq.size;
            if(count > 0){
                Building[] arr = new Building[count];
                for(int i = 0; i < count; i++){
                    arr[i] = (Building)entitySeq.get(i);
                }
                for(int i = 0; i < count; i++){
                    annihilateBuilding(arr[i]);
                }
                SpecialFx.endgameVapourize.at(x, y, damageB, new Object[]{this, arr, hitSize() / 4f});
            }
            entitySeq.clear();
        }

        /** PU132 shoot(): 装填完成 → 全屏湮灭齐射。 */
        @Override
        protected void shoot(BulletType type){
            consume();
            killTiles();
            killUnits();

            ScarFx.endGameShoot.at(x, y);
            Z_Sounds.endgameShoot.at(x, y, 1f, 1.5f);
        }

        // ================= 湮灭 (秒杀机制核心) =================

        /**
         * 统一湮灭入口: 单位走 {@link #annihilateUnit}, 建筑走 {@link #annihilateBuilding}。
         *
         * <p>★ 性能: 该入口不再只给眼睛光束用, 而是每个齐射目标都会走一次, 因此
         * 必须保持"绝大多数目标在第一层就结束"的开销特性。</p>
         */
        void annihilateEntity(Entityc e){
            if(e instanceof Unit){
                annihilateUnit((Unit)e);
            }else if(e instanceof Building){
                annihilateBuilding((Building)e);
            }
        }

        /**
         * 摧毁建筑: 标准 {@code kill()} → 仍存活则抹掉地块。
         *
         * <p>部分模组会重写建筑的 {@code kill()} 让建筑"打不死"; 地块抹除是最后兜底。</p>
         */
        void annihilateBuilding(Building b){
            if(b == null || b == this) return;

            try{
                b.kill();
            }catch(Throwable ignored){
            }

            if(b.isValid() && b.tile != null && b.tile.build == b){
                try{
                    b.tile.remove();
                }catch(Throwable ignored){
                }
            }
        }

        /**
         * ★ 湮灭单位 —— 多层兜底阶梯, 保证任何写法都能被真正消灭。
         *
         * <p>阶梯按"代价从低到高"排列, 每执行一层就检查一次单位是否已经消失;
         * 一旦消失立即返回, 因此普通单位只走最前面几层, 不会掉帧。只有前一层
         * 完全失效时, 才会进入后面的反射/全表扫描/延迟兜底层。</p>
         *
         * <p>层级概要:</p>
         * <ul>
         *   <li><b>L01–L10 高频廉价层</b>: 停控制器/武器/速度、护盾/护甲/状态清零、
         *       <b>浓缩直击</b>、引擎击杀链 —— 覆盖原版与绝大多数模组单位;</li>
         *   <li><b>L11–L20 状态穿透层</b>: 类继承链隐藏血量清理、防秒杀字段、过量伤害、
         *       外部血量容器、复活封印、模组自带的强制移除钩子、死亡标记 ——
         *       覆盖隐藏血量/死亡拒绝/快照复活/幽灵单位;</li>
         *   <li><b>L21–L26 静态台账层</b>: 单位类、单位类型类、外部类、全部内容类、控制器类的
         *       静态映射表按单位 id 清零 —— 覆盖把血量存在全局静态表里的写法;</li>
         *   <li><b>L27–L36 实体组层</b>: 硬摘除、逐个实体组移除、强制清理组内数组/索引、
         *       清除单位遗留子弹、全组扫描 —— 覆盖"remove 被重写但不真正移除"的写法;</li>
         *   <li><b>L37–L39 复查层</b>: 再扫一次父类静态状态、类型外部类与全组;</li>
         *   <li><b>L40–L49 延迟兜底层</b>: 在 0/1/2/4/8/16/32/60/120/300 tick 各复查一次,
         *       覆盖"死亡后下一帧又被加回来"的写法;</li>
         *   <li><b>L50–L53 收尾层</b>: 短期黑名单、再次强制摘除、最终硬移除。</li>
         * </ul>
         *
         * <p>全程不包含任何模组名或单位名。</p>
         *
         * @param u 要湮灭的单位
         */
        void annihilateUnit(Unit u){
            if(u == null) return;

            for(int i = 0; i < killLayers.size; i++){
                try{
                    killLayers.get(i).run(this, u);
                }catch(Throwable ignored){
                }

                if(unitGone(u)){
                    // 模组单位可能被外部逻辑重新加回实体组, 先挂进短期黑名单
                    registerSuppression(u);
                    return;
                }
            }

            // 整条阶梯仍未消失: 最终再硬移除一次
            finalizeKill(u);
        }

        /** 单层清理动作。 */
        @FunctionalInterface
        protected interface KillLayer{
            void run(EndGameTurretBuild build, Unit unit);
        }

        /** 兜底阶梯。前面的层便宜, 后面的层只在前面失败时才执行。 */
        protected static final Seq<KillLayer> killLayers = new Seq<>();

        static{
            // ===== L01–L10: 高频廉价层 =====
            killLayers.add(EndGameTurretBuild::stopController);                                  // L01 停 AI 控制器
            killLayers.add(EndGameTurretBuild::clearMounts);                                     // L02 清空所有武器状态
            killLayers.add(EndGameTurretBuild::stopMotion);                                      // L03 速度归零
            killLayers.add((b, u) -> u.health = 0f);                                        // L04 血量归零
            killLayers.add((b, u) -> u.shield = 0f);                                        // L05 护盾归零
            killLayers.add((b, u) -> u.armor = 0f);                                         // L06 护甲归零
            killLayers.add((b, u) -> u.clearStatuses());                                    // L07 清空状态效果
            killLayers.add((b, u) -> u.armorOverride = 0f);                                 // L08 护甲覆盖归零
            killLayers.add(EndGameTurretBuild::concentratedStrike);                              // L09 浓缩直击
            killLayers.add(EndGameTurretBuild::killDirect);                                      // L10 引擎击杀链

            // ===== L11–L20: 状态穿透层 =====
            killLayers.add(EndGameTurretBuild::wipeHiddenState);                                 // L11 清隐藏血量/映射/计数器
            killLayers.add(EndGameTurretBuild::killDirect);                                      // L12 清完隐藏状态再杀
            killLayers.add(EndGameTurretBuild::clearProtectionFields);                           // L13 清防秒杀字段
            killLayers.add(EndGameTurretBuild::applyOverkillDamage);                             // L14 浓缩过量伤害
            killLayers.add(EndGameTurretBuild::purgeExternalHealthPools);                        // L15 清外部血量容器
            killLayers.add(EndGameTurretBuild::killDirect);                                      // L16 再走一次击杀链
            killLayers.add((b, u) -> zzw.util.ReviveSeal.seal(u));                          // L17 打复活封印
            killLayers.add(EndGameTurretBuild::invokeForceHooks);                                // L18 调模组自带强制移除钩子
            killLayers.add(EndGameTurretBuild::killDirect);                                      // L19 封印与钩子后再击杀
            killLayers.add((b, u) -> u.dead = true);                                        // L20 死亡标记

            // ===== L21–L26: 静态台账层 =====
            killLayers.add((b, u) -> b.wipeStaticState(u.getClass(), u));                   // L21 单位类静态台账
            killLayers.add((b, u) -> b.wipeStaticState(u.type.getClass(), u));              // L22 单位类型类静态台账
            killLayers.add((b, u) -> b.wipeEnclosingStatic(u.getClass(), u));               // L23 单位的外部类
            killLayers.add((b, u) -> b.wipeEnclosingStatic(u.type.getClass(), u));          // L24 类型的外部类
            killLayers.add(EndGameTurretBuild::wipeContentStatic);                               // L25 全部内容类静态台账
            killLayers.add(EndGameTurretBuild::wipeControllerStatic);                            // L26 控制器类静态台账

            // ===== L27–L36: 实体组层 =====
            killLayers.add(EndGameTurretBuild::hardRemove);                                      // L27 硬摘除
            killLayers.add((b, u) -> b.removeFromGroup(Groups.unit, u));                    // L28 单位组
            killLayers.add((b, u) -> b.removeFromGroup(Groups.all, u));                     // L29 全实体组
            killLayers.add((b, u) -> b.removeFromGroup(Groups.draw, u));                    // L30 绘制组
            killLayers.add(EndGameTurretBuild::forceGroupInternals);                             // L31 强制清组内数组/索引
            killLayers.add(EndGameTurretBuild::removeOwnedBullets);                              // L32 清除遗留子弹
            killLayers.add(EndGameTurretBuild::removeFromAllGroups);                             // L33 反射遍历所有实体组
            killLayers.add(EndGameTurretBuild::scanAllGroup);                                    // L34 全组扫描
            killLayers.add(EndGameTurretBuild::scanUnitGroup);                                   // L35 单位组扫描
            killLayers.add(EndGameTurretBuild::scanDrawGroup);                                   // L36 绘制组扫描

            // ===== L37–L39: 复查层 =====
            killLayers.add((b, u) -> b.wipeStaticState(u.getClass().getSuperclass(), u));   // L37 父类静态台账
            killLayers.add((b, u) -> b.wipeEnclosingStatic(
                u.type == null ? null : u.type.getClass().getEnclosingClass(), u));         // L38 类型外部类(空值安全)
            killLayers.add(EndGameTurretBuild::scanAllGroup);                                    // L39 再扫一次全组

            // ===== L40–L49: 延迟兜底层 =====
            killLayers.add((b, u) -> b.scheduleClean(u, 0f));                               // L40 下一 tick
            killLayers.add((b, u) -> b.scheduleClean(u, 1f));                               // L41 1 tick
            killLayers.add((b, u) -> b.scheduleClean(u, 2f));                               // L42 2 tick
            killLayers.add((b, u) -> b.scheduleClean(u, 4f));                               // L43 4 tick
            killLayers.add((b, u) -> b.scheduleClean(u, 8f));                               // L44 8 tick
            killLayers.add((b, u) -> b.scheduleClean(u, 16f));                              // L45 16 tick
            killLayers.add((b, u) -> b.scheduleClean(u, 32f));                              // L46 32 tick
            killLayers.add((b, u) -> b.scheduleClean(u, 60f));                              // L47 1 秒
            killLayers.add((b, u) -> b.scheduleClean(u, 120f));                             // L48 2 秒
            killLayers.add((b, u) -> b.scheduleClean(u, 300f));                             // L49 5 秒

            // ===== L50–L53: 收尾层 =====
            killLayers.add(EndGameTurretBuild::registerSuppression);                             // L50 短期黑名单
            killLayers.add(EndGameTurretBuild::forceGroupInternals);                             // L51 再清组内核
            killLayers.add(EndGameTurretBuild::removeFromAllGroups);                             // L52 再扫全部实体组
            killLayers.add(EndGameTurretBuild::finalizeKill);                                    // L53 最终收尾
        }

        /** 单位是否仍然存在于实体组 / 仍标记为已加入。 */
        protected boolean unitGone(Unit u){
            if(u == null) return true;
            try{
                if(Groups.unit.getByID(u.id) == u) return false;
                if(Groups.all.getByID(u.id) == u) return false;
            }catch(Throwable ignored){
            }
            try{
                return !u.isAdded();
            }catch(Throwable ignored){
                return true;
            }
        }

        /** 扫描指定类的全部静态字段, 把以该单位 id / 实例为键的台账清零。 */
        protected void wipeStaticState(Class<?> clazz, Unit u){
            if(clazz == null || u == null) return;
            try{
                for(Field f : allFields(clazz)){
                    if(f.isSynthetic()) continue;
                    if(!java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;

                    // 静态血量标量 (例如全局 hp 计数器) 直接归零
                    if(f.getType().isPrimitive()){
                        String n = f.getName().toLowerCase(java.util.Locale.ROOT);
                        if((f.getType() == float.class || f.getType() == double.class
                            || f.getType() == int.class || f.getType() == long.class)
                            && healthName.matcher(n).matches() && !n.contains("max")){
                            setPrimitive(f, null, 0);
                        }
                        continue;
                    }

                    Object value = f.get(null);
                    if(value == null) continue;
                    // 静态数值数组可能是全局常量表, 不动
                    if(value.getClass().isArray()) continue;
                    zeroUnitEntries(value, u, false);
                }
            }catch(Throwable ignored){
            }
        }

        /** 扫描外部类 (匿名类/局部类的 enclosing class) 的静态台账。 */
        protected void wipeEnclosingStatic(Class<?> clazz, Unit u){
            if(clazz == null || u == null) return;
            try{
                wipeStaticState(clazz.getEnclosingClass(), u);
            }catch(Throwable ignored){
            }
        }

        /** 扫描全部内容类 (单位类型等) 的静态台账。 */
        protected void wipeContentStatic(Unit u){
            if(u == null) return;
            try{
                for(mindustry.type.UnitType type : Vars.content.units()){
                    if(type == null) continue;
                    wipeStaticState(type.getClass(), u);
                    wipeEnclosingStatic(type.getClass(), u);
                }
            }catch(Throwable ignored){
            }
        }

        /** 扫描控制器类的静态台账。 */
        protected void wipeControllerStatic(Unit u){
            if(u == null) return;
            try{
                UnitController c = u.controller();
                if(c != null) wipeStaticState(c.getClass(), u);
            }catch(Throwable ignored){
            }
        }

        /** 从单个实体组移除单位 (普通层)。 */
        protected void removeFromGroup(mindustry.entities.EntityGroup group, Unit u){
            if(group == null || u == null) return;
            try{
                group.remove(u);
            }catch(Throwable ignored){
            }
            try{
                group.removeByID(u.id);
            }catch(Throwable ignored){
            }
        }

        /** 从实体组移除单位, 并强制清理内部 array / map 中残留的引用。 */
        protected void forceGroupRemove(mindustry.entities.EntityGroup group, Unit u){
            if(group == null || u == null) return;
            removeFromGroup(group, u);

            // 组内 array (真正的迭代来源)
            try{
                Field arrayField = findField(group.getClass(), "array");
                if(arrayField != null){
                    Object arr = arrayField.get(group);
                    if(arr instanceof Seq){
                        Seq seq = (Seq)arr;
                        for(int i = seq.size - 1; i >= 0; i--){
                            Object e = seq.get(i);
                            if(e == u || (e instanceof Entityc && ((Entityc)e).id() == u.id)){
                                seq.remove(i);
                            }
                        }
                    }
                }
            }catch(Throwable ignored){
            }

            // 组内 id → 实体映射
            try{
                Field mapField = findField(group.getClass(), "map");
                if(mapField != null){
                    Object map = mapField.get(group);
                    if(map instanceof arc.struct.IntMap){
                        ((arc.struct.IntMap)map).remove(u.id);
                    }
                }
            }catch(Throwable ignored){
            }
        }

        /** 强制清理 unit / all / draw 三个核心组的内部引用。 */
        protected void forceGroupInternals(Unit u){
            forceGroupRemove(Groups.unit, u);
            forceGroupRemove(Groups.all, u);
            forceGroupRemove(Groups.draw, u);
        }

        /** 反射遍历 Groups 的全部 EntityGroup 字段并逐个移除。 */
        protected void removeFromAllGroups(Unit u){
            if(u == null) return;
            try{
                for(Field f : Groups.class.getFields()){
                    if(!java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                    if(!mindustry.entities.EntityGroup.class.isAssignableFrom(f.getType())) continue;
                    Object group = f.get(null);
                    if(group instanceof mindustry.entities.EntityGroup){
                        forceGroupRemove((mindustry.entities.EntityGroup)group, u);
                    }
                }
            }catch(Throwable ignored){
            }
        }

        /** 扫描 Groups.all, 按实例/id 摘除同 id 的残留实体。 */
        protected void scanAllGroup(Unit u){
            if(u == null) return;
            try{
                for(Entityc e : Groups.all.copy()){
                    if(e == null) continue;
                    boolean match;
                    try{
                        match = e == u || e.id() == u.id;
                    }catch(Throwable ignored){
                        match = e == u;
                    }
                    if(!match) continue;
                    try{
                        e.remove();
                    }catch(Throwable ignored){
                    }
                    if(e instanceof Unit){
                        forceGroupRemove(Groups.unit, (Unit)e);
                    }
                    forceGroupRemove(Groups.all, u);
                }
            }catch(Throwable ignored){
            }
        }

        /** 扫描 Groups.unit, 摘除同 id 的残留单位。 */
        protected void scanUnitGroup(Unit u){
            if(u == null) return;
            try{
                for(Unit e : Groups.unit.copy()){
                    if(e != null && (e == u || e.id == u.id)){
                        forceGroupRemove(Groups.unit, e);
                    }
                }
            }catch(Throwable ignored){
            }
        }

        /** 扫描 Groups.draw, 摘除同 id 的残留单位。 */
        protected void scanDrawGroup(Unit u){
            if(u == null) return;
            try{
                for(Drawc e : Groups.draw.copy()){
                    if(e instanceof Unit && (e == u || ((Unit)e).id == u.id)){
                        forceGroupRemove(Groups.draw, (Unit)e);
                    }
                }
            }catch(Throwable ignored){
            }
        }

        /** 清除该单位发射/持有的全部子弹。 */
        protected void removeOwnedBullets(Unit u){
            if(u == null) return;
            try{
                for(Bullet b : Groups.bullet.copy()){
                    if(b == null) continue;
                    if(b.owner == u || (b.owner != null && b.owner.id() == u.id)){
                        try{
                            b.remove();
                        }catch(Throwable ignored){
                        }
                    }
                }
            }catch(Throwable ignored){
            }
        }

        /** 在指定延迟后复查并再清理一次。 */
        protected void scheduleClean(Unit u, float delay){
            if(u == null) return;
            // 同一单位只排一次延迟任务, 避免多只眼睛/多座炮台重复排队
            if(scheduledClean.contains(u.id)) return;
            scheduledClean.add(u.id);
            arc.util.Time.run(300f, () -> scheduledClean.remove(u.id));

            arc.util.Time.run(delay, () -> {
                try{
                    deferredClean(u);
                }catch(Throwable ignored){
                }
            });
        }

        /** 延迟复查使用的简化清理: 不再次进入完整阶梯, 避免任务爆炸。 */
        protected void deferredClean(Unit u){
            if(u == null) return;
            try{
                annihilateStubbornUnit(u);
            }catch(Throwable ignored){
            }
        }

        /** 最终收尾: 死亡标记、硬摘除、清组、挂黑名单。 */
        protected void finalizeKill(Unit u){
            if(u == null) return;
            try{
                u.dead = true;
            }catch(Throwable ignored){
            }
            hardRemove(u);
            forceGroupInternals(u);
            registerSuppression(u);
        }

        // ================= 通用隐藏状态清除 =================

        /**
         * 沿目标单位的整条类继承链, 清除隐藏血量台账、映射表、数组与计数器。
         *
         * <p>只处理目标单位自身类链上的字段与它们直接持有的状态对象; 引擎侧
         * ({@code mindustry.*}) 的字段一律保留, 避免破坏实体组、坐标、队伍等运行状态。
         * 不包含任何模组名或单位名, 对任意单位一视同仁。</p>
         */
        protected void wipeHiddenState(Unit u){
            if(u == null) return;
            // 原版单位没有自定义字段, 直接跳过反射
            if(u.getClass().getName().startsWith("mindustry.")) return;
            try{
                java.util.IdentityHashMap<Object, Boolean> visited = new java.util.IdentityHashMap<>();
                wipeStateFields(u, u, 0, visited, true);
            }catch(Throwable ignored){
            }
        }

        /**
         * 递归清除状态字段。
         *
         * @param holder 当前持有者 (单位本身或其状态对象)
         * @param u      目标单位
         * @param depth  递归深度 (最多 2 层)
         * @param root   是否为类链根节点; 根节点才处理静态台账
         */
        protected void wipeStateFields(Object holder, Unit u, int depth,
                                       java.util.IdentityHashMap<Object, Boolean> visited, boolean root){
            if(holder == null || depth > 2 || visited.size() > 96
                || visited.put(holder, Boolean.TRUE) != null) return;

            for(Field f : allFields(holder.getClass())){
                try{
                    if(f.isSynthetic()) continue;

                    Class<?> decl = f.getDeclaringClass();
                    String declName = decl.getName();
                    // 引擎/框架/JDK 状态不碰, 只处理模组自定义类
                    if(declName.startsWith("mindustry.") || declName.startsWith("arc.")
                        || declName.startsWith("java.") || declName.startsWith("javax.")
                        || declName.startsWith("sun.") || declName.startsWith("jdk.")){
                        continue;
                    }

                    int mods = f.getModifiers();
                    boolean isStatic = java.lang.reflect.Modifier.isStatic(mods);
                    if(isStatic && !root) continue;

                    Class<?> type = f.getType();
                    String n = f.getName().toLowerCase(java.util.Locale.ROOT);
                    boolean healthish = healthName.matcher(n).matches() && !n.contains("max");
                    boolean stateish = healthish || stateName(n);

                    // 布尔: 只清死亡拒绝/复活/保护类开关
                    if(type == boolean.class){
                        if(stateish) f.setBoolean(holder, false);
                        continue;
                    }

                    // 自定义类里的数值字段: 计数器/隐藏血量/计时器一律归零
                    // (max 系列保持原值, 避免 maxHealth = 0 造成除零/NaN)
                    if(type.isPrimitive()){
                        if((!isStatic || healthish) && !n.contains("max")){
                            setPrimitive(f, holder, 0);
                        }
                        continue;
                    }

                    // 包装类型数值
                    if(Number.class.isAssignableFrom(type)){
                        if((!isStatic || healthish) && !n.contains("max")){
                            f.set(holder, zeroNumber(type));
                        }
                        continue;
                    }

                    // 原子计数器
                    Object atom = f.get(isStatic ? null : holder);
                    if(atom instanceof java.util.concurrent.atomic.AtomicInteger){
                        ((java.util.concurrent.atomic.AtomicInteger)atom).set(0);
                        continue;
                    }
                    if(atom instanceof java.util.concurrent.atomic.AtomicLong){
                        ((java.util.concurrent.atomic.AtomicLong)atom).set(0L);
                        continue;
                    }

                    Object value = atom;
                    if(value == null) continue;

                    // 数组: 数值数组清零, 对象数组摘掉目标单位。
                    // 静态数值数组可能是全模组共享的常量表, 不在这里清零。
                    if(value.getClass().isArray()){
                        Class<?> ct = value.getClass().getComponentType();
                        if((!isStatic || !ct.isPrimitive()) && !n.contains("max")
                            && zeroArray(value, u, healthish)){
                            continue;
                        }
                    }

                    // 容器: 清零/摘除与目标单位相关的条目
                    if(zeroUnitEntries(value, u, healthish && !isStatic)){
                        continue;
                    }

                    // 再深入一层: 自定义状态对象 (不按字段名猜, 只排除引擎/框架类型)
                    String valueName = value.getClass().getName();
                    if(depth < 2
                        && !(value instanceof Unit)
                        && !(value instanceof mindustry.type.UnitType)
                        && !(value instanceof Block)
                        && !(value instanceof BulletType)
                        && !(value instanceof arc.graphics.Color)
                        && !valueName.startsWith("mindustry.")
                        && !valueName.startsWith("arc.")
                        && !valueName.startsWith("java.")
                        && !valueName.startsWith("javax.")){
                        wipeStateFields(value, u, depth + 1, visited, false);
                    }
                }catch(Throwable ignored){
                }
            }
        }

        /** 名字里带状态/复活/血量语义的字段 (通用英文词, 不含任何模组或单位标识)。 */
        protected static boolean stateName(String n){
            return n.contains("health") || n.contains("hp") || n.contains("blood")
                || n.contains("life") || n.contains("vital") || n.contains("durab")
                || n.contains("hull") || n.contains("reviv") || n.contains("respawn")
                || n.contains("immortal") || n.contains("invinc") || n.contains("protect")
                || n.contains("erase") || n.contains("snap") || n.contains("watch")
                || n.contains("ledger") || n.contains("pool") || n.contains("counter")
                || n.contains("timer") || n.contains("frame") || n.contains("tick")
                || n.contains("data") || n.contains("state") || n.contains("attr")
                || n.contains("status") || n.contains("storage") || n.contains("holder")
                || n.contains("record") || n.contains("table") || n.contains("manager")
                || n.contains("body");
        }

        /** 把任意原始数值字段写成 0。 */
        protected static void setPrimitive(Field f, Object holder, double value){
            try{
                Class<?> t = f.getType();
                if(t == float.class) f.setFloat(holder, (float)value);
                else if(t == double.class) f.setDouble(holder, value);
                else if(t == int.class) f.setInt(holder, (int)value);
                else if(t == long.class) f.setLong(holder, (long)value);
                else if(t == short.class) f.setShort(holder, (short)value);
                else if(t == byte.class) f.setByte(holder, (byte)value);
                else if(t == char.class) f.setChar(holder, (char)value);
            }catch(Throwable ignored){
            }
        }

        /** 包装数值类型的 0 值。 */
        protected static Object zeroNumber(Class<?> type){
            if(type == Double.class) return 0d;
            if(type == Long.class) return 0L;
            if(type == Integer.class) return 0;
            if(type == Short.class) return (short)0;
            if(type == Byte.class) return (byte)0;
            if(type == Float.class) return 0f;
            return 0f;
        }

        /** 数值数组清零; 对象数组摘除目标单位及其持有者。 */
        protected boolean zeroArray(Object array, Unit u, boolean zeroAll){
            boolean changed = false;
            try{
                Class<?> ct = array.getClass().getComponentType();
                int len = java.lang.reflect.Array.getLength(array);
                if(ct.isPrimitive()){
                    if(ct == boolean.class){
                        if(zeroAll){
                            for(int i = 0; i < len; i++) java.lang.reflect.Array.setBoolean(array, i, false);
                            changed = true;
                        }
                    }else if(ct != char.class && ct != byte.class){
                        for(int i = 0; i < len; i++){
                            if(ct == float.class) java.lang.reflect.Array.setFloat(array, i, 0f);
                            else if(ct == double.class) java.lang.reflect.Array.setDouble(array, i, 0d);
                            else if(ct == int.class) java.lang.reflect.Array.setInt(array, i, 0);
                            else if(ct == long.class) java.lang.reflect.Array.setLong(array, i, 0L);
                            else if(ct == short.class) java.lang.reflect.Array.setShort(array, i, (short)0);
                        }
                        changed = len > 0;
                    }
                }else{
                    for(int i = len - 1; i >= 0; i--){
                        Object e = java.lang.reflect.Array.get(array, i);
                        if(e == u || holderUnit(e) == u){
                            java.lang.reflect.Array.set(array, i, null);
                            changed = true;
                        }
                    }
                }
            }catch(Throwable ignored){
            }
            return changed;
        }


        /**
         * 廉价击杀: 血量归零 → {@code kill()} → {@code destroy()} → {@code remove()},
         * 每一步都用引擎自带的幂等守卫。
         *
         * @return true 表示单位已经不在实体组里 (击杀完成)
         */
        protected boolean killDirect(Unit u){
            try{
                if(u.health > 0f) u.health = 0f;
            }catch(Throwable ignored){
            }

            try{
                if(!u.dead) u.kill();
            }catch(Throwable ignored){
            }

            if(u.isAdded()){
                try{
                    u.destroy();
                }catch(Throwable ignored){
                }
            }

            if(u.isAdded()){
                try{
                    u.remove();
                }catch(Throwable ignored){
                }
            }

            return !u.isAdded();
        }

        /**
         * 第三层: 反射拆解"打不死的单位"。
         *
         * <p>开销大, 只在 {@link #annihilateUnit} 的前两层全部失效时才会执行。
         * 全程不使用任何模组名或单位名, 只按类继承链与字段类型做通用清理。</p>
         */
        void annihilateStubbornUnit(Unit u){
            if(!u.isAdded() && u.dead) return;

            try{
                // 再次停控制器/武器, 并清除继承链上的隐藏状态
                // (第一层的击杀可能已被对方重新写回)
                stopUnit(u);
                wipeHiddenState(u);

                // 清除常见的防秒杀字段
                clearProtectionFields(u);

                // 注入过量伤害, 让仍然走伤害判定的单位直接越过血量
                applyOverkillDamage(u);

                // 血量归零 → 正常击杀链
                killDirect(u);

                // 穿透"把血量存在内部容器里"的实现, 再试一次击杀
                if(purgeExternalHealthPools(u)){
                    killDirect(u);
                }

                // 标记 dead 并直接从实体组摘除
                try{
                    u.dead = true;
                }catch(Throwable ignored){
                }
                hardRemove(u);
                forceGroupInternals(u);

                // 挂进短期黑名单: 外部逻辑若再次把它加回实体组,
                // 后续 tick 会重新清理并移除, 直到黑名单到期。
                registerSuppression(u);
            }catch(Throwable ignored){
            }
        }

        // ================= 模组侧血量容器穿透 =================

        /** 类 → 全部字段 (含父类与静态字段, 已 setAccessible) 缓存。 */
        private static final Map<Class<?>, Seq<Field>> allFieldCache = new ConcurrentHashMap<>();

        /** 血量相关字段名 (排除 max / time / recent / suppress 等非血量字段)。 */
        private static final java.util.regex.Pattern healthName =
            java.util.regex.Pattern.compile("^(health|hp|blood|life|vital|durab|hull|curhp|curhealth|realhealth|truehealth|nowhealth)[a-z0-9_]*$");

        protected static Seq<Field> allFields(Class<?> cls){
            return allFieldCache.computeIfAbsent(cls, c -> {
                Seq<Field> out = new Seq<>();
                for(Class<?> k = c; k != null && k != Object.class; k = k.getSuperclass()){
                    for(Field f : k.getDeclaredFields()){
                        try{
                            f.setAccessible(true);
                        }catch(Throwable ignored){
                            continue;
                        }
                        out.add(f);
                    }
                }
                return out;
            });
        }

        /**
         * ★ 穿透"模组内部哈希表血量": 扫描单位对象图, 把血量字段与血量容器清零。
         *
         * <p>只处理两类明确的血量来源, 避免误伤其它状态:</p>
         * <ol>
         *   <li>名字是血量语义的数值字段 (health/hp/blood/life/vital/durability…),
         *       不处理 max/time/recent 这类字段;</li>
         *   <li>以该单位 (或它的 id) 为键的容器 —— {@code Map / ObjectMap /
         *       ObjectFloatMap / IntMap / IntFloatMap}, 把对应数值清零或移除条目。</li>
         * </ol>
         *
         * <p>性能: 只在整条击杀链全部失效时才调用; 字段列表按类缓存,
         * 深度限制为 1 层、对象数量上限 64。</p>
         *
         * @return true 表示确实改写到了东西 (调用方应再试一次击杀)
         */
        protected boolean purgeExternalHealthPools(Unit u){
            if(u == null) return false;
            try{
                java.util.IdentityHashMap<Object, Boolean> visited = new java.util.IdentityHashMap<>();
                return purgeHealthIn(u, u, 0, visited);
            }catch(Throwable ignored){
                return false;
            }
        }

        protected boolean purgeHealthIn(Object holder, Unit u, int depth, java.util.IdentityHashMap<Object, Boolean> visited){
            if(holder == null || depth > 1 || visited.size() > 64 || visited.put(holder, Boolean.TRUE) != null) return false;

            boolean changed = false;
            for(Field f : allFields(holder.getClass())){
                try{
                    Class<?> type = f.getType();
                    String n = f.getName().toLowerCase(java.util.Locale.ROOT);
                    boolean healthish = healthName.matcher(n).matches() && !n.contains("max");

                    if(type == boolean.class){
                        if(healthish && f.getBoolean(holder)){
                            f.setBoolean(holder, false);
                            changed = true;
                        }
                        continue;
                    }

                    if(type == float.class || type == double.class || type == int.class || type == long.class){
                        if(healthish){
                            if(type == float.class) f.setFloat(holder, 0f);
                            else if(type == double.class) f.setDouble(holder, 0d);
                            else if(type == int.class) f.setInt(holder, 0);
                            else f.setLong(holder, 0L);
                            changed = true;
                        }
                        continue;
                    }

                    if(Number.class.isAssignableFrom(type)){
                        if(healthish && f.get(holder) != null){
                            Object zero = type == Double.class ? (Object)0d
                                : type == Long.class ? (Object)0L
                                : type == Integer.class ? (Object)0
                                : (Object)0f;
                            f.set(holder, zero);
                            changed = true;
                        }
                        continue;
                    }

                    Object value = f.get(holder);
                    if(value == null) continue;

                    // 容器: 只清与目标单位相关的条目; 字段名本身就是血量语义时清空全部数值
                    if(zeroUnitEntries(value, u, healthish)){
                        changed = true;
                        continue;
                    }

                    // 再深入一层: 只看血量/状态/数据/池/管理类字段, 限制开销
                    if(depth < 1 && !(value instanceof Unit) && !(value instanceof mindustry.type.UnitType)
                        && !(value instanceof Block) && !(value instanceof BulletType)
                        && (healthish || n.contains("data") || n.contains("state") || n.contains("attr")
                            || n.contains("status") || n.contains("pool") || n.contains("manager")
                            || n.contains("storage") || n.contains("holder") || n.contains("body"))){
                        changed |= purgeHealthIn(value, u, depth + 1, visited);
                    }
                }catch(Throwable ignored){
                }
            }
            return changed;
        }

        /** 把容器里与目标单位关联的数值清零 (支持常见容器类型)。 */
        protected boolean zeroUnitEntries(Object container, Unit u, boolean zeroAll){
            boolean changed = false;
            try{
                if(container instanceof java.util.Map){
                    java.util.Map.Entry<?, ?>[] entries = ((java.util.Map<?, ?>)container).entrySet().toArray(new java.util.Map.Entry[0]);
                    for(java.util.Map.Entry<?, ?> e : entries){
                        if((zeroAll || keyMatches(e.getKey(), u) || holderUnit(e.getKey()) == u)
                            && e.getValue() instanceof Number){
                            ((java.util.Map)container).put(e.getKey(), 0f);
                            changed = true;
                        }
                    }
                }else if(container instanceof arc.struct.ObjectMap){
                    arc.struct.ObjectMap map = (arc.struct.ObjectMap)container;
                    for(Object o : map){
                        arc.struct.ObjectMap.Entry entry = (arc.struct.ObjectMap.Entry)o;
                        if((zeroAll || keyMatches(entry.key, u) || holderUnit(entry.key) == u)
                            && entry.value instanceof Number){
                            entry.value = 0f;
                            changed = true;
                        }
                    }
                }else if(container instanceof arc.struct.ObjectFloatMap){
                    arc.struct.ObjectFloatMap map = (arc.struct.ObjectFloatMap)container;
                    if(zeroAll){
                        for(Object k : map.keys()){
                            map.put(k, 0f);
                            changed = true;
                        }
                    }else{
                        java.util.ArrayList<Object> keys = new java.util.ArrayList<>();
                        for(Object k : map.keys()) keys.add(k);
                        for(Object k : keys){
                            if(keyMatches(k, u) || holderUnit(k) == u){
                                map.put(k, 0f);
                                changed = true;
                            }
                        }
                    }
                }else if(container instanceof arc.struct.IntMap){
                    arc.struct.IntMap map = (arc.struct.IntMap)container;
                    if(map.containsKey(u.id)){
                        if(zeroAll) map.put(u.id, 0f);
                        else map.remove(u.id);
                        changed = true;
                    }
                }else if(container instanceof arc.struct.IntFloatMap){
                    arc.struct.IntFloatMap map = (arc.struct.IntFloatMap)container;
                    if(map.containsKey(u.id)){
                        map.put(u.id, 0f);
                        changed = true;
                    }
                }else if(container instanceof arc.struct.IntIntMap){
                    arc.struct.IntIntMap map = (arc.struct.IntIntMap)container;
                    if(map.containsKey(u.id)){
                        if(zeroAll) map.put(u.id, 0);
                        else map.remove(u.id);
                        changed = true;
                    }
                }else if(container instanceof arc.struct.LongMap){
                    arc.struct.LongMap map = (arc.struct.LongMap)container;
                    if(map.containsKey(u.id)){
                        if(zeroAll) map.put(u.id, 0f);
                        else map.remove(u.id);
                        changed = true;
                    }
                }else if(container instanceof arc.struct.IntSet){
                    if(((arc.struct.IntSet)container).contains(u.id)){
                        ((arc.struct.IntSet)container).remove(u.id);
                        changed = true;
                    }
                }else if(container instanceof arc.struct.IntSeq){
                    if(((arc.struct.IntSeq)container).removeValue(u.id)){
                        changed = true;
                    }
                }else if(container instanceof arc.struct.FloatSeq){
                    if(zeroAll){
                        ((arc.struct.FloatSeq)container).clear();
                        changed = true;
                    }
                }else if(container instanceof arc.struct.Seq){
                    arc.struct.Seq seq = (arc.struct.Seq)container;
                    for(int i = seq.size - 1; i >= 0; i--){
                        Object e = seq.get(i);
                        if(e == u || holderUnit(e) == u){
                            seq.remove(i);
                            changed = true;
                        }
                    }
                }else if(container instanceof arc.struct.ObjectSet){
                    java.util.ArrayList<Object> items = new java.util.ArrayList<>();
                    for(Object e : (arc.struct.ObjectSet)container) items.add(e);
                    for(Object e : items){
                        if(e == u || holderUnit(e) == u){
                            ((arc.struct.ObjectSet)container).remove(e);
                            changed = true;
                        }
                    }
                }else if(container instanceof java.util.Collection){
                    java.util.ArrayList<Object> items = new java.util.ArrayList<>((java.util.Collection)container);
                    for(Object e : items){
                        if(e == u || holderUnit(e) == u){
                            ((java.util.Collection)container).remove(e);
                            changed = true;
                        }
                    }
                }
            }catch(Throwable ignored){
            }
            return changed;
        }

        protected boolean keyMatches(Object key, Unit u){
            if(key == null) return false;
            if(key == u) return true;
            if(key instanceof Number){
                return ((Number)key).longValue() == u.id;
            }
            return String.valueOf(u.id).equals(String.valueOf(key));
        }

        // ================= 短期黑名单 =================

        /** 持续施压计时器: 每 8 帧检查一次黑名单。 */
        protected int suppressTime = timers++;

        /** 单位 id → 剩余压制帧数 (有数量上限)。 */
        protected final arc.struct.IntFloatMap suppressedIds = new arc.struct.IntFloatMap();

        /** 已排过延迟复查的单位 id, 防止重复排队。 */
        protected final arc.struct.IntSet scheduledClean = new arc.struct.IntSet();

        protected final IntSeq suppressScratch = new IntSeq();

        /** 轮转游标: 每轮检查 16 个, 保证 256 个名额都能被轮到。 */
        protected int suppressCursor = 0;

        protected static final int maxSuppressed = 256;
        protected static final float suppressFrames = 600f;

        protected void registerSuppression(Unit u){
            if(u == null) return;
            // 原版单位没有外部复活逻辑, 不占黑名单名额
            if(u.getClass().getName().startsWith("mindustry.")) return;
            if(suppressedIds.size >= maxSuppressed && !suppressedIds.containsKey(u.id)) return;
            suppressedIds.put(u.id, suppressFrames);
        }

        /**
         * 每 8 帧一次: 按 id 查找黑名单单位。
         *
         * <p>如果外部逻辑又把它加回实体组, 这里会重新停止控制器、清除状态并移除,
         * 同时把计时重置; 只要对方持续复活, 压制就不会过期。真正消失的单位会在
         * 600 帧后自动出表。</p>
         */
        protected void suppressTick(){
            if(suppressedIds.size == 0) return;

            suppressScratch.clear();
            IntSeq ids = suppressedIds.keys().toArray();
            for(int i = 0; i < ids.size && i < maxSuppressed; i++){
                suppressScratch.add(ids.get(i));
            }

            int total = suppressScratch.size;
            int limit = Math.min(total, 16);
            if(limit <= 0){
                suppressScratch.clear();
                return;
            }

            for(int k = 0; k < limit; k++){
                int index = (suppressCursor + k) % total;
                int id = suppressScratch.get(index);
                float left = suppressedIds.get(id);

                Unit u = null;
                try{
                    u = Groups.unit.getByID(id);
                }catch(Throwable ignored){
                }

                if(u == null || !u.isAdded()){
                    if(left <= 8f) suppressedIds.remove(id, 0f);
                    else suppressedIds.put(id, left - 8f);
                    continue;
                }

                // 又被加回来了: 重置计时, 走一次完整阶梯
                suppressedIds.put(id, suppressFrames);
                annihilateUnit(u);
            }
            suppressCursor = (suppressCursor + limit) % total;
            suppressScratch.clear();
        }

        /**
         * ★ 浓缩直击: 用一次压倒性的伤害把目标直接打穿。
         *
         * <p>先走单位自身的伤害管线 —— 这样它自己的减伤、护盾、死亡事件与自定义
         * 死亡逻辑都会正常触发; 再把血量一次性写到远低于 0 的位置, 覆盖
         * "伤害被单次上限 / 百分比减伤吃掉" 的实现。两步都只用<b>一击</b>的量,
         * 不分摊成多段小额写入 (分摊会被逐段的上限吃掉, 等于没打)。</p>
         */
        protected void concentratedStrike(Unit u){
            if(u == null) return;

            float max = 1f;
            try{
                max = Math.max(u.maxHealth(), 1f);
            }catch(Throwable ignored){
            }

            // 一击的伤害量: 先按最大血量的 1000 倍算, 再垫一个 10 亿的下限,
            // 并夹到有限值, 避免 Infinity/NaN 扩散到特效与统计。
            float amount;
            try{
                amount = (float)Math.min((double)max * 1000d + 1_000_000_000d, 1e30d);
            }catch(Throwable ignored){
                amount = 1_000_000_000f;
            }

            // 第一段: 走它自己的伤害管线 (触发减伤 / 护盾 / 死亡事件)
            try{
                u.damage(amount);
            }catch(Throwable ignored){
            }

            // 第二段: 一次性把血量写到负数, 兜住"伤害被拒收"的实现
            try{
                u.health = Math.min(u.health, 0f) - amount;
            }catch(Throwable ignored){
            }
        }

        /** 类 → 单位自带的强制移除/击杀钩子方法缓存。 */
        protected static final Map<Class<?>, Seq<java.lang.reflect.Method>> forceHookCache = new ConcurrentHashMap<>();

        /**
         * 调用单位自身公开的强制移除/击杀钩子。
         *
         * <p>部分模组重写了 {@code remove()/destroy()} 并拒绝死亡, 只认自己那套
         * "强制移除" 协议; 直接改实体组会让它变成"本体已不在引擎组里、却被外部
         * 每帧继续更新"的幽灵。这里只按方法命名约定 (以 {@code force} 开头且含
         * {@code remove/kill/erase/purge/despawn/delete}) 查找并调用,
         * 不涉及任何模组名或单位名。</p>
         */
        protected void invokeForceHooks(Unit u){
            if(u == null) return;

            Seq<java.lang.reflect.Method> hooks = forceHookCache.computeIfAbsent(u.getClass(), c -> {
                Seq<java.lang.reflect.Method> out = new Seq<>();
                for(java.lang.reflect.Method m : c.getMethods()){
                    if(m.getParameterCount() != 0) continue;
                    String decl = m.getDeclaringClass().getName();
                    if(decl.startsWith("mindustry.") || decl.startsWith("arc.")
                        || decl.startsWith("java.") || decl.startsWith("javax.")
                        || decl.startsWith("sun.") || decl.startsWith("jdk.")) continue;
                    String n = m.getName().toLowerCase(java.util.Locale.ROOT);
                    if(!n.startsWith("force")) continue;
                    if(!(n.contains("remove") || n.contains("kill") || n.contains("erase")
                        || n.contains("purge") || n.contains("despawn") || n.contains("delete"))) continue;
                    try{
                        m.setAccessible(true);
                        out.add(m);
                    }catch(Throwable ignored){
                    }
                }
                return out;
            });

            for(int i = 0; i < hooks.size; i++){
                try{
                    hooks.get(i).invoke(u);
                }catch(Throwable ignored){
                }
            }
        }

        /** 注入过量伤害 (浓缩为一次写入): 直接把血量压到远低于 0。 */
        protected void applyOverkillDamage(Unit u){
            try{
                float max = Math.max(u.maxHealth(), 1f);
                u.health = Math.min(u.health, 0f) - max * 10f - 1_000_000f;
            }catch(Throwable ignored){
            }
        }

        // ================= 幽灵单位巡检 =================

        /** 低频巡检计时器 (每 60 帧一次)。 */
        protected int ghostTime = timers++;

        /** 巡检抓取缓冲 (避免在 Groups.unit 迭代中直接移除)。 */
        protected final Seq<Unit> ghostScratch = new Seq<>();

        protected static final float ghostScanInterval = 60f;
        protected static final int maxGhostsPerScan = 8;

        /**
         * 低频巡检: 血量已空却仍在实体组里的敌方单位, 按"停控制器/清武器 →
         * 清隐藏状态 → 摘除"的同一流程清掉。
         */
        protected void ghostTick(){
            if(!timer(ghostTime, ghostScanInterval)) return;

            ghostScratch.clear();
            try{
                for(Unit u : Groups.unit){
                    if(u == null || !u.isAdded() || u.team == team) continue;
                    boolean empty;
                    try{
                        empty = u.health <= 0f || u.dead;
                    }catch(Throwable ignored){
                        empty = true;
                    }
                    if(!empty) continue;
                    ghostScratch.add(u);
                    if(ghostScratch.size >= maxGhostsPerScan) break;
                }
            }catch(Throwable ignored){
            }

            for(Unit u : ghostScratch){
                try{
                    annihilateUnit(u);
                }catch(Throwable ignored){
                }
            }
            ghostScratch.clear();
        }

        /** 空控制器: 不移动、不开火、不参与 AI。 */
        protected static final UnitController idleController = new UnitController(){
            @Override
            public void unit(Unit unit){
            }

            @Override
            public Unit unit(){
                return null;
            }
        };

        /**
         * 停掉单位的控制器与全部武器状态。
         *
         * <p>先把控制器换成空控制器, 再清空每个 WeaponMount 的装填、蓄力、热量、
         * 开火标记与当前弹体, 最后把速度归零。这样即使外部逻辑仍在 update 它,
         * 它也不会再瞄准、开火或移动。</p>
         */
        protected void stopUnit(Unit u){
            stopController(u);
            clearMounts(u);
            stopMotion(u);
        }

        /** 把控制器换成空控制器, 不再更新 AI。 */
        protected void stopController(Unit u){
            if(u == null) return;
            try{
                u.controller(idleController);
            }catch(Throwable ignored){
            }
        }

        /** 清空全部 WeaponMount 的装填、蓄力、热量、开火标记与当前弹体。 */
        protected void clearMounts(Unit u){
            if(u == null) return;
            try{
                if(u.mounts != null){
                    for(mindustry.entities.units.WeaponMount m : u.mounts){
                        if(m == null) continue;
                        m.reload = 0f;
                        m.heat = 0f;
                        m.charging = false;
                        m.charge = 0f;
                        m.warmup = 0f;
                        m.smoothReload = 0f;
                        m.shoot = false;
                        m.allowShootEffects = false;
                        m.target = null;
                        if(m.bullet != null){
                            try{
                                m.bullet.remove();
                            }catch(Throwable ignored){
                            }
                            m.bullet = null;
                        }
                    }
                }
            }catch(Throwable ignored){
            }
            try{
                u.isShooting = false;
            }catch(Throwable ignored){
            }
        }

        /** 速度归零, 停止位移。 */
        protected void stopMotion(Unit u){
            if(u == null) return;
            try{
                u.vel.setZero();
            }catch(Throwable ignored){
            }
        }

        /** 清除常见的防秒杀/死亡拒绝字段 (通用字段名, 不区分模组)。 */
        protected void clearProtectionFields(Unit u){
            Class<?> clazz = u.getClass();
            setUnitField(u, clazz, "lastHealth", 0f);
            setUnitField(u, clazz, "trueHealth", 0f);
            setUnitField(u, clazz, "immunity", 0f);
            setUnitField(u, clazz, "rogueDamageResist", 0f);
            setUnitField(u, clazz, "parryTime", 0f);
            setUnitField(u, clazz, "damageTaken", 0f);
            setUnitField(u, clazz, "invFrames", 0f);
            // trueMaxHealth 压到 1 而不是 0: 保持 health/maxHealth 比例可计算, 避免除零 NaN
            setUnitField(u, clazz, "trueMaxHealth", 1f);
        }

        /** 把单位身上指定名字的 float 字段设为给定值 (找不到/不可写时静默跳过)。 */
        protected void setUnitField(Unit u, Class<?> clazz, String name, float value){
            try{
                java.lang.reflect.Field f = findField(clazz, name);
                if(f != null && f.getType() == float.class) f.setFloat(u, value);
            }catch(Throwable ignored){
            }
        }

        /** 把单位身上指定名字的 boolean 字段设为给定值 (找不到/不可写时静默跳过)。 */
        protected void setUnitBoolField(Unit u, Class<?> clazz, String name, boolean value){
            try{
                java.lang.reflect.Field f = findField(clazz, name);
                if(f != null && f.getType() == boolean.class) f.setBoolean(u, value);
            }catch(Throwable ignored){
            }
        }

        /** 取出注册表元素所引用的单位 (元素本身就是单位, 或元素带有 unit 字段)。 */
        protected Object holderUnit(Object holder){
            if(holder == null) return null;
            if(holder instanceof Unit) return holder;
            try{
                java.lang.reflect.Field f = findField(holder.getClass(), "unit");
                return f == null ? null : f.get(holder);
            }catch(Throwable ignored){
                return null;
            }
        }

        /** 最终兜底: 直接从实体组里摘除单位。 */
        protected void hardRemove(Unit u){
            boolean wasAdded = false;
            try{
                wasAdded = u.isAdded();
            }catch(Throwable ignored){
            }

            try{
                setUnitBoolField(u, u.getClass(), "added", false);
                // 只有单位仍挂在世界里才需要扣队伍计数/通知控制器,
                // 已正常移除的单位再扣一次会让队伍人数变成负数。
                if(wasAdded){
                    try{
                        u.team.data().updateCount(u.type, -1);
                    }catch(Throwable ignored){
                    }
                    try{
                        UnitController c = u.controller();
                        if(c != null) c.removed(u);
                    }catch(Throwable ignored){
                    }
                }
            }catch(Throwable ignored){
            }

            try{
                Groups.unit.remove(u);
            }catch(Throwable ignored){
            }
            try{
                Groups.all.remove(u);
            }catch(Throwable ignored){
            }
            try{
                Groups.draw.remove((Drawc)u);
            }catch(Throwable ignored){
            }
        }

        /** 递归查找字段 (包括父类)。★ 结果按类缓存, 避免每次湮灭都做一遍类层级扫描。 */
        java.lang.reflect.Field findField(Class<?> clazz, String name){
            Map<String, Field> cache = fieldCache.computeIfAbsent(clazz, c -> new HashMap<>());
            if(cache.containsKey(name)) return cache.get(name);

            Field found = null;
            Class<?> cur = clazz;
            while(cur != null){
                try{
                    Field f = cur.getDeclaredField(name);
                    f.setAccessible(true);
                    found = f;
                    break;
                }catch(NoSuchFieldException e){
                    cur = cur.getSuperclass();
                }catch(Throwable ignored){
                    break;
                }
            }
            cache.put(name, found);
            return found;
        }

        // ================= 渲染 =================

        @Override
        public void draw() {
            float oz = Draw.z();

            // 底座
            Draw.rect(baseRegion, x, y);

            // 环的底层
            Draw.z(oz + 0.01f);
            Draw.rect(ringABottomRegion, x, y, ringProgress[0]);
            Draw.rect(ringBBottomRegion, x, y, ringProgress[1]);

            // 环体 (自旋)
            Draw.z(oz + 0.02f);
            Drawf.spinSprite(ringARegion, x, y, ringProgress[0]);
            Drawf.spinSprite(ringBRegion, x, y, ringProgress[1]);
            Drawf.spinSprite(ringCRegion, x, y, ringProgress[2]);

            Draw.blend(Blending.additive);

            // 底座灯光 (颜色 G/B 通道错相位闪烁)
            Draw.z(oz + 0.005f);
            Draw.color(1f, offsetSin(0f, 5f), offsetSin(90f, 5f), eyesAlpha);
            Draw.rect(bottomLightsRegion, x, y);
            Draw.color(1f, offsetSin(0f, 5f), offsetSin(90f, 5f), lightsAlpha * offsetSin(0f, 12f));
            Draw.rect(baseLightsRegion, x, y);

            // 眼睛与环灯光
            TextureRegion[] regions = {ringAEyesRegion, ringBEyesRegion, eyeMainRegion};
            TextureRegion[] regionsB = {ringALightsRegion, ringBLightsRegion, ringCLightsRegion};
            float[] trnsScl = {1f, 0.9f, 2f};

            for(int i = 0; i < 3; i++){
                int h = i + 1;

                Draw.z(oz + 0.015f);
                Draw.color(1f, offsetSin(10f * h, 5f), offsetSin(90f + (10f * h), 5f), eyesAlpha);
                Draw.rect(regions[i], x + (eyeOffset.x * trnsScl[i]), y + (eyeOffset.y * trnsScl[i]), ringProgress[i]);

                Draw.z(oz + 0.025f);
                Draw.color(1f, offsetSin(10f * h, 5f), offsetSin(90f + (10f * h), 5f), lightsAlpha * offsetSin(5f * h, 12f));
                Draw.rect(regionsB[i], x, y, ringProgress[i]);
            }

            Draw.blend();
            Draw.z(oz);

            // 慢速闪电 (节点式, 覆盖在炮台上方)
            Draw.blend(Blending.additive);
            for(int i = 0; i < lightnings.size; i++){
                lightnings.get(i).draw();
            }
            Draw.blend();

            Draw.reset();

            // ★ 电力连线常驻显示 (不再只在选中时绘制)
            drawPowerLinks();
        }
    }

    /**
     * PU132 Utils.offsetSin: 让 RGB 通道错相位闪烁 (带 0.5 基线)。
     *
     * <p>与 {@code offsetSinB} 一样先乘 {@link Mathf#radDeg} 再叠加 Time.time。</p>
     */
    private static float offsetSin(float offset, float scl){
        return Mathf.absin(Time.time + (offset * Mathf.radDeg), scl, 0.5f) + 0.5f;
    }
}
