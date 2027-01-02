package zzw.content.blocks.units;

// 适配: 合并 unity.world.modules 包到 zzw.content.blocks.units (同包, 无需 import)
import arc.*;
import arc.graphics.*;
import arc.graphics.g2d.*;
import arc.math.*;
import arc.math.geom.*;
import arc.scene.style.*;
import arc.scene.ui.*;
import arc.scene.ui.layout.*;
import arc.struct.*;
import arc.util.*;
import arc.util.io.*;
import mindustry.*;
import mindustry.core.World;
import mindustry.entities.*;
import mindustry.gen.*;
import mindustry.graphics.*;
import mindustry.type.*;
import mindustry.ui.*;
import mindustry.world.*;
import mindustry.world.blocks.units.UnitFactory.*;
import mindustry.world.consumers.*;
// 适配: 显式导入内部类 (同包但内部类不会自动导入)
import mindustry.world.meta.Stat;
import zzw.content.blocks.units.ModularConstructorModule.ModularConstructorModuleInterface;
import zzw.content.blocks.units.ModularConstructorPart.ModularConstructorPartBuild;
import zzw.content.type.WorldUnitType;
import zzw.content.units.anticheat.EndInfoPanel;
import zzw.content.units.entities.WorldUnitEntity;
// 适配: 以下 unity.* import 已移除 (UnityPal 用 Color.valueOf 替代, 其余同包)
// import unity.graphics.*;
// import unity.world.blocks.units.ModularConstructorPart.*;
// import unity.world.modules.*;
// import unity.world.modules.ModularConstructorModule.*;

import java.util.*;

/**
 * 模块化构造器 - 通过连接模块部件 (ModularConstructorPart) 提升等级, 解锁更高 tier 的单位建造
 *
 * 移植自 PU132 unity.world.blocks.units.ModularConstructor
 * 适配 v155.4:
 * - UnityPal.advance → Color.valueOf("ff9b75")
 * - consumes.add(new ConsumeItemDynamic(...)) → consume(new ConsumeItemDynamic(...))
 * - config(UnitType.class, (UnitFactoryBuild ...) → (ModularConstructorBuild ...)
 * - consValid() 不再 @Override (Building 中已移除), 改为本地方法:
 *   super.consValid() → potentialEfficiency > 0
 *   build.cons.canConsume() → build.canConsume()
 * - cons.trigger() → consume()
 * - consumes.has(ConsumeType.item) / consumes.get(ConsumeType.item).valid(this) → 简化
 *   (v155.4 的 potentialEfficiency 已自动包含 item 消费者效率)
 * - Styles.clearToggleTransi → Styles.clearTogglei (v155.4 重命名)
 * - 模块链式连接逻辑 (placed/updateBack/removePart) 完整保留
 * - graph 的 tier 计算逻辑完整保留
 */
public class ModularConstructor extends Block{
    public TextureRegion[] topRegions;
    public float minSize = 24.5f - 7f;
    public Seq<ModularConstructorPlan> plans = new Seq<>(4);
    public float efficiencyPerTier = 80f, maxEfficiency = 5f * 60f;
    // UnityPal.advance = "a3e3ff" (浅蓝色, PU132 原版升级预览/进度颜色)
    public Color buildColor = Color.valueOf("a3e3ff");
    public Vec2[] moduleNodes = {new Vec2(3.5f, 9.5f)};
    public boolean mirrorNodes = true;
    public int moduleSize = 6, moduleConnections = 8;
    public Block moduleBlock;
    protected int maxTier = 0;
    protected int[] capacities;
    protected Seq<ModularConstructorPlan> sortedPlans;

    public ModularConstructor(String name){
        super(name);
        update = true;
        sync = true;
        solid = false;
        hasPower = true;
        hasItems = true;
        configurable = true;

        config(Integer.class, (ModularConstructorBuild tile, Integer i) -> {
            tile.currentPlan = i < 0 || i >= plans.size ? -1 : i;
            tile.progress = 0;
        });

        // 适配: UnitFactoryBuild → ModularConstructorBuild
        config(UnitType.class, (ModularConstructorBuild tile, UnitType val) -> {
            tile.currentPlan = plans.indexOf(p -> p.unit == val);
            tile.progress = 0;
        });

        // 适配 v155.4: consumes.add(...) → consume(...)
        consume(new ConsumeItemDynamic((ModularConstructorBuild e) -> e.currentPlan != -1 ? plans.get(e.currentPlan).requirements : ItemStack.empty));
    }

    @Override
    public void init(){
        if(mirrorNodes && moduleNodes != null && moduleNodes.length > 0){
            Vec2 point = moduleNodes[0];
            int amount = Math.abs(point.x) > 0 ? 8 : 4;
            moduleNodes = Arrays.copyOf(moduleNodes, amount);
            int i = 0;
            for(int j = 0; j < 4; j++){
                moduleNodes[i++] = point.cpy().rotate(j * 90f);
                if(Math.abs(point.x) > 0){
                    Vec2 p = point.cpy();
                    moduleNodes[i++] = p.set(-p.x, p.y).rotate(j * 90f);
                }
            }
        }

        capacities = new int[Vars.content.items().size];
        sortedPlans = new Seq<>(plans);

        int i = 0;
        for(ModularConstructorPlan plan : plans){
            plan.index = i++;

            maxTier = Math.max(maxTier, plan.tier);
            for(ItemStack stack : plan.requirements){
                capacities[stack.item.id] = Math.max(capacities[stack.item.id], stack.amount * 2);
                itemCapacity = Math.max(itemCapacity, stack.amount * 2);
            }
        }
        sortedPlans.sort(p -> p.tier);
        super.init();
    }

    @Override
    public void load(){
        super.load();
        topRegions = new TextureRegion[2];
        for(int i = 0; i < 2; i++) topRegions[i] = Core.atlas.find(name + "-top-" + i);
    }

    @Override
    protected TextureRegion[] icons(){
        return new TextureRegion[]{region, Core.atlas.find(name + "-top")};
    }

    @Override
    public void setStats(){
        super.setStats();

        // 按等级分组显示生产计划
        Seq<Seq<ModularConstructorPlan>> tierPlans = new Seq<>();
        for(int i = 0; i <= maxTier; i++){
            tierPlans.add(new Seq<ModularConstructorPlan>());
        }

        for(ModularConstructorPlan plan : plans){
            if(plan.tier < tierPlans.size){
                tierPlans.get(plan.tier).add(plan);
            }
        }

        stats.add(Stat.productionTime, root -> {
            root.row();
            root.table(Styles.black6, p -> {
                p.margin(12f).left().defaults().left();

                // 标题条: 主题色竖条 + 面板名
                p.table(h -> {
                    h.left();
                    h.image().color(buildColor).size(5f, 30f).padRight(9f);
                    h.add(localizedName + " · 生产计划").color(buildColor).fontScale(1.15f).left();
                }).padBottom(4f).row();

                // 关键数值: 占地 / 等级上限 / 模块需求 / 单级加速
                p.table(g -> {
                    g.defaults().growX().uniformX().pad(3f);
                    EndInfoPanel.tile(g, "占地", size + "×" + size, buildColor);
                    EndInfoPanel.tile(g, "最高等级", "T" + (maxTier + 1), Pal.accent);
                    EndInfoPanel.tile(g, "每级模块", moduleConnections + " 个", Pal.lightOrange);
                    EndInfoPanel.tile(g, "单级加速", formatTime(efficiencyPerTier), Pal.heal);
                }).padTop(6f).row();

                for(int i = 0; i < tierPlans.size; i++){
                    Seq<ModularConstructorPlan> tierPlanList = tierPlans.get(i);
                    if(tierPlanList.isEmpty()) continue;

                    EndInfoPanel.section(p, "T" + (i + 1) + " 级生产 (" + tierPlanList.size + " 个单位)");

                    for(ModularConstructorPlan plan : tierPlanList){
                        if(!plan.unit.unlockedNow()) continue;

                        // 一行一个单位: 图标 / 名称 / 生产时间 / 材料网格 (材料 3 列自动换行)
                        p.table(row -> {
                            row.left();
                            row.image(plan.unit.uiIcon).size(26f).padRight(8f).scaling(Scaling.fit);
                            row.add(plan.unit.localizedName).color(Pal.accent).width(140f).left().ellipsis(true);
                            row.add("[lightgray]" + formatTime(plan.time)).width(64f).left();
                            row.table(costs -> {
                                costs.left();
                                int n = 0;
                                for(ItemStack stack : plan.requirements){
                                    if(n % 3 == 0) costs.row();
                                    costs.table(cell -> {
                                        cell.left();
                                        cell.image(stack.item.uiIcon).size(18f).padRight(4f).scaling(Scaling.fit);
                                        cell.add("[lightgray]" + stack.amount).width(46f).left();
                                    }).width(80f).left().padBottom(1f);
                                    n++;
                                }
                            }).left().growX();
                        }).padLeft(12f).padBottom(4f).row();
                    }
                }
            }).width(panelWidth()).pad(4f);
        });
    }

    /** 统计面板宽度: 跟随窗口收窄, 避免窄屏下横向溢出。 */
    static float panelWidth(){
        if(Vars.headless) return 520f;
        return Math.min(540f, Core.graphics.getWidth() / arc.scene.ui.layout.Scl.scl() - 60f);
    }
    
    private String formatTime(float seconds) {
        if (seconds >= 60) {
            int minutes = (int) (seconds / 60);
            return minutes + "分钟";
        }
        return (int) seconds + "秒";
    }

    @Override
    public boolean outputsItems(){
        return false;
    }

    /**
     * 放置预览：绘制模块挂载点位置框（蓝色虚线框）
     * 主方块的蓝色框由 InputHandler 绘制，这里只画模块位置提示
     */
    @Override
    public void drawPlace(int x, int y, int rotation, boolean valid){
        super.drawPlace(x, y, rotation, valid);
        Color c = valid ? buildColor : Pal.remove;
        // 镜像展开 moduleNodes 得到所有挂载点
        float tw = moduleSize * Vars.tilesize;
        for(int i = 0; i < moduleNodes.length; i++){
            Vec2 node = moduleNodes[i];
            // 四个镜像位置
            float[][] offsets = mirrorNodes ? new float[][]{
                {node.x, node.y}, {-node.x, node.y}, {node.x, -node.y}, {-node.x, -node.y}
            } : new float[][]{{node.x, node.y}};
            for(float[] o : offsets){
                float wx = (x + o[0]) * Vars.tilesize;
                float wy = (y + o[1]) * Vars.tilesize;
                Drawf.dashRect(c, wx - tw / 2f, wy - tw / 2f, tw, tw);
            }
        }
    }

    public static class ModularConstructorPlan{
        public UnitType unit;
        public ItemStack[] requirements;
        public int tier;
        public float time;
        int index;

        public ModularConstructorPlan(UnitType unit, float time, int tier, ItemStack[] requirements){
            this.unit = unit;
            this.time = time;
            this.tier = tier;
            this.requirements = requirements;
        }
    }

    public class ModularConstructorBuild extends Building implements ModularConstructorModuleInterface{
        public int currentPlan = -1, tier = 0;
        public float progress, topOffset;
        public Seq<ModularConstructorPartBuild> parts = new Seq<>();
        ModularConstructorModule module = new ModularConstructorModule(this);
        Building[] occupied = new Building[moduleNodes.length];


        public int moduleConnections(){
            return moduleConnections;
        }

        @Override
        public ModularConstructorModule consModule(){
            return module;
        }

        @Override
        public boolean consConnected(Building other){
            int ang = Mathf.mod(Mathf.round(other.angleTo(this) / 90f), 4);
            if(moduleBlock == null || moduleBlock == other.block){
                int i = 0;
                for(Vec2 node : moduleNodes){
                    Tmp.r1.setCentered((node.x * Vars.tilesize) + x, (node.y * Vars.tilesize) + y, moduleSize * Vars.tilesize);
                    Tmp.r2.setCentered(other.x, other.y, (other.block.size * Vars.tilesize) - 1f);
                    // 适配 v155.4: other.rotation() (方法) → other.rotation (字段)
                    if(ang == other.rotation && other.block.size == moduleSize && Tmp.r1.contains(Tmp.r2)){
                        occupied[i] = other;
                        return true;
                    }
                    i++;
                }
            }
            return false;
        }

        /** 界面当前查看的等级页 */
        int viewTier = -1;

        @Override
        public void buildConfiguration(Table table){
            if(viewTier < 0){
                viewTier = currentPlan >= 0 && currentPlan < plans.size ? plans.get(currentPlan).tier : Math.min(tier, maxTier);
            }
            Table root = new Table(Styles.black6);
            root.margin(10f);
            table.add(root).width(440f);

            // ===== 状态栏: 等级 / 当前生产 / 进度 =====
            root.table(head -> {
                head.left();
                head.table(Tex.pane, icon -> icon.image(() -> currentPlan < 0 ? Icon.units.getRegion()
                    : plans.get(currentPlan).unit.uiIcon).size(48f).scaling(Scaling.fit)).size(64f).padRight(8f);
                head.table(info -> {
                    info.left().defaults().left();
                    info.label(() -> currentPlan < 0 ? "[lightgray]未选择生产目标"
                        : "[accent]" + plans.get(currentPlan).unit.localizedName).row();
                    info.label(() -> Core.bundle.format("stat.unity.currentTier", tier + 1)
                        + "  [gray]/ " + (maxTier + 1) + "  [lightgray]模块 " + module.graph.all.size).row();
                    info.add(new Bar(
                        () -> {
                            if(currentPlan < 0) return "待机";
                            ModularConstructorPlan p = plans.get(currentPlan);
                            if(p.tier > tier) return "模块等级不足";
                            float time = progressTime(p);
                            return (int)(Mathf.clamp(progress / time) * 100) + "%  剩余 "
                                + formatTime(Mathf.ceil(Math.max(time - progress, 0f) / 60f));
                        },
                        () -> buildColor,
                        () -> currentPlan < 0 ? 0f : Mathf.clamp(progress / progressTime(plans.get(currentPlan)))
                    )).height(20f).growX().padTop(4f);
                }).growX();
            }).growX().row();

            // ===== 等级标签页 =====
            Table grid = new Table();
            root.table(tabs -> {
                for(int i = 0; i <= maxTier; i++){
                    int t = i;
                    tabs.button("T" + (i + 1), Styles.flatTogglet, () -> {
                        viewTier = t;
                        rebuildGrid(grid);
                    }).growX().height(34f).pad(2f).checked(x -> viewTier == t);
                }
            }).growX().padTop(8f).row();
            root.pane(grid).growX().maxHeight(200f).row();
            rebuildGrid(grid);

            // ===== 材料需求 (现有 / 需要) =====
            Table cost = new Table();
            int[] shown = {-2};
            cost.update(() -> {
                if(shown[0] == currentPlan) return;
                shown[0] = currentPlan;
                cost.clear();
                if(currentPlan < 0) return;
                int n = 0;
                for(ItemStack stack : plans.get(currentPlan).requirements){
                    cost.table(c -> {
                        c.left();
                        c.image(stack.item.uiIcon).size(22f).padRight(4f);
                        c.label(() -> (items.get(stack.item) >= stack.amount ? "[green]" : "[scarlet]")
                            + items.get(stack.item) + "[lightgray]/" + stack.amount).left();
                    }).width(138f).left().pad(2f);
                    if(++n % 3 == 0) cost.row();
                }
            });
            root.add(cost).growX().padTop(8f);
        }

        private void rebuildGrid(Table grid){
            grid.clear();
            if(viewTier > tier){
                grid.add("[orange]需要连接模块提升到 T" + (viewTier + 1) + " 后才能生产").pad(4f).colspan(4).row();
            }
            int n = 0;
            for(ModularConstructorPlan plan : sortedPlans){
                if(plan.tier != viewTier || !plan.unit.unlockedNow()) continue;
                Button button = grid.button(c -> {
                    c.image(plan.unit.uiIcon).size(44f).scaling(Scaling.fit).row();
                    c.add(plan.unit.localizedName).fontScale(0.75f).width(96f).ellipsis(true)
                        .get().setAlignment(arc.util.Align.center);
                    c.row();
                    c.add("[lightgray]" + formatTime(plan.time)).fontScale(0.7f);
                }, Styles.flatTogglet, () -> configure(currentPlan == plan.index ? -1 : plan.index))
                    .size(104f, 92f).pad(2f).get();
                button.setDisabled(() -> plan.tier > tier);
                button.update(() -> button.setChecked(currentPlan == plan.index));
                if(++n % 4 == 0) grid.row();
            }
            if(n == 0) grid.add("[gray]本级暂无已解锁单位").pad(12f);
        }

        @Override
        public void draw(){
            super.draw();
            for(int i = 0; i < occupied.length; i++){
                if(occupied[i] == null){
                    Vec2 node = moduleNodes[i];
                    Tmp.r1.setCentered((node.x * Vars.tilesize) + x, (node.y * Vars.tilesize) + y, moduleSize * Vars.tilesize);
                    Draw.color(Tmp.c1.set(buildColor).a(0.3f));
                    Fill.crect(Tmp.r1.x, Tmp.r1.y, Tmp.r1.width, Tmp.r1.height);
                    Draw.reset();
                }
            }
            ModularConstructorPlan plan = currentPlan != -1 ? plans.get(currentPlan) : null;
            if(plan != null && plan.tier <= tier){
                float time = progressTime(plan);
                float prog = Mathf.clamp(progress / time);
                Draw.mixcol(buildColor, 1f);
                Draw.alpha(0.35f);
                Draw.rect(plan.unit.fullIcon, this, 0);
                Draw.alpha(1f);
                Draw.mixcol();
                if(progress < time || Units.canCreate(team, plan.unit)){
                    if(progress > 0.001f){
                        Draw.draw(Draw.z(), () -> {
                            Draw.shader(Shaders.blockbuild);
                            Draw.color(buildColor);
                            Shaders.blockbuild.region = plan.unit.fullIcon;
                            Shaders.blockbuild.progress = prog;
                            Draw.rect(plan.unit.fullIcon, this, 0f);
                            Draw.flush();
                            Draw.color();
                            Draw.shader();
                        });
                    }
                }else{
                    Draw.color(0.7f, 0.7f, 0.7f);
                    Draw.rect(plan.unit.fullIcon, this, 0);
                }
                Draw.reset();
            }
            for(int i = 0; i < 4; i++){
                TextureRegion tex = topRegions[Mathf.clamp(i / 2, 0, 1)];
                float ang = (i * 90f);
                Tmp.v1.trns(ang, topOffset).add(this);
                Draw.rect(tex, Tmp.v1, ang);
            }
        }

        @Override
        public void placed(){
            super.placed();
            module.graph.added(this);
        }

        float progressTime(ModularConstructorPlan plan){
            return Math.max(plan.time - Math.max(module.graph.tier - plan.tier, 0f) * efficiencyPerTier, maxEfficiency);
        }

        @Override
        public void updateTile(){
            module.update();

            for(int i = 0; i < occupied.length; i++){
                // 适配 v155.4: occupied[i].added (private) → occupied[i].isAdded()
                if(occupied[i] != null && !occupied[i].isAdded()) occupied[i] = null;
            }

            ModularConstructorPlan plan = currentPlan != -1 ? plans.get(currentPlan) : null;
            if(plan != null && plan.tier <= tier){
                float time = progressTime(plan);
                if(progress >= time){
                    if(Units.canCreate(team, plan.unit) && consValid()){
                        float sx = x, sy = y;
                        boolean spawnable = true;

                        // ★ 平台单位系统: 子世界构造器产出的单位直接出生在甲板上
                        //   (子世界建筑更新时 x/y 已是投影后的主世界坐标), 由
                        //   WorldUnitEntity.updateSubUnits 自动收编为平台携带单位,
                        //   随平台移动/旋转, 像空中平台一样运作。
                        //   (旧方案把落点推到平台外防止碰撞箱挤压 —— 现已通过
                        //   WorldUnitEntity.collisionLayer()=-1 物理隔离 + 刚体跟随解决,
                        //   单位不再被平台挤走, 也不再引发本体漂移)
                        WorldUnitEntity owner = WorldUnitType.findSubOwner(this);
                        if(owner != null && plan.unit.naval){
                            // ★ 海军: 平台是金属地板无水域, 海军无法存在 → 拒绝生产
                            //   (与原版"附近无水域暂缓生产"同型, progress 停在满值等待)
                            spawnable = false;
                        }

                        // 海军单位必须生成在水域 (仅主世界构造器; 平台上的海军已被上面拒绝):
                        // 落在陆地上的海军无法移动 (表现为"无法生成")
                        if(plan.unit.naval && owner == null){
                            Tile water = findNavalSpawn(sx, sy);
                            if(water != null){
                                sx = water.worldx();
                                sy = water.worldy();
                            }else{
                                // 附近暂无可用水域, 暂缓生产, 待水域出现后再产出
                                spawnable = false;
                            }
                        }

                        if(spawnable){
                            // ★ 子世界内产出单位时, 临时切回主世界再 spawn:
                            //   UnitType.spawn→create/add 期间若 Vars.world 指向 8x18 子世界,
                            //   新单位会以子世界为基准初始化并"困在平台内", 同时引发本体漂移。
                            //   这里先 popWorld 回到主世界, spawn 完再 pushWorld 继续子世界更新。
                            Unit unit;
                            if(owner != null && owner.unitWorld != null){
                                WorldUnitEntity.popWorld();
                                try {
                                    unit = plan.unit.spawn(team, sx, sy);
                                } finally {
                                    WorldUnitEntity.pushWorld(owner.unitWorld);
                                }
                            } else {
                                unit = plan.unit.spawn(team, sx, sy);
                            }
                            unit.rotation = 90f;
                            // 适配 v155.4: cons.trigger() → consume()
                            consume();
                            progress = 0f;
                        }
                    }
                }else if(consValid()){
                    progress += Time.delta;
                }
                topOffset = Mathf.lerpDelta(topOffset, Math.max(0f, (plan.unit.hitSize / 2f) - minSize), 0.1f);
            }else{
                topOffset = Mathf.lerpDelta(topOffset, 0f, 0.1f);
            }
        }

        /**
         * 为主世界坐标处生产的海军单位寻找最近的可生成水域.
         *
         * <p>子世界内更新时 {@code Vars.world} 指向子世界, 需通过
         * {@link WorldUnitEntity#mainWorld} 访问主世界地形.
         * 传入坐标 {@code wx/wy} 已是主世界坐标 (子世界建筑由
         * {@link WorldUnitEntity} 投影得到), 因此主世界 / 子世界两种情况均适用.</p>
         *
         * @param wx 主世界落点 X
         * @param wy 主世界落点 Y
         * @return 最近的水面方块, 未找到返回 null
         */
        private Tile findNavalSpawn(float wx, float wy){
            World world = WorldUnitEntity.mainWorld != null ? WorldUnitEntity.mainWorld : Vars.world;
            int cx = World.toTile(wx), cy = World.toTile(wy);
            Tile best = null;
            int bestDst = Integer.MAX_VALUE;
            // 由近及远搜索 (半径 24 格), 取最近的可通行水面
            for(int dx = -24; dx <= 24; dx++){
                for(int dy = -24; dy <= 24; dy++){
                    Tile t = world.tile(cx + dx, cy + dy);
                    if(t == null || !t.floor().isLiquid) continue;
                    int d = dx * dx + dy * dy;
                    if(d < bestDst){
                        bestDst = d;
                        best = t;
                    }
                }
            }
            return best;
        }

        // 适配 v155.4: consValid() 不再是 Building 的方法 (已移除), 改为本地方法
        // super.consValid() → potentialEfficiency > 0 (主构造器自身消耗是否满足)
        // build.cons.canConsume() → build.canConsume() (部件消耗是否满足)
        public boolean consValid(){
            boolean valid = true;
            for(ModularConstructorPartBuild build : module.graph.all){
                valid &= build.canConsume();
            }
            return potentialEfficiency > 0 && valid;
        }

        // 适配 v155.4: consumes.has(ConsumeType.item) / consumes.get(ConsumeType.item).valid(this) 已移除
        // v155.4 的 potentialEfficiency 已自动包含 item 消费者效率 (ConsumeItemDynamic.efficiency),
        // 此处只需检查 currentPlan 和 enabled, item 不足时 potentialEfficiency 自动为 0
        @Override
        public boolean shouldConsume(){
            return currentPlan != -1 && enabled;
        }

        @Override
        public boolean acceptItem(Building source, Item item){
            return currentPlan != -1 && items.get(item) < getMaximumAccepted(item) &&
            Structs.contains(plans.get(currentPlan).requirements, stack -> stack.item == item);
        }

        @Override
        public int getMaximumAccepted(Item item){
            return capacities[item.id];
        }

        @Override
        public void write(Writes write){
            super.write(write);
            write.s(currentPlan);
            write.s(tier);
            write.f(progress);

            module.write(write);
        }

        @Override
        public void read(Reads read, byte revision){
            super.read(read, revision);
            currentPlan = read.s();
            tier = read.s();
            progress = read.f();

            module.read(read);
        }
    }
}
