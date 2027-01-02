package zzw.content.units.entities;

import zzw.content.units.ZEntityRegister;
import zzw.content.type.WorldUnitType;

import arc.Core;
import arc.Events;
import arc.math.Angles;
import arc.math.geom.Geometry;
import arc.math.geom.Point2;
import arc.math.geom.Rect;
import arc.math.geom.Vec2;
import arc.scene.ui.layout.Table;
import arc.struct.FloatSeq;
import arc.struct.IntMap;
import arc.struct.IntSeq;
import arc.struct.IntSet;
import arc.struct.ObjectIntMap;
import arc.struct.Seq;
import arc.util.Log;
import arc.util.Tmp;
import arc.util.Time;
import arc.util.io.Writes;
import arc.util.io.Reads;
import arc.math.Mathf;
import mindustry.Vars;
import mindustry.ai.UnitStance;
import mindustry.ai.types.CommandAI;
import mindustry.content.Blocks;
import mindustry.content.Fx;
import mindustry.core.World;
import mindustry.game.EventType;
import mindustry.game.EventType.BlockBuildBeginEvent;
import mindustry.game.EventType.BlockBuildEndEvent;
import mindustry.game.EventType.BuildRotateEvent;
import mindustry.game.EventType.UnitUnloadEvent;
import mindustry.game.Team;
import mindustry.game.Teams.TeamData;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustry.gen.UnitEntity;
import mindustry.io.SaveVersion;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.Tiles;
import mindustry.world.blocks.ConstructBlock;
import mindustry.world.blocks.ConstructBlock.ConstructBuild;
import mindustry.world.blocks.defense.turrets.BaseTurret.BaseTurretBuild;
import mindustry.world.blocks.defense.turrets.ReloadTurret.ReloadTurretBuild;
import mindustry.world.blocks.defense.turrets.Turret.TurretBuild;
import mindustry.world.blocks.payloads.PayloadBlock;
import mindustry.world.blocks.payloads.UnitPayload;
import mindustry.world.blocks.power.PowerNode.PowerNodeBuild;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;
import mindustry.entities.Units;
import zzw.content.blocks.units.TerraCore;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInput;
import java.io.DataOutput;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/**
 * 世界单位 Entity (PU132 unity.entities.comp.WorldComp 简化移植)
 *
 * 设计: extends UnitEntity, 直接继承 UnitEntity 的所有 Unit 接口默认行为
 * - 携带一个子世界 (unitWorld), 子世界中的建筑物跟随单位自由移动和旋转 (PU132 原版行为)
 * - setup(): 创建子世界 + 扫描迁移附近建筑物 (原样搬 WorldComp.setup())
 * - update(): 临时切换 Vars.world + 旋转坐标更新建筑物 (原样搬 WorldComp.update())
 * - 子世界网格偏移: 9x19 多出的一行一列放世界左方/最下方, 对齐偏左下的甲板贴图区域 (修复方块错位)
 * - 长方形碰撞箱 (hitbox 重写): 与平台同样大小, 悬停检测覆盖全平台 + 平台整体挡弹
 * - display 重写: 悬停信息委托给光标下的子世界建筑 (原版右下角信息面板显示建筑信息)
 *
 * 适配 v155.4 改动:
 * - 去掉 @EntityComponent / @Import / @MethodPriority 注解 (PU132 注解处理器依赖)
 * - classId() 重写: 返回 ZEntityRegister 注册的 id (参考 SegmentWormEntity)
 * - super.update() 先调用, 再执行子世界更新 (PU132 中 @MethodPriority(100) 保证晚于物理更新)
 * - TimeReflect: 反射替换 Time.runs 队列, 让建筑物 Time.run 进入单位自己的队列 (同 PU132 原版)
 *
 * 原 PU132 WorldComp 是 mixin 组件 (@EntityComponent), 通过注解处理器织入 UnitEntity;
 * 这里直接继承 UnitEntity, 字段和方法直接写在类里.
 */
public class WorldUnitEntity extends UnitEntity {

    // ===== 静态临时变量 (原 WorldComp 静态字段) =====
    final static Vec2 vec = new Vec2();
    final static Seq<Building> tmp = new Seq<>();
    final static Seq<Runnable> tmpr = new Seq<>();
    final static IntMap<IntSeq> tmpLinks = new IntMap<>(102);
    final static IntSet tmpAdded = new IntSet(102);

    // ===== 实例字段 (原 WorldComp transient 字段) =====
    /** TimeReflect 延迟队列 (建筑物 Time.run 进入此队列, 由 updateDelays 推进) */
    protected transient Seq<arc.util.Time.DelayRun> runs = new Seq<>();

    /** 子世界 (单位携带的独立世界) */
    public transient World unitWorld;
    /** 子世界中的建筑物列表 */
    public transient Seq<Building> buildings = new Seq<>(16);
    /** 子世界中的炮台列表 (用于玩家控制时同步射击) */
    public transient Seq<TurretBuild> turrets = new Seq<>();
    /** 建筑物位置缓存 (update 前保存原始位置, update 后恢复) */
    public transient FloatSeq positions = new FloatSeq();

    /** 交互系统计时 (见 {@link TerraSystems}) */
    transient float slowTimer, fxTimer;
    /** 甲板纳米修复计时 */
    protected transient float repairTimer;

    /** 工厂方法 (UnitType.constructor 用) */
    public static WorldUnitEntity create() {
        return new WorldUnitEntity();
    }

    
    /** 子世界建筑 id 集合 (悬停/渲染归属过滤用, O(1) 查询) */
    protected transient IntSet buildingIds = new IntSet(16);
    /** 子世界平台尺寸 (世界像素, createWorld 时计算; 长方形碰撞箱用) */
    protected transient float platW, platH;
    /** 子世界网格偏移 (0=居中; TerraCore 2x2 吸收后落子世界正中心, 大地核心居中) */
    protected transient float gridOffX = 0f, gridOffY = 0f;
    /** 主大地核心 (召唤本单位的 TerraCore, 被吸收进子世界; 不可拆除, 子世界唯一) */
    public transient Building mainCore;
    /** 建造模式: 点击主核心按钮激活, 激活后才能对子世界建造/拆除 (边缘虚线框提示) */
    public transient boolean buildMode = false;

    // ===== 平台单位系统 (甲板上的陆军, 随平台移动/旋转, 走出平台掉回主地图) =====

    /** 平台携带的单位 (陆军; 空军自由飞不携带, 海军不存在于平台) */
    public transient Seq<Unit> subUnits = new Seq<>(8);
    /** 上帧位姿 (携带单位刚体跟随的位移差/旋转差来源, update() 开头捕获) */
    protected transient float lastCarryX, lastCarryY, lastCarryRot;

    /** 曾走出平台掉回主地图的单位 id —— 禁止再次登上任何子世界平台 (会话级 + 存档 v4 持久化) */
    static final IntSet fallOffBanned = new IntSet();
    /** 坐标换算缓冲 (携带/包含判定专用, 与 update() 复用的 vec 隔离) */
    static final Vec2 carryVec = new Vec2();

    /** 当前正被子世界单位更新的主世界 (供子世界内建筑查询主世界地形, 如海军找水域生成; 无子世界更新时为 null) */
    public static World mainWorld = null;

    /**
     * Vars.world 交换深度 (0 = 当前就是主世界).
     * <p>每次 {@link #pushWorld} 进入子世界 +1, {@link #popWorld} 离开 -1。
     * 只要计数不为 0, 就说明有交换尚未恢复 —— 这是定位"大地乱窜"的关键:
     * 若某帧交换后因异常/中断未恢复, Vars.world 会永久停在 64x144 的子世界上,
     * 之后一切依赖全局 Vars.world 的查询 (子世界内建筑的 world.tile/build、
     * 悬停、边界钳制的 Vars.world.unitWidth/Height 等) 全部错位。</p>
     */
    protected static int worldSwapDepth = 0;
    /** 首次进入子世界时保存的真主世界引用 (供 {@link #popWorld} / {@link #healWorldLeak} 恢复) */
    protected static World worldSwapSaved = null;
    /** 记录保存真主世界时所处的游戏状态; 换图/换存档后 Vars.state 改变, 借此判定保存的主世界是否已过期 */
    protected static mindustry.core.GameState worldSwapState = null;
    /** healWorldLeak 日志打印次数上限 (防止每帧刷屏) */
    protected static int leakLogs = 0;

    /**
     * 切入子世界: 记录真主世界并设置 {@link #mainWorld}, 深度 +1.
     * <p>无 try/finally 的调用点也能被 {@link #healWorldLeak} 兜底 —— 因为真主世界被存在
     * 静态字段里, 即使恢复语句被跳过, 下一帧也能取回。</p>
     */
    public static void pushWorld(World w) {
        if (worldSwapDepth == 0) {
            worldSwapSaved = Vars.world;
            worldSwapState = Vars.state;
            mainWorld = worldSwapSaved;
        }
        worldSwapDepth++;
        Vars.world = w;
    }

    /** 离开子世界: 深度 -1, 归零时恢复真主世界并清空 {@link #mainWorld}. */
    public static void popWorld() {
        if (worldSwapDepth > 0) worldSwapDepth--;
        if (worldSwapDepth == 0) {
            if (worldSwapSaved != null) Vars.world = worldSwapSaved;
            mainWorld = null;
            worldSwapSaved = null;
            worldSwapState = null;
        }
    }

    /**
     * 自愈: 检测到 Vars.world 仍停留在某次未恢复的交换中时, 纠正回真主世界.
     * <p>必须在 {@link #update()} 的 super.update() 之前调用 —— 这样本体的移动、
     * 地形碰撞 (EntityCollisions 使用全局 Vars.world) 与边界钳制永远按主世界计算,
     * 不会再被子世界语境推出。</p>
     * <p>若保存的主世界来自另一张地图/存档 (Vars.state 已变), 说明泄漏跨了读档,
     * 此时不能把 Vars.world 指回旧世界, 只清空计数让其随新地图自然生效。</p>
     */
    public static void healWorldLeak() {
        if (worldSwapDepth != 0) {
            worldSwapDepth = 0;
            if (worldSwapSaved != null && worldSwapState == Vars.state) {
                Vars.world = worldSwapSaved;
            }
            mainWorld = null;
            worldSwapSaved = null;
            worldSwapState = null;
            if (leakLogs < 3) {
                leakLogs++;
                Log.err("[WorldUnit] 检测到 Vars.world 交换未恢复 (泄漏), 已自动纠正回主世界");
            }
        }
    }

    /** 子世界平台宽 (世界像素, 渲染虚线框用) */
    public float platW() {
        return platW;
    }

    /** 子世界平台高 (世界像素, 渲染虚线框用) */
    public float platH() {
        return platH;
    }

    /** 返回注册的 classId (绕过 v155.4 的 checkEntityMapping 检查) */
    @Override
    public int classId() {
        return ZEntityRegister.classId(WorldUnitEntity.class);
    }

    /**
     * 建造能力判定 (物品栏明暗 + 建造输入开关的总闸).
     *
     * <p>原版链路: {@code PlacementFragment} 按钮颜色 = 核心资源够 && {@code player.isBuilder()};
     * 而 {@code Player.isBuilder()} 直接返回 {@code unit.canBuild()}, 基类实现要求
     * {@code type.buildSpeed > 0} —— terra 的 buildSpeed=0 (不能在主世界自行施工),
     * 因此默认全灰. 这里覆写为"附生本单位 && 建造模式激活"才放行:
     * 开启建造模式后物品栏方块按主世界核心资源正常变亮/变暗,
     * 主世界的实际放置屏蔽由 {@code sweepPlans()} 清扫计划兜底.</p>
     */
    @Override
    public boolean canBuild() {
        // ★ 联机保护: 专用服务器上 Vars.player 为 null (本地玩家不存在),
        //   而服务端处理玩家状态包时 NetServer 会调用 player.isBuilder() → unit.canBuild(),
        //   这里不判空就会在每个状态包上抛 NPE (附生大地单位时必现)。
        //   服务端不负责子世界建造 (子世界由客户端本地推进), 返回 false 即可。
        return buildMode && Vars.player != null && Vars.player.unit() == this;
    }

    // ===== update() (原 WorldComp.update, 去掉 @MethodPriority, 保留 TimeReflect) =====

    @Override
    public void update() {
        // ★ 自愈兜底: 若上一帧某次 Vars.world 交换因异常/中断未恢复, 这里先纠正回主世界。
        //   必须在 super.update() 之前执行 —— super.update() 内部的移动积分会调用
        //   EntityCollisions.move(用全局 Vars.world 逐像素检测地形实心), 末尾还有 bounded
        //   边界钳制(用 Vars.world.unitWidth/Height); 若此时 Vars.world 仍是 8x18 子世界,
        //   本体中心周围全是越界 tile → 每帧被推出 → 单向永久乱窜。
        healWorldLeak();

        // ★ 捕获本帧移动前的位姿 (平台携带单位的刚体跟随差值来源)
        lastCarryX = x;
        lastCarryY = y;
        lastCarryRot = rotation;

        // ★ 建造模式下清空 vanilla 输入的拆除计划: DesktopInput 右键框选会 addBuild(断拆计划)
        //   进 plans, BuilderComp.updateBuild(在 super.update() 内) 会拿着它们拆主世界方块,
        //   进而影响本体/让甲板单位误判出界被 pulverize 掉落。sweepPlans 跑在 Trigger.update,
        //   清不到这些更晚到达的计划, 这里在 super.update() 前再清一次。
        if (buildMode) plans.clear();

        // ★ 先执行正常的 Unit 更新 (移动/物理/武器等), 对应 PU132 中 @MethodPriority(100) 晚于默认优先级
        super.update();

        // 子世界未初始化时跳过 (setup() 尚未调用)
        if (unitWorld == null) return;

        // 正常更新: 子世界中的建筑物跟随单位移动和旋转 (平台可自由移动和旋转,
        // 放置预览通过连续坐标映射吸附到子世界自己的网格)
        float cx = subCX(), cy = subCY();
        float r = rotation - 90f;
        positions.clear();

        // ★ TimeReflect: 把 Time.runs 替换为单位自己的队列, 建筑物 Time.run 进入单位队列而非主世界
        TimeReflect.swapRuns(runs);
        // ★ 捕获建筑更新前的速度: 子世界建筑 update 期间 PayloadBlock.pushOutput 会对悬停且
        //   同 legStep 分组的 terra 施加 vel (每出厂一个单位就把大地推一点), 这里记下, finally 后回退
        float velOldX = vel.x, velOldY = vel.y;

        // ★ 切入子世界: pushWorld 把真主世界存进静态字段并设置 mainWorld, 并计数 +1
        pushWorld(unitWorld);

        try {
            if (isPlayer()) {
                for (TurretBuild t : turrets) {
                    t.logicControlTime = 5f;
                    // ★ 建造模式下不再因建造点击开火 (原版语义: isPlacing 时 canShoot()=false,
                    //   玩家的点击全部视为建造意图; 否则平台上每次点击都会触发 player.shooting
                    //   → 炮台"自动攻击")。炮台仍跟随玩家瞄准转动; 非建造模式照常跟随开火
                    t.logicShooting = buildMode ? false : isShooting();
                    t.targetPos.set(aimX(), aimY());
                }
            }

            TerraSystems.focusFire(this);

            for (int i = 0; i < buildings.size; i++) {
                Building b = buildings.get(i);
                positions.add(b.x, b.y);

                if (b instanceof BaseTurretBuild) {
                    BaseTurretBuild t = (BaseTurretBuild) b;
                    t.rotation += r;
                }

                vec.set(b.x - cx, b.y - cy).rotate(r).add(this);

                b.set(vec);
                b.update();
            }

            // ★ TimeReflect: 推进单位队列中的延迟任务 (建筑物 Time.run 到期执行)
            TimeReflect.updateDelays(runs);

            for (int i = 0; i < buildings.size; i++) {
                Building b = buildings.get(i);
                b.x = positions.get(i * 2);
                b.y = positions.get(i * 2 + 1);

                if (b instanceof BaseTurretBuild) {
                    BaseTurretBuild t = (BaseTurretBuild) b;
                    t.rotation -= r;
                }
            }

            // ★ 子世界建造推进: Terra 自当 builder, 推进 ConstructBlock 脚手架进度并扣主世界核心资源;
            //   完成的脚手架被 constructFinish 替换为新建筑 → 在此注册进 buildings 列表
            // (放在 positions 恢复循环之后: 本方法会增删 buildings 列表, 先恢复旧建筑坐标再处理)
            tickConstructions();

            // ★ 去掉子世界炮台的红温动画 (heat 是 TurretBuild 的开火热度,
            //   渲染为炮管上的红色 additive 发光; 每帧清零后不再显示,
            //   射击/索敌/装填等其他行为不受影响)
            for (int i = 0; i < turrets.size; i++) {
                turrets.get(i).heat = 0f;
            }
        } finally {
            // ★ 无论子世界内是否抛异常 (如某建筑 update 出错), 都务必退出子世界并恢复 Time.runs,
            //   否则 Vars.world 会永久遗留为 8x18 子世界 → 下一帧 super.update() 把本体推走 (乱窜)
            popWorld();
            TimeReflect.resetRuns();
        }

        // 纳米修复: 每秒修复甲板建筑 2% 与本体 60 点耐久
        if (!Vars.net.client() && (repairTimer += arc.util.Time.delta) >= 60f) {
            repairTimer = 0f;
            if (damaged()) heal(60f);
            for (int i = 0; i < buildings.size; i++) {
                Building b = buildings.get(i);
                if (b.dead || !b.damaged()) continue;
                b.heal(b.maxHealth * 0.02f);
                if (!Vars.headless) {
                    mindustry.content.Fx.healBlockFull.at(
                        x + arc.math.Angles.trnsx(rotation - 90f, b.x - subCX(), b.y - subCY()),
                        y + arc.math.Angles.trnsy(rotation - 90f, b.x - subCX(), b.y - subCY()),
                        b.block.size, mindustry.graphics.Pal.heal, b.block);
                }
            }
        }

        // ★ 回退出厂挤动速度: 抵消建筑 update 期间 PushOutput 加给 terra 的速度
        vel.set(velOldX, velOldY);

        // ===== 平台单位系统 (必须在主世界上下文执行) =====

        // ★ 接管 payload 出口弹射: 子世界上下文里地面单位永远过不了 UnitPayload.dump
        //   的 solidity/重叠检查 (详见 ejectStuckPayloads), 这里在主世界替它完成投放
        ejectStuckPayloads();

        // 与友军 / 炮台 / 地形的交互与尾迹特效
        TerraSystems.update(this);

        // ★ 平台携带: 延迟到帧末执行 (Core.app.post), 保证在携带单位自身 AI 更新之后再
        //   叠加朝向/位置 —— 否则单位 AI 的 faceTarget/faceMovement 会把 u.rotation 覆盖回
        //   固定朝向 (甲板单位面向不随大地旋转, 看起来像"方向反了/原地打转")
        Core.app.post(this::updateSubUnits);
    }

    // ===== 平台单位系统 (甲板上的陆军) =====

    /**
     * 主世界坐标是否落在平台范围 (子世界平台矩形, 严格边界无半格容差).
     * <p>用于携带单位的登船/掉落判定 —— 单位中心走出平台矩形即视为掉落。</p>
     */
    public boolean containsWorldPoint(float wx, float wy) {
        if (unitWorld == null || platW <= 0f) return false;
        carryVec.set(wx - x, wy - y).rotate(-(rotation - 90f)).add(subCX(), subCY());
        return carryVec.x >= 0f && carryVec.x < platW && carryVec.y >= 0f && carryVec.y < platH;
    }

    /**
     * 把单位主世界坐标钳制到平台矩形内部 (留出半个碰撞箱的安全边距).
     * <p>用于修正"出厂方向贴平台边缘": 陆地单位出口投影落点会跑到平台矩形之外,
     * 导致 <code>containsWorldPoint</code> 判定失败 → 单位未被收编而直接掉到主世界。
     * 这里把落点拉回平台内部, 保证出生后仍在大地上被携带。</p>
     */
    protected void clampIntoPlatform(Unit u) {
        if (unitWorld == null || platW <= 0f || platH <= 0f) return;
        float m = u.hitSize / 2f + 2f;
        // 主世界 → 平台本地坐标
        carryVec.set(u.x - x, u.y - y).rotate(-(rotation - 90f)).add(subCX(), subCY());
        float lx = Mathf.clamp(carryVec.x, m, platW - m);
        float ly = Mathf.clamp(carryVec.y, m, platH - m);
        // 平台本地 → 主世界坐标
        carryVec.set(lx - subCX(), ly - subCY()).rotate(rotation - 90f).add(x, y);
        u.set(carryVec.x, carryVec.y);
    }

    /**
     * 接管子世界 payload 块的出口弹射 (修复平台上工厂"生产了单位却永远出不来"的问题).
     *
     * <p>根因: 子世界建筑 update 期间 Vars.world = 8x18 子世界 (建筑逻辑依赖它查
     * world.build/tile), 此时 {@code UnitPayload.dump()} 的两个主世界检查必然失败:
     * <ul>
     *   <li>solidity 检查: 用主世界平台坐标查 {@code Vars.world.tile()} → 越界 →
     *       视为实心 → 地面/海军单位永远弹不出去 (卡在出口处阻塞工厂);</li>
     *   <li>重叠检查: terra 本体 isGrounded 且与产物同 allowLegStep 分组 → 恒计 1 个重叠。</li>
     * </ul>
     * 空军单位两检查都跳过, 原本就能正常出厂 (dump 成功后工厂自行清空 payload, 本方法跳过)。</p>
     *
     * <p>接管条件: payload 的 payVector 已到达出口位置 (即工厂自身的 moveOutPayload
     * 动画走完、只剩 dump 检查卡住) —— 加工中/运输中的 payload 不受影响,
     * 重构工厂加工期间 payload 在中心位置, 不会被误弹射。</p>
     */
    protected void ejectStuckPayloads() {
        for (int i = 0; i < buildings.size; i++) {
            Building b = buildings.get(i);
            if (!(b instanceof PayloadBlock.PayloadBlockBuild pb)) continue;
            if (!(pb.payload instanceof UnitPayload up)) continue;
            Unit u = up.unit;
            if (u == null || u.type == null) {
                pb.payload = null;
                continue;
            }

            // 只接管"已到达出口"的 payload (payVector 距出口 < 0.5px 视为到位)
            float exitDst = pb.block.size * Vars.tilesize / 2f;
            float ex = Angles.trnsx(pb.rotdeg(), exitDst), ey = Angles.trnsy(pb.rotdeg(), exitDst);
            if (!pb.payVector.within(ex, ey, 0.5f)) continue;

            // ★ 出口前方若存在能接收该 payload 的升级工厂 (重构器/其他 payload 方块),
            //   则不要接管弹出 —— 让子世界内 moveOutPayload→movePayload 自然把单位
            //   传送进去完成升级。否则本方法的 0.5px 接管容差比 moveOutPayload 的
            //   0.001px 更早触发, 会抢在升级之前把单位直接弹到甲板/水域 (无法升级)。
            int ntrns = pb.block.size / 2 + 1;
            Building front = unitWorld.build(
                pb.tile.x + Geometry.d4(pb.rotation).x * ntrns,
                pb.tile.y + Geometry.d4(pb.rotation).y * ntrns
            );
            if (front != null && front.acceptPayload(pb, up)) {
                continue;
            }

            if (u.type.naval) {
                // ★ 海军: 只有当大地下方主世界是水域时才能投放, 否则停在工厂等待
                //   (u.x/u.y 是最后一次 updatePayload 投影出的主世界坐标)
                Tile t = Vars.world.tileWorld(u.x, u.y);
                if (t == null || t.solid() || !t.floor().isLiquid) {
                    continue; // 非水域: 留在工厂, 待平台移到水域上方再放
                }
                // 挪到水域格子中心, 海军必须立在水上
                u.set(t.worldx(), t.worldy());
            }

            // 单位上限检查 (与原版 dump 一致): 上限满时留在厂里等待
            if (!Units.canCreate(u.team, u.type)) continue;

            // ★ 陆地单位: 出口若贴平台边缘 (出厂方向朝外), 投影落点会跑到平台外 →
            //   未被收编、直接掉到主世界; 钳制到平台内部安全范围, 保证出生在大地上
            if (!u.type.naval) {
                clampIntoPlatform(u);
            }

            // 自定义投放 (复刻 UnitPayload.dump 的末段, 跳过平台语境下必然失败的
            // solidity/重叠检查 —— 甲板上允许单位重叠, 出口地面即平台)
            u.vel.add(Mathf.range(0.5f), Mathf.range(0.5f));
            u.add();
            u.unloaded();
            arc.Events.fire(new UnitUnloadEvent(u));
            Units.notifyUnitSpawn(u);
            pb.payload = null;
        }
    }

    /**
     * 平台携带单位更新 (主世界上下文, update() 末尾调用):
     * <ol>
     *   <li><b>刚体跟随</b>: 单位位置绕旧中心旋转 drot 再平移 (dx, dy) ——
     *       与子世界建筑的跟随变换完全一致, 平台移动/旋转时甲板单位像站在
     *       空中平台上一样整体搬运; 单位朝向同步加 drot。</li>
     *   <li><b>出界掉落</b>: 单位中心走出平台矩形 → 从携带列表移除 + 加入禁登名单
     *       (禁止重新登上任何子世界平台), 单位掉回主地图照常行动。</li>
     *   <li><b>起飞放行</b>: 有明确起飞意图 ({@link #deckBoostIntent}: 玩家按住 boost /
     *       AI 开启 boost 姿态) 的期间不做刚体跟随, 单位在甲板上方自由飞;
     *       飞出平台矩形直接解除携带 (不算掉落、不进禁登名单), 取消飞行后落回甲板仍可再次被携带。</li>
     *   <li><b>注册登船</b>: 扫描主地图单位, 位于平台矩形内、已落地的地面非海军单位
     *       自动登船 (覆盖工厂出厂/沙盒生成/读档恢复等所有来源);
     *       仍在空中的单位不接纳 (避免飞越甲板时被拖住), 禁登名单中的单位不接纳。</li>
     * </ol>
     */
    protected void updateSubUnits() {
        float dx = x - lastCarryX, dy = y - lastCarryY, drot = rotation - lastCarryRot;

        // 1) 携带跟随 + 出界掉落 (倒序遍历, 边遍历边删)
        for (int i = subUnits.size - 1; i >= 0; i--) {
            Unit u = subUnits.get(i);
            if (!u.isAdded() || u.dead) {
                subUnits.remove(i);
                continue;
            }

            // ★ 起飞放行: 真实低空飞行期间单位在空中, 既不做刚体跟随 (否则会被平台拖着走),
            //   也不按矩形判掉落; 飞出平台范围只解除携带, 不进禁登名单 (取消飞行后可再飞回来登船)
            if (deckBoostIntent(u)) {
                if (!containsWorldPoint(u.x, u.y)) {
                    subUnits.remove(i);
                }
                continue;
            }

            // ★ 只在平台发生移动/旋转的帧做刚体跟随 (绕旧中心旋转 drot 再平移 dx,dy),
            //   与子世界建筑跟随变换一致; 平台静止时跳过 → 单位可在甲板上自由移动/攻击
            if (dx != 0f || dy != 0f || drot != 0f) {
                float relx = u.x - lastCarryX, rely = u.y - lastCarryY;
                if (drot != 0f) {
                    carryVec.set(relx, rely).rotate(drot);
                    relx = carryVec.x;
                    rely = carryVec.y;
                    // ★ 增量式随平台旋转: 保证跟随转过 drot, 又不锁定绝对朝向,
                    //   单位自身 AI 仍能瞄准目标攻击 (修复"锁朝向导致不能攻击")
                    u.rotation += drot;
                }
                u.set(lastCarryX + relx + dx, lastCarryY + rely + dy);
                // ★ 仅在平台刚传送完时清残余速度, 防止 EntityCollisions 顺地形实心块把单位
                //   推离刚设好的位置; 平台静止时不清 → 单位自身移动速度正常 (修复"不能移动")
                u.vel.set(0f, 0f);
            }

            if (!containsWorldPoint(u.x, u.y)) {
                // 走出子世界 → 掉回主地图, 禁止重新登船
                subUnits.remove(i);
                fallOffBanned.add(u.id);
                if (fallOffBanned.size > 4096) fallOffBanned.clear(); // 防无限增长 (id 不复用)
                Fx.pulverize.at(u.x, u.y, u.hitSize / 8f);
                continue;
            }
        }

        // 2) 注册登船 (工厂出厂的陆军在 ejectStuckPayloads 后已在 Groups 中,
        //    这里按位置自动收编; 倒序遍历删除后此列表无残留死单位)
        for (Unit u : Groups.unit) {
            if (u == this || u.dead || u.type == null) continue;
            // ★ 其他大地单位不收编: 平台携带平台会把对方位置/朝向每帧强制覆盖,
            //   被携带者一旦被玩家附身就完全无法操控
            if (u instanceof WorldUnitEntity) continue;
            // ★ 跳过纯空中单位与海军
            if (u.type.flying || u.type.naval) continue;
            if (subUnits.contains(u)) continue;
            // ★ 仍在空中的单位不登船: 低空飞行掠过甲板上方时保持自由 (不被平台拖拽),
            //   只有取消飞行、高度落回地面后才会被收编 —— 即"飞回来落下就回到子世界"
            if (u.isFlying()) continue;
            if (fallOffBanned.contains(u.id)) continue;
            if (!containsWorldPoint(u.x, u.y)) continue;
            subUnits.add(u);
        }
    }

    /**
     * ★ 碰撞隔离: terra 不参与单位物理碰撞 (PhysicsProcess 对 layer < 0 的物理体直接跳过).
     *
     * <p>根因: terra 悬停在地表 (hovering, isGrounded=true → grounded 物理层),
     * 平台上生成的地面单位同为 grounded 层 —— PhysicsProcess 会对同层重叠的
     * 物理体互相施加冲量和位移分离: 小单位被巨型碰撞箱弹飞, terra 被挤动漂移
     * (历史上"大地乱窜"的放大器之一)。平台携带单位走的是逐帧刚体跟随,
     * 无需物理挤压参与。</p>
     *
     * <p>layer=-1 在 PhysicsProcess 的插入与碰撞两个循环里都被 {@code layer < 0} 跳过,
     * 安全无副作用; terra 与主地图单位之间不再有任何物理互推。</p>
     */
    @Override
    public int collisionLayer() {
        return -1;
    }

    /**
     * ★ 甲板单位优先: 甲板 (subUnits) 上存在可命令单位时, 大地对框选/单选
     * 命令不可选 —— 这样 shift 框选只会选中甲板上的陆军, 不会把巨大的大地
     * 本体一起框进去; 甲板清空后, 大地恢复可命令选中 (isCommandable =
     * controller 是 CommandAI 实例, 即 EmptyController)。
     *
     * <p>该判定同时被单点命令选中 ({@code selectedCommandUnit}) 与框选
     * ({@code selectedCommandUnits}) 使用, 附身 (ctrl/点击操控) 走的是
     * isAI() 路径, 不受影响 —— 甲板上有单位时仍可附身大地本体。</p>
     */
    @Override
    public boolean isCommandable() {
        for (int i = 0; i < subUnits.size; i++) {
            if (subUnits.get(i).isCommandable()) return false;
        }
        return super.isCommandable();
    }

    // ===== 甲板单位地形隔离 ("飞行下限"伪装, Trigger 驱动) =====

    /** 隔离钩子是否已注册 (幂等, 只注册一次) */
    protected static boolean deckIsolationHooked = false;

    /**
     * 引擎"飞行判定"的高度下限 = {@code UnitComp.isFlying()} 的阈值 (elevation >= 0.09f)。
     * <p>把贴地的甲板单位临时抬到正好这个高度, 引擎在整段实体更新内就会把它们当成
     * "飞行单位", 从而跳过全部主世界地形判定 —— 详见 {@link #setupDeckIsolation()}。</p>
     */
    protected static final float DECK_FLY_EPS = 0.09f;

    /**
     * ★ 甲板单位地形隔离: 注册两个 Trigger 钩子 (幂等)。
     *
     * <p><b>要解决的问题</b>: 甲板上的陆军在主世界里只是"站在平台坐标上的普通地面单位",
     * 它们自身 update() 里所有与地形有关的判定 (UnitComp.update / StatusComp.update)
     * 都拿脚下的<b>主世界 tile</b> 来算 —— 平台悬停在深水 / 焦油 / 熔渣 / 冰面 / 泥地等
     * 特殊地面上时, 甲板单位就会溺水、被扣地面状态 (wet / tarred / melting / freezing /
     * muddy)、被地面拖拽减速 (深水 speedMultiplier 低到 0.18); 平台悬停在墙体 / 工厂等
     * 实心块上时, 更会被 {@code canPassOn()} 直接判死, 或被地形挡路走不动。</p>
     *
     * <p><b>做法 (不动外观)</b>: 引擎里"贴地"与"飞行"分别由 {@code isGrounded()}
     * (elevation &lt; 0.001f) 与 {@code isFlying()}(elevation &gt;= 0.09f) 判定, 而上面这些
     * 地形判定恰好全部挂在这两个判定之一上:</p>
     * <ul>
     *   <li>溺水: {@code canDrown() = isGrounded() && type.canDrown} → 伪装飞行即跳过;</li>
     *   <li>地面状态 / 灼伤地面: {@code isGrounded() && !type.hovering} → 跳过;</li>
     *   <li>地面减速 / 地面拖拽: {@code floorSpeedMultiplier()}、{@code drag} 走 isFlying() → 跳过;</li>
     *   <li>实心块挡路 / 压在实心块上判死: {@code solidity() = isFlying() ? null : solid} → 跳过.</li>
     * </ul>
     *
     * <p>于是只需在两个时机改一下 elevation:</p>
     * <ol>
     *   <li>帧首 ({@link mindustry.game.EventType.Trigger#update}, 早于全部实体更新):
     *       把贴地的甲板单位抬到 0.09 → 本帧逻辑里它们就是"飞行单位", 完全免疫主世界地形;</li>
     *   <li>帧末 ({@link mindustry.game.EventType.Trigger#afterGameUpdate}, 晚于全部实体更新
     *       但早于渲染): 把本帧没真正飞起来的甲板单位落回 0 → 渲染时 elevation 与普通地面
     *       单位一致, 阴影 / 引擎 / 特效全部正常 (不会出现"低空飞行"的观感)。</li>
     * </ol>
     *
     * <p><b>为什么阈值取 0.09</b>: 它是引擎判定的"飞行下限", 既能让 solidity() 返回 null、
     * 让全部地面判定跳过, 又几乎不影响任何按 elevation 缩放的视觉 (阴影偏移仅 0.09 × 12px ≈ 1px);
     * 加上帧末会落回 0, 渲染上完全看不出。</p>
     *
     * <p><b>与真实起飞的区分</b>: 仅有明确起飞意图 ({@link #deckBoostIntent}) 的甲板单位
     * 允许在帧末保留高度, 其余一律强制归零 —— 这样"低空飞行"只可能由玩家/指令主动触发,
     * 不会再被甲板环境 (下方实心块、单位重叠导致的 {@code canLand()==false}) 自动触发。</p>
     */
    public static void setupDeckIsolation() {
        if (deckIsolationHooked) return;
        deckIsolationHooked = true;
        Events.run(EventType.Trigger.update, WorldUnitEntity::deckLogicBegin);
        Events.run(EventType.Trigger.afterGameUpdate, WorldUnitEntity::deckLogicEnd);
    }

    /**
     * 帧首钩子 (Trigger.update, 全部实体 update 之前): 遍历所有大地单位携带的甲板单位,
     * 把"贴地"的 (elevation &lt; 0.09) 抬到飞行下限, 让本帧逻辑里的地形判定全部跳过。
     */
    protected static void deckLogicBegin() {
        for (Unit u : Groups.unit) {
            if (!(u instanceof WorldUnitEntity)) continue;
            Seq<Unit> subs = ((WorldUnitEntity) u).subUnits;
            for (int i = 0; i < subs.size; i++) {
                Unit s = subs.get(i);
                if (s == null || !s.isAdded() || s.dead || s.type == null || s.type.flying) continue;
                if (s.elevation < DECK_FLY_EPS) s.elevation = DECK_FLY_EPS;
            }
        }
    }

    /**
     * 甲板单位"真实起飞"意图判定 —— 甲板上唯一允许离地的两种情况:
     * <ol>
     *   <li>玩家附身该单位并按住 boost 键 ({@code Binding.boost})；</li>
     *   <li>AI 开启了 boost 姿态且尚未接近攻击目标 (与 {@code CommandAI} 的自动降落条件一致)。</li>
     * </ol>
     *
     * <p>甲板环境本身 (悬停在实心块上 / 单位重叠使 canLand() 为 false) 不再被当作起飞理由,
     * 否则引擎的 {@code updateBoosting} 会让单位永远自动升空。</p>
     */
    protected static boolean deckBoostIntent(Unit s) {
        if (s == null || s.type == null || !s.type.canBoost) return false;

        Player p = Vars.player;
        if (p != null && p.unit() == s && p.boosting) return true;

        if (s.controller() instanceof CommandAI ai && ai.hasStance(UnitStance.boost)) {
            return !(ai.attackTarget != null && s.within(ai.attackTarget, s.range()));
        }
        return false;
    }

    /**
     * 帧末钩子 (Trigger.afterGameUpdate, 全部实体 update 之后 / 渲染之前):
     * 只保留"有明确起飞意图"的甲板单位的离地高度, 其余一律强制落回地面 (elevation = 0)。
     *
     * <p><b>为什么必须强制落地</b>: 帧首隔离伪装把 elevation 抬到 0.09 后, 引擎
     * {@code UnitComp.updateBoosting} 里的 {@code shouldBoost = boost || onSolid() ||
     * (isFlying() && !canLand())} 的后两项对甲板单位恒定成立 (平台悬停在实心块上, 甲板单位
     * 相互重叠 / 大地本体在下方使 canLand() 永远为 false), 于是单位会自己升到 elevation = 1
     * 且永远落不下来 —— 这正是"甲板单位自动变成低空飞行模式"的根因。这里在渲染前归零,
     * 外观上保持陆地单位, 且下一帧从地面开始。</p>
     *
     * <p>反过来, 取消低空飞行 (松开 boost / 关掉 boost 姿态) 时也是在这里立即落地,
     * 单位随后按位置重新被 {@link #updateSubUnits()} 收编 —— 即"取消飞行就回到子世界"。</p>
     */
    protected static void deckLogicEnd() {
        for (Unit u : Groups.unit) {
            if (!(u instanceof WorldUnitEntity)) continue;
            Seq<Unit> subs = ((WorldUnitEntity) u).subUnits;
            for (int i = 0; i < subs.size; i++) {
                Unit s = subs.get(i);
                if (s == null || !s.isAdded() || s.dead || s.type == null || s.type.flying) continue;

                if (deckBoostIntent(s)) {
                    // 真实低空飞行: 保留引擎给出的高度, 至少保证处于飞行态
                    if (s.elevation < DECK_FLY_EPS) s.elevation = DECK_FLY_EPS;
                } else {
                    // ★ 取消 boost / 从未起飞: 强制落回地面, 甲板单位保持陆地模式
                    s.elevation = 0f;
                }
            }
        }

        // ★ 玩家操控的低空单位悬停在甲板正上方并取消 boost 时, 引擎的 canLand() 恒为 false
        //   (甲板单位相互重叠 / 大地本体在下方), 它永远无法自行落地; 这里直接把它放到地面,
        //   下一帧 {@link #updateSubUnits()} 按位置重新登船 (从外部飞来的单位也能落进子世界)
        Player p = Vars.player;
        if (p == null) return;
        Unit pu = p.unit();
        if (pu == null || pu.type == null || pu.dead || !pu.isAdded()) return;
        if (!pu.type.canBoost || p.boosting || pu.elevation <= 0f) return;

        for (Unit u : Groups.unit) {
            if (u instanceof WorldUnitEntity w && w.containsWorldPoint(pu.x, pu.y)) {
                pu.elevation = 0f;
                break;
            }
        }
    }

    // ===== setup / absorb (召唤初始化 + 吸收建筑到子世界) =====

    /**
     * 召唤时初始化: 创建空白子世界并吸收脚下建筑 (PU132 WorldComp.setup 原逻辑).
     */
    public void setup() {
        // ★ 创建空白子世界 (与读档恢复共用)
        createWorld();
        absorb();
        boardNearby();
    }

    /** 当前世界上下文中, 列表内建筑的全部电力连线 */
    private static Seq<Building[]> collectWires(Seq<Building> list) {
        Seq<Building[]> out = new Seq<>();
        for (Building b : list) {
            if (b.power == null) continue;
            for (int i = 0; i < b.power.links.size; i++) {
                Building o = Vars.world.build(b.power.links.get(i));
                if (o != null && o.power != null) out.add(new Building[]{b, o});
            }
        }
        return out;
    }

    private static void detachPower(Building b) {
        if (b.power != null) b.powerGraphRemoved();
    }

    private static void freshPower(Building b) {
        if (b.power == null) return;
        b.power.links.clear();
        b.power.graph = new mindustry.world.blocks.power.PowerGraph();
        b.power.graph.add(b);
    }

    private static void wire(Building a, Building b) {
        a.power.links.addUnique(b.pos());
        b.power.links.addUnique(a.pos());
        a.power.graph.addGraph(b.power.graph);
    }

    /** 单位化瞬间把范围内的己方单位 (含空军) 一起带进子世界 */
    protected void boardNearby() {
        for (Unit u : Groups.unit) {
            if (u == this || u.dead || u.type == null || u.team != team) continue;
            if (u instanceof WorldUnitEntity || u.type.naval) continue;
            // 玩家正在操控的飞行单位不带走, 避免被平台拖拽
            if (u.isPlayer() && u.type.flying) continue;
            if (!containsWorldPoint(u.x, u.y)) continue;
            fallOffBanned.remove(u.id);
            if (!subUnits.contains(u)) subUnits.add(u);
        }
    }

    /**
     * 收起: 子世界建筑原样放回主世界, 单位移除, 大地核心变回方块。
     * @return false = 下方空间不足, 什么都不改
     */
    public boolean deploy() {
        if (unitWorld == null || Vars.net.client()) return false;
        restoreMainCore();
        if (mainCore == null) return false;

        float snapped = Math.round(rotation / 90f) * 90f;
        float r = snapped - 90f;
        int quarter = Math.floorMod(Math.round(r / 90f), 4);
        float cx = subCX(), cy = subCY(), ts = Vars.tilesize;

        // 以大地核心为锚点对齐主世界网格, 其余建筑按相同偏移平移
        vec.set(mainCore.x - cx, mainCore.y - cy).rotate(r).add(x, y);
        float offX = Math.round((vec.x - mainCore.block.offset) / ts) * ts + mainCore.block.offset - vec.x;
        float offY = Math.round((vec.y - mainCore.block.offset) / ts) * ts + mainCore.block.offset - vec.y;

        int n = buildings.size;
        int[] txs = new int[n], tys = new int[n];
        IntSet used = new IntSet();
        for (int i = 0; i < n; i++) {
            Building b = buildings.get(i);
            vec.set(b.x - cx, b.y - cy).rotate(r).add(x + offX, y + offY);
            txs[i] = Math.round((vec.x - b.block.offset) / ts);
            tys[i] = Math.round((vec.y - b.block.offset) / ts);
            int lo = -(b.block.size - 1) / 2;
            for (int dx = lo; dx < lo + b.block.size; dx++) {
                for (int dy = lo; dy < lo + b.block.size; dy++) {
                    Tile t = Vars.world.tile(txs[i] + dx, tys[i] + dy);
                    if (t == null || t.build != null || (t.solid() && !t.block().alwaysReplace)
                        || (t.floor().isDeep() && !b.block.floating && !b.block.placeableLiquid)
                        || !used.add(t.pos())) return false;
                }
            }
        }

        Seq<Building[]> wires;
        pushWorld(unitWorld);
        try {
            wires = collectWires(buildings);
        } finally {
            popWorld();
        }

        Seq<Building> moved = new Seq<>(buildings);
        pushWorld(unitWorld);
        try {
            for (Building b : moved) {
                if (b instanceof TerraCore.TerraCoreBuild core) core.unlink();
                detachPower(b);
                b.tile.remove();
                freshPower(b);
            }
        } finally {
            popWorld();
        }

        for (int i = 0; i < n; i++) {
            Building b = moved.get(i);
            Tile t = Vars.world.tile(txs[i], tys[i]);
            int rot = b.block.rotate ? Math.floorMod(b.rotation + quarter, 4) : b.rotation;
            t.setBlock(b.block, b.team, rot, () -> b);
            b.set(t.drawx(), t.drawy());
        }
        for (Building b : moved) b.updateProximity();
        for (Building[] w : wires) wire(w[0], w[1]);

        buildings.clear();
        turrets.clear();
        buildingIds.clear();
        subUnits.clear();
        mainCore = null;
        unitWorld = null;
        buildMode = false;
        mindustry.content.Fx.placeBlock.at(x, y, 8f);
        remove();
        return true;
    }

    /**
     * 吸收单位范围内的主世界建筑到子世界 (召唤时由 setup() 调用).
     * <p>朝向归整到 90 度倍数保证 tile 映射对齐。</p>
     *
     * @return 本次吸收的建筑数量
     */
    public int absorb() {
        if (unitWorld == null) createWorld();

        // ★ 朝向归整到 90 度倍数: 任意角度时 tile 映射无法对齐网格
        rotation = Math.round(rotation / 90f) * 90f;

        tmp.clear();
        tmpr.clear();
        WorldUnitType uType = (WorldUnitType) type;
        TeamData data = team().data();
        if (data.buildingTree != null) {
            Tmp.r1.setCentered(x, y, uType.worldWidth * Vars.tilesize, uType.worldHeight * Vars.tilesize);
            data.buildingTree.intersect(Tmp.r1, tmp);
        }

        tmpAdded.clear();
        int absorbed = 0;
        // 拆除任何建筑之前先记录全部电力连接 (拆除过程会清掉连线)
        Seq<Building[]> wires = collectWires(tmp);
        for (Building building : tmp) {
            if (validPlace(building.tile) && tmpAdded.add(building.id)) {
                // ★ 大地核心: 第一个被吸收的 TerraCore 记录为主核心 (不可拆除);
                //   其余 TerraCore 跳过 (子世界唯一 —— 召唤前的 TerraCore.buildConfiguration
                //   检查已拦截多核心情况, 此处双保险)
                if (building.block instanceof TerraCore) {
                    if (mainCore != null) continue;
                    mainCore = building;
                }

                // 向量法映射建筑中心像素 (含单位朝向旋转, 任意 90 度朝向正确)
                vec.set(building.x, building.y).sub(x, y).rotate(-(rotation - 90f)).add(subCX(), subCY());
                // ★ offset 校正 + round 得 tile 参考点 (奇数尺寸=中心tile, 偶数尺寸=原点tile, 与原版约定一致)
                int tx = Math.round((vec.x - building.block.offset) / Vars.tilesize);
                int ty = Math.round((vec.y - building.block.offset) / Vars.tilesize);

                // ★ 大地核心网格位置: 不做额外校正 —— gridOffX=-0.5 格已把网格左移半格,
                //   核心天然落点即平台正中 (此前的 ±1 校正是旧 gridOff 时代的历史遗留,
                //   叠加后反而偏右 1 格, 已移除)
                final int ftx = tx;

                tmpr.add(() -> {
                    // ★ 建筑像素坐标对齐到子世界 tile 中心 (offset + tile*8):
                    //   与原版世界建筑完全一致的网格行为, 消除向量旋转的亚 tile 相位误差,
                    //   存档(tile 坐标)与读档(drawx 重算)的位置天然一致, 不再错位
                    Tile st = unitWorld.tile(ftx, ty);
                    st.setBlock(building.block, building.team, building.rotation, () -> building);
                    building.x = st.drawx();
                    building.y = st.drawy();
                });

                detachPower(building);
                building.tile.remove();
                freshPower(building);
                buildings.add(building);
                buildingIds.add(building.id);
                absorbed++;
            }
        }

        // ★ 切入子世界 (pushWorld 记录真主世界到静态字段, 计数 +1)
        pushWorld(unitWorld);

        for (Runnable r : tmpr) {
            r.run();
        }

        // ★ 邻近关系全量重建 (PU132 setup 同款, 原移植遗漏):
        //   Building.updateProximity 重建 proximity 并触发 onProximityAdded →
        //   updatePowerGraph (电力图合并); 传送带的 blends/nextc (下游引用,
        //   决定物品交接) 也依赖它。缺失会导致: 传送带互相不传递/卡停
        //   (看上去有的快有的慢)、电力图孤立不通电
        for (int i = 0; i < buildings.size; i++) {
            buildings.get(i).updateProximity();
        }

        // 按记录重新接线 (两端都进了子世界才保留)
        for (Building[] w : wires) {
            if (buildings.contains(w[0], true) && buildings.contains(w[1], true)) wire(w[0], w[1]);
        }

        rebuildFromBuildings();

        // ★ 退出子世界 (计数 -1, 归零时恢复真主世界并清空 mainWorld)
        popWorld();
        tmpr.clear();
        tmp.clear();
        return absorbed;
    }

    /** 按当前 buildings 列表重建 turrets 和 buildingIds (吸收/读档后调用) */
    protected void rebuildFromBuildings() {
        turrets.clear();
        buildingIds.clear();
        for (Building b : buildings) {
            buildingIds.add(b.id);
            if (b instanceof TurretBuild tb) turrets.add(tb);
        }
    }

    /**
     * 恢复主大地核心引用 (读档后调用).
     * <p>mainCore 是 transient 字段, 读档后为 null —— 子世界里 TerraCore 唯一
     * (放置被 placeSub 拦截、多余吸收被 absorb 拦截), 扫描 buildings 找到
     * TerraCore 建筑即为唯一主核心, 无需存档字段 (v3 格式不变)。</p>
     */
    protected void restoreMainCore() {
        if (mainCore == null || mainCore.dead || !buildingIds.contains(mainCore.id)) {
            mainCore = null;
            for (Building b : buildings) {
                if (b.block instanceof TerraCore) {
                    mainCore = b;
                    break;
                }
            }
        }
    }

    /** 判断建筑是否属于本单位的子世界 (悬停/渲染归属过滤用, O(1)) */
    public boolean ownsBuilding(Building b) {
        return buildingIds.contains(b.id);
    }

    // ===== 坐标转换 (统一向量旋转法, 任意 90 度朝向正确) =====

    /** 子世界中心像素 X (8x18 偶数尺寸网格居中, gridOff=0) */
    public float subCX() {
        return unitWorld.width() * Vars.tilesize / 2f + gridOffX;
    }

    /** 子世界中心像素 Y (含网格偏移) */
    public float subCY() {
        return unitWorld.height() * Vars.tilesize / 2f + gridOffY;
    }

    /**
     * 检查主世界 tile 上的方块是否能完整放入子世界 (考虑多方块旋转后的落位).
     * <p>先按向量旋转算出中心子世界 tile, 再按方块尺寸铺开检查边界。</p>
     */
    public boolean validPlace(Tile tile) {
        Block block = tile.block();
        vec.set(tile.worldx(), tile.worldy()).sub(x, y).rotate(-(rotation - 90f)).add(subCX(), subCY());
        int tx = mindustry.core.World.toTile(vec.x);
        int ty = mindustry.core.World.toTile(vec.y);

        int offset = -(block.size - 1) / 2;
        boolean valid = tx >= 0 && tx < unitWorld.width() && ty >= 0 && ty < unitWorld.height();
        if (block.isMultiblock()) {
            for (int dx = 0; dx < block.size; dx++) {
                for (int dy = 0; dy < block.size; dy++) {
                    int wx = dx + offset + tx, wy = dy + offset + ty;
                    valid &= wx >= 0 && wx < unitWorld.width() && wy >= 0 && wy < unitWorld.height();
                }
            }
        }
        return valid;
    }

    /** 检查子世界 tile 坐标是否在范围内 */
    public boolean valid(int x, int y) {
        return x >= 0 && x < unitWorld.width() && y >= 0 && y < unitWorld.height();
    }

    /**
     * 子世界能否放置方块 (多方块按尺寸铺开检查边界和占用).
     * <p>子世界地板全是 metalFloor 可建, 无需地形检查; 子世界里也没有单位, 无需重叠检查。</p>
     * <p>★ 原版 validPlace 替换语义: 占用 tile 上存在同队<b>可替换</b>建筑
     * ({@code block.canReplace}) 时允许覆盖 —— 拖线经过旧传送带改方向/替换是
     * 原版核心操作, 否则旧方向的带子残留, 物品在"看起来同方向"的接缝处断流。</p>
     */
    public boolean canBuildSub(Block block, int tx, int ty) {
        if (unitWorld == null || block == null) return false;
        int offset = -(block.size - 1) / 2;
        for (int dx = 0; dx < block.size; dx++) {
            for (int dy = 0; dy < block.size; dy++) {
                int x2 = tx + offset + dx, y2 = ty + offset + dy;
                if (!valid(x2, y2)) return false;
                Building ob = unitWorld.tile(x2, y2).build;
                if (ob != null && !(ob.team == team && block.canReplace(ob.block))) return false;
            }
        }
        return true;
    }

    /**
     * 在子世界放置方块 (复用原版 Build.beginPlace 的核心流程, 但 tile 查询落在子世界).
     * <p>流程:
     * <ol>
     *   <li>quickRotate: 同方块同队 → 只旋转已有建筑</li>
     *   <li>instantBuild 方块 → 直接完成 (setBlock + 配置 + 特效 + 事件)</li>
     *   <li>普通方块 → 放 ConstructBlock 脚手架, 由 {@link #tickConstructions()} 推进建造</li>
     * </ol>
     * 不走 Build.validPlace —— 那会查主世界的迷雾可见性/单位重叠等, 对子世界坐标无意义;
     * 边界与占用检查由 {@link #canBuildSub} 完成。</p>
     *
     * @param rot 子世界内部朝向 (调用方需把主世界朝向换算成子世界朝向)
     * @param config 放置配置 (蓝图粘贴等场景携带)
     */
    public boolean placeSub(Block block, int tx, int ty, int rot, Object config) {
        if (unitWorld == null || block == null) return false;
        // ★ 大地核心保护: 子世界只允许存在一个大地核心 (召唤时被吸收的主核心),
        //   禁止玩家往子世界里放新的 TerraCore (防止无限套娃召唤)
        if (block instanceof TerraCore) return false;
        Tile tile = unitWorld.tile(tx, ty);
        if (tile == null) return false;

        // quickRotate: 同方块同队 → 旋转已有建筑 (原版 beginPlace 行为)
        if (tile.team() == team && tile.block() == block && tile.build != null && block.quickRotate) {
            int previous = tile.build.rotation;
            tile.build.rotation = Mathf.mod(rot, 4);
            tile.build.updateProximity();
            tile.build.noSleep();
            arc.Events.fire(new BuildRotateEvent(tile.build, this, previous));
            return true;
        }

        if (!canBuildSub(block, tx, ty)) return false;

        // ★ 原版替换语义: 收集将被覆盖的同队可替换建筑 —— 移入 ConstructBuild.prevBuild /
        //   即时路径直接 overwrote (传送带 items 转移等, 与 constructFinish 一致)
        Seq<Building> prev = null;
        int offset = -(block.size - 1) / 2;
        for (int dx = 0; dx < block.size; dx++) {
            for (int dy = 0; dy < block.size; dy++) {
                Tile t2 = unitWorld.tile(tx + offset + dx, ty + offset + dy);
                if (t2 == null || t2.build == null) continue;
                Building ob = t2.build;
                if (ob.team == team && block.canReplace(ob.block)) {
                    if (prev == null) prev = new Seq<>();
                    if (!prev.contains(ob)) prev.add(ob);
                }
            }
        }

        World ow = Vars.world;
        Vars.world = unitWorld;
        try {
            // instantBuild: 直接完成 (原版 ConstructBlock.constructFinish 的核心步骤)
            if (block.instantBuild) {
                arc.Events.fire(new BlockBuildBeginEvent(tile, team, this, false));
                block.placeBegan(tile, tile.block(), this);
                tile.setBlock(block, team, rot);
                if (tile.build != null) {
                    if (prev != null) {
                        for (Building ob : prev) {
                            buildings.remove(ob);
                            buildingIds.remove(ob.id);
                            if (ob instanceof TurretBuild tb) turrets.remove(tb, true);
                        }
                        tile.build.overwrote(prev);
                    }
                    if (config != null) tile.build.configured(this, config);
                    registerBuilding(tile.build);
                    tile.build.updateProximity();
                    tile.build.noSleep();
                    // ★ 原版即时放置流程包含 placed() (Build.beginPlace 的组成部分):
                    //   电力节点靠 placed() 自动连接范围内邻近节点 (getPotentialLinks →
                    //   configureAny); 漏调导致子世界新放的节点从不自动连线
                    tile.build.placed();
                }
                block.placeEffect.at(tile.drawx(), tile.drawy(), block.size);
                arc.Events.fire(new BlockBuildEndEvent(tile, this, team, false, config));
                block.placeEnded(tile, this, rot, config);
                return true;
            }

            // 普通方块: 放 ConstructBlock 脚手架 (原版 beginPlace 的核心步骤)
            Block sub = ConstructBlock.get(block.size);
            tile.setBlock(sub, team, rot);
            ConstructBuild cons = (ConstructBuild) tile.build;
            cons.setConstruct(Blocks.air, block);
            cons.lastConfig = config;
            // 被覆盖的旧建筑记入 prevBuild → 完成时 constructFinish 自动 overwrote 转移内容
            if (prev != null) {
                if (cons.prevBuild == null) cons.prevBuild = new Seq<>();
                cons.prevBuild.addAll(prev);
            }
            registerBuilding(cons);
            arc.Events.fire(new BlockBuildBeginEvent(tile, team, this, false));
            block.placeBegan(tile, Blocks.air, this);
            return true;
        } finally {
            Vars.world = ow;
        }
    }

    /**
     * 拆除子世界建筑 (复用原版 Build.beginBreak 的核心流程).
     * <p>instantDeconstruct 方块直接移除; 普通建筑放拆除脚手架,
     * 由 {@link #tickConstructions()} 推进拆除并按阶段返还资源到主世界核心。</p>
     */
    public boolean breakSub(int tx, int ty) {
        if (unitWorld == null) return false;
        Tile tile = unitWorld.tile(tx, ty);
        if (tile == null || tile.build == null) return false;
        // ★ 主大地核心不可拆除 (召唤本单位的 TerraCore, 拆掉会破坏单位与核心的绑定)
        if (tile.build == mainCore) return false;
        // 只能拆己方/无主建筑 (原版 validBreak 的队伍检查)
        if (tile.team() != team && tile.team() != Team.derelict) return false;
        // 已在拆除中的脚手架不重复发起 (即时拆除 + 原版拆键 plan 转译会同时触发)
        if (tile.build instanceof ConstructBuild cb && cb.current == cb.previous) return false;

        float prevPercent = tile.build.healthf();
        int rotation = tile.build.rotation;
        Block previous = tile.block();

        // ★ 拆除前先剥掉 payload 载荷: PayloadBlockBuild.onRemoved()(tile.remove/setBlock 都会触发)
        //   对 payload 调 dump() —— 子世界上下文 dump 会失败/把单位投错坐标, 表现成单位消失。
        //   这里先清空载荷再拆 (工厂进行中的单位被放弃, 与原版"拆除工厂丢进度"语义一致)。
        if (tile.build instanceof PayloadBlock.PayloadBlockBuild<?> pb && pb.payload != null) {
            pb.payload = null;
        }

        // 即拆方块: 直接移除 (原版 ConstructBlock.deconstructFinish 的核心步骤)
        if (previous.instantDeconstruct) {
            World ow = Vars.world;
            Vars.world = unitWorld;
            try {
                previous.breakEffect.at(tile.drawx(), tile.drawy(), previous.size, previous.mapColor);
                arc.Events.fire(new BlockBuildEndEvent(tile, this, team, true, null));
                tile.remove();
            } finally {
                Vars.world = ow;
            }
            return true;
        }

        World ow = Vars.world;
        Vars.world = unitWorld;
        try {
            Block sub = ConstructBlock.get(previous.size);
            tile.build.onDeconstructed(this);
            tile.build.dead = true;
            tile.setBlock(sub, team, rotation);
            ConstructBuild cons = (ConstructBuild) tile.build;
            cons.setDeconstruct(previous);
            cons.health = cons.maxHealth * prevPercent;
            registerBuilding(cons);
            arc.Events.fire(new BlockBuildBeginEvent(tile, team, this, true));
            return true;
        } finally {
            Vars.world = ow;
        }
    }

    /** 注册建筑到子世界列表 (放置/建造完成/恢复后调用), 并刷新邻近关系 (电力/传送带连接) */
    protected void registerBuilding(Building b) {
        buildings.add(b);
        buildingIds.add(b.id);
        if (b instanceof TurretBuild tb) turrets.add(tb);
        b.updateProximity();
    }

    /**
     * 子世界建造推进: Terra 自当 builder (原版 BuilderComp.updateBuild 的子世界版).
     * <p>职责:
     * <ol>
     *   <li>推进每个 ConstructBlock 脚手架的建造/拆除进度 (资源自动扣主世界核心/返还)</li>
     *   <li>清理 dead 脚手架; 建造完成时 constructFinish 在同 tile 生成新建筑 → 注册进列表</li>
     * </ol>
     * 方向判定: current == previous 为拆除 (setDeconstruct 两者相同), 否则为建造 ——
     * 对读档恢复的脚手架同样准确 (两者都参与序列化)。</p>
     * <p>必须在 Vars.world = unitWorld 上下文中调用 (constructFinish → setBlock 的多方块邻格查询)。</p>
     */
    protected void tickConstructions() {
        if (buildings.isEmpty()) return;
        Building coreBuild = team.core();
        CoreBuild core = coreBuild instanceof CoreBuild ? (CoreBuild) coreBuild : null;

        for (int i = buildings.size - 1; i >= 0; i--) {
            Building b = buildings.get(i);

            // ★ 完成/移除检测: constructFinish/deconstructFinish 内部不设置 dead 标记 ——
            //   脚手架建造完成时 tile 上的建筑被替换 (tile.build != b), 拆除完成时 tile.build 为 null;
            //   dead 标记仅在 breakSub 发起拆除时手动设置 (普通建筑换脚手架的中间态)。
            //   只检测 dead 会导致: 建造完成后脚手架残留并反复 constructFinish 重建新建筑
            //   (表现为黄色脚手架贴图+新建筑无功能), 拆除完成后红色脚手架贴图永久残留
            if (b.dead || b.tile.build != b) {
                buildings.remove(i);
                buildingIds.remove(b.id);
                if (b instanceof TurretBuild) turrets.remove((TurretBuild) b, true);

                // 建造完成的产物: 同 tile 上出现新建筑 → 注册 (可在主世界投影位置补特效反馈)
                Building nb = b.tile.build;
                if (nb != null && nb != b && !buildingIds.contains(nb.id)) {
                    registerBuilding(nb);
                    vec.set(nb.x, nb.y).sub(subCX(), subCY()).rotate(rotation - 90f).add(x, y);
                    nb.block.placeEffect.at(vec.x, vec.y, nb.block.size);
                }
                continue;
            }

            if (b instanceof ConstructBuild cons) {
                float amount = Time.delta / Math.max(cons.buildCost, 1f);
                if (cons.current == cons.previous) {
                    cons.deconstruct(this, core, amount);
                } else {
                    cons.construct(this, core, amount, cons.lastConfig);
                }
            }
        }
    }

    // ===== 鼠标悬停: 查找单位上的建筑 =====

    /**
     * 给定主世界坐标，返回该坐标在单位平台上对应的建筑（如果有的话）。
     * <p>原理：把主世界坐标逆旋转平移到子世界像素坐标，在子世界中查找该位置的 Tile.build。</p>
     *
     * @param worldX 主世界 X 像素坐标
     * @param worldY 主世界 Y 像素坐标
     * @return 该位置上的建筑，或 null
     */
    public Building buildingAt(float worldX, float worldY) {
        if (unitWorld == null) return null;
        // 主世界坐标 → 子世界像素 (逆旋转 + 平移到子世界原点), 再换算 tile
        float r = -(rotation - 90f);
        vec.set(worldX - x, worldY - y).rotate(r).add(subCX(), subCY());
        int tx = World.toTile(vec.x), ty = World.toTile(vec.y);
        if (valid(tx, ty)) {
            Tile tile = unitWorld.tile(tx, ty);
            return tile != null ? tile.build : null;
        }
        return null;
    }

    /**
     * 主世界坐标 → 子世界像素坐标 (连续映射, 供建造接管使用).
     * <p>平台可自由移动和旋转 —— 光标落在平台范围内时, 通过本映射换算到子世界网格,
     * 放置预览自动吸附到子世界的网格 (与主世界网格无关)。</p>
     *
     * @param out 输出子世界像素坐标 (复用调用方的缓冲避免分配)
     * @return false = 坐标不在子世界范围内
     */
    public boolean worldToSubPixel(float worldX, float worldY, Vec2 out) {
        if (unitWorld == null) return false;
        float r = -(rotation - 90f);
        out.set(worldX - x, worldY - y).rotate(r).add(subCX(), subCY());
        // ★ 一格半容差: 甲板贴图上的棋盘格比实际建造网格外扩 (底边约一格半), 半格容差
        //   会让这圈"看着是甲板"的边缘带点不上; 放宽后可命中, 实际落位由建造接管
        //   按网格范围钳制到最近可落位格 (WorldUnitType.clampSubX/Y)
        float pad = Vars.tilesize * 1.5f;
        return out.x >= -pad && out.x < platW + pad && out.y >= -pad && out.y < platH + pad;
    }

    /**
     * 长方形碰撞箱: 与子世界平台同样大小的矩形, 随单位旋转取轴对齐包围盒.
     * <p>作用:
     * <ul>
     *   <li>敌方子弹打在整个平台范围被要塞吸收 (而非穿过平台)</li>
     *   <li>原版悬停检测覆盖全平台 —— PlacementFragment.hovered() 通过单位碰撞箱命中本单位
     *       后调用 display(), 由 {@link #display(Table)} 委托给光标下的子世界建筑</li>
     * </ul></p>
     */
    @Override
    public void hitbox(Rect rect) {
        if (platW <= 0f || platH <= 0f) {
            super.hitbox(rect);
            return;
        }
        float rad = (rotation - 90f) * Mathf.degRad;
        float cos = Math.abs(Mathf.cos(rad)), sin = Math.abs(Mathf.sin(rad));
        rect.setCentered(x, y, platW * cos + platH * sin, platW * sin + platH * cos);
    }

    /**
     * 悬停信息显示委托: 光标在子世界建筑上时, 右下角原版信息面板显示该建筑的信息.
     * <p>原版 PlacementFragment.hovered() 命中本单位后调用 display() ——
     * 这里转交给光标下的子世界建筑, 悬停体验与原世界完全一致 (血量/电力/物品条全是原版 UI)。
     * 光标在平台空白处时回落为显示单位自身信息 (原版悬停单位的行为)。</p>
     */
    @Override
    public void display(Table table) {
        if (!Vars.headless) {
            Building b = buildingAt(Core.input.mouseWorldX(), Core.input.mouseWorldY());
            if (b != null && b.displayable()) {
                b.display(table);
                return;
            }
        }
        super.display(table);
    }

    /**
     * 创建空白子世界 (setup 迁移建筑 / 读档恢复建筑共用).
     * <p>步骤:
     * <ol>
     *   <li>按 UnitType 的 worldWidth/worldHeight 创建 Tiles</li>
     *   <li>每个 tile 用 UnitTile (无事件无渲染缓存的轻量 tile)</li>
     *   <li>地板统一铺 metalFloor</li>
     * </ol></p>
     */
    protected void createWorld() {
        WorldUnitType uType = (WorldUnitType) type;
        int w = uType.worldWidth, h = uType.worldHeight;
        unitWorld = new World();
        unitWorld.tiles = new Tiles(w, h);
        for (int i = 0; i < w * h; i++) {
            unitWorld.tiles.set(i % w, i / w, new UnitTile(i % w, i / w));
        }
        unitWorld.tiles.eachTile(tile -> tile.setFloor(Blocks.metalFloor.asFloor()));

        // ★ 平台尺寸 (长方形碰撞箱用) + 网格偏移:
        //   Y 方向: gridOffY 增大 → 视觉向下 (与直觉相反, 已实测),
        //   故上移 2 格 = 1.5 - 2 = -0.5 格; X 方向: -0.5 格 (已对准)
        //   渲染投影 / 交互映射 / 建筑跟随全部走 subCX()/subCY(), 偏移全环节一致;
        //   实体化的大地核心在 absorb() 中额外向左移 1 格, 落在平台正中间
        //   (8x18 网格中心 tile 附近, 2x2 核心正跨中轴线)
        platW = w * Vars.tilesize;
        platH = h * Vars.tilesize;
        gridOffX = -Vars.tilesize / 2f;
        gridOffY = -Vars.tilesize / 2f;
    }

    // ===== 存档序列化 (修复重进地图子世界内容消失的问题) =====
    //
    // 方案: SaveVersion CustomChunk (官方为 mod 提供的自定义存档区块)
    // <p>不修改 UnitEntity 的 write/read 字节流 —— 单位数据在存档中是定长区块,
    // 直接追加字段会导致旧存档读档时字节错位、整个存档损坏。
    // CustomChunk 独立于单位数据, 旧存档没有该区块时自动跳过, 完全向前兼容。</p>
    // <p>时序: 存档时 custom 区块在 entities 之后写入;
    // 读档时 custom 区块也在 entities 之后读取 —— 此时所有单位已加载进 Groups.unit,
    // 可按 unitId 找回单位并重建其子世界。</p>

    /**
     * 把子世界建筑数据写入数据流 (由 {@link SaveChunk} 在存档时调用).
     * <p>格式: [单位id][部署状态][建筑数量] + 每个建筑 [数据长度][blockId tileX tileY rotation teamId revision writeBase+write数据]</p>
     * <p>部署状态时建筑在主世界 (由原版存档管理), 此处只写标志不写建筑数据。</p>
     *
     * @param write 存档输出流
     */
    public void writeSubWorld(Writes write) throws IOException {
        write.i(id);
        if (unitWorld == null || buildings.isEmpty()) {
            write.i(0);
            return;
        }
        write.i(buildings.size);
        for (int i = 0; i < buildings.size; i++) {
            writeBuilding(write, buildings.get(i));
        }
    }

    /**
     * 写入单个建筑: 先缓冲到内存再写入, 附带 4 字节长度前缀.
     * <p>数据块内格式 (v3): [blockId tileX tileY rotation teamId revision x y] + writeBase + write 的输出。
     * 元数据必须先于建筑数据写入 —— 恢复时才能先重建方块再 readAll 恢复状态。</p>
     * <p>★ 精确 x/y (v3 新增): writeBase 不含坐标, 若只存 tile 坐标,
     * 读档后位置由 tile.drawx() 重算, 与存档前的连续坐标存在亚 tile 相位差 → 方块错位。
     * 直接保存浮点坐标, 读档后精确还原。</p>
     * <p>长度前缀的作用: 读档时单个建筑解析失败 (如 mod 方块被移除) 可以整体跳过,
     * 不会污染后续数据 —— 与原版 readMap 的容错机制一致。</p>
     */
    private void writeBuilding(Writes write, Building b) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(128);
        Writes bw = new Writes(new DataOutputStream(out));
        // ★ 元数据 (与 restoreBuilding 的读取顺序严格一致)
        bw.s(b.block.id);
        bw.s(b.tile.x);
        bw.s(b.tile.y);
        bw.b(b.rotation);
        bw.b(b.team.id);
        bw.b(b.version());
        // ★ 精确像素坐标 (v3, 修复读档错位)
        bw.f(b.x);
        bw.f(b.y);
        // 建筑本体数据 (血量/物品/电力/液体/进度等)
        b.writeBase(bw);
        b.write(bw);
        write.i(out.size());
        write.b(out.toByteArray());
    }

    /**
     * 从数据流恢复子世界 (由 {@link SaveChunk} 在读档时调用).
     * <p>步骤:
     * <ol>
     *   <li>createWorld() 重建空白子世界 (即使建筑为 0 也保证 unitWorld 有效)</li>
     *   <li>逐个建筑: newBuilding + setBlock 放置 → readAll 恢复状态</li>
     *   <li>第二遍统一 updateProximity, 建立电力网络和物品传输邻近关系</li>
     * </ol>
     * 全程临时切换 Vars.world = unitWorld, 保证建筑的 world 查询都落在子世界内
     * (与 setup() 的做法一致)。</p>
     *
     * @param read 存档输入流
     * @param count 建筑数量 (由调用方从流中读出)
     * @param ver 存档区块格式版本 (v3+ 建筑数据含精确 x/y)
     */
    public void readSubWorld(Reads read, int count, byte ver) throws IOException {
        if (unitWorld == null) createWorld();
        if (count <= 0) return;

        World ow = Vars.world;
        Vars.world = unitWorld;
        try {
            for (int i = 0; i < count; i++) {
                readBuilding(read, ver);
            }
            // ★ 第二遍: 所有建筑就位后统一刷新邻近关系 (电力图/物品传输在此建立)
            for (int i = 0; i < buildings.size; i++) {
                buildings.get(i).updateProximity();
            }
            rebuildFromBuildings();
            restoreMainCore();
        } finally {
            Vars.world = ow;
        }
    }

    /**
     * 读取单个建筑的数据块: [长度][字节数组], 字节数组内为
     * [blockId tileX tileY rotation teamId revision (x y)] + writeBase+write数据.
     * <p>先完整读出字节数组再解析 —— 即使解析抛异常, 外层流位置也不会错位。</p>
     */
    private void readBuilding(Reads read, byte ver) throws IOException {
        int len = read.i();
        byte[] data = new byte[len];
        read.input.readFully(data);
        try (ByteArrayInputStream bin = new ByteArrayInputStream(data)) {
            restoreBuilding(new Reads(new DataInputStream(bin)), ver);
        } catch (Exception e) {
            Log.err("WorldUnit sub-world building restore failed", e);
        }
    }

    /**
     * 在子世界中重建一个建筑 (从已缓冲的 Reads 解析).
     * <p>步骤:
     * <ol>
     *   <li>读取方块 id / tile 坐标 / 朝向 / 队伍 / 数据版本 / 精确坐标(v3+)</li>
     *   <li>block.newBuilding().create() 创建建筑并初始化物品/电力/液体模块</li>
     *   <li>tile.setBlock 放置 (UnitTile.changeBuild 负责绑定 tile 和 rotation)</li>
     *   <li>readAll 恢复血量/物品/电力/进度等全部状态</li>
     * </ol>
     * 方块缺失或越界时丢弃该建筑 (数据块已隔离, 不影响后续)。</p>
     */
    private void restoreBuilding(Reads br, byte ver) {
        Block block = Vars.content.block(br.s());
        int tx = br.s(), ty = br.s();
        byte rotation = br.b();
        Team team = Team.get(br.b());
        byte revision = br.b();
        float px = 0f, py = 0f;
        boolean hasPos = false;
        if (ver >= 3) {
            // v3+: 精确像素坐标 (修复读档错位 —— writeBase 不含坐标, tile 重算有亚 tile 相位差)
            px = br.f();
            py = br.f();
            hasPos = true;
        }

        if (block == null || !block.hasBuilding() || !valid(tx, ty)) return;

        Tile tile = unitWorld.tile(tx, ty);
        Building nb = block.newBuilding().create(block, team);
        try {
            tile.setBlock(block, team, rotation, () -> nb);
            // ★ 位置优先级: v3+ 用存档精确坐标; 旧版本用 tile 中心重算
            if (hasPos) {
                nb.set(px, py);
            } else {
                nb.set(tile.drawx(), tile.drawy());
            }
            nb.readAll(br, revision);
            nb.checkAllowUpdate();
        } catch (Exception e) {
            // 回滚半初始化的建筑, 避免残留在 tile 上
            tile.setBlock(Blocks.air);
            Log.err("WorldUnit sub-world building place failed: @", block.name);
            return;
        }

        buildings.add(nb);
        if (nb instanceof TurretBuild tb) turrets.add(tb);
    }

    /**
     * 世界单位存档区块 (注册到 SaveVersion 的 CustomChunk).
     * <p>区块名 "zzw-world-units", 存档格式:
     * [版本=4][单位数量] + 每个单位 {@link #writeSubWorld} 的输出 + 禁登船名单。</p>
     * <p>读档时按 unitId 在 Groups.unit 中找回单位 (此时单位已全部加载),
     * 找不到则按长度前缀跳过该单位的全部建筑数据。</p>
     * <p>版本字节兼容: v1 (无版本前缀) 首字节是"单位数量 int"的高字节, 恒为 0;
     * v2 = deployed 部署状态; v3 = 建筑数据追加精确 x/y 坐标 (修复读档错位);
     * v4 = 追加禁登船单位名单 (走出平台掉落的单位禁止重新登船, 跨存档保留)。</p>
     */
    public static class SaveChunk implements SaveVersion.CustomChunk {
        /** 当前存档格式版本 (3: 建筑数据追加精确 x/y; 4: 追加"禁登船单位名单" fallOffBanned) */
        static final byte VERSION = 4;

        @Override
        public boolean shouldWrite() {
            for (Unit u : Groups.unit) {
                if (u instanceof WorldUnitEntity w && w.unitWorld != null) return true;
            }
            return false;
        }

        /** 单人存档专用: 不写入联机同步流 (联机不同步子世界, 与 PU132 原版一致) */
        @Override
        public boolean writeNet() {
            return false;
        }

        @Override
        public void write(DataOutput stream) throws IOException {
            Writes write = new Writes(stream);
            Seq<WorldUnitEntity> list = new Seq<>(4);
            for (Unit u : Groups.unit) {
                if (u instanceof WorldUnitEntity w && w.unitWorld != null) list.add(w);
            }
            write.b(VERSION);
            write.i(list.size);
            for (WorldUnitEntity w : list) {
                w.writeSubWorld(write);
            }

            // v4: 禁登船单位名单 (走出平台掉回主地图的单位, 禁止重新登船)
            write.i(fallOffBanned.size);
            for (IntSet.IntSetIterator it = fallOffBanned.iterator(); it.hasNext; ) {
                write.i(it.next());
            }
        }

        /**
         * 读档入口 (带区块长度版本, v158+ 调用路径).
         * <p>★ 关键修复: {@code readChunk} 要求本方法消费的字节数严格等于区块长度,
         * 否则主流错位 → 后续区块全部读废 → 整个存档无法加载 (EOFException)。
         * 这里先把整个区块数据全量读入内存缓冲, 再在缓冲上解析 ——
         * 无论解析结果如何, 主流消费恒等于 length: 单个区块数据损坏只损失
         * 子世界内容, 不再炸掉整个存档。</p>
         * <p>注: 编译目标 v155.4 的 CustomChunk 接口无此签名, 故不加 @Override;
         * v158 运行时 readCustomChunks 的 chunk::read 方法引用动态分派到此方法。</p>
         */
        public void read(DataInput stream, int length) throws IOException {
            byte[] data = new byte[length];
            stream.readFully(data);
            try (ByteArrayInputStream bin = new ByteArrayInputStream(data)) {
                parseChunk(new Reads(new DataInputStream(bin)));
            } catch (Exception e) {
                Log.err("zzw-world-units chunk parse failed, sub-world data skipped", e);
            }
        }

        /**
         * 读档入口 (无长度版本, v155.4 抽象方法实现 / v158 default 转发兜底).
         * <p>直接在主流上解析 (无法缓冲保护), 版本识别修复后各版本数据
         * 均能正确对齐, 消费字节数正确。</p>
         */
        @Override
        public void read(DataInput stream) throws IOException {
            parseChunk(new Reads(stream));
        }

        /**
         * 解析区块数据 (版本识别 + 按单位恢复子世界).
         * <p>★ 版本识别修复: 存档流是 InflaterInputStream 包装的,
         * {@code markSupported()} 恒为 false —— 旧版 mark/reset 检测从未生效,
         * v3 存档读档时版本字节 [03] 被当成 units int 的高字节读入
         * (= 0x03000000 个单位), 流彻底错位 → EOFException, 存档损坏。
         * 现改为无条件读首字节判断:
         * <ul>
         *   <li>2 ~ {@link #VERSION} → 对应版本的显式版本号</li>
         *   <li>其他 (v1 旧格式首字节 = units int 最高字节, 小数量时恒 0) →
         *       手动拼回剩余 3 字节还原 units</li>
         * </ul></p>
         */
        private void parseChunk(Reads read) throws IOException {
            int first = read.b() & 0xFF;
            byte ver;
            int units;
            if (first >= 2 && first <= VERSION) {
                // v2~v4: 首字节是显式版本号 (★ v4 之前漏识别: 写出 v4 存档后
                // 首字节 4 落进 v1 分支被当成 units 高字节 → 流错位, 子世界全部丢失)
                ver = (byte) first;
                units = read.i();
            } else {
                // v1: 无版本字节, first 是 units int 的最高字节 (单位数量小时恒 0)
                ver = 0;
                int b1 = read.b() & 0xFF, b2 = read.b() & 0xFF, b3 = read.b() & 0xFF;
                units = (first << 24) | (b1 << 16) | (b2 << 8) | b3;
            }

            for (int u = 0; u < units; u++) {
                int unitId = read.i();
                int count = read.i();

                WorldUnitEntity target = null;
                for (Unit un : Groups.unit) {
                    if (un.id == unitId && un instanceof WorldUnitEntity w) {
                        target = w;
                        break;
                    }
                }

                if (target == null) {
                    // 找不到对应单位 (已死亡或内容变动): 按长度前缀逐个跳过建筑数据块
                    for (int i = 0; i < count; i++) {
                        int len = read.i();
                        read.input.skipBytes(len);
                    }
                    continue;
                }
                target.readSubWorld(read, count, ver);
            }

            // v4+: 禁登船单位名单 (v1~v3 存档无此段, 跳过)
            if (ver >= 4) {
                int banned = read.i();
                for (int i = 0; i < banned; i++) {
                    fallOffBanned.add(read.i());
                }
            }
        }
    }

    /** 注册存档区块 (在 Z_Units.load() 中调用一次) */
    public static void registerSaveChunk() {
        SaveVersion.addCustomChunk("zzw-world-units", new SaveChunk());
    }
}
