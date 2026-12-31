package zzw.content.blocks.modular;

import arc.Core;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.Lines;
import arc.graphics.g2d.TextureRegion;
import arc.math.Mathf;
import arc.math.geom.Geometry;
import arc.math.geom.Point2;
import arc.scene.ui.layout.Table;
import arc.struct.IntSeq;
import arc.struct.OrderedMap;
import arc.struct.Seq;
import arc.util.Strings;
import arc.util.Time;
import arc.util.Tmp;
import arc.util.io.Reads;
import arc.util.io.Writes;
import mindustry.content.Fx;
import mindustry.content.Items;
import mindustry.content.StatusEffects;
import mindustry.entities.bullet.ArtilleryBulletType;
import mindustry.entities.bullet.BasicBulletType;
import mindustry.entities.bullet.BulletType;
import mindustry.gen.Building;
import mindustry.gen.Icon;
import mindustry.gen.Sounds;
import mindustry.gen.Tex;
import mindustry.graphics.Drawf;
import mindustry.graphics.Layer;
import mindustry.graphics.Pal;
import mindustry.type.Item;
import mindustry.type.ItemStack;
import mindustry.ui.Styles;
import mindustry.ui.dialogs.BaseDialog;
import mindustry.world.blocks.defense.turrets.Turret;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;
import mindustry.world.meta.Stat;
import mindustry.world.meta.StatUnit;
import mindustry.world.meta.Stats;
import mindustry.world.modules.ItemModule;
import zzw.content.Z_Items;
import zzw.content.mechanics.torque.blocks.GraphBlockBase;
import zzw.content.mechanics.torque.graph.TorqueGraph;
import zzw.content.mechanics.torque.graphs.GraphTorque;
import zzw.content.mechanics.torque.graphs.Graphs;
import zzw.content.mechanics.torque.modules.GraphModules;
import zzw.util.UnityUtils;

import static mindustry.Vars.*;

/**
 * 模块化炮台 (PU132 younggamExperimental.blocks.ModularTurret 移植)。
 *
 * <p>玩家在蓝图编辑器里用零件拼出一门炮, 方块按蓝图自动从核心取料建造;
 * 建造完成后按零件组合决定口径、弹匣、射速与射程, 并从货物中接收弹药开火。</p>
 *
 * <p>本类只负责方块本体与运行时行为, 零件表由 {@link #addDefaultParts()} 统一注册,
 * 贴图直接使用 {@code part-*.png} 图标, 分类图标使用 {@code partscategory1..5}。</p>
 */
public class ModularTurret extends Turret implements GraphBlockBase{
    /** 造价配比编码: 高 16 位为已付数量, 低 16 位为需求数量 */
    static final int mask = 65535;
    /** 扭矩网络: 接入扭矩系统后由网络转速提升装填速度 */
    protected final Graphs graphs = new Graphs();
    /** 当前方块的全部零件 (顺序即蓝图配置中的 id - 1) */
    public final Seq<PartInfo> parts = new Seq<>();
    /** 零件分类, 顺序对应 partscategory1..5 */
    final PartType[] categories = new PartType[]{PartType.base, PartType.breach, PartType.ammo, PartType.payload, PartType.misc};
    /** 底座朝向变体 (仅由放置朝向决定, 与瞄准角无关) */
    final TextureRegion[] baseRegions = new TextureRegion[4];
    TextureRegion partsRegion, rootRegion, rootOutlineRegion;
    /** peekAmmo 兜底弹种: 未装完蓝图时避免炮塔更新流程取到 null */
    static final BulletType dummyBullet = new BasicBulletType(1f, 0f);
    float partCostAccum = 0.2f, autoBuildDelay = 10f;
    int gridW = 1, gridH = 1;
    /**
     * 组装体铺开倍数 (相对方块边长)。
     *
     * <p>零件贴图约 26px, 换算成世界单位约 6.5; 1.5 倍时 6x6 网格每格只有 4 单位,
     * 零件会被压成一片色块。2.1 倍让每格约 5.6~6.3 单位, 与贴图本身接近等大,
     * 轮廓和接缝才看得清。</p>
     */
    public float assemblyScale = 2.1f;
    /** 额定转速换算: 额定转速 (r/s) = 零件 shaftSpd 之和 / 该值 (rgbase 的 25 → 2 r/s, 与旧版手感一致) */
    public float shaftSpdToRps = 12.5f;
    /** 转速达到额定时提供的装填加成上限 */
    public float torqueReloadBonus = 0.75f;
    /** 扭矩端口所在的本地侧面: 2 = 炮口反方向 (塔体背面), 端口注册/放置提示/运行时标记共用 */
    public int portSide = 2;

    public ModularTurret(String name){
        super(name);
        rotate = solid = configurable = acceptsItems = hasItems = true;
        targetAir = targetGround = true;
        inaccuracy = 4f;
        shootCone = 35f;
        rotateSpeed = 5f;
        heatColor = Pal.turretHeat;
        shootSound = Sounds.shootDuo;
        buildType = ModularTurretBuild::new;

        config(String.class, (ModularTurretBuild build, String value) -> build.changed = build.setBluePrintFromString(value));
        config(IntSeq.class, (ModularTurretBuild build, IntSeq value) -> build.changed = build.setBluePrint(UnityUtils.unpackInts(value)));
        configClear((ModularTurretBuild build) -> build.setBluePrint(null));

        // 扭矩网络在 init() 里注册: 端口数量依赖 size, 而 size 由子类构造块设置
    }

    @Override
    public Graphs graphs(){
        return graphs;
    }

    protected void setGridW(int s){
        gridW = Mathf.clamp(s, 1, 16);
    }

    protected void setGridH(int s){
        gridH = Mathf.clamp(s, 1, 16);
    }

    public PartType[] getPartsCategories(){
        return categories;
    }

    public PartInfo[] getPartsConfig(){
        return parts.toArray(PartInfo.class);
    }

    protected void addPart(String icon, String name, String desc, PartType category, int tw, int th, boolean cannotPlace, boolean isRoot, Point2 prePlace, ItemStack[] cost, byte[] connectOut, byte[] connectIn, PartStat... stats){
        PartInfo info = new PartInfo(name, desc, category, 0, 0, tw, th, cannotPlace, isRoot, prePlace, cost, connectOut, connectIn, stats);
        info.icon = icon;
        parts.add(info);
    }

    /**
     * 注册默认零件表 (13 个零件, 覆盖 part-*.png 全部图标)。
     *
     * <p>除底座外全部零件四向互通 (端口 id 都为 1), 玩家可以自由拼接;
     * 根零件为火炮底座, 打开蓝图面板时会预置在网格 (1,1)。</p>
     */
    protected void addDefaultParts(){
        byte[] all1x1 = {1, 1, 1, 1};
        byte[] all3x1 = {1, 1, 1, 1, 1, 1, 1, 1};
        byte[] all2x1 = {1, 1, 1, 1, 1, 1};
        byte[] none = {0, 0, 0, 0};

        // ── 底座 ──
        // 根零件预置在蓝图网格正中心 (6x6 → (3,3), 8x8 → (4,4))
        Point2 center = new Point2(gridW / 2, gridH / 2);
        addPart("gbase", Core.bundle.get("part.unity.gbase.name"), Core.bundle.get("part.unity.gbase.info"), PartType.base,
            1, 1, true, true, center, ItemStack.with(Z_Items.nickel, 10, Items.titanium, 5), all1x1, none,
            new PartStat(PartStatType.hp, 40), new PartStat(PartStatType.support, "1x"), new PartStat(PartStatType.reload, 1f),
            new PartStat(PartStatType.mass, 3));
        addPart("rgbase", Core.bundle.get("part.unity.rgbase.name"), Core.bundle.get("part.unity.rgbase.info"), PartType.base,
            3, 1, false, false, null, ItemStack.with(Z_Items.nickel, 15, Items.titanium, 20, Items.graphite, 10), all3x1, all3x1,
            new PartStat(PartStatType.hp, 80), new PartStat(PartStatType.support, "3x"), new PartStat(PartStatType.reload, 1.6f),
            new PartStat(PartStatType.mass, 15), new PartStat(PartStatType.shaftSpd, 25f));
        addPart("small-adapter", Core.bundle.get("part.unity.small-adapter.name"), Core.bundle.get("part.unity.small-adapter.info"), PartType.base,
            2, 1, false, false, null, ItemStack.with(Z_Items.nickel, 6, Items.titanium, 4), all2x1, all2x1,
            new PartStat(PartStatType.hp, 25), new PartStat(PartStatType.support, "2x"));

        // ── 炮闩 ──
        addPart("gbreach", Core.bundle.get("part.unity.gbreach.name"), Core.bundle.get("part.unity.gbreach.info"), PartType.breach,
            1, 1, false, false, null, ItemStack.with(Z_Items.nickel, 4), all1x1, all1x1,
            new PartStat(PartStatType.hp, 25), new PartStat(PartStatType.bulletType, "normal"), new PartStat(PartStatType.baseDmg, 14f),
            new PartStat(PartStatType.baseSpeed, 5f), new PartStat(PartStatType.ammoType, "normal"), new PartStat(PartStatType.payload, 1),
            new PartStat(PartStatType.magazine, 3), new PartStat(PartStatType.shots, 1), new PartStat(PartStatType.reloadMultiplier, 1f),
            new PartStat(PartStatType.spread, 8f), new PartStat(PartStatType.lifetime, 30f), new PartStat(PartStatType.heat, 120f));
        addPart("grbreach", Core.bundle.get("part.unity.grbreach.name"), Core.bundle.get("part.unity.grbreach.info"), PartType.breach,
            1, 1, false, false, null, ItemStack.with(Z_Items.nickel, 3, Items.graphite, 5), all1x1, all1x1,
            new PartStat(PartStatType.hp, 25), new PartStat(PartStatType.bulletType, "grenade"), new PartStat(PartStatType.baseDmg, 8f),
            new PartStat(PartStatType.baseSpeed, 4f), new PartStat(PartStatType.ammoType, "explosive"), new PartStat(PartStatType.payload, 1),
            new PartStat(PartStatType.magazine, 2), new PartStat(PartStatType.shots, 1), new PartStat(PartStatType.reloadMultiplier, 3.2f),
            new PartStat(PartStatType.spread, 14f), new PartStat(PartStatType.lifetime, 120f), new PartStat(PartStatType.mod, "Explosive"));
        addPart("cbreach", Core.bundle.get("part.unity.cbreach.name"), Core.bundle.get("part.unity.cbreach.info"), PartType.breach,
            1, 1, false, false, null, ItemStack.with(Items.silicon, 6, Items.titanium, 5), all1x1, all1x1,
            new PartStat(PartStatType.hp, 30), new PartStat(PartStatType.bulletType, "normal"), new PartStat(PartStatType.baseDmg, 20f),
            new PartStat(PartStatType.baseSpeed, 6f), new PartStat(PartStatType.ammoType, "normal"), new PartStat(PartStatType.payload, 1),
            new PartStat(PartStatType.magazine, 4), new PartStat(PartStatType.shots, 1), new PartStat(PartStatType.reloadMultiplier, 1.2f),
            new PartStat(PartStatType.spread, 5f), new PartStat(PartStatType.lifetime, 40f), new PartStat(PartStatType.heat, 180f));
        addPart("clbreach", Core.bundle.get("part.unity.clbreach.name"), Core.bundle.get("part.unity.clbreach.info"), PartType.breach,
            1, 2, false, false, null, ItemStack.with(Items.silicon, 8, Items.titanium, 8), all2x1, all2x1,
            new PartStat(PartStatType.hp, 35), new PartStat(PartStatType.bulletType, "normal"), new PartStat(PartStatType.baseDmg, 9f),
            new PartStat(PartStatType.baseSpeed, 5.5f), new PartStat(PartStatType.ammoType, "normal"), new PartStat(PartStatType.payload, 1),
            new PartStat(PartStatType.magazine, 6), new PartStat(PartStatType.shots, 2), new PartStat(PartStatType.reloadMultiplier, 0.8f),
            new PartStat(PartStatType.spread, 12f), new PartStat(PartStatType.lifetime, 32f), new PartStat(PartStatType.heat, 90f));

        // ── 弹药 / 载荷 / 辅助 ──
        addPart("apacker", Core.bundle.get("part.unity.apacker.name"), Core.bundle.get("part.unity.apacker.info"), PartType.ammo,
            1, 1, false, false, null, ItemStack.with(Z_Items.nickel, 5, Items.silicon, 4), all1x1, all1x1,
            new PartStat(PartStatType.hp, 20), new PartStat(PartStatType.magazine, 8));
        addPart("firemod", Core.bundle.get("part.unity.firemod.name"), Core.bundle.get("part.unity.firemod.info"), PartType.payload,
            1, 1, false, false, null, ItemStack.with(Items.silicon, 8, Items.graphite, 4), all1x1, all1x1,
            new PartStat(PartStatType.hp, 15), new PartStat(PartStatType.mod, "incendiary"));
        addPart("homingmod", Core.bundle.get("part.unity.homingmod.name"), Core.bundle.get("part.unity.homingmod.info"), PartType.payload,
            1, 1, false, false, null, ItemStack.with(Items.silicon, 10, Items.titanium, 5), all1x1, all1x1,
            new PartStat(PartStatType.hp, 15), new PartStat(PartStatType.mod, "homing"));
        addPart("aplate", Core.bundle.get("part.unity.aplate.name"), Core.bundle.get("part.unity.aplate.info"), PartType.misc,
            1, 1, false, false, null, ItemStack.with(Items.titanium, 8), all1x1, all1x1,
            new PartStat(PartStatType.hp, 60));
        addPart("rad", Core.bundle.get("part.unity.rad.name"), Core.bundle.get("part.unity.rad.info"), PartType.misc,
            1, 1, false, false, null, ItemStack.with(Items.copper, 10, Items.silicon, 6), all1x1, all1x1,
            new PartStat(PartStatType.hp, 20), new PartStat(PartStatType.radiate, 5f));
        addPart("rfinder", Core.bundle.get("part.unity.rfinder.name"), Core.bundle.get("part.unity.rfinder.info"), PartType.misc,
            1, 1, false, false, null, ItemStack.with(Items.silicon, 8), all1x1, all1x1,
            new PartStat(PartStatType.hp, 20), new PartStat(PartStatType.rangeinc, 12));
    }

    @Override
    public void load(){
        super.load();
        partsRegion = Core.atlas.find("create-partsicons");
        rootRegion = Core.atlas.find(name + "-root");
        rootOutlineRegion = Core.atlas.find(name + "-root-outline");
        for(int i = 0; i < baseRegions.length; i++) baseRegions[i] = Core.atlas.find(name + (i + 1));
        for(PartInfo part : parts){
            TextureRegion region = Core.atlas.find("create-part-" + part.icon);
            part.sprite = region;
            part.texRegion = region;
            // 轮廓贴图用来把零件画成有厚度的结构件 (而不是平贴的图标)
            part.outline = Core.atlas.find("create-part-" + part.icon + "-outline");
        }
        for(int i = 0; i < categories.length; i++) categories[i].region = Core.atlas.find("create-partscategory" + (i + 1));
    }

    @Override
    public void init(){
        super.init();
        PartInfo[] config = getPartsConfig();
        for(int i = 0; i < config.length; i++) config[i].id = i;
        PartInfo.preCalcConnection(config);

        // 接入扭矩网络: 端口开在塔体背面 (本地 side 2), 与炮口相对, 传动轴从后方驱动炮塔。
        // ★ 端口面由"放置朝向"决定 (baseDir), 不再随瞄准角转动 ——
        //   这正是过去"端口面反了 / 接了转速没用"的根因: Building.rotation 会被 TurretBuild 同步成瞄准角。
        // accept[i] 是网络槽位号, 0 表示该端口不参与传动网络。
        // ★ accept 必须在注册时就填好 —— GraphModule.onCreate() 会直接读 graph.accept.length,
        //   留空会让炮塔在建造完成/读档/复制时抛 NPE。
        int[] ports = new int[size * 4];
        int side = Mathf.clamp(portSide, 0, 3);
        for(int i = side * size; i < (side + 1) * size; i++) ports[i] = 1;
        addGraph(new GraphTorque(0.1f, 10f).setAccept(ports));
    }

    /**
     * 放置提示: 把需要接转速的那一面标出来。
     *
     * <p>没有这段提示时玩家只能靠猜, 接线失败也看不出原因, 所以这里直接在端口面画箭头 + 面线。</p>
     */
    @Override
    public void drawPlace(int x, int y, int rotation, boolean valid){
        int dir = (portSide + (rotation & 3)) & 3;
        float dx = Geometry.d4x(dir), dy = Geometry.d4y(dir);
        float half = size * tilesize * 0.5f;
        // ★ x/y 是锚点格 (占地中心格, 奇数 size), 格心世界坐标 = x * tilesize, 塔体中心再加 offset
        //   (偶数 size 的 offset 才是半格)。上一版按"占地左下角"补了 size/2, 3×3 会把整个箭头推偏 1.5 格。
        float cx = x * tilesize + offset, cy = y * tilesize + offset;
        Color color = valid ? Pal.accent : Pal.remove;

        // 端口面: 沿该面画一条线段
        Lines.stroke(2.5f, color);
        Lines.line(cx + dx * half - dy * half, cy + dy * half - dx * half,
            cx + dx * half + dy * half, cy + dy * half + dx * half);
        // 箭头从面外指向塔体, 表示"从这一面输入转速"
        Drawf.arrow(cx + dx * (half + 6f), cy + dy * (half + 6f), cx, cy, 6f, 4.5f, color);
        Draw.color();

        super.drawPlace(x, y, rotation, valid);
    }

    @Override
    public void setStats(){
        super.setStats();
        // 扭矩网络信息 + 零件属性面板
        graphs.setStats(stats);
        setStatsExt(stats);
    }

    /** 属性面板: 扭矩接线说明 + 按分类双列列出零件的关键数值 (紧凑排布, 保证能收进一屏)。 */
    public void setStatsExt(Stats stats){
        stats.add(Stat.abilities, table -> {
            table.row().left();
            table.add("[accent]" + PartInfo.text("stat.modular.torque", "转速输入")).left();
            table.row().left();
            table.add("[lightgray]" + PartInfo.text("stat.modular.torquepart", "接口面: 塔体背面 (随放置朝向, 放置时有箭头标记)"))
                .width(320f).wrap().left();
            table.row().left();
            table.add("[lightgray]" + PartInfo.text("stat.modular.torquerated",
                "额定转速 = 底座零件轴转之和 / 12.5 (旋转底座 25 → 2 r/s)")).width(320f).wrap().left();
            table.row().left();
            table.add("[lightgray]" + PartInfo.text("stat.modular.torquebonus",
                "输入转速达到额定时装填速度 +75%, 不足时按比例生效")).width(320f).wrap().left();
        });
        stats.add(Stat.ammo, table -> table.table(t -> {
            PartInfo.addStatsTable(t, getPartsCategories(), parts);
            t.row();
        }).left());
    }

    public class ModularTurretBuild extends TurretBuild implements GraphBlockBase.GraphBuildBase{
        /** 扭矩网络模块 (接入传动系统后由网络提供装填加成) */
        protected GraphModules gms;
        final OrderedMap<Item, Integer> blueprintRemainingCost = new OrderedMap<>(12);
        final IntSeq bluePrint = new IntSeq();
        final StatContainer currentStats = new StatContainer();
        final Seq<Item> ammoItems = new Seq<>();
        /** 放置朝向 (0..3): 决定底座贴图与扭矩端口面, 不随瞄准角变化 */
        int baseDir;
        /** 零件绘制缓存, 每 6 个 float 一条: 层, 本地 x, 本地 y, 宽, 高, 零件下标 */
        float[] drawCache = new float[0];
        int drawCacheSize;
        /** 每层在缓存里的区间 [begin, end) */
        final int[] layerBegin = new int[8], layerEnd = new int[8];
        /** 炮闩层前端在本地 y 上的最大延伸 (即炮口位置) */
        float muzzleLocalY = Float.NEGATIVE_INFINITY;
        float turretRange, baseMaxHp,
            aniProg, aniTime,
            reloadMult, reloadBonus, baseReloadMult, bulletDamage, bulletSpeed,
            spreadSum, spreadStat, shaftSpdSum;
        int totalItemCountCost, totalItemCountPaid,
            ammoCapacity, barrels, magazine, shotsTotal, spreadCount;
        boolean changed, validTurret,
            hasBasePart, hasBreachPart,
            grenadeBreach, normalBreach,
            normalAmmo, explosiveAmmo,
            incendiary, homing;
        BulletType turretBullet;

        float getPaidRatio(){
            if(totalItemCountCost == 0) return 0f;
            return ((float)totalItemCountPaid) / totalItemCountCost;
        }

        boolean setBluePrintFromString(String s){
            return setBluePrint(UnityUtils.unpackIntsFromString(s));
        }

        boolean setBluePrint(IntSeq s){
            if(!bluePrint.equals(s)){
                bluePrint.clear();
                if(s != null) bluePrint.addAll(s);
                return true;
            }
            return false;
        }

        @Override
        public void display(Table table){
            super.display(table);
            if(gms != null) gms.display(table);
            table.row();
            // 额定转速对照: 只显示网络转速的话, 玩家无法判断"接了转速到底有没有生效"
            table.table(sub -> {
                sub.left();
                sub.label(() -> PartInfo.text("bar.modular.torque", "转速") + " "
                    + Strings.fixed(networkRps(), 2) + "/" + Strings.fixed(ratedSpeed(), 1) + " r/s   "
                    + PartInfo.text("bar.modular.torquebonus", "装填") + " ×"
                    + Strings.fixed(baseReloadMult * (1f + reloadBonus) * (1f + torqueBoost() * torqueReloadBonus), 2))
                    .update(l -> l.setColor(validTurret && networkRps() > 0.05f ? Pal.accent : Color.lightGray));
            }).left();
            table.row();
            table.table().left().update(sub -> {
                sub.clearChildren();
                if(totalItemCountPaid >= totalItemCountCost) return;
                sub.left();
                if(blueprintRemainingCost.isEmpty()) sub.labelWrap(Core.bundle.get("bar.blueprint", "No blueprint")).color(Color.lightGray);
                else{
                    for(var i : blueprintRemainingCost){
                        sub.image(i.key.uiIcon).size(iconMed);
                        sub.add((i.value >>> 16) + "/" + (i.value & mask));
                        sub.row();
                    }
                }
            });
        }

        void updateAutoBuild(){
            if(totalItemCountPaid >= totalItemCountCost) return;
            if(state.rules.infiniteResources || team.rules().infiniteResources || team.rules().cheat){
                for(var i : blueprintRemainingCost){
                    int temp = i.value & mask;
                    i.value <<= 16;
                    i.value += temp;
                }
                totalItemCountPaid = totalItemCountCost;
                applyStats();
                return;
            }
            if(timer(timerDump, autoBuildDelay)){
                CoreBuild core = team.core();
                if(core == null) return;
                ItemModule cItems = core.items;
                for(var i : blueprintRemainingCost){
                    if((i.value >>> 16) < (i.value & mask) && cItems.get(i.key) > 0){
                        cItems.remove(i.key, 1);
                        totalItemCountPaid++;
                        blueprintRemainingCost.put(i.key, i.value + (1 << 16));
                        if(totalItemCountPaid == totalItemCountCost) applyStats();
                        return;
                    }
                }
            }
        }

        @Override
        public boolean acceptItem(Building source, Item item){
            if(totalItemCountPaid < totalItemCountCost){
                int value = blueprintRemainingCost.get(item, 0);
                return (value >>> 16) < (value & mask);
            }
            return ammoItems.contains(item) && items.get(item) < ammoCapacity;
        }

        @Override
        public void handleItem(Building source, Item item){
            if(totalItemCountPaid < totalItemCountCost){
                totalItemCountPaid++;
                int value = blueprintRemainingCost.get(item, 0);
                blueprintRemainingCost.put(item, value + (1 << 16));
                if(totalItemCountPaid == totalItemCountCost) applyStats();
                return;
            }
            if(ammoItems.contains(item)) items.add(item, 1);
        }

        void resetStats(){
            if(baseMaxHp > 0f) maxHealth = baseMaxHp;
            validTurret = false;
            turretRange = range;
            ammoCapacity = 0;
            barrels = 1;
            reloadMult = 0f;
            reloadBonus = 0f;
            baseReloadMult = 1f;
            bulletDamage = 15f;
            bulletSpeed = 5f;
            spreadSum = 0f;
            spreadStat = 6f;
            spreadCount = 0;
            magazine = 0;
            shotsTotal = 0;
            shaftSpdSum = 0f;
            hasBasePart = hasBreachPart = false;
            grenadeBreach = normalBreach = false;
            normalAmmo = explosiveAmmo = false;
            incendiary = homing = false;
            ammoItems.clear();
            turretBullet = null;
            currentStats.clear();
        }

        /** 把一块零件的属性累加进当前蓝图统计。 */
        void accumStats(PartInfo part, int x, int y){
            for(var stat : part.stats){
                PartStatType type = stat.key;
                PartStat value = stat.value;
                switch(type){
                    case hp -> currentStats.hpinc += value.asInt();
                    case rangeinc -> currentStats.rangeInc += value.asInt();
                    case magazine -> magazine += value.asInt();
                    case shots -> shotsTotal += value.asInt();
                    case shaftSpd -> shaftSpdSum += value.asFloat();
                    // 底座装填倍率: 多块底座取最高值 (rgbase 1.6 → 装填 ×1.6), gbase 的 1f 即不改变
                    case reload -> baseReloadMult = Math.max(baseReloadMult, value.asFloat());
                    case baseDmg -> bulletDamage = Math.max(bulletDamage, value.asFloat());
                    case baseSpeed -> bulletSpeed = Math.max(bulletSpeed, value.asFloat());
                    case reloadMultiplier -> {
                        float v = value.asFloat();
                        if(v > 0f) reloadMult = reloadMult <= 0f ? v : Math.min(reloadMult, v);
                    }
                    case spread -> {
                        spreadSum += value.asFloat();
                        spreadCount++;
                    }
                    case bulletType -> {
                        if("grenade".equalsIgnoreCase(value.asString())) grenadeBreach = true;
                        else normalBreach = true;
                    }
                    case ammoType -> {
                        if("explosive".equalsIgnoreCase(value.asString())) explosiveAmmo = true;
                        else normalAmmo = true;
                    }
                    case mod -> {
                        String mod = value.asString();
                        if("incendiary".equalsIgnoreCase(mod)) incendiary = true;
                        else if("homing".equalsIgnoreCase(mod)) homing = true;
                    }
                    default -> {}
                }
            }
            if(part.category == PartType.base) hasBasePart = true;
            if(part.category == PartType.breach) hasBreachPart = true;
        }

        /** 蓝图变化后重算全部运行时数值。 */
        void applyStats(){
            if(baseMaxHp <= 0f) baseMaxHp = block.health;
            float newMax = baseMaxHp + currentStats.hpinc;
            float diff = newMax - maxHealth;
            maxHealth = newMax;
            if(diff > 0f) health = Math.min(maxHealth, health + diff);
            else if(diff < 0f) health = Math.min(health, maxHealth);

            turretRange = range + currentStats.rangeInc;
            barrels = Math.max(1, shotsTotal);
            ammoCapacity = 15 + magazine * 4;
            spreadStat = spreadCount > 0 ? spreadSum / spreadCount : 6f;
            // 装填倍率取最快值换算成提速比例 (1.0 → 0, 0.8 → +25%)
            reloadBonus = reloadMult > 0f ? Mathf.clamp(1f / reloadMult - 1f, -0.5f, 1.5f) : 0f;

            ammoItems.clear();
            if(normalAmmo || !explosiveAmmo && hasBreachPart){
                ammoItems.add(Items.copper, Items.lead, Items.silicon, Items.metaglass);
            }
            if(explosiveAmmo){
                ammoItems.add(Items.graphite, Items.titanium, Items.thorium);
            }
            if(ammoItems.isEmpty() && hasBreachPart) ammoItems.add(Items.copper);

            turretBullet = buildBullet();
            validTurret = hasBasePart && hasBreachPart && totalItemCountCost > 0 && totalItemCountPaid >= totalItemCountCost;
            // 零件与网格都确定了: 同步重建绘制缓存 (只在这里做, 绘制时不再逐格扫描)
            rebuildDrawCache();
        }

        BulletType buildBullet(){
            float speed = Math.max(2f, bulletSpeed);
            float damage = Math.max(1f, bulletDamage);
            float life = (turretRange / 8f + 2f) * 60f / speed;
            BulletType type;
            if(grenadeBreach && !normalBreach){
                ArtilleryBulletType art = new ArtilleryBulletType(speed, damage);
                art.width = 8f;
                art.height = 10f;
                art.hitSize = 6f;
                art.hitEffect = Fx.blastExplosion;
                art.splashDamage = damage * 0.6f;
                art.splashDamageRadius = 20f;
                art.collidesTiles = true;
                art.collidesAir = true;
                type = art;
            }else{
                BasicBulletType basic = new BasicBulletType(speed, damage);
                basic.width = 4f;
                basic.height = 8f;
                basic.hitSize = 4f;
                basic.shootEffect = Fx.shootSmall;
                basic.smokeEffect = Fx.shootSmallSmoke;
                basic.hitEffect = Fx.hitBulletSmall;
                basic.despawnEffect = Fx.none;
                type = basic;
            }
            type.lifetime = life;
            type.collidesTiles = true;
            type.collidesAir = true;
            if(incendiary) type.status = StatusEffects.burning;
            if(homing){
                type.homingPower = 0.05f;
                type.homingRange = turretRange * 0.75f;
            }

            // ★ 必须手动 load(): 这颗子弹是运行时 (改蓝图/自动建造完成) 才 new 出来的,
            //   不会经过内容加载阶段的 ContentLoader.load(), 贴图 region 会一直是 null;
            //   一旦开火, BasicBulletType.draw 里 backRegion.found() 就会 NPE (实体组绘制崩溃)。
            //   专用服务器 (headless) 没有图集, 跳过。
            if(!headless) type.load();

            return type;
        }

        @Override
        public void buildConfiguration(Table table){
            table.button(Tex.whiteui, Styles.clearNonei, 50f, () -> {
                BaseDialog dialog = new BaseDialog(Core.bundle.get("bar.blueprint.title", "Edit Blueprint"));
                dialog.setFillParent(false);
                ModularConstructorUI mtd = ModularConstructorUI.applyModularConstructorUI(dialog.cont, partsRegion, 8, 6,
                    getPartsConfig(), gridW, gridH, bluePrint, getPartsCategories(), partCostAccum
                );
                dialog.buttons.button("@ok", () -> {
                    configure(mtd.getPackedSave());
                    dialog.hide();
                }).size(130f, 60f);
                dialog.update(() -> {
                    if(!(tile.build instanceof ModularTurretBuild)) dialog.hide();
                });
                dialog.show();
            }).size(50f).get().getStyle().imageUp = Icon.pencil;
        }

        @Override
        public void configured(mindustry.gen.Unit builder, Object value){
            changed = false;
            super.configured(builder, value);
            if(!changed) return;
            resetStats();
            PartInfo[] config = getPartsConfig();
            float cstMult = 1f;
            int len = bluePrint.size;
            for(int p = 0; p < len; p++){
                int temp = bluePrint.get(p);
                if(temp != 0 && temp <= config.length){
                    PartInfo part = config[temp - 1];
                    cstMult += partCostAccum * part.tw * part.th;
                }
            }
            cstMult -= partCostAccum;
            totalItemCountCost = totalItemCountPaid = 0;
            blueprintRemainingCost.clear();
            for(int p = 0; p < len; p++){
                int temp = bluePrint.get(p);
                if(temp != 0 && temp <= config.length){
                    PartInfo part = config[temp - 1];
                    for(ItemStack cost : part.cost){
                        int cur = blueprintRemainingCost.get(cost.item, 0);
                        int increment = Mathf.floor(cost.amount * cstMult);
                        blueprintRemainingCost.put(cost.item, cur + increment);
                        totalItemCountCost += increment;
                    }
                    accumStats(part, p / gridH, p % gridH);
                }
            }
            applyStats();
        }

        @Override
        public String config(){
            if(bluePrint.isEmpty()) return "";
            return IntPacker.packArray(bluePrint).toStringPack();
        }

        @Override
        public void write(Writes write){
            super.write(write);
            if(gms != null) gms.write(write);
            // ★ 读写必须严格对称: 空蓝图也要写出 0 长度段, 否则 read 会多读两个字节导致后续数据错位
            IntSeq packed = bluePrint.isEmpty() ? new IntSeq() : IntPacker.packArray(bluePrint).packed;
            write.s(packed.size);
            for(int i = 0; i < packed.size; i++) write.i(packed.get(i));
            write.s(blueprintRemainingCost.size);
            for(var i : blueprintRemainingCost){
                write.s(i.key.id);
                write.s(i.value >>> 16);
            }
            // 放置朝向必须自己存: 存档里的 Building.rotation 早已被瞄准角覆盖, 读不回来
            write.b(baseDir);
        }

        @Override
        public byte version(){
            return 2;
        }

        @Override
        public void read(Reads read, byte revision){
            super.read(read, revision);
            if(gms != null) gms.read(read, revision);
            short packedSize = read.s();
            IntSeq pack = new IntSeq();
            for(int i = 0; i < packedSize; i++) pack.add(read.i());
            configureAny(pack);
            short costSize = read.s();
            if(costSize > 0){
                for(int i = 0; i < costSize; i++){
                    Item item = content.item(read.s());
                    short paid = read.s();
                    int cur = blueprintRemainingCost.get(item, -1);
                    if(cur != -1){
                        blueprintRemainingCost.put(item, (paid << 16) + cur);
                        totalItemCountPaid += paid;
                    }
                }
            }
            if(totalItemCountPaid == totalItemCountCost) applyStats();
            // 旧存档 (revision < 2) 没有朝向字节, 沿用 created() 里取到的 Building.rotation
            if(revision >= 2) baseDir = read.b() & 3;
        }

        @Override
        public boolean hasAmmo(){
            if(!validTurret) return false;
            for(Item item : ammoItems){
                if(items.get(item) > 0) return true;
            }
            return false;
        }

        @Override
        public BulletType useAmmo(){
            if(turretBullet == null) return null;
            for(Item item : ammoItems){
                if(items.get(item) > 0){
                    items.remove(item, 1);
                    return turretBullet;
                }
            }
            // 没有实弹库存时不能凭空发射
            return null;
        }

        @Override
        public BulletType peekAmmo(){
            // 供 updateReload / ammoReloadMultiplier 调用, 任何时刻都不能为 null
            return turretBullet != null ? turretBullet : dummyBullet;
        }

        @Override
        public float getAmmoFraction(){
            if(!validTurret || ammoCapacity <= 0) return 0f;
            int total = 0;
            for(Item item : ammoItems) total += items.get(item);
            return Mathf.clamp(total / (float)ammoCapacity);
        }

        @Override
        protected void updateShooting(){
            if(!validTurret || !hasAmmo()) return;
            super.updateShooting();
        }

        @Override
        protected void shoot(BulletType ammo){
            // 自行覆写 shoot 时必须手动消耗弹药, 否则弹药无限
            BulletType type = useAmmo();
            if(type == null) return;
            int count = Math.max(1, barrels);
            for(int i = 0; i < count; i++){
                float angleOffset = (i - (count - 1) * 0.5f) * spreadStat + Mathf.range(inaccuracy);
                bullet(type, 0f, 0f, angleOffset, null);
            }
            shootSound.at(x, y, Mathf.random(0.9f, 1.1f));
        }

        @Override
        protected float baseReloadSpeed(){
            return validTurret ? super.baseReloadSpeed() * baseReloadMult * (1f + reloadBonus) * (1f + torqueBoost() * torqueReloadBonus) : 0f;
        }

        /** 当前扭矩网络转速 (r/s); 没接网络或网络空转时为 0。 */
        float networkRps(){
            if(gms == null || gms.torque() == null) return 0f;
            TorqueGraph<?> net = gms.torque().getNetwork();
            return net == null ? 0f : Math.abs(net.lastVelocity) / 6f;
        }

        /**
         * 额定转速 (r/s): 由底座零件的轴转 (shaftSpd) 之和换算。
         *
         * <p>没有任何底座零件时兜底 2 r/s (旧版硬编码值), 保证
         * 只放炮闩不接底座时也有一个可参照的额定值。</p>
         */
        float ratedSpeed(){
            return shaftSpdSum > 0f ? shaftSpdSum / Math.max(0.01f, shaftSpdToRps) : 2f;
        }

        /**
         * 扭矩联动系数 (0~1): 网络转速 / 额定转速。
         *
         * <p>网络转速越高装填越快, 达到额定转速时吃满 {@link #torqueReloadBonus}。
         * 旧实现是写死的 2 r/s 且完全不看零件属性, 导致"轴转"那条属性形同虚设。</p>
         */
        protected float torqueBoost(){
            float rated = ratedSpeed();
            return rated <= 0f ? 0f : Mathf.clamp(networkRps() / rated, 0f, 1f);
        }

        @Override
        public float range(){
            return turretRange > 0f ? turretRange : super.range();
        }

        @Override
        public float trackingRange(){
            return range() + 20f;
        }

        @Override
        public void updateTile(){
            updateAutoBuild();
            float prog = getPaidRatio();
            aniProg = Mathf.lerpDelta(aniProg, prog, 0.02f);
            aniTime += Time.delta;
            super.updateTile();
            // ★ TurretBuild.updateTile() 会把 Building.rotation 同步成瞄准角 (每 90° 跳一次),
            //   而底座贴图与扭矩端口面都靠它定位 —— 不还原就会出现"底座跟着瞄准转"和
            //   "端口面每转 90° 换一边, 接了转速也没用"。瞄准本身只由 float rotation 表达。
            ((Building)this).rotation = baseDir;
            if(gms != null){
                gms.updateTile();
                gms.prevTileRotation(baseDir);
            }
        }

        @Override
        public void created(){
            super.created();
            // ★ 必须在第一次 updateTile 之前取: 那时 Building.rotation 还是放置朝向
            baseDir = ((Building)this).rotation & 3;
            gms = new GraphModules(this);
            graphs.injectGraphConnector(gms);
            gms.created();
        }

        @Override
        public GraphModules gms(){
            return gms;
        }

        @Override
        public void onProximityUpdate(){
            super.onProximityUpdate();
            if(gms != null) gms.onProximityUpdate();
        }

        @Override
        public void onRemoved(){
            if(gms != null) gms.updateGraphRemovals();
            super.onRemoved();
        }

        @Override
        public void draw(){
            // 底座: 只按"放置朝向"取变体 (baseDir), 与瞄准角无关, 永远不会跟着瞄准旋转
            TextureRegion base = baseRegions[baseDir & 3];
            Draw.rect(base != null && base.found() ? base : region, x, y);
            drawTeamTop();

            // 回转环 (固定, 不随瞄准转动), 让底座与旋转体有层次
            Draw.color(Color.black, 0.35f);
            Lines.stroke(1.4f);
            Lines.circle(x, y, size * tilesize * 0.23f);
            Draw.color(Pal.accent, 0.25f);
            Lines.stroke(1f);
            Lines.circle(x, y, size * tilesize * 0.23f + 1.4f);
            drawTorquePort();
            Draw.color();

            Draw.z(Layer.turret);

            // 建造中与建成后是同一套图形, 只差清晰度: 建造中半透明, 建成全不透明
            float reveal = validTurret ? 1f : 0.45f + 0.45f * aniProg;
            float rot = rotation - 90f;

            if(bluePrint.isEmpty()){
                // 还没配蓝图: 只在中心显示占位本体
                if(rootRegion.found()){
                    Draw.alpha(reveal);
                    Draw.rect(rootRegion, x, y, rot);
                    Draw.alpha(1f);
                }
                return;
            }

            drawAssembly(rot, reveal);
            drawMuzzle(reveal);
            Draw.alpha(1f);
        }

        /**
         * 组装体每格边长。
         *
         * <p>网格按方块边长的 {@link ModularTurret#assemblyScale} 倍铺开: 小炮台 6x6 每格约 5.6 世界单位,
         * 中型 8x8 每格约 6.3, 与零件贴图自身尺寸 (约 6.5) 接近, 零件的轮廓/接缝才不会被压成色块。</p>
         */
        protected float cellSize(){
            return size * tilesize * assemblyScale / Math.max(gridW, gridH);
        }

        /**
         * 重建零件绘制缓存 (只在改蓝图/读档时调用)。
         *
         * <p>按分类顺序把已放置零件排成一维表, 并记录每层的区间与炮口位置;
         * 绘制时直接顺序读这张表, 不再每帧遍历 gridW×gridH 网格 ——
         * 旧实现每帧要扫 2×分类数 遍网格, 零件越多越浪费。</p>
         */
        void rebuildDrawCache(){
            int cap = Math.max(1, gridW * gridH) * 6;
            if(drawCache.length < cap) drawCache = new float[cap];
            drawCacheSize = 0;
            muzzleLocalY = Float.NEGATIVE_INFINITY;
            float cell = cellSize();
            for(int cat = 0; cat < categories.length; cat++){
                layerBegin[cat] = drawCacheSize;
                for(int gy = 0; gy < gridH; gy++){
                    for(int gx = 0; gx < gridW; gx++){
                        int idx = gx * gridH + gy;
                        if(idx < 0 || idx >= bluePrint.size) continue;
                        int value = bluePrint.get(idx);
                        if(value <= 0 || value > parts.size) continue;
                        PartInfo p = parts.get(value - 1);
                        if(p.category != categories[cat]) continue;
                        // 网格坐标 → 方块本地坐标 (网格中心与方块中心重合, 本地 +y 即炮口方向)
                        float lx = (gx + p.tw * 0.5f - gridW * 0.5f) * cell;
                        float ly = (gy + p.th * 0.5f - gridH * 0.5f) * cell;
                        int b = drawCacheSize * 6;
                        drawCache[b] = cat;
                        drawCache[b + 1] = lx;
                        drawCache[b + 2] = ly;
                        drawCache[b + 3] = p.tw * cell;
                        drawCache[b + 4] = p.th * cell;
                        drawCache[b + 5] = value - 1;
                        drawCacheSize++;
                        if(cat == 1) muzzleLocalY = Math.max(muzzleLocalY, ly + p.th * cell * 0.5f);
                    }
                }
                layerEnd[cat] = drawCacheSize;
            }
        }

        /**
         * 逐层绘制组装体 (与模块化坦克同一套思路: 投影 → 描边 → 本体 → 热光)。
         *
         * <p>层序即零件分类序 (底座 → 炮闩 → 弹药 → 改造 → 辅助), 每层画完整套 pass 再画上一层,
         * 上层的投影/描边才会压在下面的零件上, 堆叠关系一眼可见。
         * 本体不再按层染色 (旧实现的 0.74~1.02 灰度让所有零件变成一坨灰块),
         * 体积感全部交给投影与描边, 颜色保持零件贴图原样。</p>
         */
        protected void drawAssembly(float rot, float reveal){
            float cos = Mathf.cosDeg(rotation), sin = Mathf.sinDeg(rotation);
            for(int cat = 0; cat < categories.length; cat++){
                int begin = layerBegin[cat], end = layerEnd[cat];
                if(begin >= end) continue;
                // 底座层不后坐, 其余层随后坐力后退
                float forward = cat == 0 ? 0f : -curRecoil * 2.5f;
                float fx = cos * forward, fy = sin * forward;
                for(int pass = 0; pass < 4; pass++){
                    // 热光只作用于炮闩层
                    if(pass == 3 && cat != 1) continue;
                    float glow = pass == 3 ? Mathf.clamp(heat * 0.45f) * reveal : 0f;
                    if(pass == 3 && glow <= 0.01f) continue;
                    for(int i = begin; i < end; i++) drawPart(i, rot, fx, fy, reveal, pass, glow);
                }
            }
            Draw.color();
            Draw.alpha(1f);
        }

        /** 画缓存里的一条零件; pass: 0 投影 / 1 描边 / 2 本体 / 3 热光。 */
        protected void drawPart(int entry, float rot, float fx, float fy, float reveal, int pass, float glow){
            int b = entry * 6;
            PartInfo p = parts.get((int)drawCache[b + 5]);
            TextureRegion tex = p.texRegion;
            if(tex == null || !tex.found()) return;
            Tmp.v1.set(drawCache[b + 1], drawCache[b + 2]).rotate(rot).add(x + fx, y + fy);
            float w = drawCache[b + 3], h = drawCache[b + 4];
            switch(pass){
                // 投影: 统一光向右下, 上层压在下层零件上
                case 0 -> {
                    Draw.color(0f, 0f, 0f, 0.3f * reveal);
                    Draw.rect(tex, Tmp.v1.x + 1.4f, Tmp.v1.y - 1.4f, w, h, rot);
                }
                // 描边: 有剪影贴图就垫一圈黑 (比本体略大), 否则放大本体当描边
                case 1 -> {
                    TextureRegion out = p.outline;
                    Draw.color(0f, 0f, 0f, 0.55f * reveal);
                    if(out != null && out.found()) Draw.rect(out, Tmp.v1.x, Tmp.v1.y, w + 1.6f, h + 1.6f, rot);
                    else Draw.rect(tex, Tmp.v1.x, Tmp.v1.y, w + 1.4f, h + 1.4f, rot);
                }
                // 本体: 原色, 不按层提亮
                case 2 -> {
                    Draw.color(Color.white);
                    Draw.alpha(reveal);
                    Draw.rect(tex, Tmp.v1.x, Tmp.v1.y, w, h, rot);
                }
                // 热光: 炮闩过热时的泛光
                default -> {
                    Draw.color(heatColor, glow);
                    Draw.rect(tex, Tmp.v1.x, Tmp.v1.y, w, h, rot);
                }
            }
        }

        /**
         * 扭矩端口标记: 贴在需要接转速的那一面。
         *
         * <p>没转速时暗色空心, 接上后亮起 —— 玩家不用点开面板也能看出"接线到底通没通"。</p>
         */
        protected void drawTorquePort(){
            int dir = (portSide + baseDir) & 3;
            float dx = Geometry.d4x(dir), dy = Geometry.d4y(dir);
            float half = size * tilesize * 0.5f;
            float px = x + dx * (half - 2.5f), py = y + dy * (half - 2.5f);
            boolean powered = validTurret && networkRps() > 0.05f;
            Draw.color(powered ? Pal.accent : Color.darkGray, 0.8f);
            Lines.stroke(1.1f);
            Lines.square(px, py, 2.8f, 45f);
            Fill.square(px, py, 1.1f, 45f);
            Draw.color();
        }

        /** 炮口火光: 位置由炮闩层最前端的零件决定 (重建缓存时已算好), 不再假设固定在方块正前方。 */
        protected void drawMuzzle(float reveal){
            if(curRecoil <= 0.08f || muzzleLocalY == Float.NEGATIVE_INFINITY) return;
            float d = muzzleLocalY + cellSize() * 0.35f;
            float mx = x + Mathf.cosDeg(rotation) * d;
            float my = y + Mathf.sinDeg(rotation) * d;
            float f = Mathf.clamp(curRecoil * 2f);
            Draw.color(heatColor);
            Draw.alpha(f * 0.8f * reveal);
            Fill.circle(mx, my, 2f + 4.5f * f);
            Draw.color(Color.white);
            Draw.alpha(f * 0.9f * reveal);
            Fill.circle(mx, my, 1.2f + 2f * f);
            Draw.color();
            Draw.alpha(1f);
            Drawf.light(mx, my, 26f * f, heatColor, 0.6f);
        }
    }
}
