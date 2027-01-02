package zzw.content.blocks.modular;

import arc.Core;
import arc.graphics.Blending;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.Lines;
import arc.graphics.g2d.TextureRegion;
import arc.math.Angles;
import arc.math.Mathf;
import arc.math.geom.Geometry;
import arc.math.geom.Point2;
import arc.scene.ui.Label;
import arc.scene.ui.layout.Table;
import arc.struct.IntSeq;
import arc.struct.OrderedMap;
import arc.struct.Seq;
import arc.util.Strings;
import arc.util.Time;
import arc.util.Structs;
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
    static BulletType dummyBullet;
    /** 弹药: 普通炮闩 / 榴弹炮闩可接收的物品及伤害倍率 */
    static Item[] normalItems, explosiveItems;
    static float[] normalMul, explosiveMul;
    /** [炮管类型][弹药序号][标志位: 1=燃烧 2=追踪]; 在内容加载期一次性创建, 运行时不再 new 内容对象 */
    static BulletType[][][] bullets;
    /** 每个弹药物品可打出的炮弹数 */
    static final int shotsPerItem = 4;
    /** 俯视视角下"高度"在屏幕上的偏移系数 */
    static final float tilt = 0.55f;

    static void createBullets(){
        if(bullets != null) return;
        normalItems = new Item[]{Items.thorium, Items.titanium, Items.graphite, Z_Items.nickel, Items.copper};
        normalMul = new float[]{1.9f, 1.55f, 1.35f, 1.2f, 1f};
        explosiveItems = new Item[]{Items.blastCompound, Items.pyratite};
        explosiveMul = new float[]{1.6f, 1.1f};
        bullets = new BulletType[4][][];
        for(int kind = 0; kind < 4; kind++){
            boolean grenade = kind == TurretDesign.GRENADE;
            int n = grenade ? explosiveItems.length : normalItems.length;
            bullets[kind] = new BulletType[n][4];
            for(int a = 0; a < n; a++){
                float mul = grenade ? explosiveMul[a] : normalMul[a];
                Item item = grenade ? explosiveItems[a] : normalItems[a];
                for(int flags = 0; flags < 4; flags++){
                    bullets[kind][a][flags] = makeBullet(kind, item, mul, (flags & 1) != 0 || item == Items.pyratite, (flags & 2) != 0);
                }
            }
        }
        dummyBullet = bullets[TurretDesign.GUN][normalItems.length - 1][0];
    }

    private static BulletType makeBullet(int kind, Item item, float mul, boolean fire, boolean homing){
        float dmg = TurretDesign.damageOf(kind) * mul;
        BasicBulletType b;
        if(kind == TurretDesign.GRENADE){
            b = new ArtilleryBulletType(4f, dmg * 0.25f);
            b.splashDamage = dmg * 0.75f;
            b.splashDamageRadius = 30f;
            b.width = b.height = 11f;
            b.hitEffect = ModularTurretFx.explosion;
            b.splashDamageRadius = 40f;
        }else{
            b = new BasicBulletType(kind == TurretDesign.CANNON ? 7.5f : kind == TurretDesign.CHAIN ? 6f : 5f, dmg);
            b.width = kind == TurretDesign.CANNON ? 9f : 7f;
            b.height = kind == TurretDesign.CANNON ? 16f : 10f;
            if(kind == TurretDesign.CANNON){
                b.pierce = true;
                b.pierceCap = 3;
            }
        }
        b.lifetime = 60f;
        b.ammoMultiplier = 1f;
        Color color = fire ? Pal.lightFlame : item.color.cpy().lerp(Color.white, 0.35f);
        b.backColor = color;
        b.frontColor = color.cpy().lerp(Color.white, 0.45f);
        b.hitColor = color;
        b.shootEffect = b.smokeEffect = Fx.none;
        if(kind != TurretDesign.GRENADE) b.hitEffect = ModularTurretFx.hit;
        b.despawnEffect = b.hitEffect;
        b.lightColor = color;
        b.lightRadius = 12f;
        b.lightOpacity = 0.25f;
        if(kind == TurretDesign.CANNON){
            b.lightning = 1;
            b.lightningDamage = 9f;
            b.lightningLength = 5;
            b.lightningColor = color;
        }
        b.trailColor = color;
        b.trailLength = kind == TurretDesign.CANNON ? 10 : 6;
        b.trailWidth = kind == TurretDesign.CANNON ? 1.8f : kind == TurretDesign.GRENADE ? 1.7f : 1f;
        if(fire){
            b.status = StatusEffects.burning;
            b.statusDuration = 240f;
        }
        if(homing){
            b.homingPower = 0.08f;
            b.homingRange = 70f;
        }
        return b;
    }

    float partCostAccum = 0.2f, autoBuildDelay = 10f;
    int gridW = 1, gridH = 1;
    /**
     * 组装体铺开倍数 (相对方块边长)。
     *
     * <p>零件贴图约 26px, 换算成世界单位约 6.5; 1.5 倍时 6x6 网格每格只有 4 单位,
     * 零件会被压成一片色块。2.1 倍让每格约 5.6~6.3 单位, 与贴图本身接近等大,
     * 轮廓和接缝才看得清。</p>
     */
    public float assemblyScale = 1.45f;
    /** 额定转速换算: 额定转速 (r/s) = 零件 shaftSpd 之和 / 该值 (rgbase 的 25 → 2 r/s, 与旧版手感一致) */
    public float shaftSpdToRps = 12.5f;
    /** 转速达到额定时提供的装填加成上限 */
    public float torqueReloadBonus = 0.75f;
    /** 扭矩端口所在的本地侧面: 2 = 炮口反方向 (塔体背面), 端口注册/放置提示/运行时标记共用 */
    public int portSide = 0;
    /** 只开放端口面正中间的一格 */
    public boolean centerPortOnly;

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

        createBullets();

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

        // 接入扭矩网络: 端口开在放置朝向一侧 (本地 side 0)。
        // ★ 端口面由"放置朝向"决定 (baseDir), 不再随瞄准角转动 ——
        //   这正是过去"端口面反了 / 接了转速没用"的根因: Building.rotation 会被 TurretBuild 同步成瞄准角。
        // accept[i] 是网络槽位号, 0 表示该端口不参与传动网络。
        // ★ accept 必须在注册时就填好 —— GraphModule.onCreate() 会直接读 graph.accept.length,
        //   留空会让炮塔在建造完成/读档/复制时抛 NPE。
        int[] ports = new int[size * 4];
        int side = Mathf.clamp(portSide, 0, 3);
        for(int i = side * size; i < (side + 1) * size; i++){
            if(!centerPortOnly || i - side * size == size / 2) ports[i] = 1;
        }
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
        float span = centerPortOnly ? tilesize * 0.5f : half;
        Lines.line(cx + dx * half - dy * span, cy + dy * half - dx * span,
            cx + dx * half + dy * span, cy + dy * half + dx * span);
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
            table.add("[lightgray]" + PartInfo.text("stat.modular.torquepart", "接口面: 放置朝向一侧 (放置时有箭头标记)"))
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
        float turretRange, aniProg, aniTime, bulletCredit;
        int totalItemCountCost, totalItemCountPaid, ammoCapacity, creditIndex;
        boolean changed, validTurret, creditExplosive;
        /** 当前蓝图分析结果 (永不为 null) */
        TurretDesign design = new TurretDesign();
        float[] cooldown = new float[0], barrelRecoil = new float[0];

        float getPaidRatio(){
            if(totalItemCountCost == 0) return 0f;
            return ((float)totalItemCountPaid) / totalItemCountCost;
        }

        boolean setBluePrintFromString(String s){
            return setBluePrint(UnityUtils.unpackIntsFromString(s));
        }

        /** 旧版 6x6 / 8x8 蓝图迁移到新网格: 以核心为锚点整体平移, 越界零件舍弃。 */
        IntSeq migrate(IntSeq s){
            if(s == null || s.size == gridW * gridH) return s;
            int old = (int)Math.round(Math.sqrt(s.size));
            if(old * old != s.size) return s;
            int rootId = parts.indexOf(p -> p.isRoot) + 1;
            int root = s.indexOf(rootId);
            if(root < 0) return s;
            int dx = gridW / 2 - root / old, dy = gridH / 2 - root % old;
            IntSeq out = new IntSeq();
            out.setSize(gridW * gridH);
            for(int i = 0; i < s.size; i++){
                int v = s.get(i);
                if(v <= 0 || v > parts.size) continue;
                int nx = i / old + dx, ny = i % old + dy;
                PartInfo p = parts.get(v - 1);
                if(nx >= 0 && ny >= 0 && nx + p.tw <= gridW && ny + p.th <= gridH) out.set(nx * gridH + ny, v);
            }
            return out;
        }

        boolean setBluePrint(IntSeq s){
            s = migrate(s);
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
                    + Strings.fixed(design.rateMultiplier() * (1f + torqueBoost() * torqueReloadBonus), 2))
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
            return validTurret && wantsAmmo(item) && items.get(item) < ammoCapacity && items.total() < ammoCapacity * 2;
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
            if(wantsAmmo(item)) items.add(item, 1);
        }

        void resetStats(){
            maxHealth = block.health;
            if(health > maxHealth) health = maxHealth;
            validTurret = false;
            turretRange = range;
            ammoCapacity = 0;
            design = new TurretDesign();
            cooldown = new float[0];
            barrelRecoil = new float[0];
        }

        /** 蓝图建造完成后, 把分析结果写入运行时属性。 */
        void applyStats(){
            resetStats();
            design = TurretDesign.analyze(bluePrint, parts, gridW, gridH);
            validTurret = totalItemCountPaid >= totalItemCountCost && design.valid();
            turretRange = range + design.rangeInc;
            float ratio = maxHealth > 0f ? health / maxHealth : 1f;
            maxHealth = block.health + design.hpinc;
            health = maxHealth * Mathf.clamp(ratio);
            ammoCapacity = Math.max(10, design.barrels.size * 10);
            cooldown = new float[design.barrels.size];
            barrelRecoil = new float[design.barrels.size];
        }

        @Override
        public void buildConfiguration(Table table){
            table.button(Tex.whiteui, Styles.clearNonei, 50f, () -> {
                BaseDialog dialog = new BaseDialog(Core.bundle.get("bar.blueprint.title", "Edit Blueprint"));
                dialog.setFillParent(false);
                ModularConstructorUI mtd = ModularConstructorUI.applyModularConstructorUI(dialog.cont, partsRegion, 8, 6,
                    getPartsConfig(), gridW, gridH, bluePrint, getPartsCategories(), partCostAccum
                );
                String[] presetNames = {PartInfo.text("modular.preset.gun", "单管机炮"), PartInfo.text("modular.preset.twin", "双联重炮"),
                    PartInfo.text("modular.preset.grenade", "燃烧榴弹"), PartInfo.text("modular.preset.chain", "追踪速射"), PartInfo.text("modular.preset.triple", "三联要塞")};
                // 一键模板
                dialog.cont.row();
                dialog.cont.table(Styles.black6, t -> {
                    t.margin(8f);
                    t.left();
                    t.add("[accent]" + PartInfo.text("modular.presets", "一键模板")).padRight(12f);
                    for(int i = 0; i < presetNames.length; i++){
                        int id = i;
                        t.button(presetNames[i], Styles.flatBordert, () -> {
                            configure(preset(id));
                            dialog.hide();
                        }).growX().height(46f).pad(3f);
                    }
                }).growX().colspan(3).padTop(8f);
                // 实时设计分析 (与炮台实体共用 TurretDesign)
                dialog.cont.row();
                dialog.cont.table(Styles.black6, t -> {
                    t.margin(8f);
                    t.left();
                    t.image(Icon.infoSmall).size(18f).padRight(6f);
                    Label reportLabel = t.add("").growX().wrap().left().get();
                    int[] tick = {0};
                    reportLabel.update(() -> {
                        if(tick[0]++ % 10 != 0) return;
                        IntSeq now = UnityUtils.unpackIntsFromString(mtd.getPackedSave());
                        reportLabel.setText(report(TurretDesign.analyze(now, parts, gridW, gridH)).replace("\n", "    "));
                    });
                }).growX().colspan(3).padTop(6f);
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
            // 只有玩家改蓝图时清空弹药; 读档/蓝图复制 (builder 为空) 必须保留
            if(builder != null){
                items.clear();
                bulletCredit = 0f;
            }
            float cstMult = 1f;
            int len = bluePrint.size;
            for(int p = 0; p < len; p++){
                int temp = bluePrint.get(p);
                if(temp > 0 && temp <= parts.size){
                    PartInfo part = parts.get(temp - 1);
                    cstMult += partCostAccum * part.tw * part.th;
                }
            }
            cstMult -= partCostAccum;
            totalItemCountCost = totalItemCountPaid = 0;
            blueprintRemainingCost.clear();
            for(int p = 0; p < len; p++){
                int temp = bluePrint.get(p);
                if(temp > 0 && temp <= parts.size){
                    for(ItemStack cost : parts.get(temp - 1).cost){
                        int cur = blueprintRemainingCost.get(cost.item, 0);
                        int increment = Mathf.floor(cost.amount * cstMult);
                        blueprintRemainingCost.put(cost.item, cur + increment);
                        totalItemCountCost += increment;
                    }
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
            float savedHealth = health;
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
                        blueprintRemainingCost.put(item, (Math.min(paid, cur) << 16) + cur);
                        totalItemCountPaid += paid;
                    }
                }
            }
            if(totalItemCountPaid == totalItemCountCost) applyStats();
            // 旧存档 (revision < 2) 没有朝向字节, 沿用 created() 里取到的 Building.rotation
            if(revision >= 2) baseDir = read.b() & 3;
            // 蓝图应用过程会按基础血量裁剪, 这里还原存档值
            health = Math.min(savedHealth, maxHealth);
        }

        boolean usesExplosive(){
            return design.barrels.contains(b -> !b.blocked && b.kind == TurretDesign.GRENADE);
        }

        boolean usesNormal(){
            return design.barrels.contains(b -> !b.blocked && b.kind != TurretDesign.GRENADE);
        }

        boolean wantsAmmo(Item item){
            return (usesNormal() && Structs.contains(normalItems, item)) || (usesExplosive() && Structs.contains(explosiveItems, item));
        }

        /** 当前库存中优先级最高的弹药序号, 没有返回 -1 */
        int ammoIndex(boolean explosive){
            Item[] list = explosive ? explosiveItems : normalItems;
            for(int i = 0; i < list.length; i++){
                if(items.get(list[i]) > 0) return i;
            }
            return -1;
        }

        @Override
        public boolean hasAmmo(){
            if(!validTurret) return false;
            for(TurretDesign.Barrel b : design.barrels){
                if(!b.blocked && ammoIndex(b.kind == TurretDesign.GRENADE) >= 0) return true;
            }
            return false;
        }

        @Override
        public BulletType useAmmo(){
            return peekAmmo();
        }

        @Override
        public BulletType peekAmmo(){
            // 供 updateReload / 瞄准提前量调用, 任何时刻都不能为 null
            for(TurretDesign.Barrel b : design.barrels){
                if(b.blocked) continue;
                boolean ex = b.kind == TurretDesign.GRENADE;
                int a = ammoIndex(ex);
                if(a >= 0) return bullets[b.kind][a][0];
            }
            return dummyBullet;
        }

        @Override
        public float getAmmoFraction(){
            if(!validTurret || ammoCapacity <= 0) return 0f;
            return Mathf.clamp(items.total() / (float)ammoCapacity);
        }

        /** 弹药消耗: 每个物品提供 {@link #shotsPerItem} 发; 余量按弹药种类共用 */
        int consumeShot(boolean explosive){
            if(bulletCredit > 0f && creditExplosive == explosive){
                bulletCredit--;
                return creditIndex;
            }
            int a = ammoIndex(explosive);
            if(a < 0) return -1;
            items.remove(explosive ? explosiveItems[a] : normalItems[a], 1);
            bulletCredit = shotsPerItem - 1;
            creditExplosive = explosive;
            creditIndex = a;
            return a;
        }

        @Override
        protected void updateShooting(){
            if(!validTurret) return;
            float speed = baseReloadSpeed() * edelta();
            for(int i = 0; i < design.barrels.size; i++){
                TurretDesign.Barrel b = design.barrels.get(i);
                if(b.blocked) continue;
                if(cooldown[i] < b.interval){
                    cooldown[i] += speed;
                    continue;
                }
                int a = consumeShot(b.kind == TurretDesign.GRENADE);
                if(a < 0) continue;
                cooldown[i] -= b.interval;
                fire(i, b, bullets[b.kind][a][(b.incendiary ? 1 : 0) | (b.homing ? 2 : 0)]);
            }
        }

        void fire(int i, TurretDesign.Barrel b, BulletType type){
            float rot = rotation - 90f, cell = cellSize();
            float lx = (b.x + b.w * 0.5f - gridW * 0.5f) * cell;
            float ly = (b.y + b.h - gridH * 0.5f) * cell + barrelLength(b.kind);
            Tmp.v1.set(lx, ly).rotate(rot).add(x, y);
            float mx = Tmp.v1.x, my = Tmp.v1.y;
            float dist = Mathf.clamp(Mathf.dst(mx, my, targetPos.x, targetPos.y), 20f, range());
            float life = (b.kind == TurretDesign.GRENADE ? dist : range() + 8f) / (type.speed * type.lifetime);
            int shots = TurretDesign.shotsOf(b.kind);
            for(int s = 0; s < shots; s++){
                float spread = (s - (shots - 1) * 0.5f) * 5f + Mathf.range(inaccuracy * design.accuracy);
                type.create(this, team, mx, my, rotation + spread, 1f, life);
            }
            (b.kind == TurretDesign.CANNON || b.kind == TurretDesign.GRENADE ? ModularTurretFx.blast : ModularTurretFx.muzzle)
                .at(mx, my, rotation, type.hitColor);
            if(b.kind == TurretDesign.CANNON) mindustry.entities.Effect.shake(1.6f, 6f, this);
            barrelRecoil[i] = 1f;
            curRecoil = 1f;
            heat = 1f;
            (b.kind == TurretDesign.GRENADE ? Sounds.shootArtillerySmall : shootSound).at(x, y, Mathf.random(0.9f, 1.1f), 0.7f);
        }

        @Override
        protected float baseReloadSpeed(){
            return validTurret ? super.baseReloadSpeed() * design.rateMultiplier() * (1f + torqueBoost() * torqueReloadBonus) : 0f;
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
            return design.shaftSpd > 0f ? design.shaftSpd / Math.max(0.01f, shaftSpdToRps) : 2f;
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
            for(int i = 0; i < barrelRecoil.length; i++) barrelRecoil[i] = Mathf.approachDelta(barrelRecoil[i], 0f, 0.09f);
            float turn = rotateSpeed;
            rotateSpeed = turn * design.loadPenalty;
            super.updateTile();
            rotateSpeed = turn;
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
            TextureRegion base = baseRegions[baseDir & 3];
            Draw.rect(base != null && base.found() ? base : region, x, y);
            drawTeamTop();

            Draw.color(Color.black, 0.35f);
            Fill.circle(x, y, size * tilesize * 0.3f);
            Draw.color(Pal.accent, 0.3f);
            Lines.stroke(1f);
            Lines.circle(x, y, size * tilesize * 0.3f + 1f);
            drawTorquePort();
            Draw.color();

            Draw.z(Layer.turret);
            float reveal = validTurret ? 1f : 0.4f + 0.45f * aniProg;

            if(bluePrint.isEmpty() || design.placed.isEmpty()){
                if(rootRegion.found()) Draw.rect(rootRegion, x, y, rotation - 90f);
                return;
            }
            drawAssembly(reveal);
            Draw.reset();
        }

        protected float cellSize(){
            return size * tilesize * assemblyScale / Math.max(gridW, gridH);
        }

        float barrelLength(int kind){
            float cell = cellSize();
            return cell * (kind == TurretDesign.CANNON ? 1.9f : kind == TurretDesign.GRENADE ? 0.8f : 1.25f);
        }

        /** 蓝图本地坐标 (单位: 格, 原点=网格中心, +y=炮口) 转世界坐标, h 为离地高度 */
        private float wx, wy;

        private void project(float gx, float gy, float h, float cos, float sin){
            float cell = cellSize();
            float lx = (gx - gridW * 0.5f) * cell, ly = (gy - gridH * 0.5f) * cell;
            wx = x + lx * cos - ly * sin + (x - Core.camera.position.x) * h * 0.0016f;
            wy = y + lx * sin + ly * cos + h * tilt + (y - Core.camera.position.y) * h * 0.0016f;
        }

        /** 拉伸体: 先画朝向观察者的侧壁 (按固定光源着色), 再画顶面 */
        private void prism(float x1, float y1, float x2, float y2, float h0, float h1, Color color, float alpha, float cos, float sin){
            float[] cx = {x1, x2, x2, x1}, cy = {y1, y1, y2, y2};
            // 四条边的本地外法线: 下, 右, 上, 左
            float[] nx = {0, 1, 0, -1}, ny = {-1, 0, 1, 0};
            for(int e = 0; e < 4; e++){
                float rnx = nx[e] * cos - ny[e] * sin, rny = nx[e] * sin + ny[e] * cos;
                if(rny >= -0.01f) continue; // 背对观察者
                int a = e, b = (e + 1) % 4;
                project(cx[a], cy[a], h0, cos, sin);
                float ax0 = wx, ay0 = wy;
                project(cx[b], cy[b], h0, cos, sin);
                float bx0 = wx, by0 = wy;
                project(cx[b], cy[b], h1, cos, sin);
                float bx1 = wx, by1 = wy;
                project(cx[a], cy[a], h1, cos, sin);
                float light = 0.34f + 0.3f * Mathf.clamp(-rnx * 0.7f - rny * 0.3f);
                Draw.color(color.r * light, color.g * light, color.b * light, alpha);
                Fill.quad(ax0, ay0, bx0, by0, bx1, by1, wx, wy);
            }
            float[] px = new float[4], py = new float[4];
            for(int i = 0; i < 4; i++){
                project(cx[i], cy[i], h1, cos, sin);
                px[i] = wx;
                py[i] = wy;
            }
            Draw.color(color.r, color.g, color.b, alpha);
            Fill.quad(px[0], py[0], px[1], py[1], px[2], py[2], px[3], py[3]);
        }

        private static Color accentOf(String icon){
            return switch(icon){
                case "gbreach" -> Pal.lightOrange;
                case "grbreach" -> Pal.remove;
                case "cbreach" -> Pal.lancerLaser;
                case "clbreach" -> Pal.heal;
                case "apacker" -> Pal.accent;
                case "firemod" -> Pal.lightFlame;
                case "homingmod" -> Pal.sapBullet;
                case "rad" -> Color.sky;
                case "rfinder" -> Color.white;
                default -> Pal.lightishGray;
            };
        }

        private static float heightOf(PartInfo p){
            if(p.isRoot) return 4.4f;
            if(p.category == PartType.base) return 2.4f;
            if(p.category == PartType.breach) return 4.8f;
            return 3.6f;
        }

        private final float[] ox = new float[8], oy = new float[8], tx = new float[8], ty = new float[8];

        /** 八边形倒角拉伸体 (cut = 倒角大小, 单位: 格) */
        private void slab(float x1, float y1, float x2, float y2, float cut, float h0, float h1, Color color, float alpha, float cos, float sin){
            float r = color.r, g = color.g, bl = color.b;
            float[] px = {x1 + cut, x2 - cut, x2, x2, x2 - cut, x1 + cut, x1, x1};
            float[] py = {y1, y1, y1 + cut, y2 - cut, y2, y2, y2 - cut, y1 + cut};
            for(int i = 0; i < 8; i++){
                project(px[i], py[i], h0, cos, sin);
                ox[i] = wx; oy[i] = wy;
                project(px[i], py[i], h1, cos, sin);
                tx[i] = wx; ty[i] = wy;
            }
            for(int a = 0; a < 8; a++){
                int b = (a + 1) % 8;
                float ex = ox[b] - ox[a], ey = oy[b] - oy[a];
                float len = Mathf.len(ex, ey);
                if(len < 0.001f) continue;
                float nx = ey / len, ny = -ex / len;
                if(ny >= -0.01f) continue;
                float light = 0.38f + 0.28f * Mathf.clamp(-nx * 0.7f - ny * 0.3f);
                Draw.color(r * light, g * light, bl * light, alpha);
                Fill.quad(ox[a], oy[a], ox[b], oy[b], tx[b], ty[b], tx[a], ty[a]);
            }
            Draw.color(r, g, bl, alpha);
            Fill.quad(tx[0], ty[0], tx[1], ty[1], tx[2], ty[2], tx[3], ty[3]);
            Fill.quad(tx[0], ty[0], tx[3], ty[3], tx[4], ty[4], tx[7], ty[7]);
            Fill.quad(tx[7], ty[7], tx[4], ty[4], tx[5], ty[5], tx[6], ty[6]);
        }

        private void dot(float gx, float gy, float h, float radius, Color color, float alpha, float cos, float sin){
            project(gx, gy, h, cos, sin);
            Draw.color(color.r, color.g, color.b, alpha);
            Fill.circle(wx, wy, radius * cellSize());
        }

        private void ring(float gx, float gy, float h, float radius, float stroke, Color color, float alpha, float cos, float sin){
            project(gx, gy, h, cos, sin);
            Draw.color(color.r, color.g, color.b, alpha);
            Lines.stroke(stroke * cellSize());
            Lines.circle(wx, wy, radius * cellSize());
        }

        /** 组装体渲染: 回转座圈 → 一体化装甲车体 → 炮管 → 功能模块 → 中央能量核心 */
        protected void drawAssembly(float reveal){
            float rot = rotation - 90f, cos = Mathf.cosDeg(rot), sin = Mathf.sinDeg(rot), cell = cellSize();
            Color accentTeam = team.color;
            float half = size * tilesize * 0.5f;

            // 回转座圈 (核心位于网格正中, 即旋转中心)
            Draw.color(0f, 0f, 0f, 0.3f * reveal);
            Fill.circle(x + 2f, y - 2.5f, half * 0.95f);
            Draw.color(0.16f, 0.17f, 0.2f, reveal);
            Fill.poly(x, y, 16, half * 0.86f);
            Lines.stroke(1.4f);
            Draw.color(accentTeam, 0.85f * reveal);
            Lines.poly(x, y, 16, half * 0.86f);
            for(int i = 0; i < 8; i++){
                Draw.color(Pal.lightishGray, 0.8f * reveal);
                Fill.circle(x + Angles.trnsx(rot + i * 45f + 22.5f, half * 0.75f), y + Angles.trnsy(rot + i * 45f + 22.5f, half * 0.75f), 0.9f);
            }

            // 一体化车体: 描边 → 装甲板 (相邻零件自然融合成整体)
            for(TurretDesign.Placed p : design.placed){
                slab(p.x - 0.24f, p.y - 0.24f, p.x + p.part.tw + 0.24f, p.y + p.part.th + 0.24f, 0.4f, 0f, 1f, Tmp.c1.set(0.07f, 0.08f, 0.1f, 1f), reveal, cos, sin);
            }
            for(TurretDesign.Placed p : design.placed){
                slab(p.x - 0.13f, p.y - 0.13f, p.x + p.part.tw + 0.13f, p.y + p.part.th + 0.13f, 0.32f, 1f, 1.9f, Tmp.c1.set(0.34f, 0.37f, 0.44f, 1f), reveal, cos, sin);
            }

            // 炮管在模块下层伸出
            for(int i = 0; i < design.barrels.size; i++){
                TurretDesign.Barrel b = design.barrels.get(i);
                drawBarrel(i, b, 3.8f, reveal, cos, sin);
            }

            // 画家算法: 屏幕上越靠上 (越远) 的越先画
            float cy0 = gridH * 0.5f, cx0 = gridW * 0.5f;
            sortBuffer.clear();
            sortBuffer.addAll(design.placed);
            sortBuffer.sort(p -> -((p.x + p.part.tw * 0.5f - cx0) * sin + (p.y + p.part.th * 0.5f - cy0) * cos));

            for(TurretDesign.Placed p : sortBuffer){
                float h = heightOf(p.part);
                float alpha = p.connected ? reveal : 0.35f;
                String icon = p.part.icon;
                Color accent = accentOf(icon);
                float x1 = p.x + 0.07f, y1 = p.y + 0.07f, x2 = p.x + p.part.tw - 0.07f, y2 = p.y + p.part.th - 0.07f;
                float mx = p.x + p.part.tw * 0.5f, my = p.y + p.part.th * 0.5f;
                Color body = !p.connected ? Pal.remove : p.part.category == PartType.breach ? Tmp.c2.set(0.56f, 0.59f, 0.68f, 1f)
                    : p.part.category == PartType.base ? Tmp.c2.set(0.40f, 0.43f, 0.50f, 1f) : Tmp.c2.set(0.48f, 0.52f, 0.61f, 1f);
                slab(x1, y1, x2, y2, 0.22f, 1.9f, h, body, alpha, cos, sin);
                // 顶面内嵌板
                slab(x1 + 0.12f, y1 + 0.12f, x2 - 0.12f, y2 - 0.12f, 0.16f, h, h + 0.25f, Tmp.c3.set(0.24f, 0.27f, 0.34f, 1f), alpha, cos, sin);
                float top = h + 0.3f;
                if(p.part.isRoot) continue;
                switch(icon){
                    case "gbreach", "grbreach", "cbreach", "clbreach" -> {
                        slab(mx - 0.26f, y1 + 0.16f, mx + 0.26f, y2 - 0.16f, 0.12f, top, top + 0.5f, Tmp.c3.set(0.63f, 0.66f, 0.75f, 1f), alpha, cos, sin);
                        slab(mx - 0.08f, y1 + 0.26f, mx + 0.08f, y2 - 0.26f, 0.06f, top + 0.5f, top + 0.7f, accent, alpha, cos, sin);
                    }
                    case "apacker" -> {
                        for(int i = -1; i <= 1; i++){
                            dot(mx + i * 0.22f, my, top, 0.1f, accent, alpha, cos, sin);
                            dot(mx + i * 0.22f, my, top + 0.3f, 0.045f, Color.white, alpha, cos, sin);
                        }
                    }
                    case "firemod" -> {
                        float pulse = 0.8f + Mathf.absin(Time.time, 7f, 0.2f);
                        dot(mx, my, top, 0.25f * pulse, accent, alpha, cos, sin);
                        dot(mx, my, top + 0.3f, 0.12f * pulse, Color.white, alpha * 0.9f, cos, sin);
                    }
                    case "homingmod", "rfinder" -> {
                        ring(mx, my, top, 0.25f, 0.09f, accent, alpha, cos, sin);
                        dot(mx, my, top + 0.3f, 0.09f, icon.equals("rfinder") ? Pal.lancerLaser : accent, alpha, cos, sin);
                    }
                    case "rad" -> {
                        for(int i = -2; i <= 2; i++){
                            slab(mx + i * 0.15f - 0.045f, y1 + 0.18f, mx + i * 0.15f + 0.045f, y2 - 0.18f, 0.02f, top, top + 0.6f, accent, alpha, cos, sin);
                        }
                    }
                    default -> {
                        // 装甲 / 底座: 铆钉 + 队伍色饰条
                        dot(x1 + 0.28f, y1 + 0.28f, top, 0.07f, accent, alpha, cos, sin);
                        dot(x2 - 0.28f, y1 + 0.28f, top, 0.07f, accent, alpha, cos, sin);
                        dot(x1 + 0.28f, y2 - 0.28f, top, 0.07f, accent, alpha, cos, sin);
                        dot(x2 - 0.28f, y2 - 0.28f, top, 0.07f, accent, alpha, cos, sin);
                        slab(x1 + 0.28f, my - 0.06f, x2 - 0.28f, my + 0.06f, 0.03f, top, top + 0.2f, accentTeam, alpha, cos, sin);
                    }
                }
            }

            // 中央能量核心: 队伍色脉冲 + 旋转弧 (接入转速后转得更快)
            for(TurretDesign.Placed p : design.placed){
                if(!p.part.isRoot) continue;
                float mx = p.x + 0.5f, my = p.y + 0.5f, top = 4.9f;
                float pulse = 0.85f + Mathf.absin(Time.time, 9f, 0.15f);
                dot(mx, my, top, 0.44f, Tmp.c3.set(0.1f, 0.11f, 0.14f, 1f), reveal, cos, sin);
                ring(mx, my, top + 0.1f, 0.42f, 0.08f, accentTeam, reveal, cos, sin);
                Draw.blend(Blending.additive);
                dot(mx, my, top + 0.2f, 0.55f * pulse, accentTeam, 0.25f * reveal, cos, sin);
                Draw.blend();
                dot(mx, my, top + 0.4f, 0.23f * pulse, accentTeam, reveal, cos, sin);
                dot(mx, my, top + 0.5f, 0.11f * pulse, Color.white, reveal, cos, sin);
                project(mx, my, top + 0.5f, cos, sin);
                float spin = aniTime * (1.5f + torqueBoost() * 6f);
                Draw.color(Color.white, 0.8f * reveal);
                Lines.stroke(cell * 0.07f);
                Lines.arc(wx, wy, cell * 0.33f, 0.18f, spin);
                Lines.arc(wx, wy, cell * 0.33f, 0.18f, spin + 180f);
                Drawf.light(wx, wy, 26f, accentTeam, 0.45f * reveal);
            }
        }

        private void drawBarrel(int i, TurretDesign.Barrel b, float h, float reveal, float cos, float sin){
            if(b.blocked) return;
            float cell = cellSize();
            float rec = barrelRecoil[i] * 0.34f;
            float len = barrelLength(b.kind) / cell;
            float front = b.y + b.h - 0.2f;
            int tubes = b.kind == TurretDesign.CHAIN ? 2 : 1;
            float radius = b.kind == TurretDesign.CANNON ? 0.25f : b.kind == TurretDesign.GRENADE ? 0.34f : b.kind == TurretDesign.CHAIN ? 0.11f : 0.17f;
            Color accent = accentOf(b.kind == TurretDesign.GUN ? "gbreach" : b.kind == TurretDesign.GRENADE ? "grbreach" : b.kind == TurretDesign.CANNON ? "cbreach" : "clbreach");
            for(int t = 0; t < tubes; t++){
                float cx = b.x + b.w * 0.5f + (tubes == 2 ? (t == 0 ? -0.21f : 0.21f) : 0f);
                float y0 = front - rec, y1 = front + len - rec;
                // 圆柱炮管: 描边 / 暗面 / 中间调 / 高光
                slab(cx - radius - 0.07f, y0, cx + radius + 0.07f, y1 + 0.07f, 0.05f, h - 1.6f, h - 0.6f, Tmp.c3.set(0.07f, 0.08f, 0.1f, 1f), reveal, cos, sin);
                slab(cx - radius, y0, cx + radius, y1, 0.04f, h - 0.6f, h, Tmp.c3.set(0.36f, 0.39f, 0.47f, 1f), reveal, cos, sin);
                slab(cx - radius * 0.6f, y0, cx + radius * 0.45f, y1, 0.03f, h, h + 0.3f, Tmp.c3.set(0.55f, 0.59f, 0.69f, 1f), reveal, cos, sin);
                slab(cx - radius * 0.35f, y0, cx - radius * 0.05f, y1, 0.02f, h + 0.3f, h + 0.45f, Tmp.c3.set(0.82f, 0.85f, 0.93f, 1f), reveal, cos, sin);
                // 护套与能量环
                slab(cx - radius * 1.3f, y0 + 0.2f, cx + radius * 1.3f, y0 + len * 0.42f, 0.07f, h - 0.4f, h + 0.6f, Tmp.c3.set(0.30f, 0.33f, 0.41f, 1f), reveal, cos, sin);
                slab(cx - radius * 1.34f, y0 + len * 0.62f, cx + radius * 1.34f, y0 + len * 0.62f + 0.11f, 0.02f, h, h + 0.65f, accent, reveal, cos, sin);
                // 炮口制退器
                slab(cx - radius * 1.4f, y1 - 0.26f, cx + radius * 1.4f, y1 + 0.02f, 0.08f, h - 0.6f, h + 0.75f, Tmp.c3.set(0.24f, 0.26f, 0.33f, 1f), reveal, cos, sin);
                dot(cx, y1, h + 0.75f, radius * 0.5f, accent, reveal * (0.65f + 0.35f * barrelRecoil[i]), cos, sin);
                if(barrelRecoil[i] > 0.4f){
                    project(cx, y1 + 0.25f, h, cos, sin);
                    Drawf.light(wx, wy, 26f * barrelRecoil[i], b.incendiary ? Pal.lightFlame : accent, 0.7f);
                }
            }
            if(heat > 0.01f){
                project(b.x + b.w * 0.5f, front + len * 0.7f, h + 1f, cos, sin);
                Draw.blend(Blending.additive);
                Draw.color(heatColor, heat * 0.35f * reveal);
                Fill.circle(wx, wy, cell * 0.22f);
                Draw.blend();
            }
        }

        /** 扭矩端口标记: 贴在需要接转速的那一面, 通电时点亮 */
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
    }

    /** 绘制排序缓冲 (仅渲染线程使用) */
    static final Seq<TurretDesign.Placed> sortBuffer = new Seq<>();

    // ===== 编辑器辅助: 预设与实时分析 =====

    /** 生成预设蓝图; 返回配置字符串 */
    public String preset(int which){
        IntSeq bp = new IntSeq();
        bp.setSize(gridW * gridH);
        int cx = gridW / 2, cy = gridH / 2;
        put(bp, "gbase", cx, cy);
        switch(which){
            case 0 -> { // 单管机炮
                put(bp, "gbreach", cx, cy + 1);
                put(bp, "apacker", cx - 1, cy + 1);
            }
            case 1 -> { // 双联重炮
                put(bp, "rgbase", cx - 1, cy - 1);
                put(bp, "cbreach", cx - 1, cy);
                put(bp, "cbreach", cx + 1, cy);
                put(bp, "rad", cx, cy + 1);
            }
            case 2 -> { // 燃烧榴弹
                put(bp, "grbreach", cx, cy + 1);
                put(bp, "firemod", cx - 1, cy + 1);
                put(bp, "rfinder", cx + 1, cy);
            }
            case 4 -> { // 三联要塞
                put(bp, "rgbase", cx - 1, cy - 1);
                put(bp, "cbreach", cx - 1, cy);
                put(bp, "cbreach", cx + 1, cy);
                put(bp, "gbreach", cx, cy + 1);
                put(bp, "apacker", cx, cy - 2);
                put(bp, "rfinder", cx - 2, cy);
                put(bp, "rad", cx + 2, cy);
            }
            default -> { // 追踪速射
                put(bp, "rgbase", cx - 1, cy - 1);
                put(bp, "clbreach", cx - 1, cy);
                put(bp, "clbreach", cx + 1, cy);
                put(bp, "homingmod", cx, cy + 1);
            }
        }
        IntPacker packer = IntPacker.packArray(bp);
        return packer.toStringPack();
    }

    private void put(IntSeq bp, String icon, int gx, int gy){
        int id = parts.indexOf(p -> p.icon.equals(icon));
        if(id >= 0 && gx >= 0 && gy >= 0 && gx < gridW && gy < gridH) bp.set(gx * gridH + gy, id + 1);
    }

    static String report(TurretDesign d){
        StringBuilder s = new StringBuilder();
        s.append("[accent]").append(PartInfo.text("modular.report", "设计分析")).append("[]\n");
        s.append(PartInfo.text("modular.barrels", "炮管")).append(": ").append(d.barrels.size - d.blockedCount).append('\n');
        s.append("DPS: ").append(Mathf.round(d.dps())).append('\n');
        s.append(PartInfo.text("modular.range", "射程加成")).append(": +").append(d.rangeInc / 8).append('\n');
        s.append(PartInfo.text("modular.load", "载重")).append(": ").append(d.weight > d.capacity ? "[scarlet]" : "[lime]")
            .append((int)d.weight).append('/').append((int)d.capacity).append("[]\n");
        s.append(PartInfo.text("modular.rate", "射速倍率")).append(": x").append(Strings.fixed(d.rateMultiplier(), 2));
        if(!d.hasRoot || d.barrels.isEmpty()) s.append("\n[scarlet]").append(PartInfo.text("modular.warn.nobreach", "需要至少一个炮闩")).append("[]");
        if(d.blockedCount > 0) s.append("\n[scarlet]").append(PartInfo.text("modular.warn.blocked", "炮口被遮挡")).append(": ").append(d.blockedCount).append("[]");
        if(d.disconnected > 0) s.append("\n[scarlet]").append(PartInfo.text("modular.warn.disconnected", "未连接零件")).append(": ").append(d.disconnected).append("[]");
        if(d.loadPenalty < 1f) s.append("\n[orange]").append(PartInfo.text("modular.warn.overload", "超载: 加装底座")).append("[]");
        return s.toString();
    }
}
