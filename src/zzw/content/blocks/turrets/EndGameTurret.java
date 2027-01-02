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
import arc.util.io.Reads;
import arc.util.io.Writes;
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
import mindustry.graphics.Drawf;
import mindustry.graphics.Layer;
import mindustry.graphics.Pal;
import mindustry.world.blocks.defense.turrets.PowerTurret;
import mindustry.world.blocks.power.PowerGraph;
import mindustry.world.blocks.power.PowerNode;
import mindustry.world.Block;
import mindustry.world.meta.Stat;
import zzw.content.Z_Sounds;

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
 *   <li>{@code AntiCheat.annihilateEntity} → {@link zzw.util.PurgeService} 的统一击杀链
 *       (停控制器/武器、清隐藏血量与复活台账、硬摘除), 本类只保留短期黑名单与
 *       {@link #annihilateEntity} 委托入口;</li>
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

    // 湮灭/反射清理已抽取到 zzw.util.PurgeService;
    // 调试开关与压测统计也随实现迁移, 见 PurgeService.debugWipeStatics。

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
        zzw.content.ui.PowerPanel.turretStats(this);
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

            // ★ 幽灵单位巡检: 只在"通电 + 有弹药"时运行, 且只清理本炮台爆炸半径内的目标,
            //   避免无关区域的单位被全局扫描误清。
            if(canConsume()) ghostTick();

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
                if(trueEff > 0.0001f && (sweepCounter += delta()) >= 10f){
                    sweepCounter = 0f;
                    sweepAll();
                }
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

        // ================= 存档持久化: 短期压制名单 =================

        /**
         * ★ 压制名单随存档写入, 防止存档/读档后被压制的单位"回魂"。
         *
         * <p>通过 {@link #version()} 把本建筑存档版本从 0 提升到 1: 新存档写入名单,
         * 旧存档 (revision 0) 仍然按原格式读取, 不会因为多读字段导致后续建筑错位。</p>
         */
        @Override
        public byte version(){
            return 1;
        }

        @Override
        public void write(Writes write){
            super.write(write);

            IntSeq keys = suppressedIds.keys().toArray();
            int count = Math.max(0, Math.min(keys.size, maxSuppressed));
            write.i(count);
            for(int i = 0; i < count; i++){
                int id = keys.get(i);
                write.i(id);
                write.f(suppressedIds.get(id));
            }
        }

        @Override
        public void read(Reads read, byte revision){
            super.read(read, revision);

            suppressedIds.clear();
            suppressCursor = 0;
            // revision 0 = 旧存档, 没有压制名单字段
            if(revision < 1) return;

            int count = Math.max(0, Math.min(read.i(), maxSuppressed));
            for(int i = 0; i < count; i++){
                int id = read.i();
                float left = read.f();
                if(id != 0 && left > 0f){
                    suppressedIds.put(id, Math.min(left, suppressFrames));
                }
            }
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

        /** 全域清场计时器。 */
        protected float sweepCounter;

        /**
         * 全域清场: 直接遍历实体组, 抹除射程内所有敌对单位。
         * 不依赖索敌, 因此不可瞄准、无敌、隐形、蠕虫节段、自带复活的单位同样生效;
         * 走 purgeNow, 不受每 tick 预算限制。
         */
        void sweepAll(){
            if(!zzw.util.PurgeService.canMutate()) return;
            arc.struct.Seq<Unit> found = new arc.struct.Seq<>();
            Groups.unit.each(u -> {
                if(u != null && u.team != team && Mathf.within(x, y, u.x, u.y, range + u.hitSize)) found.add(u);
            });
            for(int i = 0; i < found.size; i++){
                Unit u = found.get(i);
                if(i < maxBurstVapourizes) SpecialFx.endgameVapourize.at(u.x, u.y, angleTo(u), new Object[]{this, u});
                if(i < maxBurstLasers) announceLaser(new Vec2(x, y), u, 1f);
                zzw.util.PurgeService.purgeNow(u, this::registerSuppression);
            }
            if(found.size > 0) Z_Sounds.endgameSmallShoot.at(x, y);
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

            // ★ 强化秒杀: 只要还活着也一并湮灭 (原版仅在致死时湮灭)
            if(!Vars.net.client()){
                if(t instanceof Unit u && u.isValid() && !u.dead()){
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

        void annihilateEntity(Entityc e){
            if(e == this) return;
            zzw.util.PurgeService.annihilateEntity(e, this::registerSuppression);
        }

        void annihilateBuilding(Building b){
            if(b == this) return;
            zzw.util.PurgeService.annihilateBuilding(b);
        }

        void annihilateUnit(Unit u){
            zzw.util.PurgeService.annihilateUnit(u, this::registerSuppression);
        }

        void annihilateStubbornUnit(Unit u){
            zzw.util.PurgeService.annihilateStubbornUnit(u, this::registerSuppression);
        }

        // ================= 短期黑名单 =================

        /** 持续施压计时器: 每 8 帧检查一次黑名单。 */
        protected int suppressTime = timers++;

        /** 单位 id → 剩余压制帧数 (有数量上限)。 */
        protected final arc.struct.IntFloatMap suppressedIds = new arc.struct.IntFloatMap();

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
            // 多人模式下只有服务端真正清理实体组/血量
            if(!zzw.util.PurgeService.canMutate()) return;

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

                // 又被加回来了: 重置计时, 持续压制
                suppressedIds.put(id, suppressFrames);

                zzw.util.PurgeService.stopUnit(u);
                zzw.util.PurgeService.wipeHiddenState(u);
                if(zzw.util.PurgeService.killDirect(u)) continue;
                zzw.util.PurgeSeal.seal(u);
                if(zzw.util.PurgeService.killDirect(u)) continue;
                zzw.util.PurgeService.annihilateStubbornUnit(u, this::registerSuppression);
            }
            suppressCursor = (suppressCursor + limit) % total;
            suppressScratch.clear();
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
         *
         * <p>★ 作用域: 只扫描本炮台爆炸半径 ({@link #blastRadius}) 内的敌方单位。
         * 旧实现扫描全图 Groups.unit, 会把远处其他模组用于特殊阶段 (例如 0 血但不死)
         * 的单位一并清掉, 与终局炮台的实际攻击范围无关。调用方已用
         * {@code canConsume()} 保证只有通电且有余弹时才运行。</p>
         */
        protected void ghostTick(){
            if(!timer(ghostTime, ghostScanInterval)) return;

            ghostScratch.clear();
            try{
                for(Unit u : Groups.unit){
                    if(u == null || !u.isAdded() || u.team == team) continue;
                    // 只清理本炮台爆炸范围内的目标, 避免全局副作用
                    if(u.dst2(this) > blastRadius * blastRadius) continue;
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
                zzw.util.PurgeService.cleanupGhost(u, this::registerSuppression);
            }
            ghostScratch.clear();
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
