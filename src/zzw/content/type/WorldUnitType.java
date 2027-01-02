package zzw.content.type;

import arc.graphics.Color;
import arc.Graphics.Cursor.SystemCursor;
import arc.graphics.g2d.Batch;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.Lines;
import arc.graphics.g2d.SpriteBatch;
import arc.math.Angles;
import arc.math.Mat;
import arc.math.Mathf;
import arc.math.geom.Geometry;
import arc.math.geom.Point2;
import arc.math.geom.Vec2;
import arc.graphics.g2d.TextureRegion;
import arc.scene.Element;
import arc.scene.event.Touchable;
import arc.scene.ui.layout.Table;
import arc.struct.Seq;
import arc.util.Align;
import arc.util.Tmp;
import arc.util.Time;
import arc.Core;
import arc.Events;
import mindustry.Vars;
import mindustry.ai.types.CommandAI;
import mindustry.content.Blocks;
import mindustry.core.World;
import mindustry.entities.abilities.Ability;
import mindustry.entities.abilities.ForceFieldAbility;
import mindustry.entities.abilities.ShieldArcAbility;
import mindustry.entities.units.BuildPlan;
import mindustry.entities.units.UnitController;
import mindustry.game.EventType;
import mindustry.game.EventType.Trigger;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Tex;
import mindustry.gen.Unit;
import mindustry.graphics.Drawf;
import mindustry.graphics.Layer;
import mindustry.graphics.LightRenderer;
import mindustry.graphics.Pal;
import mindustry.graphics.Shaders;
import mindustry.input.Binding;
import mindustry.input.DesktopInput;
import mindustry.input.InputHandler;
import mindustry.input.Placement;
import mindustry.ui.Styles;
import mindustry.ui.fragments.PlacementFragment;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.defense.turrets.Turret.TurretBuild;
import zzw.content.units.entities.WorldUnitEntity;
import zzw.ui.SubConfigFragment;
import zzw.ui.SubInventoryFragment;
import mindustry.world.blocks.units.RepairTurret.RepairPointBuild;
import mindustry.world.blocks.defense.turrets.TractorBeamTurret.TractorBeamBuild;
import mindustry.world.blocks.defense.BuildTurret.BuildTurretBuild;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import static mindustry.Vars.ui;

/**
 * 世界单位类型 (PU132 unity.type.UnityUnitType 中 Worldc 渲染部分移植)
 *
 * <p>继承 UnityUnitType, 添加:
 * <ul>
 *   <li>worldWidth / worldHeight: 子世界尺寸 (tile 数)</li>
 *   <li>drawBody() 渲染 hack: 让子世界中的建筑物跟随单位移动和旋转 (PU132 原版投影方案)</li>
 * </ul>
 *
 * <p>子世界原版化交互 (在原世界直接交互, 无自定义 UI):
 * <ul>
 *   <li>悬停: 右下角信息面板 = 原版 PlacementFragment —— 单位 display() 委托给光标下的
 *       子世界建筑 (WorldUnitEntity.display), 悬停建筑变化时反射刷新面板</li>
 *   <li>悬停高亮: 建筑的 drawSelect() 画在投影里 (炮台射程圈等, 与原版一致)</li>
 *   <li>点击: 打开原版配置界面 / 物品界面 (config.showConfig / inv.showFor)</li>
 *   <li>建造: 光标落在平台范围时放置/拆除/预览直接作用于子世界,
 *       预览自动吸附到子世界网格 (连续坐标映射, 平台可自由移动和旋转)</li>
 * </ul>
 *
 * <p>适配 v155.4 改动:
 * <ul>
 *   <li>去掉 altBatch (用普通 batch, 接受可能的半透明排序 bug)</li>
 *   <li>constructor 设为 WorldUnitEntity::create</li>
 *   <li>Draw.sort(false) 确保建筑在单位甲板之上</li>
 * </ul>
 */
public class WorldUnitType extends UnityUnitType {

    // World units
    /** 子世界宽度 (tile 数) */
    public int worldWidth, worldHeight;

    /**
     * 子世界渲染专用 batch (PU132 UnityDrawf.altBatch 方案, v155.4 适配).
     * <p>独立 SpriteBatch + Draw.sort(true) 顶点按 z 排序 —— 建筑内部自由切层
     * (炮台热度/电力连线/传送带物品动画等) 与原版渲染管线一致; 切换 Core.batch
     * 期间绘制的所有内容在主 batch 之后 flush, 天然显示在单位甲板之上。
     * (PU132 原版用 arc 的 SortedSpriteBatch, v155.4 arc 无此类,
     * 普通 SpriteBatch 开 sort 模式即等价的顶点 z 排序)</p>
     */
    // 无头服务器没有图形库, 静态初始化里 new SpriteBatch() 会直接让整个模组加载崩溃
    public static final Batch altBatch = mindustry.Vars.headless ? null : new SpriteBatch();

    /**
     * 子世界渲染时保存主投影用的专用矩阵。
     *
     * <p>★ 不复用 {@code Tmp.m1}: 子世界建筑 {@code draw()} 内部可能把 Tmp.m1 当
     * 临时矩阵使用 (例如 Chopper 切换正交投影), 共享同一个临时对象会导致
     * 恢复时把被污染的值写回投影。</p>
     */
    private static final Mat drawSavedProj = new Mat();

    // ===== 子世界 drawCached 方块贴图补绘 =====
    //
    // drawCached = true 的方块 (电力节点/墙/路由器/核心/传送带等) 的静态贴图
    // 平时由渲染器按"主世界区块缓存"绘制, draw() 里只剩动态部分
    // (电力节点: 只有连线, 贴图完全透明)。子世界建筑不在主世界区块缓存里,
    // 因此这里手动补绘一次静态贴图。
    // 但未覆写 drawCached() 的方块其默认实现直接委托 draw()
    // (v160 mindustry.gen.Building#drawCached), 补绘会与随后的 draw() 重复,
    // 所以先用反射判断该建筑类是否真的覆写了 drawCached(), 结果按类缓存。
    private static final arc.struct.ObjectMap<Class<?>, Boolean> cachedDrawOverride = new arc.struct.ObjectMap<>();

    /** 该建筑类是否覆写了 {@code drawCached()} (只有覆写者的贴图需要单独补绘)。 */
    private static boolean hasCustomDrawCached(Building b){
        Class<?> c = b.getClass();
        Boolean v = cachedDrawOverride.get(c);
        if(v == null){
            try{
                v = c.getMethod("drawCached").getDeclaringClass() != Building.class;
            }catch(Throwable t){
                v = false;
            }
            cachedDrawOverride.put(c, v);
        }
        return v;
    }

    // ===== 子世界护盾离屏后处理 =====
    //
    // 原版护盾 (ForceProjector / BaseShield / 护盾墙 / ForceFieldAbility 等) 在
    // animateShields 开启时只画一个 alpha=1 的纯色多边形 (Fill.poly / Fill.square),
    // 真正的"半透明 + 边缘高亮 + 斜向流光"外观来自 Renderer 在全帧末尾对
    // z ∈ [Layer.shields - 1, Layer.shields + 1] 的绘制做离屏后处理
    // (effectBuffer + Shaders.shield)。
    //
    // 子世界是一个嵌套子场景 (在单位的 Draw.draw 回调里、切到独立 batch 直渲染),
    // 它的绘制不进主批的 z 排序队列, 永远落在这个区间之外 —— 直接开动画分支只会得到
    // "完全不透明的色块", 关掉动画分支又只剩一圈描边 (没有流光)。
    //
    // 这里在子场景里额外做一遍同样的后处理: 清空离屏缓冲 → 只把护盾几何 (alpha=1)
    // 画进去 → 用 Shaders.shield 叠加回主帧缓冲。着色器读的是 Core.camera,
    // 所以建筑 pass 里是子世界相机 (流光相对甲板坐标连续), 单位 pass 里是主世界相机
    // (单位本来就在主世界坐标绘制) —— 观感与原版完全一致。

    /** 无参 drawShield() 方法缓存 (按建筑类)。 */
    private static final arc.struct.ObjectMap<Class<?>, Method> shieldMethodCache = new arc.struct.ObjectMap<>();

    /**
     * 该建筑类是否有无参 {@code drawShield()}。
     * <p>原版 {@code BaseShield}/{@code ForceProjector}、本模组 {@code ShieldWall}/{@code ClassicProjector}
     * 都把它单独抽成了方法; 找不到的方块 (护盾内联在 draw() 里的少数情况) 返回 null。</p>
     */
    private static Method shieldMethod(Class<?> c) {
        if (shieldMethodCache.containsKey(c)) return shieldMethodCache.get(c);

        Method m = null;
        for (Class<?> k = c; k != null && k != Building.class; k = k.getSuperclass()) {
            try {
                m = k.getDeclaredMethod("drawShield");
                m.setAccessible(true);
                break;
            } catch (NoSuchMethodException ignored) {
                // 继续往父类找
            } catch (Throwable ignored) {
                break;
            }
        }
        shieldMethodCache.put(c, m);
        return m;
    }

    /** 该建筑是否是"有护盾可画"的方块 (用于跳过没有护盾的子世界, 避免白跑后处理)。 */
    private static boolean hasShieldGeometry(Building b) {
        if (b instanceof mindustry.world.blocks.defense.ShieldWall.ShieldWallBuild sw) {
            return sw.shieldRadius > 0f;
        }
        return shieldMethod(b.getClass()) != null;
    }

    /** 只把护盾几何画进当前帧缓冲 (不画建筑本体), 供离屏后处理采样。 */
    private static void drawShieldGeometry(Building b) {
        // 原版 ShieldWall 的护盾内联在 draw() 里 (没有独立方法) → 复刻它的填充部分
        // (原版 ShieldWall.ShieldWallBuild#draw: Fill.square(x, y, shieldRadius * ts * size / 2))
        if (b instanceof mindustry.world.blocks.defense.ShieldWall.ShieldWallBuild sw) {
            if (sw.shieldRadius <= 0f) return;
            float radius = sw.shieldRadius * Vars.tilesize * sw.block.size / 2f;
            Draw.z(Layer.shields);
            // hit 在 Wall.WallBuild 里是 protected, 这里取不到 → 不额外混白,
            // 受击闪白仍由上面本体 pass 的描边表现
            Draw.color(sw.team.color);
            Fill.square(sw.x, sw.y, radius);
            Draw.reset();
            return;
        }

        Method m = shieldMethod(b.getClass());
        if (m == null) return;
        try {
            m.invoke(b);
        } catch (Throwable ignored) {
            // 反射失败当作没有护盾, 不影响建筑本体渲染
        }
    }

    /**
     * 甲板建筑护盾后处理。
     * <p>调用时相机/投影/世界都处于子世界上下文, 护盾几何自己就落在子世界坐标上,
     * 画进离屏缓冲后再用原版 {@link Shaders#shield} 叠加。</p>
     */
    private static void drawDeckBuildShields(Seq<Building> build) {
        boolean any = false;
        for (int i = 0; i < build.size; i++) {
            if (hasShieldGeometry(build.get(i))) {
                any = true;
                break;
            }
        }
        if (!any) return;

        boolean oldAnimate = Vars.renderer.animateShields;
        // 动画分支: 只画 alpha=1 的纯色几何 (后处理靠 a>0.9 判定边缘, 透明色拿不到)
        Vars.renderer.animateShields = true;

        Draw.flush();       // 已绘制的甲板内容先落到主帧缓冲
        Draw.sort(false);   // 关闭排序: 护盾几何立即写进离屏缓冲, 而不是排队等后处理结束

        Vars.renderer.effectBuffer.begin(Color.clear);
        Draw.reset();
        for (int i = 0; i < build.size; i++) {
            drawShieldGeometry(build.get(i));
        }
        Draw.flush();

        Vars.renderer.effectBuffer.end();
        Vars.renderer.effectBuffer.blit(Shaders.shield);

        Draw.reset();
        Draw.sort(true);
        Vars.renderer.animateShields = oldAnimate;
    }

    /** 该单位的护盾是否来自能力 (ForceFieldAbility / ShieldArcAbility), 即需要后处理的多边形护盾。 */
    private static boolean hasShieldAbility(Unit u) {
        for (Ability a : u.abilities) {
            if (a instanceof ForceFieldAbility || a instanceof ShieldArcAbility) return true;
        }
        return false;
    }

    /**
     * 甲板携带单位的护盾后处理。
     * <p>调用时相机/投影已还原成主世界 (单位坐标本来就是主世界坐标), 所以这里
     * 直接用主相机把护盾几何画进离屏缓冲, 再叠加 {@link Shaders#shield}。</p>
     */
    private static void drawDeckUnitShields(WorldUnitEntity w) {
        boolean any = false;
        for (int i = 0; i < w.subUnits.size; i++) {
            Unit u = w.subUnits.get(i);
            if (u.dead || !u.isAdded()) continue;
            if (hasShieldAbility(u)) {
                any = true;
                break;
            }
        }
        if (!any) return;

        boolean oldAnimate = Vars.renderer.animateShields;
        Vars.renderer.animateShields = true;

        Draw.flush();
        Vars.renderer.effectBuffer.begin(Color.clear);
        Draw.reset();

        for (int i = 0; i < w.subUnits.size; i++) {
            Unit u = w.subUnits.get(i);
            if (u.dead || !u.isAdded()) continue;
            for (Ability a : u.abilities) {
                if (a instanceof ForceFieldAbility || a instanceof ShieldArcAbility) {
                    Draw.reset();
                    a.draw(u);
                }
            }
        }
        Draw.flush();

        Vars.renderer.effectBuffer.end();
        Vars.renderer.effectBuffer.blit(Shaders.shield);

        Draw.reset();
        Vars.renderer.animateShields = oldAnimate;
    }


    // ===== 子世界光源坐标修正 =====
    //
    // 建筑 draw() 里调用 Drawf.light(x, y, ...) 时传入的是"子世界像素坐标",
    // 但原版 LightRenderer 只是把光源攒起来, 下一帧用主世界相机统一绘制 ——
    // 结果光晕出现在子世界原点 (地图左下角) 附近, 表现为"跑到大地左边很远的地方"。
    // 这里在建筑绘制结束后, 把本帧新增的圆形光源坐标逆变换回主世界;
    // 纹理/线段类光源的坐标被闭包捕获无法改写, 直接丢弃 (极少数情况, 且错位更难看)。
    private static Field lrCirclesField, lrCircleIndexField, lrLightsField, clXField, clYField;
    private static boolean lightReflectInited, lightReflectFailed;
    private static int lightCircleStart, lightRunnableStart;
    private static final Vec2 lightTmp = new Vec2();

    private static void initLightReflect(){
        if(lightReflectInited || lightReflectFailed) return;
        lightReflectInited = true;
        try{
            lrCirclesField = LightRenderer.class.getDeclaredField("circles");
            lrCircleIndexField = LightRenderer.class.getDeclaredField("circleIndex");
            lrLightsField = LightRenderer.class.getDeclaredField("lights");
            Class<?> circle = Class.forName("mindustry.graphics.LightRenderer$CircleLight");
            clXField = circle.getDeclaredField("x");
            clYField = circle.getDeclaredField("y");
            for(Field f : new Field[]{lrCirclesField, lrCircleIndexField, lrLightsField, clXField, clYField}){
                f.setAccessible(true);
            }
        }catch(Throwable t){
            lightReflectFailed = true;
            arc.util.Log.warn("[Create] 子世界光源坐标修正不可用: " + t);
        }
    }

    /** 记录子世界渲染开始前的光源游标 (圆形光源索引 + 闭包光源数量)。 */
    private static void subLightBegin(){
        initLightReflect();
        if(lightReflectFailed) return;
        try{
            LightRenderer lr = Vars.renderer.lights;
            lightCircleStart = lrCircleIndexField.getInt(lr);
            lightRunnableStart = ((Seq<?>) lrLightsField.get(lr)).size;
        }catch(Throwable t){
            lightReflectFailed = true;
        }
    }

    /**
     * 把子世界渲染期间新增的圆形光源坐标映射回主世界, 并丢弃无法改写的闭包光源。
     *
     * @param w  甲板单位 (主世界坐标/朝向)
     * @param r  子世界→主世界的旋转角 (rotation - 90°)
     * @param cx 子世界中心 x
     * @param cy 子世界中心 y
     */
    private static void subLightEnd(WorldUnitEntity w, float r, float cx, float cy){
        if(lightReflectFailed) return;
        try{
            LightRenderer lr = Vars.renderer.lights;
            Seq<?> circles = (Seq<?>) lrCirclesField.get(lr);
            int end = lrCircleIndexField.getInt(lr);
            for(int i = lightCircleStart; i < end && i < circles.size; i++){
                Object c = circles.items[i];
                float lx = clXField.getFloat(c), ly = clYField.getFloat(c);
                // 与 update() 的子世界→主世界映射完全一致: (sub - center).rotate(r) + unit
                lightTmp.set(lx - cx, ly - cy).rotate(r).add(w.x, w.y);
                clXField.setFloat(c, lightTmp.x);
                clYField.setFloat(c, lightTmp.y);
            }
            Seq<?> lights = (Seq<?>) lrLightsField.get(lr);
            if(lights.size > lightRunnableStart) lights.truncate(lightRunnableStart);
        }catch(Throwable t){
            lightReflectFailed = true;
        }
    }

    public WorldUnitType(String name) {
        super(name);
        constructor = WorldUnitEntity::create;
    }

    /**
     * ★ 覆写 createController: 未附身时返回"空控制器", 禁止 AI 自主移动.
     *
     * <p>问题背景: 世界单位 (terra) 由 TerraCore 创建时未指派给玩家, 因此引擎会给它
     * 分配默认 AI 控制器 —— v160 中 {@code UnitType.createController} 直接返回
     * {@code controller.get(unit)}: 玩家阵营的 terra 会拿到 {@code CommandAI},
     * 该 AI 在无指令时会自主索敌/寻路, 直接对本体调用 {@code move()},
     * 表现为"大地朝一个方向快速移动且停不下来".</p>
     *
     * <p>平台本应由玩家驱动, 未附身时应完全静止. 这里返回空控制器
     * (对齐 PU132 {@code unity/ai/EmptyAI} 语义): 不执行任何移动/索敌/寻路.
     * 附身时引擎会把 controller 换成 {@code Player} (isValidController()=true,
     * 不会被 resetController 覆盖), 玩家离开后 resetController 重新调用本方法,
     * 大地重新归于静止.</p>
     */
    @Override
    public UnitController createController(Unit unit) {
        return new EmptyController();
    }

    /**
     * 空控制器: 不做任何自主移动/索敌寻路, 大地保持静止 (PU132 EmptyAI 移植).
     *
     * <p>★ 必须继承 {@link CommandAI}: 原版框选/单选命令选中要求
     * {@code unit.isCommandable() == true} (UnitComp.isCommandable() 判断
     * controller 是否为 CommandAI 实例), 之前继承普通 AIController 导致
     * isCommandable() 恒为 false, 大地无法被框选下指令。附身 (ctrl/点击)
     * 要求的 {@code unit.isAI()} 对 CommandAI 同样成立, 一举两得。</p>
     *
     * <p>★ 但不能原样使用 CommandAI.updateUnit(): 它在巡逻/追击姿态下会
     * 自动索敌寻路, 大地会自己乱跑。本类覆写 updateUnit(), <b>只执行玩家
     * 显式下达的移动/攻击指令</b> (框选后右键产生的 targetPos/attackTarget),
     * 无指令时原地不动, 武器仍可原地自动索敌开火 (updateTargeting)。</p>
     */
    public static class EmptyController extends CommandAI {
        @Override
        public void updateUnit(){
            // 视觉与武器: 与 CommandAI/AIController 一致 —— 武器原地自动索敌开火
            updateVisuals();
            updateTargeting();

            // 特殊指令控制器 (装卸/修理等 UnitCommand 自带的执行器) 优先,
            // 与 CommandAI.updateUnit() 的命令控制器调度保持一致
            var curCommand = command;
            if(lastCommand != curCommand){
                lastCommand = curCommand;
                commandController = (curCommand == null ? null : curCommand.controller.get(unit));
            }
            if(commandController != null){
                if(commandController.unit() != unit) commandController.unit(unit);
                commandController.updateUnit();
                return;
            }

            // 清理无效攻击目标 (死亡/移除的目标不再追击)
            if(attackTarget != null && invalid(attackTarget)){
                attackTarget = null;
                targetPos = null;
            }

            // ★ 只执行玩家显式指令; 无指令时原地不动 ——
            //   CommandAI 默认的巡逻/追击自动寻路逻辑全部省略
            if(targetPos != null || attackTarget != null){
                defaultBehavior();
            }else{
                unit.updateBoosting(false);
            }
        }
    }

    /**
     * 重写drawBody: 在正常单位渲染后, 绘制子世界中的建筑物
     * <p>渲染 hack 原理 (PU132 UnityUnitType.drawBody):
     * <ol>
     *   <li>保存当前 camera.position 和 Draw.proj()</li>
     *   <li>计算偏移让子世界中心对齐单位平台位置 (subCX/subCY 含网格偏移)</li>
     *   <li>切换 Core.batch 到 SortedSpriteBatch, Draw.proj(camera) + rotate(r)</li>
     *   <li>Draw.sort(true) 开启 z 排序, 每个建筑画前重置 Draw.z(Layer.block)</li>
     *   <li>透明 quad 强制 batch 走完整混合管线 (PU132 blend 修复 trick)</li>
     *   <li>flush 后切回主 batch, 恢复 camera 和 proj</li>
     * </ol>
     *
     * <p>★ 子世界炮台发射的子弹不在投影里绘制 —— 子弹生成时就在主世界坐标,
     * 由主管线 (Layer.bullet) 自然渲染, 位置天然正确。</p>
     */
    /** 舰体发光层 (load() 时取得)。 */
    private arc.graphics.g2d.TextureRegion glowRegion;

    @Override
    public void load() {
        super.load();
        glowRegion = Core.atlas.find(name + "-glow");
    }

    /** 巨舰受击闪白减弱: 原版强度会让整个甲板在持续挨打时变成纯白。 */
    @Override
    public void applyColor(Unit unit) {
        super.applyColor(unit);
        if (unit.hitTime > 0f) Draw.mixcol(arc.graphics.Color.white, unit.hitTime * 0.18f);
    }

    private static final Vec2 subVec = new Vec2();

    /** 主世界坐标 → 子世界坐标 */
    private static Vec2 toSub(WorldUnitEntity w, float wx, float wy) {
        return subVec.set(wx - w.x, wy - w.y).rotate(-(w.rotation - 90f)).add(w.subCX(), w.subCY());
    }

    @Override
    public void drawBody(Unit unit) {
        float z = Draw.z();

        // 舰体发光槽 (四角悬浮推进器已移除, 只保留贴图外观与探照灯)
        // 先执行正常的单位 body 渲染
        super.drawBody(unit);

        if (unit instanceof WorldUnitEntity w && w.platW() > 0f) {
            Draw.z(z + 0.0002f);
            zzw.content.units.entities.TerraSystems.draw(w, glowRegion, speed);
            Draw.z(z);
        }

        // 世界单位: 渲染子世界建筑物
        if (unit instanceof WorldUnitEntity w) {
            Draw.draw(z + 0.0001f, () -> {
                Seq<Building> build = w.buildings;
                World world = w.unitWorld;
                if (world == null || build == null || build.isEmpty()) return;

                // ★ 子世界中心 (8x18 网格居中, 无偏移)
                float cx = w.subCX(), cy = w.subCY();
                float r = w.rotation - 90f;

                // 保存当前投影矩阵 (专用实例, 避开 Tmp.m1 —— 见 drawSavedProj 注释)
                Mat proj = drawSavedProj.set(Draw.proj());
                Vec2 cam = Core.camera.position;
                float camX = cam.x, camY = cam.y;
                float cw = Core.camera.width / 2f, ch = Core.camera.height / 2f;
                // ★ 必须在移动相机之前冲刷主批: 保证主世界已排队的顶点先落地,
                //   不会和随后切换批次绘制的子世界内容交错
                Draw.flush();
                Tmp.v2.set(-cx, -cy).rotate(r);
                Tmp.v1.set(unit).sub(camX, camY).add(cw, ch).add(Tmp.v2);
                cam.set(cw - Tmp.v1.x, ch - Tmp.v1.y);
                Core.camera.update();

                // ★ PU132 渲染方案: 切换到 SortedSpriteBatch —— 建筑内部 Draw.z 切层
                //   生效 (动画/发光/连线正确分层), flush 在单位之后 → 建筑整体在甲板之上
                Batch old = Core.batch;
                Core.batch = altBatch;

                // ★ 混合模式修复: altBatch 的 blending 字段会跨帧保留 (flushRequests 结束时
                //   恢复为 flush 前的值), 若上一帧某方块 draw() 泄漏了 additive 混合状态,
                //   本帧最后的白色纹理批 (护盾多边形/范围圈/线段等 Fill/Lines 原语,
                //   因无纹理切换而在 flush() 一次性渲染) 会以 preBlending=additive 渲染 ——
                //   additive(ONE,ONE) 完全忽略 alpha, 0.09 透明度的力墙护盾以全亮度
                //   叠加, 看起来就是"不透明实心色块" (建筑贴图随纹理切换分块渲染不受影响)。
                //   渲染开始时强制重置为 normal, 保证每一帧都从干净状态开始。
                Draw.blend();

                // ★ 清掉上一帧可能被某个方块 draw() 泄漏的 transform (平移/旋转/缩放),
                //   否则 altBatch 会带着脏变换跨帧累积, 整个子世界逐渐偏移到屏幕外
                Draw.trans(Tmp.m2.idt());

                Draw.proj(Core.camera);

                Draw.proj().rotate(r);

                Draw.sort(true);

                // ★ 电力连接线修复: 建筑的 draw() 内部会用 world.build(links) 查链接目标
                //   (如 PowerNode 的激光连线), 渲染期间切到子世界, 查询才落在子世界建筑上
                // ★ 统一经 WorldUnitEntity.pushWorld/popWorld 交换 (带深度计数, 真主世界存静态字段),
                //   即使某次渲染异常未恢复, 也会被 WorldUnitEntity.update() 开头的 healWorldLeak() 兜底
                WorldUnitEntity.pushWorld(world);

                // ★ 护盾: 子世界内容统一走"非动画"分支, 只作为底板 (淡填充 + 细描边),
                //   真正的半透明流光外观由下面的 drawDeckBuildShields / drawDeckUnitShields
                //   用原版离屏后处理补上 (见文件上方"子世界护盾离屏后处理"说明)。
                //   动画分支的 Fill.poly 是 alpha=1 纯色, 必须经 Renderer 的 effectBuffer +
                //   Shaders.shield 才会变成半透明; 嵌套子场景不在那个 z 区间里, 直接开就是色块。
                boolean oldAnimateShields = Vars.renderer.animateShields;
                Vars.renderer.animateShields = false;

                // ★ 记录光源游标: 建筑 draw() 里的 Drawf.light 用的是子世界坐标,
                //   绘制结束后统一映射回主世界 (否则光晕跑到地图左下角)
                subLightBegin();

                // ★ 建造模式: 子世界边缘呼吸虚线框 (提示当前可建造/拆除)
                //   虚线框相对平台往左下各偏移半格, 与实际网格覆盖区域一致
                //   (gridOffX/Y = -0.5 格, 平台原点在中心偏右上)
                if (w.buildMode) {
                    Draw.z(Layer.plans + 1f);
                    Draw.color(Pal.accent, 0.6f + Mathf.absin(Time.time, 4f, 0.4f));
                    Drawf.dashRect(Pal.accent, -Vars.tilesize / 2f - 2f, -Vars.tilesize / 2f - 2f, w.platW() + 4f, w.platH() + 4f);
                    Draw.color();
                }

                // 绘制建筑 (含传送带物品、炮台旋转等内部动画; 每个建筑前重置 z,
                // 建筑内部再自由切到 turretHeat/power 等层)
                for (int i = 0; i < build.size; i++) {
                    Building b = build.get(i);
                    Draw.z(Layer.block);

                    // ★ 补绘 drawCached 方块的静态贴图: 这些方块平时靠主世界区块缓存
                    //   画贴图 (电力节点/墙/路由器/核心/传送带等), draw() 里只剩动态部分
                    //   (电力节点仅剩电力连线 → 表现为"贴图透明但功能正常")。子世界建筑
                    //   不在主世界区块缓存里, 必须在这里手动补绘一次。
                    //   未覆写 drawCached() 的方块默认实现就是 draw() 本身, 跳过避免重复绘制
                    if (b.block.drawCached && hasCustomDrawCached(b)) {
                        b.drawCached();
                        Draw.z(Layer.block);
                    }

                    // ★ 光束端点子空间变换: TurretBuild.targetPos 是主世界坐标
                    //   (update 阶段写入的索敌/玩家瞄准点), 而本投影期望子世界坐标 ——
                    //   画激光/光束类武器前把端点逆变换回子空间, 画完恢复;
                    //   不变换时光束会连向偏离很远的主世界坐标方向 (端点两套坐标系混用)
                    boolean isTurret = b instanceof TurretBuild;
                    float aimX = 0f, aimY = 0f;
                    if (isTurret) {
                        TurretBuild t = (TurretBuild) b;
                        aimX = t.targetPos.x;
                        aimY = t.targetPos.y;
                        t.targetPos.set(aimX - w.x, aimY - w.y)
                            .rotate(-(w.rotation - 90f)).add(w.subCX(), w.subCY());
                    }

                    // 修复/牵引/建造类方块的光束终点是主世界里的单位, 绘制时临时换算到子世界
                    Unit beamTarget = b instanceof RepairPointBuild rp ? rp.target
                        : b instanceof TractorBeamBuild tb ? tb.target
                        : b instanceof BuildTurretBuild bt ? bt.following : null;
                    float ux = 0f, uy = 0f, urot = 0f, lx = 0f, ly = 0f, rpRot = 0f;
                    if (beamTarget != null) {
                        ux = beamTarget.x; uy = beamTarget.y; urot = beamTarget.rotation;
                        Vec2 local = toSub(w, ux, uy);
                        beamTarget.x = local.x; beamTarget.y = local.y;
                        beamTarget.rotation = urot - r;
                    }
                    if (b instanceof RepairPointBuild rp) {
                        rpRot = rp.rotation;
                        rp.rotation -= r;
                    }
                    if (b instanceof TractorBeamBuild tb) {
                        lx = tb.lastX; ly = tb.lastY;
                        Vec2 local = toSub(w, lx, ly);
                        tb.lastX = local.x; tb.lastY = local.y;
                    }

                    b.draw();

                    if (beamTarget != null) {
                        beamTarget.x = ux; beamTarget.y = uy; beamTarget.rotation = urot;
                    }
                    if (b instanceof RepairPointBuild rp) rp.rotation = rpRot;
                    if (b instanceof TractorBeamBuild tb) {
                        tb.lastX = lx; tb.lastY = ly;
                    }

                    if (isTurret) {
                        ((TurretBuild) b).targetPos.set(aimX, aimY);
                    }
                }

                // ★ 建筑护盾后处理: 只把护盾几何画进离屏缓冲, 再用原版 Shaders.shield
                //   叠加 (半透明填充 + 边缘高亮 + 斜向流光)。开启原版动画护盾时才有意义,
                //   关闭时保持上面"非动画"分支的原版描边外观
                boolean animatedShields = oldAnimateShields && Shaders.shield != null;
                if (animatedShields) {
                    drawDeckBuildShields(build);
                }

                // ★ 建造光束: 单位中心 → 正在建造/拆除的脚手架 (原版 BuilderComp.drawBuildingBeam 观感:
                // 橙色三角光束 + 目标方块角标 + 单位端脉冲方点, 拆除时红色)
                for (int i = 0; i < build.size; i++) {
                    Building b = build.get(i);
                    if (!(b instanceof mindustry.world.blocks.ConstructBlock.ConstructBuild cons)) continue;
                    boolean decons = cons.current == cons.previous;
                    float cx0 = w.subCX(), cy0 = w.subCY();
                    float rad = cons.block.size * Vars.tilesize / 2f;

                    Lines.stroke(1f, decons ? Pal.remove : Pal.accent);
                    Draw.z(Layer.buildBeam);
                    Draw.alpha(0.7f);
                    Drawf.buildBeam(cx0, cy0, b.x, b.y, rad);
                    Fill.square(cx0, cy0, 1.8f + Mathf.absin(Time.time, 2.2f, 1.1f), w.rotation + 45f);
                    Draw.reset();
                }

                // ★ 悬停高亮: 光标下的子世界建筑画选择框/射程圈 (复刻原版悬停效果)
                if (hoveredSubBuild != null && !hoveredSubBuild.dead
                    && w.ownsBuilding(hoveredSubBuild)) {
                    Draw.z(Layer.overlayUI);
                    hoveredSubBuild.drawSelect();
                }

                // ★ 配置可视化: 电力节点范围圈/可连节点方块等 (原版由 OverlayRenderer 在
                //   主世界上下文绘制, 子世界建筑会画到地图原点) —— 在投影 + 子世界上下文中绘制
                Building cfgSel = subConfig.getSelected();
                if (cfgSel != null && !cfgSel.dead && w.ownsBuilding(cfgSel)) {
                    Draw.z(Layer.overlayUI);
                    cfgSel.drawConfigure();
                    Draw.reset();
                }

                // ★ 放置预览: 建造模式下在子世界网格上画原版风格 ghost (投影上下文内,
                //   坐标即子世界坐标): 未拖拽 = 单格跟随光标; 拖拽放置 = 整条线的计划预览
                if (buildPreviewUnit == w && (subDragMode == dragNone || subDragMode == dragPlace)) {
                    Draw.z(Layer.plans);
                    for (int i = 0; i < subLinePlans.size; i++) {
                        BuildPlan plan = subLinePlans.get(i);
                        if (plan.block == null) continue;
                        boolean valid = w.canBuildSub(plan.block, plan.x, plan.y);
                        float px = plan.x * Vars.tilesize + plan.block.offset;
                        float py = plan.y * Vars.tilesize + plan.block.offset;

                        // 原版 Block.drawPlan 观感: 白色混合 + 呼吸; 无效时红色混合 + 红色底块
                        Draw.mixcol(!valid ? Pal.breakInvalid : Color.white,
                            (!valid ? 0.4f : 0.24f) + Mathf.absin(Time.globalTime, 6f, 0.28f));
                        Draw.rect(plan.block.fullIcon, px, py,
                            plan.block.rotate ? plan.rotation * 90f : 0f);
                        Draw.mixcol();
                        if (!valid) {
                            Draw.color(Pal.remove, 0.3f);
                            Fill.square(px, py, plan.block.size * Vars.tilesize / 2f);
                            Draw.color();
                        }

                        // ★ 原版方向箭头: rotate 且 drawArrow 的方块 (传送带/分拣器等),
                        //   画在线的最后一段 (悬停单格 = 该格), 与原版 drawBottom 观感一致
                        if (i == subLinePlans.size - 1 && plan.block.rotate && plan.block.drawArrow) {
                            drawSubPlanArrow(plan.block, plan.x, plan.y, plan.rotation, valid);
                        }
                    }
                    Draw.reset();
                }

                // ★ 拆除框选预览: 红色双层边框 + 框内建筑红色选中高亮 (复刻原版 drawBreakSelection)
                if (buildPreviewUnit == w && subDragMode == dragBreak) {
                    int maxLen = Math.max(w.unitWorld.width(), w.unitWorld.height());
                    Placement.NormalizeResult area = Placement.normalizeArea(
                        dragStartX, dragStartY, subDragCursorX, subDragCursorY, 0, false, maxLen);
                    Placement.NormalizeDrawResult rect = Placement.normalizeDrawArea(
                        Blocks.air, dragStartX, dragStartY, subDragCursorX, subDragCursorY, false, maxLen, 1f);

                    Draw.z(Layer.plans);
                    for (int x = area.x; x <= area.x2; x++) {
                        for (int y = area.y; y <= area.y2; y++) {
                            Tile t = w.unitWorld.tile(x, y);
                            if (t != null && t.build != null) {
                                Drawf.selected(x, y, t.block(), Pal.remove);
                            }
                        }
                    }
                    Lines.stroke(2f);
                    Draw.color(Pal.removeBack);
                    Lines.rect(rect.x, rect.y - 1, rect.x2 - rect.x, rect.y2 - rect.y);
                    Draw.color(Pal.remove);
                    Lines.rect(rect.x, rect.y, rect.x2 - rect.x, rect.y2 - rect.y);
                    Draw.reset();
                }

                // blend 修复 trick (PU132): 透明 quad 强制 batch 走完整混合管线,
                // 防止上一个 draw 的混合状态污染
                Draw.z(9999f);
                // ★ 同上: 结尾再次强制 normal —— 最后的白色纹理批 (护盾/圈线原语)
                //   以正常 alpha 混合渲染, 且 flushRequests 恢复的 preBlending 也是
                //   normal, 不会把污染状态带入下一帧
                Draw.blend();
                Draw.color(Color.clear);
                Fill.rect(0, 0, 0, 0);

                // ★ 甲板上的光学光束: 全局光束渲染在 Trigger.draw (早于建筑/单位) 里完成,
                //   层级低于甲板 → 会被甲板贴图完全遮住。这里把属于本子世界的光束
                //   在子世界投影内补绘一次 (端点做 主世界→子世界 逆变换)
                zzw.content.optics.LightRenderer.drawDeck(w.buildings, w.x, w.y, r, cx, cy);

                // ★ 光源坐标回写主世界 (必须在投影上下文内完成, 用本轮 r/cx/cy)
                subLightEnd(w, r, cx, cy);

                Draw.reset();
                Draw.flush();
                Draw.sort(false);

                WorldUnitEntity.popWorld();

                // 恢复 camera 和投影
                cam.set(camX, camY);
                Core.camera.update();
                Draw.proj(proj);
                Core.batch = old;

                // ★ 平台携带单位: 地面单位的自然渲染层 (groundUnit=60) 低于甲板
                //   (terra groundLayer=darkness+1=81), 会被甲板贴图完全盖住 ——
                //   在甲板之上手动补绘 (相机已还原, 单位坐标即主世界坐标, 无需投影变换)
                for (int i = 0; i < w.subUnits.size; i++) {
                    Unit u = w.subUnits.get(i);
                    if (u.dead || !u.isAdded()) continue;
                    Draw.z(Layer.darkness + 1.2f);
                    u.draw();
                }

                // ★ 携带单位的护盾后处理: 单位本体走的是"非动画"护盾 (淡填充 + 描边),
                //   这里再用原版 Shaders.shield 叠加半透明流光。相机/投影已还原成主世界,
                //   单位坐标本来就是主世界坐标, 直接画即可
                if (animatedShields) {
                    drawDeckUnitShields(w);
                }

                Vars.renderer.animateShields = oldAnimateShields;
            });
        }

        Draw.z(z);
    }

    // ===== 子世界原版化交互 =====
    //
    // 设计目标: 子世界和原世界的交互体验完全一样, 不用任何自定义 UI:
    // <ul>
    //   <li>悬停信息 → 原版右下角面板 (PlacementFragment), 由 WorldUnitEntity.display()
    //       委托给光标下的子世界建筑; 悬停建筑变化时反射失效面板缓存强制重建</li>
    //   <li>点击 → 原版配置界面 / 物品界面 (与原版点击方块相同)</li>
    //   <li>放置/拆除 → 平台区域整体接管: 光标在平台范围内时作用于子世界,
    //       预览吸附到子世界网格 (连续坐标映射, 支持平台自由移动和旋转)</li>
    //   <li>让位规则: 主世界该处有建筑时不接管 (玩家操作的是地面建筑)</li>
    // </ul>

    /** 当前悬停的子世界建筑 (悬停高亮 + 信息面板刷新用; drawBody 读取) */
    static Building hoveredSubBuild;
    /** 上次触发面板刷新的建筑 (变化时才反射刷新原版信息面板) */
    private static Building lastPanelBuild;
    /** 原版 PlacementFragment.lastDisplayState 字段缓存 (反射强制刷新悬停面板) */
    private static Field lastDisplayStateField;

    // ===== 高亮系统 (拒绝实体化时提示罪魁方块) =====

    /** 当前高亮的建筑 (召唤被拒时高亮多余的 TerraCore) */
    private static Building highlightBuild;
    /** 高亮剩余时间 (秒) */
    private static float highlightTimer = 0f;

    /**
     * 高亮指定建筑 3 秒 (闪烁选中框 + 脉冲填充, 原版 Drawf.selected 风格).
     * <p>TerraCore 召唤检查失败时调用, 告诉玩家是哪个大地核心导致无法组装。</p>
     */
    public static void highlightBlock(Building b) {
        highlightBuild = b;
        highlightTimer = 3f;
    }

    /** 高亮渲染 (每帧由 Trigger.draw 调用) */
    private static void drawHighlight() {
        if (highlightBuild == null || highlightTimer <= 0f) return;
        highlightTimer -= Time.delta;
        Building b = highlightBuild;
        if (b.dead || b.tile == null || b.tile.build != b) {
            highlightBuild = null;
            return;
        }

        Draw.z(Layer.overlayUI);
        float half = b.block.size * Vars.tilesize / 2f;
        float pulse = Mathf.absin(Time.time, 5f, 1f);

        // 呼吸填充 + 闪烁线框 (原版选中/悬停高亮的观感)
        Draw.color(Pal.accent, 0.25f + Mathf.absin(Time.time, 6f, 0.15f));
        Fill.square(b.x, b.y, half);
        Draw.color(Pal.accent);
        Lines.stroke(2f);
        Lines.square(b.x, b.y, half + 2f + pulse);
        Draw.reset();
    }

    // ===== 建造接管状态 =====

    /** 拖拽状态: 无 */
    private static final int dragNone = 0;
    /** 拖拽状态: 画线放置 (点击放置键 → 线预览 → 松开整条提交) */
    private static final int dragPlace = 1;
    /** 拖拽状态: 框选拆除 (点击拆解键 → 红框预览 → 松开拆除框内全部) */
    private static final int dragBreak = 2;

    /** 当前子世界拖拽模式 (复刻原版 DesktopInput 的拖线/框选体验) */
    private static int subDragMode = dragNone;
    /** 拖拽所属单位 */
    private static WorldUnitEntity subDragUnit;
    /** 拖拽起点 (子世界 tile 坐标) */
    private static int dragStartX, dragStartY;
    /** 框选拆除的当前光标 (子世界 tile 坐标) */
    private static int subDragCursorX, subDragCursorY;
    /** 拖拽中手动旋转覆盖 (按旋转键后预览/提交改用手动朝向, 同原版 overrideLineRotation) */
    private static boolean subOverrideLineRotation;
    /** 子世界预览计划 (悬停单格 / 拖拽画线共用, drawBody 投影上下文中绘制) */
    private static final Seq<BuildPlan> subLinePlans = new Seq<>();
    /** 悬停预览去重 (光标 tile/方块/朝向不变时跳过重算, 避免每帧分配) */
    private static int lastPreviewTx, lastPreviewTy, lastPreviewRot = -1;
    private static Block lastPreviewBlock;
    /** 预览所属单位 (handleSubWorldBuildInput 每帧写入, drawBody 读取绘制) */
    private static WorldUnitEntity buildPreviewUnit;
    /** 临时坐标缓冲 (避免每帧分配) */
    private static final Vec2 tmpVec = new Vec2();

    /**
     * 主世界朝向 → 子世界内部朝向换算.
     * <p>子世界渲染时投影旋转 r = 单位朝向 - 90°, 建筑视觉朝向 = 内部朝向×90° + r;
     * 要求视觉朝向 = 玩家选择的朝向, 反解内部朝向 (按最近 90° 步进近似)。</p>
     */
    private static int subRotation(WorldUnitEntity w, int rot) {
        int steps = Math.round(w.rotation / 90f) & 3;
        return Mathf.mod(rot - steps + 1, 4);
    }

    /**
     * 把光标的子世界 tile 坐标钳制到平台网格内 (按方块尺寸收紧).
     * <p>甲板贴图上的棋盘格区域比实际建造网格略微外扩 (底边约一格), 光标落在这一圈
     * "看着是甲板" 的边缘带时, 取整得到的 tile 会落到网格外 → 预览消失/永远无效.
     * 这里把坐标吸附到最近的可落位格 (多方块按 {@link #canBuildSub} 的
     * {@code offset = -(size-1)/2} 铺开规则收紧), 让最外一圈也能正常建造.</p>
     */
    private static int clampSubX(WorldUnitEntity w, int x, Block block) {
        int size = block == null ? 1 : block.size;
        int offset = -(size - 1) / 2;
        return Mathf.clamp(x, -offset, Math.max(-offset, w.unitWorld.width() - size - offset));
    }

    private static int clampSubY(WorldUnitEntity w, int y, Block block) {
        int size = block == null ? 1 : block.size;
        int offset = -(size - 1) / 2;
        return Mathf.clamp(y, -offset, Math.max(-offset, w.unitWorld.height() - size - offset));
    }

    /**
     * 建造接管主逻辑 (每帧由 {@link #updateInteraction} 调用).
     * <p>复刻原版拖拽体验 (光标落在平台范围内时作用于子世界):
     * <ul>
     *   <li>放置: 点击放置键开始拖拽 → 整条线预览 (松开前不落块) → 松开提交整条线;</li>
     *   <li>拆除: 点击拆解键开始框选 → 红框预览 → 松开拆除框内全部建筑;</li>
     *   <li>未按住时: 选中方块的 ghost 单格预览跟随光标 (原版放置观感)。</li>
     * </ul>
     * 拖拽一旦开始, 光标移出平台也继续 (坐标连续映射, 与原版拖出地图边缘的行为一致);
     * 松开时越界计划由 placeSub 的边界检查自然丢弃。平台可自由移动和旋转,
     * 通过连续坐标映射 ({@link WorldUnitEntity#worldToSubPixel}) 把光标换算到子世界网格。</p>
     */
    private static void handleSubWorldBuildInput(float mx, float my) {
        InputHandler in = Vars.control == null ? null : Vars.control.input;
        if (in == null || Vars.player == null || Vars.player.dead()) {
            resetSubDrag();
            buildPreviewUnit = null;
            return;
        }

        int mtx = World.toTile(mx), mty = World.toTile(my);

        // 查找光标所在的平台 (多单位时取第一个);
        // ★ 让位规则: 主世界该处 tile 上有建筑时不接管 (玩家想操作的是地面建筑)
        WorldUnitEntity hit = null;
        if (Vars.world.build(mtx, mty) == null) {
            for (Unit u : Groups.unit) {
                if (u instanceof WorldUnitEntity w && w.unitWorld != null
                    && w.team() == Vars.player.team()
                    && w.worldToSubPixel(mx, my, tmpVec)) {
                    hit = w;
                    break;
                }
            }
        }

        // ★ 建造模式 gate: 玩家附生该单位且建造模式已激活才能建造/拆除
        //   (未附生/未激活时只保留方块交互: 悬停/点击配置/物品界面)
        boolean buildActive = hit != null && hit.buildMode && hit == Vars.player.unit()
                              && !Core.scene.hasMouse();
        int tx = 0, ty = 0;
        if (hit != null) {
            // ★ 钳制到网格内: 甲板边缘带 (贴图上看着能建、实际在网格外) 吸附到最近可落位格
            tx = clampSubX(hit, World.toTile(tmpVec.x), in.block);
            ty = clampSubY(hit, World.toTile(tmpVec.y), in.block);
        }

        // ★ 移动端没有右键: 触屏的"左键"(select) 点击/按住是唯一建造手势, 拆除与否由
        //   input.isBreaking() 决定 (移动端 breakmode 按钮只把 mode 切到 breaking,
        //   已选方块仍留在 block 里; 且触屏永远产生不了 mouseRight → 桌面端的
        //   !isPlacing() + breakBlock 判定在移动端恒不成立, 表现为"只能放置、不能拆除")
        boolean mobile = Vars.mobile;
        boolean breakGesture = mobile ? in.isBreaking() : !in.isPlacing();
        arc.input.KeyBind breakKey = mobile ? Binding.select : Binding.breakBlock;

        // ===== 拖拽开始 =====
        if (subDragMode == dragNone) {
            if (buildActive && in.isPlacing() && in.block != null && Core.input.keyTap(Binding.select)) {
                subDragMode = dragPlace;
                subDragUnit = hit;
                dragStartX = tx;
                dragStartY = ty;
                subOverrideLineRotation = false;
            } else if (buildActive && breakGesture && Core.input.keyTap(breakKey)) {
                // ★ 原版右键语义 (DesktopInput 分支顺序): deselect 与 breakBlock 同绑右键,
                //   放置模式下右键先命中 deselect 分支 = 取消选中方块 (不开始拆除);
                //   未选中放置方块时右键才是框选拆除 —— 这里同步该顺序 (桌面端)
                subDragMode = dragBreak;
                subDragUnit = hit;
                dragStartX = tx;
                dragStartY = ty;
                subDragCursorX = tx;
                subDragCursorY = ty;
            }
        }

        // ===== 拖拽进行 / 提交 =====
        if (subDragMode == dragPlace) {
            if (in.block == null) {
                // ★ 拖线中右键取消 (原版: deselect 置 block=null → 松开时不 flush, 线清空)
                resetSubDrag();
                buildPreviewUnit = null;
            } else {
                buildPreviewUnit = subDragUnit;
                if (Core.input.keyDown(Binding.select)) {
                    // 光标移出平台也继续拖拽 (worldToSubPixel 越界时仍写出连续映射坐标),
                    // 端点同样钳制到网格, 拖到甲板外时线在边界处收住
                    subDragUnit.worldToSubPixel(mx, my, tmpVec);
                    updateSubLinePlans(subDragUnit, in.block, dragStartX, dragStartY,
                        clampSubX(subDragUnit, World.toTile(tmpVec.x), in.block),
                        clampSubY(subDragUnit, World.toTile(tmpVec.y), in.block), in.rotation);
                    // 拖拽中手动旋转 → 后续预览/提交改用手动朝向 (原版 overrideLineRotation 行为)
                    if ((int)Core.input.axisTap(Binding.rotate) != 0) {
                        subOverrideLineRotation = true;
                    }
                } else {
                    commitSubPlace(subDragUnit, subLinePlans);
                    resetSubDrag();
                    buildPreviewUnit = null;
                }
            }
        } else if (subDragMode == dragBreak) {
            buildPreviewUnit = subDragUnit;
            // 移动端同时接受任意触点按住 (触屏按住期间 keyDown(select) 未必逐帧稳定)
            boolean holding = Core.input.keyDown(breakKey) || (mobile && Core.input.isTouched());
            if (holding) {
                subDragUnit.worldToSubPixel(mx, my, tmpVec);
                // 拆除框选端点同样钳制, 框不出网格 (避免外侧越界格被反复判无效)
                subDragCursorX = clampSubX(subDragUnit, World.toTile(tmpVec.x), null);
                subDragCursorY = clampSubY(subDragUnit, World.toTile(tmpVec.y), null);
            } else {
                commitSubBreak(subDragUnit, dragStartX, dragStartY, subDragCursorX, subDragCursorY);
                resetSubDrag();
                buildPreviewUnit = null;
            }
        } else {
            buildPreviewUnit = null;
            // 未拖拽: 建造模式下 ghost 单格预览跟随光标 (原版放置观感);
            // 光标 tile/方块/朝向未变化时跳过重算 (悬停每帧调用, 避免无谓分配)
            if (buildActive && in.isPlacing() && in.block != null) {
                int rot = subRotation(hit, in.rotation);
                if (tx != lastPreviewTx || ty != lastPreviewTy || rot != lastPreviewRot
                    || in.block != lastPreviewBlock) {
                    lastPreviewTx = tx;
                    lastPreviewTy = ty;
                    lastPreviewRot = rot;
                    lastPreviewBlock = in.block;
                    updateSubLinePlans(hit, in.block, tx, ty, tx, ty, in.rotation);
                }
                buildPreviewUnit = hit;
            }
        }

        // plans 清扫 (原版输入在主世界网格产生的计划): 建造模式整体屏蔽, 平时防平台下误建
        sweepPlans();
    }

    /**
     * 重算子世界预览计划 (复刻原版 InputHandler.iterateLine 的子世界版).
     * <p>支持直线 (Bresenham, 与原版 normalizeLine 同源) 和矩形放置 (allowRectanglePlacement);
     * 旋转沿用原版规则: 起点==终点 或 手动旋转覆盖时用玩家所选朝向, 否则朝向跟随拖拽方向
     * (Tile.relativeTo 指向线上的下一个点, 与原版传送带画线一致); 多方块计划相互重叠时跳过
     * (原版 Tmp.r3 防重叠逻辑)。</p>
     * <p>差异: 原版按住 diagonalPlacement 走 pathfindLine (A* 寻路查询主世界), 子世界
     * 坐标系独立, 这里退化为普通直线 (仅影响按住对角线键拖传送带的视觉路径)。</p>
     */
    private static void updateSubLinePlans(WorldUnitEntity w, Block block,
                                           int startX, int startY, int endX, int endY, int inRot) {
        subLinePlans.clear();
        if (w == null || w.unitWorld == null || block == null) return;

        int defaultRot = subRotation(w, inRot);
        boolean diagonal = Core.input.keyDown(Binding.diagonalPlacement);

        Seq<Point2> points;
        if (block.allowRectanglePlacement) {
            points = Placement.normalizeRectangle(startX, startY, endX, endY, block.size);
        } else {
            points = Placement.normalizeLine(startX, startY, endX, endY);
        }

        // ★ changePlacementPath (部分方块查 world.tile) 与 blockreplace (getReplacement 查
        //   req.tile()) 都依赖世界查询 —— 必须切到子世界执行, 否则落在主世界坐标上错乱
        World ow = Vars.world;
        Vars.world = w.unitWorld;
        try {
            block.changePlacementPath(points, defaultRot, diagonal);

            // 基准朝向 (原版规则, 在子世界空间内计算 —— 保证画出的线在平台网格上是直的)
            float angle = Angles.angle(startX, startY, endX, endY);
            int baseRot = (!subOverrideLineRotation && !(startX == endX && startY == endY))
                ? ((int)((angle + 45f) / 90f)) % 4
                : defaultRot;

            Tmp.r3.set(-1, -1, 0, 0);

            for (int i = 0; i < points.size; i++) {
                Point2 point = points.get(i);

                // 多方块计划重叠: 与前一个已入列计划的占用区重叠 → 跳过 (原版同款防重叠)
                if (block.size > 1 && Tmp.r2.setSize(block.size * Vars.tilesize)
                    .setCenter(point.x * Vars.tilesize + block.offset, point.y * Vars.tilesize + block.offset)
                    .overlaps(Tmp.r3)) {
                    continue;
                }

                Point2 next = i == points.size - 1 ? null : points.get(i + 1);
                int rot = baseRot;
                if (!subOverrideLineRotation && !block.ignoreLineRotation && next != null) {
                    int result = Tile.relativeTo(point.x, point.y, next.x, next.y);
                    if (result != -1) rot = result;
                }

                BuildPlan plan = new BuildPlan(point.x, point.y, rot, block, block.nextConfig());
                plan.animScale = 1f;
                subLinePlans.add(plan);

                Tmp.r3.setSize(block.size * Vars.tilesize)
                    .setCenter(point.x * Vars.tilesize + block.offset, point.y * Vars.tilesize + block.offset);
            }

            // ★ 原版 updateLine 的 blockreplace 设置: 交叉的传送带自动换关节等
            //   (getReplacement 基于 plans 表 + req.tile() 查询)
            if (Core.settings.getBool("blockreplace")) {
                subLinePlans.each(plan -> {
                    Block replace = plan.block.getReplacement(plan, subLinePlans);
                    if (replace.unlockedNow()) {
                        plan.block = replace;
                    }
                });
            }
        } finally {
            Vars.world = ow;
        }
    }

    /**
     * 提交子世界拖拽放置: 逐个计划落位.
     * <p>placeSub 自带占用去重 / quickRotate / 脚手架流程, 与原版 flushPlans 等价;
     * 完成后触发原版 LineConfirmEvent (个别方块监听此事件做收尾)。</p>
     */
    private static void commitSubPlace(WorldUnitEntity w, Seq<BuildPlan> plans) {
        if (w == null || w.unitWorld == null) return;
        for (int i = 0; i < plans.size; i++) {
            BuildPlan plan = plans.get(i);
            if (plan.block == null) continue;
            w.placeSub(plan.block, plan.x, plan.y, plan.rotation, plan.config);
        }
        Events.fire(new EventType.LineConfirmEvent());
    }

    /**
     * 提交子世界框选拆除: 矩形内每个 tile 调用 breakSub.
     * <p>主大地核心保护 / 队伍检查 / 拆除中脚手架去重都在 breakSub 内部,
     * 与原版 removeSelection 的逐格 tryBreakBlock 等价。</p>
     */
    private static void commitSubBreak(WorldUnitEntity w, int x1, int y1, int x2, int y2) {
        if (w == null || w.unitWorld == null) return;
        int maxLen = Math.max(w.unitWorld.width(), w.unitWorld.height());
        Placement.NormalizeResult area = Placement.normalizeArea(x1, y1, x2, y2, 0, false, maxLen);
        for (int x = area.x; x <= area.x2; x++) {
            for (int y = area.y; y <= area.y2; y++) {
                if (w.valid(x, y)) w.breakSub(x, y);
            }
        }
    }

    /** 复位子世界拖拽状态 */
    private static void resetSubDrag() {
        subDragMode = dragNone;
        subDragUnit = null;
        subLinePlans.clear();
    }

    /**
     * plans 清扫: 原版输入在主世界网格产生的建造计划 (点击/拖线 flush/蓝图粘贴) 按规则处理.
     * <p>★ 附生建造模式: 主世界建造完全屏蔽, 计划一律清除 —— 原版拖线 flush 出的计划也在这
     * 拦下, 子世界内的拖拽放置由 {@link #commitSubPlace} 直接落位。两套路径不再叠加:
     * 否则计划转译 (按主世界网格旋转换算) 与子世界直绘拖拽会因换算差异在同一格上先后落位,
     * 触发 quickRotate 把刚放好的方块转错方向。</p>
     * <p>★ 未激活建造模式: 只移除落在平台区域的计划 (防止把方块建到平台下方的主世界 tile 上;
     * terra buildSpeed=0 无法自行推进, 残留计划会卡出永远 0% 的脚手架), 平台外计划照常保留。</p>
     */
    private static void sweepPlans() {
        Unit pu = Vars.player.unit();
        if (pu == null || pu.plans.size <= 0) return;

        boolean controllingBuild = pu instanceof WorldUnitEntity cw && cw.buildMode;
        if (controllingBuild) {
            pu.plans.clear();
            return;
        }

        for (int i = pu.plans.size - 1; i >= 0; i--) {
            BuildPlan plan = pu.plans.get(i);
            for (Unit u : Groups.unit) {
                if (u instanceof WorldUnitEntity w && w.unitWorld != null
                    && w.team() == Vars.player.team()
                    && w.worldToSubPixel(plan.x * Vars.tilesize + Vars.tilesize / 2f,
                                         plan.y * Vars.tilesize + Vars.tilesize / 2f, tmpVec)) {
                    pu.plans.removeIndex(i);
                    break;
                }
            }
        }
    }

    /**
     * 反射清空原版 PlacementFragment.lastDisplayState, 强制悬停信息面板重建.
     * <p>面板按 displayState 对象是否变化决定是否重建 —— 悬停平台上的不同建筑时
     * displayState 恒为本单位, 需手动失效才能切换显示的建筑。</p>
     */
    private static void invalidateHoverPanel() {
        try {
            if (lastDisplayStateField == null) {
                lastDisplayStateField = PlacementFragment.class.getDeclaredField("lastDisplayState");
                lastDisplayStateField.setAccessible(true);
            }
            lastDisplayStateField.set(ui.hudfrag.blockfrag, null);
        } catch (Throwable ignored) {
        }
    }

    // ===== 子世界建筑 UI (配置界面/物品栏, 自适应定位 + 取物) =====

    /** 子世界建筑配置界面 (电力节点手动连接的配置宿主; 配置可视化由 drawBody 在投影内绘制) */
    private static final SubConfigFragment subConfig = new SubConfigFragment();
    /** 子世界建筑物品栏 (容器/仓库取物; 原版 requestItem 的距离校验按子世界坐标算, 永远失败) */
    private static final SubInventoryFragment subInv = new SubInventoryFragment();

    /**
     * 安装子世界建筑 UI: 配置界面 + 物品栏表加入场景根部, 注入投影坐标解析器.
     * <p>★ 为什么不用原版 config/inv Fragment: 原版按建筑自身 x/y 定位 (子世界坐标 →
     * 地图原点), 取物有主世界距离校验 (永远失败), 配置可视化画在地图原点 ——
     * 三个问题都源于"子世界建筑坐标不在主世界坐标系", 独立 Fragment 一次解决。</p>
     */
    private static void installSubUi() {
        if (Core.scene == null) return;

        subConfig.build(Core.scene.root);
        subInv.build(Core.scene.root);

        // 子世界建筑 → 投影后主世界坐标 (非子世界建筑返回 null → UI 走原版行为)
        SubInventoryFragment.subPositionResolver = b -> {
            WorldUnitEntity owner = findSubOwner(b);
            return owner == null ? null : projectToOwner(owner, b, new Vec2());
        };
    }

    /** 查找建筑所属的世界单位 (O(建筑数) 遍历, 每帧最多调用几次) */
    public static WorldUnitEntity findSubOwner(Building b) {
        if (b == null || b.dead) return null;
        for (Unit u : Groups.unit) {
            if (u instanceof WorldUnitEntity w && w.unitWorld != null && w.ownsBuilding(b)) {
                return w;
            }
        }
        return null;
    }

    /** 子世界建筑坐标 → 投影后的主世界坐标 (绕单位中心旋转, 与渲染投影公式一致) */
    public static Vec2 projectToOwner(WorldUnitEntity w, Building b, Vec2 out) {
        return out.set(b.x - w.subCX(), b.y - w.subCY()).rotate(w.rotation - 90f).add(w.x, w.y);
    }

    /**
     * 每帧更新: 子世界原版化交互主入口.
     * <p>需要在模组初始化时用 Events.run(Trigger.update, WorldUnitType::updateInteraction) 注册。</p>
     */
    public static void updateInteraction() {
        if (!Vars.state.isPlaying()) return;

        // ★ 建造权限与附生绑定: 未被玩家附生的大地单位自动关闭建造模式 ——
        //   玩家一次只能附生一个单位, 天然保证"最多一个大地核心处于建造状态";
        //   玩家脱离附生 (换控其他单位/死亡) 时立即收回建造权限
        Unit pu = Vars.player.unit();
        for (Unit u : Groups.unit) {
            if (u instanceof WorldUnitEntity w && w.buildMode && u != pu) {
                w.buildMode = false;
            }
        }

        float mx = Core.input.mouseWorldX(), my = Core.input.mouseWorldY();

        // ★ 建造接管: 光标在平台范围时, 放置/拆除/预览直接作用于子世界
        handleSubWorldBuildInput(mx, my);

        // 悬停检测: 查找光标下的子世界建筑
        hoveredSubBuild = null;
        if (!Core.scene.hasMouse()) {
            for (Unit unit : Groups.unit) {
                if (unit instanceof WorldUnitEntity w && w.unitWorld != null && !w.buildings.isEmpty()) {
                    Building b = w.buildingAt(mx, my);
                    if (b != null) {
                        hoveredSubBuild = b;
                        break;
                    }
                }
            }
        }

        // ★ 悬停建筑变化 → 反射刷新原版信息面板 (面板重建时调用单位 display() → 委托给悬停建筑)
        if (hoveredSubBuild != lastPanelBuild) {
            lastPanelBuild = hoveredSubBuild;
            invalidateHoverPanel();
        }

        // ★ 点击子世界建筑: 打开配置 UI / 物品界面 (同原版点击方块);
        // 放置/拆除模式下不拦截, 避免和原版操作冲突
        boolean busy = Vars.control.input != null &&
                       (Vars.control.input.isPlacing() || Vars.control.input.isBreaking());

        // ★ 点击游戏世界空白处 → 关闭子世界配置界面 (原版 tileTapped(null) → hideConfig 行为;
        //   子世界配置界面由本类管理, 原版输入不会关它)
        if (subConfig.isShown() && hoveredSubBuild == null && !busy
            && Core.input.justTouched() && !Core.scene.hasMouse()) {
            subConfig.hideConfig();
        }

        if (hoveredSubBuild != null) {
            if (Core.input.justTouched() && !Core.scene.hasMouse() && !busy) {
                Building found = hoveredSubBuild;

                // ★ 点击主大地核心 → 弹出建造模式开关按钮 (不打开配置界面)
                WorldUnitEntity coreOwner = null;
                for (Unit unit : Groups.unit) {
                    if (unit instanceof WorldUnitEntity w && w.mainCore == found) {
                        coreOwner = w;
                        break;
                    }
                }
                if (coreOwner != null) {
                    // ★ 建造模式按钮仅对附生该单位的玩家开放 (未附生时点主核心无反应 ——
                    //   建造/拆除权限全部与附生状态绑定, 防止远处遥控开启建造模式)
                    if (coreOwner == Vars.player.unit()) {
                        showBuildModePrompt(coreOwner);
                    } else if (coreOwner.team == Vars.player.team() && !Vars.control.input.commandMode
                        && !Core.input.keyDown(Binding.control)) {
                        // 未操控时点击大地核心 → 收起变回方块
                        WorldUnitEntity target = coreOwner;
                        Core.app.post(() -> {
                            if (!target.isAdded() || target.isPlayer()) return;
                            if (target.deploy()) {
                                subConfig.forceHide();
                                subInv.hide();
                                hoveredSubBuild = null;
                                Vars.ui.showInfoFade("大地核心已收起");
                            } else {
                                Vars.ui.showInfoFade("下方空间不足或不可放置，无法收起");
                            }
                        });
                    }
                    return;
                }

                // ★ 延迟打开配置界面 (Core.app.post): Trigger.update 早于原版输入处理,
                //   同帧原版点击空地会触发 tileTapped(null) → hideConfig 把刚打开的
                //   界面立即关掉 (表现为"配置界面打不开"); post 到帧末尾打开则不会被关。
                //   ★ 已有配置界面打开时, 必须在本帧同步捕获选中建筑 (原版 tileTapped(null)
                //   随后会把它关掉), 复刻原版 tileTapped 的 onConfigureBuildTapped 流程:
                //   电力节点 → 点范围内另一个节点 = 连接 (返回 false), 双击自身 = 汇总/清除
                //   链接, 其余返回 true = 切换选中
                Building selectedConfig = subConfig.isShown() ? subConfig.getSelected()
                    : (Vars.control.input.config.isShown() ? Vars.control.input.config.getSelected() : null);
                Core.app.post(() -> {
                    if (found.dead) return;

                    if (selectedConfig != null && selectedConfig.isValid()) {
                        // 电力节点 configure/getPotentialLinks 内部有 world.build 查询
                        // → 选中建筑属于子世界时切到其子世界执行
                        WorldUnitEntity owner = findSubOwner(selectedConfig);
                        World ow = Vars.world;
                        if (owner != null) Vars.world = owner.unitWorld;
                        boolean switchSel;
                        try {
                            switchSel = selectedConfig.onConfigureBuildTapped(found);
                        } finally {
                            Vars.world = ow;
                        }

                        if (switchSel) {
                            // 切换选中 (原版: 只在 configurable 时 showConfig)
                            if (found.block.configurable && found.shouldShowConfigure(Vars.player)) {
                                found.block.configureSound.at(mx, my);
                                openSubConfig(found);
                            }
                        } else if (found != selectedConfig) {
                            // 连接成功 (原版保留配置界面方便继续连下一个) ——
                            // 本帧原版 tileTapped(null) 已把它关掉, 这里重新打开
                            if (selectedConfig.block.configurable && selectedConfig.isValid()) {
                                openSubConfig(selectedConfig);
                            }
                        }
                        // found == selectedConfig: 双击自身 → deselect 意图, 保持关闭
                        return;
                    }

                    if (found.block.configurable && found.shouldShowConfigure(Vars.player)) {
                        // 原版 tileTapped 的配置音效 (在点击的主世界位置播放)
                        found.block.configureSound.at(mx, my);
                        openSubConfig(found);
                    } else {
                        // 非配置建筑: 显示物品栏 (子世界版, 支持拿取物品)
                        subInv.showFor(found);
                    }
                });
            }
        }
    }

    /** 打开建筑配置: 子世界建筑走子世界 Fragment (可视化由 drawBody 在投影内绘制) */
    private static void openSubConfig(Building b) {
        subConfig.showConfig(b);
    }

    /**
     * 子世界预览的方向箭头 (复刻原版 InputHandler.drawArrow, 在投影上下文中绘制):
     * "place-arrow" 贴图画在方块朝向一侧边缘, 阴影层 + 主层, 无效时红色.
     */
    private static void drawSubPlanArrow(Block block, int x, int y, int rotation, boolean valid) {
        float trns = (block.size / 2) * Vars.tilesize;
        int dx = Geometry.d4(rotation).x, dy = Geometry.d4(rotation).y;
        float offsetx = x * Vars.tilesize + block.offset + dx * trns;
        float offsety = y * Vars.tilesize + block.offset + dy * trns;

        Draw.color(!valid ? Pal.removeBack : Pal.accentBack);
        TextureRegion regionArrow = Core.atlas.find("place-arrow");

        Draw.rect(regionArrow, offsetx, offsety - 1,
            regionArrow.width * regionArrow.scl(), regionArrow.height * regionArrow.scl(),
            rotation * 90 - 90);

        Draw.color(!valid ? Pal.remove : Pal.accent);
        Draw.rect(regionArrow, offsetx, offsety,
            regionArrow.width * regionArrow.scl(), regionArrow.height * regionArrow.scl(),
            rotation * 90 - 90);
    }

    // ===== 建造模式开关按钮 (点击主核心弹出) =====

    /** 当前弹出的建造模式按钮面板 */
    private static Table buildModeTable;
    /** 面板对应的单位 */
    private static WorldUnitEntity buildModeUnit;
    /** 跳过弹出当次点击 (防止弹出帧的 justTouched 立即触发"点击外部收起") */
    private static boolean suppressPromptClick = false;

    /**
     * 弹出建造模式开关按钮面板 (屏幕中下方, 点击主核心时调用).
     * <p>按钮文本随当前状态切换: "进入建造模式" / "退出建造模式";
     * 点击按钮 toggle buildMode 并收起; 点击面板外任意处也收起;
     * 单位死亡自动收起。</p>
     */
    private static void showBuildModePrompt(WorldUnitEntity w) {
        hideBuildModePrompt();
        buildModeUnit = w;
        suppressPromptClick = true;

        buildModeTable = new Table(Tex.buttonEdge2);
        buildModeTable.defaults().pad(4f);
        buildModeTable.add("[accent]" + w.type.localizedName).padBottom(4f).row();
        buildModeTable.button(w.buildMode ? "退出建造模式" : "进入建造模式", () -> {
            w.buildMode = !w.buildMode;
            // ★ 唯一性: 开启时自动关闭其他大地核心的建造模式 (一次最多一个处于建造状态)
            if (w.buildMode) {
                for (Unit u : Groups.unit) {
                    if (u instanceof WorldUnitEntity o && o != w && o.buildMode) {
                        o.buildMode = false;
                    }
                }
            }
            hideBuildModePrompt();
        }).size(180f, 44f);

        buildModeTable.update(() -> {
            // 单位死亡 / 核心丢失 / 玩家脱离附生 → 收起面板
            if (buildModeUnit == null || buildModeUnit.dead || !buildModeUnit.isAdded()
                || buildModeUnit.mainCore == null || buildModeUnit.mainCore.dead
                || Vars.player.unit() != buildModeUnit) {
                hideBuildModePrompt();
                return;
            }
            // 跳过弹出当次点击
            if (suppressPromptClick) {
                suppressPromptClick = false;
                return;
            }
            // 点击面板外 (游戏世界) → 收起; 点击面板本身由按钮 handler 处理
            if (Core.input.justTouched() && !Core.scene.hasMouse()) {
                hideBuildModePrompt();
            }
        });

        buildModeTable.pack();
        Core.scene.add(buildModeTable);
        buildModeTable.setTranslation(Core.scene.getWidth() / 2f - buildModeTable.getWidth() / 2f,
                                      Core.scene.getHeight() * 0.3f);
        buildModeTable.toFront();
    }

    /** 收起建造模式按钮面板 */
    private static void hideBuildModePrompt() {
        if (buildModeTable != null) {
            buildModeTable.remove();
            buildModeTable = null;
        }
        buildModeUnit = null;
    }

    /**
     * 注册交互系统: 挂载 Trigger.update (交互轮询) 和 Trigger.draw (高亮渲染) 回调。
     * <p>世界单位的子世界建筑不在主世界 tile 上, 原版输入系统找不到它们,
     * 因此通过每帧轮询实现悬停/点击/建造交互 (与 PU132 原版思路一致)。</p>
     */
    public static void registerInteraction() {
        Events.run(Trigger.update, WorldUnitType::updateInteraction);
        Events.run(Trigger.draw, WorldUnitType::drawHighlight);
        installInputPatch();
        installSubUi();
    }

    /** 输入补丁是否已安装 (ClientLoadEvent 只触发一次, 标记防重入) */
    private static boolean inputPatched = false;

    /**
     * 替换桌面输入处理器, 抑制建造模式下的原版主世界网格建造渲染.
     * <p>★ 双预览问题: 玩家附生大地单位开启建造模式后, 原版 DesktopInput 会按
     * 主世界网格吸附在鼠标处画半透明 ghost, 而子世界网格 (随平台旋转) 上还有
     * drawBody 画的另一个预览 —— 两个预览位置/角度不一致, 视觉非常混乱。
     * 子世界预览吸附正确, 因此建造模式期间抑制原版预览, 只保留子世界预览。</p>
     * <p>★ 批量删除红框: 原版拆除时 drawTop() 里 drawBreakSelection 会按主世界
     * 网格画红色选择框 —— 子世界拆除由子世界网格接管, 该红框位置不对且视觉冗余,
     * 建造模式下整体跳过 drawTop 的选择框绘制。</p>
     * <p>原理: 建造模式下直接跳过原版 drawBottom()/drawTop() 的绘制分支 ——
     * 原版 ghost (isPlacing)、拖线预览 (linePlans)、蓝图预览 (selectPlans)、
     * 拆除红框 (drawBreakSelection) 全部不画; 输入逻辑 (update 阶段) 不受影响,
     * plans 由 sweepPlans 转译进子世界。</p>
     */
    private static void installInputPatch() {
        if (inputPatched || Vars.control == null || Vars.control.input == null) return;
        InputHandler old = Vars.control.input;
        // 仅接管原版桌面输入 (移动端输入流程不同不处理; 已是补丁实例则跳过)
        if (old.getClass() != DesktopInput.class) return;

        // 与原版 Control.setInput 相同的换装流程: 摘下旧处理器 → 装上新处理器
        boolean added = Core.input.getInputProcessors().contains(old);
        old.remove();
        DesktopInput patched = new DesktopInput() {
            /** 建造模式激活 (玩家附生大地单位且已开启) */
            private boolean subBuildMode() {
                Unit u = Vars.player.unit();
                return u instanceof WorldUnitEntity w && w.buildMode;
            }

            @Override
            public void drawBottom() {
                // 建造模式: 原版主世界网格的全部建造预览整体跳过
                // (ghost / 拖线 linePlans / 蓝图 selectPlans / splan —— 只保留子世界网格预览;
                //  已放置计划的选中框也不受影响, 建造模式下 plans 已被 sweepPlans 清空)
                if (subBuildMode()) return;
                super.drawBottom();
            }

            @Override
            public void drawTop() {
                // 建造模式: 跳过批量拆除红框 (drawBreakSelection) 和蓝图选框 ——
                // 拆除/放置由子世界网格接管; 光标复刻原版反馈: 放置模式 → 手型,
                // 悬停可配置的子世界建筑 → 手型, 悬停 UI → 箭头
                if (subBuildMode()) {
                    SystemCursor cur = SystemCursor.arrow;
                    if (isPlacing() && Vars.player.isBuilder()) {
                        cur = SystemCursor.hand;
                    }
                    if (hoveredSubBuild != null && !hoveredSubBuild.dead
                        && hoveredSubBuild.block.configurable) {
                        cur = SystemCursor.hand;
                    }
                    if (Core.scene.hasMouse()) {
                        cur = SystemCursor.arrow;
                    }
                    if (cursorType != cur) {
                        Core.graphics.cursor(cursorType = cur);
                    }
                    Draw.reset();
                    return;
                }
                super.drawTop();
            }
        };
        patched.block = old.block;
        Vars.control.input = patched;
        if (added) patched.add();
        inputPatched = true;
    }
}
