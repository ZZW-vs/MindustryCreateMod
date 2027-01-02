package zzw.content.blocks;

import arc.struct.Seq;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Liquids;
import mindustry.content.UnitTypes;
import mindustry.entities.bullet.ContinuousLaserBulletType;
import mindustry.entities.bullet.LaserBoltBulletType;
import mindustry.entities.bullet.LaserBulletType;
import mindustry.entities.bullet.LightningBulletType;
import mindustry.gen.Sounds;
import mindustry.game.EventType;
import mindustry.type.Category;
import mindustry.type.ItemStack;
import mindustry.type.UnitType;
import mindustry.world.Block;
import mindustry.world.blocks.units.UnitFactory;
import mindustry.world.meta.BuildVisibility;
import mindustry.world.blocks.defense.Wall;
import mindustry.world.blocks.environment.Floor;
import mindustry.world.blocks.environment.OverlayFloor;
import mindustry.world.blocks.environment.StaticWall;
import mindustry.world.meta.Stat;
import zzw.content.Z_Items;
import zzw.content.blocks.units.MechPad;
import zzw.content.blocks.units.ModularConstructor;
import zzw.content.blocks.units.ModularConstructorPart;
import zzw.content.blocks.units.TerraCore;
import zzw.content.blocks.units.SelectableReconstructor;
import zzw.content.blocks.units.UnitSpawner;
import zzw.content.exp.EField;
import zzw.content.exp.UnityFx;
import zzw.content.mechanics.torque.graphs.GraphHeat;
import zzw.content.units.Z_KoruhUnits;
import zzw.content.units.Z_MonolithUnits;
import zzw.content.units.Z_ScarUnits;
import zzw.content.units.Z_Units;

import arc.Events;
import arc.graphics.g2d.Draw;

/**
 * 自定义方块注册 - 铜/铁方块、南瓜、3D展示台、各类墙体与地板
 * 
 * 主要功能:
 * 1. 基础方块: 铜/铁方块、南瓜等装饰性方块
 * 2. 3D展示系统: 支持.obj和.pmx模型展示的专用方块
 * 3. PU_V8移植: 完整的墙体系统，包括：
 *    - LimitWall / LevelLimitWall: 限制最大伤害的墙体（限伤/闪烁免伤特效）
 *    - ExpLimitWall: 经验等级 + 减伤墙体
 *    - ShieldWall: 带护盾的强化墙体
 *    - PowerWall: 吸收能量弹转化为电力的单极子墙
 *    - HeatWall: 接入热量网络、高温灼烧周围的铜镍合金墙
 *    - LightWall: 允许光穿透并衰减的玻璃墙
 *    - StaticWall: 环境装饰墙体
 * 4. 地板系统: 包括发光地板、覆盖层地板等
 * 
 * 技术特点:
 * - 使用Builder模式简化方块创建
 * - 支持方块合并机制（小块→大块）
 * - 集成经验系统（LevelLimitWall）
 * - 3D模型渲染支持（WavefrontObject/PMXLoader）
 * 
 * 加载顺序:
 * 1. 3D展示方块（确保模型加载器可用）
 * 2. 防御性方块（墙体）
 * 3. 装饰性方块
 * 4. PU_V8移植内容
 * 5. 事件监听器注册
 */
public class Z_Blocks {
    // 铜方块
    public static Block Copper_Block, Large_Copper_Block;
    // 铁方块
    public static Block Iron_Block, Large_Iron_Block;
    // 其他方块
    public static Block Pumpkin, Carved_Pumpkin;
    // ===== 3D 模型展示方块 =====
    public static Block flywheelDisplay;
    public static Block wavefrontDisplay;
    public static Block mmdDisplay;
    // ===== 2D图片展示方块 =====  (废弃)
    public static Block imageDisplay;

    // ===== PU_V8 移植: 墙体 =====
    // dark-wall (umbrium 暗色墙)
    public static Wall darkWall, darkWallLarge;
    // ustone-wall (石头墙, LimitWall maxDamage)
    public static Wall stoneWall;
    // dense-wall (致密合金墙, LimitWall maxDamage)
    public static Wall denseWall;
    // steel-wall (钢墙, LevelLimitWall 经验等级墙)
    public static Wall steelWall, steelWallLarge;
    // dirium-wall (迪里姆合金墙, LevelLimitWall 经验等级墙)
    public static Wall diriumWall, diriumWallLarge;
    // shielded-wall (护盾墙, ShieldWall 护盾+经验)
    public static Wall shieldedWall, shieldedWallLarge;
    // metaglass-wall (玻璃墙)
    public static Wall metaglassWall, metaglassWallLarge;
    // electrophobic-wall (单极子墙)
    public static Wall electrophobicWall, electrophobicWallLarge;
    // cupronickel-wall (铜镍合金墙, HeatWall 接入热量网络)
    public static Block cupronickelWall, cupronickelWallLarge;
    // sharpslate-wall (锐板岩墙, StaticWall 环境墙)
    public static Block sharpslateWall, infusedSharpslateWall;

    // ===== PU_V8 移植: 单位传送器 (TeleUnit) =====
    public static Block teleunit;

    // ===== PU_V8 移植: 单位工厂 (MechPad) =====
    public static MechPad bufferPad, omegaPad, cachePad;

    // ===== 沙盒工具: 单位生成器 (参考 unitspawner-mod 的 Java 重写版) =====
    public static UnitSpawner unitSpawner;

    // ===== PU132 移植: 模块化构造器 (ModularConstructor) =====
    public static ModularConstructor advanceConstructor;
    public static ModularConstructorPart advanceConstructorModule;

    // ===== PU132 移植: 大地核心 (TerraCore, 世界单位召唤方块) =====
    public static TerraCore terraCore;

    // ===== PU132 移植: 强化器 (Reinforcer/supercharger, 为单位施加永久装甲化) =====
    public static zzw.content.blocks.effect.Reinforcer superCharger;

    // ===== PU132 移植: 递归重构器 (SelectableReconstructor, T6/T7 合用升级工厂) =====
    public static SelectableReconstructor recursiveReconstructor;

    // ===== PU132 移植: 灵魂系工厂 (Monolith 阵营) =====
    /** 灵魂灌注器: 从灵魂地板萃取灵魂, 输送给链接的灵魂持有建筑 */
    public static zzw.content.blocks.production.SoulInfuser soulInfuser;
    /** 碎屑提取器: 从灵魂地板提取远古碎屑 (需灵魂驱动) */
    public static zzw.content.blocks.production.SoulFloorExtractor debrisExtractor;
    /** 巨石合金锻造厂: 远古碎屑+巨石 → 巨石合金 (需灵魂驱动) */
    public static zzw.content.blocks.production.SoulGenericCrafter monolithAlloyForge;
    /** 偏转光环: 只拨偏敌方实体子弹的电子战装置 (不吸收伤害、不破碎) */
    public static zzw.content.blocks.defense.DeflectorAura deflectorAura;

    // ===== PU_V8 移植: 地板 =====
    public static Floor electroTile;
    public static Floor sharpslate, infusedSharpslate, archaicSharpslate;
    public static OverlayFloor archaicEnergy;
    public static Floor concreteBlank, concreteFill, concreteNumber, concreteStripe, concrete;
    public static Floor stoneFullTiles, stoneFull, stoneHalf, stoneTiles;


    public static void load() {
        // ★ PU 原版: 钻头钻"石头地板/岩坑地板"可获得"石头"物品
        //   (参考 PU_V8 KoruhBlocks.load() 开头: Blocks.stone/craters.itemDrop = UnityItems.stone)
        //   playerUnmineable=true 与原版一致: 禁止玩家手动挖, 只允许钻头开采。
        Blocks.stone.itemDrop = Z_Items.stone;
        Blocks.stone.playerUnmineable = true;
        Blocks.craters.itemDrop = Z_Items.stone;
        Blocks.craters.playerUnmineable = true;

        // ★ 3D展示方块最先创建, 避免前面方法异常导致无法注册
        create3DDisplayBlocks();
        createDefenseBlocks();
        createDecorativeBlocks();
        createPUFloors();
        createPUWalls();
        createTeleUnit();
        createMechPads();
        createUnitSpawner();
        createModularConstructors();
        createTerraCore();
        createReinforcer();
        createSoulFactories();
        createMonolithDefense();
        createRecursiveReconstructor();
        registerEventListeners();
    }

    private static Wall wall(String name, ItemStack[] requirements, int size_, int health_) {
        return new Wall(name) {{
            requirements(Category.defense, requirements);
            size = size_;
            health = health_;
        }};
    }

    private static void createDefenseBlocks() {
        Copper_Block = wall("copper_block",
                ItemStack.with(Z_Items.Copper_Sheet, 4, Items.copper, 3), 1, 380);
        Large_Copper_Block = wall("large_copper_block",
                ItemStack.with(Z_Items.Copper_Sheet, 16, Items.copper, 12), 2, 1520);

        Iron_Block = wall("iron_block",
                ItemStack.with(Z_Items.Iron_Sheet, 4, Items.copper, 3), 1, 400);
        Large_Iron_Block = wall("large_iron_block",
                ItemStack.with(Z_Items.Iron_Sheet, 16, Z_Items.Iron, 12), 2, 1600);
    }

    private static Block decorative(String name, ItemStack[] requirements, int health_) {
        return new Block(name) {{
            requirements(Category.effect, requirements);
            size = 1;
            health = health_;
            destructible = true;
            allowDiagonal = true;
            solid = true;
        }};
    }

    private static void createDecorativeBlocks() {
        Pumpkin = decorative("pumpkin",
                ItemStack.with(Z_Items.Copper_Sheet, 4, Items.copper, 3), 380);
        Carved_Pumpkin = decorative("carved_pumpkin",
                ItemStack.with(Z_Items.Copper_Sheet, 4, Items.copper, 3), 350);
    }

    // ===== 3D 模型展示方块 (伪3D, 使用 WavefrontObject 渲染 .obj 文件) =====
    private static void create3DDisplayBlocks() {
        // 万能模型展示台: 3x3 尺寸, 支持4种内置模型切换
        // flywheelDisplay 和 wavefrontDisplay 保留作为兼容, 但实际使用 universalDisplay
        flywheelDisplay = new ObjDisplayBlock("universal-display") {{
            requirements(Category.effect, ItemStack.with(Items.copper, 50, Items.lead, 30, Items.silicon, 20), true);
            health = 800;
            buildVisibility = BuildVisibility.shown;
        }};
        
        // 为了保持兼容性, 给旧名字起别名 (在Mindustry中通过ContentLoader处理)
        // 实际上我们只注册一个 "universal-display"
        wavefrontDisplay = flywheelDisplay;

        mmdDisplay = new zzw.content.blocks.display.MmdDisplayBlock("mmd-display");
        imageDisplay = new zzw.content.blocks.display.ImageDisplayBlock("image-display");

    }

    // ===== PU_V8 移植: 墙体 (简化版, 用 vanilla Wall 或 LimitWall) =====
    private static void createPUWalls() {
        // dark-wall: 暗色墙 (umbrium, 简化为 vanilla Wall, 移除光照交互)
        darkWall = new Wall("dark-wall") {{
            requirements(Category.defense, ItemStack.with(Z_Items.umbrium, 6));
            health = 120 * 4;
        }};
        darkWallLarge = new Wall("dark-wall-large") {{
            requirements(Category.defense, ItemStack.with(Z_Items.umbrium, 24));
            health = 120 * 4 * 4;
            size = 2;
        }};

        // ustone-wall: 石头墙 (LimitWall maxDamage=40)
        stoneWall = new LimitWall("ustone-wall") {{
            requirements(Category.defense, ItemStack.with(Z_Items.stone, 6));
            maxDamage = 40f;
            health = 220;
        }};

        // dense-wall: 致密合金墙 (LimitWall maxDamage=32)
        denseWall = new LimitWall("dense-wall") {{
            requirements(Category.defense, ItemStack.with(Z_Items.denseAlloy, 6));
            maxDamage = 32f;
            health = 660;
        }};

        // steel-wall: 钢墙 (LevelLimitWall 经验等级墙)
        // PU_V8: maxLevel=6, expFields=[ERational(maxDamage 48→24, axis=-3)]
        steelWall = new LevelLimitWall("steel-wall") {{
            requirements(Category.defense, ItemStack.with(Z_Items.steel, 6));
            maxDamage = 24f;
            health = 1210;
            maxLevel = 6;
            expFields = new EField[]{
                new EField.ERational(v -> maxDamage = v, 48f, 24f, -3f, Stat.abilities, v -> arc.Core.bundle.format("stat.unity.maxdamage", v)).formatAll(false)
            };
        }};
        steelWallLarge = new LevelLimitWall("steel-wall-large") {{
            requirements(Category.defense, ItemStack.with(Z_Items.steel, 24));
            maxDamage = 48f;
            health = 4840;
            size = 2;
            maxLevel = 12;
            expFields = new EField[]{
                new EField.ERational(v -> maxDamage = v, 72f, 24f, -3f, Stat.abilities, v -> arc.Core.bundle.format("stat.unity.maxdamage", v)).formatAll(false)
            };
        }};

        // dirium-wall: 迪里姆合金墙 (LevelLimitWall 经验等级墙)
        // PU_V8: maxLevel=6, blinkFrame=30, expFields=[ERational(maxDamage 152→50, axis=-3), ELinearCap(blinkFrame 10→10, cap=2)]
        diriumWall = new LevelLimitWall("dirium-wall") {{
            requirements(Category.defense, ItemStack.with(Z_Items.dirium, 6));
            maxDamage = 76f;
            blinkFrame = 30f;
            health = 1360;
            updateEffect = UnityFx.sparkle;
            maxLevel = 6;
            expFields = new EField[]{
                new EField.ERational(v -> maxDamage = v, 152f, 50f, -3f, Stat.abilities, v -> arc.Core.bundle.format("stat.unity.maxdamage", v)).formatAll(false),
                new EField.ELinearCap(v -> blinkFrame = v, 10f, 10f, 2, Stat.abilities, v -> arc.Core.bundle.format("stat.unity.blinkframe", v)).formatAll(false)
            };
        }};
        diriumWallLarge = new LevelLimitWall("dirium-wall-large") {{
            requirements(Category.defense, ItemStack.with(Z_Items.dirium, 24));
            maxDamage = 152f;
            blinkFrame = 30f;
            health = 5440;
            size = 2;
            updateEffect = UnityFx.sparkle;
            maxLevel = 12;
            expFields = new EField[]{
                new EField.ERational(v -> maxDamage = v, 304f, 50f, -2f, Stat.abilities, v -> arc.Core.bundle.format("stat.unity.maxdamage", v)).formatAll(false),
                new EField.ELinearCap(v -> blinkFrame = v, 10f, 5f, 4, Stat.abilities, v -> arc.Core.bundle.format("stat.unity.blinkframe", v)).formatAll(false)
            };
        }};

        // shielded-wall: 护盾墙 (ShieldWall 护盾+经验等级)
        // PU_V8 shieldWall: maxLevel=10, shieldHealth=500, expFields=[ERational(maxDamage 100→25), ELinear(repair 50→10), ELinear(shieldHealth 500→25)]
        // 贴图: shielded-wall.png + shielded-wall-top.png (PU132/PU_V8 原版)
        shieldedWall = new ShieldWall("shielded-wall") {{
            requirements(Category.defense, ItemStack.with(Z_Items.dirium, 8, Z_Items.steel, 6, Items.silicon, 4));
            health = 750;
            shieldHealth = 500;
            maxDamage = 50f;
            maxLevel = 10;
            expFields = new EField[]{
                new EField.ERational(v -> maxDamage = v, 100f, 25f, -3f, Stat.abilities, v -> arc.Core.bundle.format("stat.unity.maxdamage", v)).formatAll(false),
                new EField.ELinear(v -> repair = v, 50f, 10f, Stat.repairSpeed, v -> arc.Core.bundle.format("stat.unity.repairspeed", v)).formatAll(false),
                new EField.ELinear(v -> shieldHealth = v, 500, 25, Stat.shieldHealth)
            };
        }};
        shieldedWallLarge = new ShieldWall("shielded-wall-large") {{
            requirements(Category.defense, ItemStack.with(Z_Items.dirium, 32, Z_Items.steel, 24, Items.silicon, 16));
            health = 2000;
            maxDamage = 100f;
            shieldHealth = 2000;
            size = 2;
            maxLevel = 20;
            expFields = new EField[]{
                new EField.ERational(v -> maxDamage = v, 200f, 50f, -3f, Stat.abilities, v -> arc.Core.bundle.format("stat.unity.maxdamage", v)).formatAll(false),
                new EField.ELinear(v -> repair = v, 200f, 20f, Stat.repairSpeed, v -> arc.Core.bundle.format("stat.unity.repairspeed", v)).formatAll(false),
                new EField.ELinear(v -> shieldHealth = v, 2000, 50, Stat.shieldHealth)
            };
        }};

        // metaglass-wall: 玻璃墙 (LightWall, 光可穿透并按 suppression 衰减)
        metaglassWall = new LightWall("metaglass-wall") {{
            requirements(Category.defense, ItemStack.with(Items.lead, 6, Items.metaglass, 6));
            health = 470;
        }};
        metaglassWallLarge = new LightWall("metaglass-wall-large") {{
            requirements(Category.defense, ItemStack.with(Items.lead, 24, Items.metaglass, 24));
            health = 1880;
            size = 2;
        }};

        // electrophobic-wall: 单极子墙 (PowerWall, 吸收能量弹转化为电力, 过载扣血)
        electrophobicWall = new PowerWall("electrophobic-wall") {{
            requirements(Category.defense, ItemStack.with(Z_Items.monolite, 4, Items.silicon, 2));
            health = 600;

            energyMultiplier.put(LightningBulletType.class, 15f);
            energyMultiplier.put(LaserBulletType.class, 9f);
            energyMultiplier.put(ContinuousLaserBulletType.class, 12f);
            energyMultiplier.put(LaserBoltBulletType.class, 9f);
        }};
        electrophobicWallLarge = new PowerWall("electrophobic-wall-large") {{
            requirements(Category.defense, ItemStack.with(Z_Items.monolite, 16, Items.silicon, 8));
            health = 2400;
            size = 2;
            powerProduction = 4f;
            damageThreshold = 300f;

            energyMultiplier.put(LightningBulletType.class, 15f);
            energyMultiplier.put(LaserBulletType.class, 9f);
            energyMultiplier.put(ContinuousLaserBulletType.class, 12f);
            energyMultiplier.put(LaserBoltBulletType.class, 9f);
        }};

        // cupronickel-wall: 铜镍合金墙 (HeatWall, 接入热量网络, 高温灼烧周围)
        cupronickelWall = new HeatWall("cupronickel-wall") {{
            requirements(Category.defense, ItemStack.with(Z_Items.cupronickel, 8, Z_Items.nickel, 5));
            health = 500;
            // 温度限伤: 常温 100, 高于常温每 +100℃ 上限 -5, 低于常温每 -50℃ 上限 +5
            damageLimitBase = 100f;
            addGraph(new GraphHeat(50f, 0.5f, 0.03f).setAccept(1, 1, 1, 1));
        }};
        cupronickelWallLarge = new HeatWall("cupronickel-wall-large") {{
            requirements(Category.defense, ItemStack.with(Z_Items.cupronickel, 36, Z_Items.nickel, 20));
            size = 2;
            health = 2000;
            // 温度限伤 (同 cupronickel-wall)
            damageLimitBase = 100f;
            minStatusRadius = 8f;
            statusRadiusMul = 40f;
            minStatusDuration = 5f;
            statusDurationMul = 120f;
            statusTime = 120f;
            maxDamage = 40f;
            addGraph(new GraphHeat(200f, 0.5f, 0.09f).setAccept(1, 1, 1, 1, 1, 1, 1, 1));
        }};

        // sharpslate-wall: 锐板岩墙 (StaticWall 环境墙, vanilla)
        sharpslateWall = new StaticWall("sharpslate-wall") {{
            variants = 2;
            sharpslate.asFloor().wall = this;
        }};
        infusedSharpslateWall = new StaticWall("infused-sharpslate-wall") {{
            variants = 2;
            infusedSharpslate.asFloor().wall = this;
            archaicSharpslate.asFloor().wall = this;
        }};
    }

    // ===== PU_V8 移植: 单位传送器 (PU132 UnityBlocks L1787-1793 完整还原) =====
    private static void createTeleUnit() {
        teleunit = new TeleUnit("teleunit") {{
            requirements(Category.units, ItemStack.with(Items.lead, 180, Items.titanium, 80, Items.silicon, 90, Items.phaseFabric, 64, Z_Items.dirium, 48));
            size = 3;
            ambientSound = Sounds.loopTech;  // v155.4: techloop -> loopTech
            ambientSoundVolume = 0.02f;
            consumePower(3f);
        }};
    }

    // ===== PU_V8 移植: 单位工厂 (PU132 UnityBlocks L1729-1764 完整还原) =====
    private static void createMechPads() {
        bufferPad = new MechPad("buffer-pad") {{
            requirements(Category.units, ItemStack.with(Z_Items.stone, 120, Items.copper, 170, Items.lead, 150, Items.titanium, 150, Items.silicon, 180));
            size = 2;
            craftTime = 100;
            consumePower(0.7f);
            unitType = Z_KoruhUnits.buffer;
        }};

        omegaPad = new MechPad("omega-pad") {{
            requirements(Category.units, ItemStack.with(Z_Items.stone, 220, Items.lead, 200, Items.silicon, 230, Items.thorium, 260, Items.surgeAlloy, 100));
            size = 3;
            craftTime = 300f;
            consumePower(1.2f);
            unitType = Z_KoruhUnits.omega;
        }};

        cachePad = new MechPad("cache-pad") {{
            requirements(Category.units, ItemStack.with(Z_Items.stone, 150, Items.lead, 160, Items.silicon, 100, Items.titanium, 60, Items.plastanium, 120, Items.phaseFabric, 60));
            size = 2;
            craftTime = 130f;
            consumePower(0.8f);
            unitType = Z_KoruhUnits.cache;
        }};
    }

    // ===== 沙盒工具: 单位生成器 =====
    // 参考 unitspawner-mod: 1x1、非实体、逻辑类目、仅沙盒可见 (无建造成本)
    private static void createUnitSpawner() {
        unitSpawner = new UnitSpawner("unit-spawner") {{
            // 沙盒工具方块: 血量拉满, 不会被流弹或单位顺手拆掉
            health = 10000000;
            requirements(Category.logic, BuildVisibility.sandboxOnly, ItemStack.with());
        }};
    }

    // ===== PU132 移植: 模块化构造器 (PU132 UnityBlocks L3200-3234 完整还原+适配) =====
    // advance-constructor-module: 6×6 部件, 链式连接到主构造器, 提升等级解锁更高 tier 单位
    // advance-constructor: 13×13 主构造器, 通过模块连接提升 tier, 减少 tier 以上单位的建造时间
    private static void createModularConstructors() {
        // advance-constructor-module: 6×6, 中等材料, 功耗120f (Block 构造器已设), 需低温液体
        // 适配: 加入少量泽尼姆 (现可通过坩埚获得), 不使用原版 3000 的极端用量
        // 适配: consumes.liquid(...) → consumeLiquid(...), consumes.power(...) 已在 Block 构造器中用 consumePower(120f)
        advanceConstructorModule = new ModularConstructorPart("advance-constructor-module") {{
            requirements(Category.units, ItemStack.with(Z_Items.stone, 300, Items.silicon, 200, Items.graphite, 300, Items.thorium, 400, Items.phaseFabric, 50, Items.surgeAlloy, 100, Z_Items.xenium, 10, Z_Items.advanceAlloy, 300));
            size = 6;
            liquidCapacity = 20f;
            consumeLiquid(Liquids.cryofluid, 0.7f);
            hasLiquids = true;
            hasPower = true;
        }};

        // advance-constructor: 13×13, 大量材料, 功耗13f
        // ★ 配方优化:
        //   - 建造需求加入少量泽尼姆 (50), 不再用石头完全替代, 也不使用原版 3000 的极端用量
        //   - 生产计划改为 2 / 3 / 5 / 15 分钟阶梯, 与单位强度对应
        //   - 4 级单位材料从 3 万级下调到 1 万级
        // 适配: consumes.power(13f) → consumePower(13f)
        advanceConstructor = new ModularConstructor("advance-constructor") {{
            requirements(Category.units, ItemStack.with(Z_Items.stone, 2000, Items.silicon, 4000, Items.graphite, 1500, Items.thorium, 2500, Items.phaseFabric, 600, Items.surgeAlloy, 600, Z_Items.xenium, 50, Z_Items.advanceAlloy, 800));
            size = 13;
            // ★ 配方优化: 每级模块加速 1 分钟, 最低 2 分钟建成
            efficiencyPerTier = 60f;
            maxEfficiency = 120f;
            moduleBlock = advanceConstructorModule;

            plans.addAll(
                // 1级: 2分钟建造时间 (★ 原版 T3 单位全部归入等级 1)
                new ModularConstructorPlan(UnitTypes.fortress, 120f, 0,
                    ItemStack.with(Items.copper, 200, Items.lead, 100, Items.silicon, 250, Items.metaglass, 50, Items.graphite, 100)),
                
                new ModularConstructorPlan(UnitTypes.quasar, 120f, 0,
                    ItemStack.with(Items.copper, 200, Items.lead, 100, Items.silicon, 250, Items.metaglass, 50, Items.graphite, 100)),
                
                new ModularConstructorPlan(UnitTypes.spiroct, 120f, 0,
                    ItemStack.with(Items.copper, 200, Items.lead, 100, Items.silicon, 250, Items.metaglass, 50, Items.graphite, 100)),

                new ModularConstructorPlan(UnitTypes.zenith, 120f, 0,
                    ItemStack.with(Items.copper, 180, Items.lead, 80, Items.silicon, 240, Items.metaglass, 60, Items.graphite, 80)),

                new ModularConstructorPlan(UnitTypes.mega, 120f, 0,
                    ItemStack.with(Items.copper, 180, Items.lead, 80, Items.silicon, 240, Items.metaglass, 60, Items.graphite, 80)),


                // 2级: 3分钟建造时间 (项目 T1/T2 单位: 直升机/EMP/巨石/Scar/虫族)
                new ModularConstructorPlan(Z_Units.anthophila, 180f, 1,
                    ItemStack.with(Items.copper, 200, Items.lead, 100, Items.silicon, 200, Items.titanium, 50, Items.metaglass, 40, Items.graphite, 80)),
                
                new ModularConstructorPlan(Z_Units.emission, 180f, 1,
                    ItemStack.with(Items.copper, 200, Items.lead, 100, Items.silicon, 200, Items.titanium, 50, Items.metaglass, 40, Items.graphite, 80)),
                
                new ModularConstructorPlan(Z_MonolithUnits.pilaster, 180f, 1,
                    ItemStack.with(Items.copper, 100, Items.silicon, 280, Items.titanium, 200, Items.metaglass, 80, Items.graphite, 120)),

                new ModularConstructorPlan(Z_ScarUnits.hovos, 180f, 1,
                    ItemStack.with(Items.copper, 100, Items.lead, 80, Items.silicon, 120, Items.graphite, 60, Items.titanium, 40)),

                new ModularConstructorPlan(Z_Units.arcnelidia, 180f, 1,
                    ItemStack.with(Items.copper, 180, Items.lead, 120, Items.silicon, 100, Items.surgeAlloy, 20, Items.titanium, 40)),

                // 3级: 5分钟建造时间 (项目 T2/T3 虫族单位, 铀作为中期门槛)
                new ModularConstructorPlan(Z_Units.toxoswarmer, 300f, 2,
                    ItemStack.with(Items.copper, 350, Items.silicon, 500, Items.metaglass, 110, Z_Items.uranium, 80, Items.plastanium, 80, Items.phaseFabric, 20, Items.thorium, 120)),
                
                new ModularConstructorPlan(Z_Units.catenapede, 300f, 2,
                    ItemStack.with(Items.copper, 400, Items.silicon, 300, Items.metaglass, 50, Z_Items.uranium, 60, Items.plastanium, 50, Items.phaseFabric, 20, Items.thorium, 100)),

                new ModularConstructorPlan(Z_Units.exowalker, 300f, 2,
                    ItemStack.with(Items.copper, 200, Items.silicon, 180, Items.titanium, 150, Items.metaglass, 100, Z_Items.uranium, 50)),

                new ModularConstructorPlan(Z_Units.toxobyte, 300f, 2,
                    ItemStack.with(Items.copper, 300, Items.silicon, 500, Items.metaglass, 100, Z_Items.uranium, 100)),


                // 4级: 15分钟建造时间
                new ModularConstructorPlan(Z_Units.opticaecus, 900f, 3,
                    ItemStack.with(Items.copper, 2500, Items.lead, 1800, Items.silicon, 3500, Items.metaglass, 900, Items.plastanium, 900, Items.surgeAlloy, 700, Items.phaseFabric, 500, Items.graphite, 1200, Items.thorium, 1500, Z_Items.uranium, 250)),

                new ModularConstructorPlan(Z_Units.chronos, 900f, 3,
                    ItemStack.with(Items.copper, 2200, Items.lead, 2000, Items.silicon, 3200, Items.metaglass, 800, Items.plastanium, 800, Items.surgeAlloy, 600, Items.phaseFabric, 450, Items.graphite, 1100, Items.thorium, 1400, Z_Items.uranium, 200)),
                
                new ModularConstructorPlan(Z_Units.enigma, 900f, 3,
                    ItemStack.with(Items.copper, 1800, Items.lead, 1800, Items.silicon, 2600, Items.metaglass, 600, Items.plastanium, 600, Items.surgeAlloy, 400, Items.phaseFabric, 350, Items.graphite, 800, Items.thorium, 1000, Z_Items.uranium, 150)),

                // ★ 2026-12 补齐: 两个原本"只能编辑器刷"的 End / advance 单位
                //   虚空容器 void-vessel (13000 血, 介于 enigma 与 chronos 之间) → 4 级
                new ModularConstructorPlan(Z_Units.voidVessel, 900f, 3,
                    ItemStack.with(Items.copper, 2000, Items.lead, 1900, Items.silicon, 2900, Items.metaglass, 700, Items.plastanium, 700, Items.surgeAlloy, 500, Items.phaseFabric, 400, Items.graphite, 950, Items.thorium, 1200, Z_Items.uranium, 175)),

                //   弧光 deviation (48000 血, T6 advance 飞行) → 4 级 (略低于 opticaecus 的 60000 档);
                //   T7 异象 anomaly 由 recursive-reconstructor 从 deviation 升级
                new ModularConstructorPlan(Z_Units.deviation, 900f, 3,
                    ItemStack.with(Items.copper, 2400, Items.lead, 1700, Items.silicon, 3400, Items.metaglass, 850, Items.plastanium, 850, Items.surgeAlloy, 650, Items.phaseFabric, 480, Items.graphite, 1150, Items.thorium, 1450, Z_Items.uranium, 230)),

                // 扩充配方 (追加在末尾, 保证旧存档的计划序号不变)
                new ModularConstructorPlan(UnitTypes.bryde, 120f, 0,
                    ItemStack.with(Items.copper, 200, Items.lead, 100, Items.silicon, 250, Items.metaglass, 50, Items.graphite, 100)),
                new ModularConstructorPlan(UnitTypes.precept, 120f, 0,
                    ItemStack.with(Items.copper, 200, Items.lead, 100, Items.silicon, 250, Items.metaglass, 50, Items.graphite, 100)),
                new ModularConstructorPlan(UnitTypes.anthicus, 120f, 0,
                    ItemStack.with(Items.copper, 200, Items.lead, 100, Items.silicon, 250, Items.metaglass, 50, Items.graphite, 100)),
                new ModularConstructorPlan(UnitTypes.obviate, 120f, 0,
                    ItemStack.with(Items.copper, 200, Items.lead, 100, Items.silicon, 250, Items.metaglass, 50, Items.graphite, 100)),
                new ModularConstructorPlan(Z_Units.caelifera, 120f, 0,
                    ItemStack.with(Items.copper, 200, Items.lead, 100, Items.silicon, 250, Items.metaglass, 50, Items.graphite, 100)),
                new ModularConstructorPlan(Z_MonolithUnits.pedestal, 120f, 0,
                    ItemStack.with(Items.copper, 200, Items.lead, 100, Items.silicon, 250, Items.metaglass, 50, Items.graphite, 100)),
                new ModularConstructorPlan(UnitTypes.scepter, 180f, 1,
                    ItemStack.with(Items.silicon, 600, Items.titanium, 350, Items.metaglass, 150, Items.graphite, 200, Items.thorium, 120)),
                new ModularConstructorPlan(UnitTypes.vela, 180f, 1,
                    ItemStack.with(Items.silicon, 600, Items.titanium, 350, Items.metaglass, 150, Items.graphite, 200, Items.thorium, 120)),
                new ModularConstructorPlan(UnitTypes.arkyid, 180f, 1,
                    ItemStack.with(Items.silicon, 600, Items.titanium, 350, Items.metaglass, 150, Items.graphite, 200, Items.thorium, 120)),
                new ModularConstructorPlan(UnitTypes.antumbra, 180f, 1,
                    ItemStack.with(Items.silicon, 600, Items.titanium, 350, Items.metaglass, 150, Items.graphite, 200, Items.thorium, 120)),
                new ModularConstructorPlan(UnitTypes.quad, 180f, 1,
                    ItemStack.with(Items.silicon, 600, Items.titanium, 350, Items.metaglass, 150, Items.graphite, 200, Items.thorium, 120)),
                new ModularConstructorPlan(Z_ScarUnits.ryzer, 180f, 1,
                    ItemStack.with(Items.silicon, 600, Items.titanium, 350, Items.metaglass, 150, Items.graphite, 200, Items.thorium, 120)),
                new ModularConstructorPlan(Z_Units.schistocerca, 180f, 1,
                    ItemStack.with(Items.silicon, 600, Items.titanium, 350, Items.metaglass, 150, Items.graphite, 200, Items.thorium, 120)),
                new ModularConstructorPlan(Z_MonolithUnits.pylon, 180f, 1,
                    ItemStack.with(Items.silicon, 600, Items.titanium, 350, Items.metaglass, 150, Items.graphite, 200, Items.thorium, 120)),
                new ModularConstructorPlan(UnitTypes.vanquish, 300f, 2,
                    ItemStack.with(Items.silicon, 1200, Items.titanium, 600, Items.metaglass, 250, Items.plastanium, 250, Items.thorium, 400, Items.surgeAlloy, 80)),
                new ModularConstructorPlan(UnitTypes.tecta, 300f, 2,
                    ItemStack.with(Items.silicon, 1200, Items.titanium, 600, Items.metaglass, 250, Items.plastanium, 250, Items.thorium, 400, Items.surgeAlloy, 80)),
                new ModularConstructorPlan(UnitTypes.disrupt, 300f, 2,
                    ItemStack.with(Items.silicon, 1200, Items.titanium, 600, Items.metaglass, 250, Items.plastanium, 250, Items.thorium, 400, Items.surgeAlloy, 80)),
                new ModularConstructorPlan(UnitTypes.sei, 300f, 2,
                    ItemStack.with(Items.silicon, 1200, Items.titanium, 600, Items.metaglass, 250, Items.plastanium, 250, Items.thorium, 400, Items.surgeAlloy, 80)),
                new ModularConstructorPlan(Z_ScarUnits.zena, 300f, 2,
                    ItemStack.with(Items.silicon, 1200, Items.titanium, 600, Items.metaglass, 250, Items.plastanium, 250, Items.thorium, 400, Items.surgeAlloy, 80)),
                new ModularConstructorPlan(Z_ScarUnits.vortex, 300f, 2,
                    ItemStack.with(Items.silicon, 1200, Items.titanium, 600, Items.metaglass, 250, Items.plastanium, 250, Items.thorium, 400, Items.surgeAlloy, 80)),
                new ModularConstructorPlan(Z_Units.vespula, 300f, 2,
                    ItemStack.with(Items.silicon, 1200, Items.titanium, 600, Items.metaglass, 250, Items.plastanium, 250, Items.thorium, 400, Items.surgeAlloy, 80)),
                new ModularConstructorPlan(Z_MonolithUnits.monument, 300f, 2,
                    ItemStack.with(Items.silicon, 1200, Items.titanium, 600, Items.metaglass, 250, Items.plastanium, 250, Items.thorium, 400, Items.surgeAlloy, 80)),
                new ModularConstructorPlan(UnitTypes.reign, 900f, 3,
                    ItemStack.with(Items.silicon, 3000, Items.lead, 1800, Items.metaglass, 800, Items.plastanium, 800, Items.surgeAlloy, 600, Items.phaseFabric, 450, Items.graphite, 1100, Items.thorium, 1400)),
                new ModularConstructorPlan(UnitTypes.corvus, 900f, 3,
                    ItemStack.with(Items.silicon, 3000, Items.lead, 1800, Items.metaglass, 800, Items.plastanium, 800, Items.surgeAlloy, 600, Items.phaseFabric, 450, Items.graphite, 1100, Items.thorium, 1400)),
                new ModularConstructorPlan(UnitTypes.toxopid, 900f, 3,
                    ItemStack.with(Items.silicon, 3000, Items.lead, 1800, Items.metaglass, 800, Items.plastanium, 800, Items.surgeAlloy, 600, Items.phaseFabric, 450, Items.graphite, 1100, Items.thorium, 1400)),
                new ModularConstructorPlan(UnitTypes.eclipse, 900f, 3,
                    ItemStack.with(Items.silicon, 3000, Items.lead, 1800, Items.metaglass, 800, Items.plastanium, 800, Items.surgeAlloy, 600, Items.phaseFabric, 450, Items.graphite, 1100, Items.thorium, 1400)),
                new ModularConstructorPlan(UnitTypes.oct, 900f, 3,
                    ItemStack.with(Items.silicon, 3000, Items.lead, 1800, Items.metaglass, 800, Items.plastanium, 800, Items.surgeAlloy, 600, Items.phaseFabric, 450, Items.graphite, 1100, Items.thorium, 1400)),
                new ModularConstructorPlan(UnitTypes.omura, 900f, 3,
                    ItemStack.with(Items.silicon, 3000, Items.lead, 1800, Items.metaglass, 800, Items.plastanium, 800, Items.surgeAlloy, 600, Items.phaseFabric, 450, Items.graphite, 1100, Items.thorium, 1400)),
                new ModularConstructorPlan(UnitTypes.conquer, 900f, 3,
                    ItemStack.with(Items.silicon, 3000, Items.lead, 1800, Items.metaglass, 800, Items.plastanium, 800, Items.surgeAlloy, 600, Items.phaseFabric, 450, Items.graphite, 1100, Items.thorium, 1400)),
                new ModularConstructorPlan(UnitTypes.collaris, 900f, 3,
                    ItemStack.with(Items.silicon, 3000, Items.lead, 1800, Items.metaglass, 800, Items.plastanium, 800, Items.surgeAlloy, 600, Items.phaseFabric, 450, Items.graphite, 1100, Items.thorium, 1400))
            );

            consumePower(13f);
        }};
    }

    /**
     * 递归重构器 recursive-reconstructor (PU132 UnityBlocks L332-360, SelectableReconstructor)
     * <p>T6/T7 合用: 配置按钮切换档位, T6 档按 upgrades (T5→T6),
     * T7 档按 otherUpgrades (T6→T7)。
     * <p>★ PU132 原版升级配方已全部补齐: T6 档含 rex→excelsus
     * (Scar T5→T6) 与 monument→colossus (Monolith T5→T6),
     * T7 档含 colossus→bastion (Monolith T6→T7)。</p>
     */
    private static void createRecursiveReconstructor() {
        recursiveReconstructor = new SelectableReconstructor("recursive-reconstructor") {{
            requirements(Category.units, ItemStack.with(Items.graphite, 1600, Items.silicon, 2000, Items.metaglass, 900, Items.thorium, 600, Items.lead, 1200, Items.plastanium, 3600));
            size = 11;
            liquidCapacity = 360f;
            constructTime = 20000f;
            minTier = 6;
            // T5 → T6 (PU132 原版: reign→citadel, toxopid→araneidae, corvus→cygnus,
            //   rex→excelsus, monument→colossus — Scar/Monolith 系列均已移植并写入)
            upgrades.addAll(
                new mindustry.type.UnitType[]{Z_Units.lepidoptera, Z_Units.mantodea},

                new mindustry.type.UnitType[]{Z_MonolithUnits.monument, Z_MonolithUnits.colossus},

                new mindustry.type.UnitType[]{mindustry.content.UnitTypes.reign, Z_Units.citadel},

                new mindustry.type.UnitType[]{mindustry.content.UnitTypes.omura, Z_Units.fin},

                new mindustry.type.UnitType[]{mindustry.content.UnitTypes.toxopid, Z_Units.araneidae},

                new mindustry.type.UnitType[]{mindustry.content.UnitTypes.corvus, Z_Units.cygnus},

                new mindustry.type.UnitType[]{mindustry.content.UnitTypes.eclipse, Z_Units.mantle},

                new mindustry.type.UnitType[]{mindustry.content.UnitTypes.oct, Z_Units.sedec},

                // ★ Scar 系列 T5 → T6: rex 升华为 excelsus
                new mindustry.type.UnitType[]{Z_ScarUnits.rex, Z_ScarUnits.excelsus}
            );
            // T6 → T7 (PU132 原版: citadel→empire, araneidae→theraphosidae, colossus→bastion —
            //   已移植的 T6→T7 全部写入)
            otherUpgrades.addAll(
                new mindustry.type.UnitType[]{Z_MonolithUnits.colossus, Z_MonolithUnits.bastion},

                new mindustry.type.UnitType[]{Z_Units.citadel, Z_Units.empire},

                new mindustry.type.UnitType[]{Z_Units.araneidae, Z_Units.theraphosidae},

                new mindustry.type.UnitType[]{Z_Units.cygnus, Z_Units.sagittarius},

                new mindustry.type.UnitType[]{Z_Units.mantle, Z_Units.aphelion},

                new mindustry.type.UnitType[]{Z_Units.sedec, Z_Units.trigintaduo},

                new mindustry.type.UnitType[]{Z_Units.fin, Z_Units.blue}
            );
            // ★ 2026-12 补齐: advance 飞行线 T6→T7 (deviation 由 advance-constructor 4 级生产)
            otherUpgrades.add(new mindustry.type.UnitType[]{Z_Units.deviation, Z_Units.anomaly});
            consumePower(5f);
            consume(new mindustry.world.consumers.ConsumeItems(ItemStack.with(Items.silicon, 1200, Items.metaglass, 800, Items.thorium, 700, Items.surgeAlloy, 400, Items.plastanium, 600, Items.phaseFabric, 350)));
            consumeLiquid(mindustry.content.Liquids.cryofluid, 7f);
        }};
    }

    /**
     * 巨石系防御: 偏转光环 (PU132 Monolith deflector-aura)。
     *
     * <p>与护盾类拉开定位差异: 不吸收伤害、不破碎、不参与经验升级,
     * 只周期性把范围内的敌方实体子弹切向拨偏并降速。</p>
     */
    private static void createMonolithDefense() {
        deflectorAura = new zzw.content.blocks.defense.DeflectorAura("deflector-aura"){{
            requirements(Category.effect, ItemStack.with(
                Items.silicon, 120,
                Items.titanium, 90,
                Z_Items.steel, 60,
                Z_Items.dirium, 12
            ));
            size = 4;
            health = 1100;
            armor = 4f;
            // 光环半径 5.25 格: 比护盾发生器大, 但明显小于偏折发生器
            auraRadius = 168f;
            // 每脉冲 35%, 默认 12 脉冲/秒; 一颗子弹穿过光环通常被命中 2~3 次
            deflectChance = 0.35f;
            deflectAngle = 38f;
            speedMultiplier = 0.86f;
            maxPerPulse = 8;
            pulseTime = 5f;
        }};
    }

    /**
     * 灵魂系工厂 (PU132 UnityBlocks L2243-2409, Monolith 阵营灵魂机制)
     * <p>灵魂地板 (灌注锐板岩/远古锐板岩/远古能量) 提供萃取效率; 灵魂灌注器
     * 萃取灵魂并输送给链接建筑; 碎屑提取器/巨石合金锻造厂持有灵魂后提速。</p>
     */
    private static void createSoulFactories() {
        // ===== 灵魂灌注器 soul-infuser (PU132 L2292-2362) =====
        final float[] scales = {1f, 0.9f, 0.7f};
        final arc.graphics.Color[] colors = {
            zzw.content.graphics.UnityPal.monolithDark,
            zzw.content.graphics.UnityPal.monolith,
            zzw.content.graphics.UnityPal.monolithLight
        };

        soulInfuser = new zzw.content.blocks.production.SoulInfuser("soul-infuser") {{
            requirements(Category.crafting, ItemStack.with(Z_Items.monolite, 200, Items.titanium, 250, Items.silicon, 420));
            // 灵魂地板萃取效率 (PU132 原版 setup)
            setup(
                infusedSharpslate, 0.6f,
                archaicSharpslate, 1f,
                archaicEnergy, 1.4f
            );

            size = 3;
            craftTime = 60f;
            // ★ 配方: 灵岩作为灵魂载体, 每次灌注消耗 1 灵岩 (与方块描述一致)
            itemCapacity = 10;
            consumeItem(Z_Items.monolite, 1);
            updateEffect = mindustry.content.Fx.smeltsmoke;
            craftEffect = mindustry.content.Fx.producesmoke;
            // 灵魂生产者: 无需灵魂即可工作 (PU132 requireSoul=false)
            requireSoul = false;

            consumePower(3.2f);
            consumeLiquid(mindustry.content.Liquids.cryofluid, 0.2f);

            drawer = new zzw.content.blocks.draw.DrawGlow();
            // 三层闪光圆环 (PU132 shiningCircle 特效)
            draw((zzw.content.blocks.production.SoulFloorExtractor.SoulFloorExtractorBuild e) -> {
                float z = Draw.z();
                Draw.z(mindustry.graphics.Layer.effect);

                for(int i = 0; i < colors.length; i++){
                    float scl = e.warmup * 4f * scales[i];

                    Draw.color(colors[i]);
                    zzw.content.units.effects.UnityDrawf.shiningCircle(e.id, arc.util.Time.time + i,
                        e.x, e.y, scl,
                        3, 20f,
                        scl * 2f, scl * 2f,
                        60f
                    );
                }

                Draw.z(z);
            });

            // 灵魂热度动画 + 灵魂环特效 + 随机闪电 (PU132 update 回调)
            update((zzw.content.blocks.production.SoulFloorExtractor.SoulFloorExtractorBuild e) -> {
                if(e.efficiency > 0){
                    e.soulWarmup = arc.math.Mathf.lerpDelta(e.soulWarmup, e.efficiency, 0.02f);
                }else{
                    e.soulWarmup = arc.math.Mathf.lerpDelta(e.soulWarmup, 0f, 0.02f);
                }

                if(!arc.math.Mathf.zero(e.soulWarmup)){
                    float f = e.soulf();
                    if(e.timer.get(effectTimer, 45f - f * 15f)){
                        zzw.content.graphics.UnityFx.monolithRingEffect.at(e.x, e.y, e.rotation, e.soulWarmup * 3f / 4f);
                    }

                    if(arc.math.Mathf.chanceDelta(e.soulWarmup * 0.5f)){
                        mindustry.entities.Lightning.create(
                            e.team,
                            mindustry.graphics.Pal.lancerLaser,
                            1f,
                            e.x, e.y,
                            arc.math.Mathf.randomSeed((int)arc.util.Time.time + e.id, 360f),
                            (int)(e.soulWarmup * 3f) + arc.math.Mathf.random(3)
                        );
                    }
                }
            });
        }};

        // ===== 碎屑提取器 debris-extractor (PU132 L2243-2290) =====
        debrisExtractor = new zzw.content.blocks.production.SoulFloorExtractor("debris-extractor") {{
            requirements(Category.crafting, ItemStack.with(Z_Items.monolite, 140, Items.surgeAlloy, 80, Items.thorium, 60));
            // 灵魂地板萃取效率 (PU132 原版 setup: 比灵魂灌注器低很多)
            setup(
                infusedSharpslate, 0.04f,
                archaicSharpslate, 0.08f,
                archaicEnergy, 1f
            );

            size = 2;
            outputItem = new ItemStack(Z_Items.archDebris, 1);
            craftTime = 84f;

            consumePower(2.4f);
            consumeLiquid(mindustry.content.Liquids.cryofluid, 0.08f);

            // 双层热度贴图呼吸动画 (PU132 draw 回调)
            draw((zzw.content.blocks.production.SoulFloorExtractor.SoulFloorExtractorBuild e) -> {
                Draw.color(heatColor, heatColorLight, arc.math.Mathf.absin(arc.util.Time.time, 6f, 1f) * e.warmup);
                Draw.alpha(e.warmup);
                Draw.rect(heatRegion1, e.x, e.y);

                Draw.color(heatColor, heatColorLight, arc.math.Mathf.absin(arc.util.Time.time + 4f, 6f, 1f) * e.warmup);
                Draw.alpha(e.warmup);
                Draw.rect(heatRegion2, e.x, e.y);

                Draw.color();
                Draw.alpha(1f);
            });

            // 灵魂热度动画 + 灵魂环特效 (PU132 update 回调)
            update((zzw.content.blocks.production.SoulFloorExtractor.SoulFloorExtractorBuild e) -> {
                if(e.efficiency > 0){
                    e.soulWarmup = arc.math.Mathf.lerpDelta(e.soulWarmup, e.efficiency, 0.02f);
                }else{
                    e.soulWarmup = arc.math.Mathf.lerpDelta(e.soulWarmup, 0f, 0.02f);
                }

                if(!arc.math.Mathf.zero(e.soulWarmup)){
                    float f = e.soulf();
                    if(e.timer.get(effectTimer, 45f - f * 15f)){
                        zzw.content.graphics.UnityFx.monolithRingEffect.at(e.x, e.y, e.rotation, e.soulWarmup / 2f);
                    }
                }
            });
        }};

        // ===== 巨石合金锻造厂 monolith-alloy-forge (PU132 L2364-2409) =====
        monolithAlloyForge = new zzw.content.blocks.production.SoulGenericCrafter("monolith-alloy-forge") {{
            requirements(Category.crafting, ItemStack.with(Items.lead, 380, Z_Items.monolite, 240, Items.silicon, 400, Items.titanium, 240, Items.thorium, 90, Items.surgeAlloy, 160));

            outputItem = new ItemStack(Z_Items.monolithAlloy, 3);
            size = 4;
            ambientSound = mindustry.gen.Sounds.loopMachine;
            ambientSoundVolume = 0.6f;
            drawer = new zzw.content.blocks.draw.DrawSmelter(zzw.content.graphics.UnityPal.monolithLight){{
                flameRadius = 5f;
                flameRadiusIn = 2.6f;
            }};

            consumePower(3.6f);
            consumeItem(Z_Items.archDebris, 1);
            consumeItem(Items.silicon, 3);
            consumeItem(Z_Items.monolite, 2);
            consumeLiquid(mindustry.content.Liquids.cryofluid, 0.1f);

            // 灵魂热度动画 + 灵魂环特效 + 随机闪电 (PU132 update 回调, 闪电比灌注器强)
            update((zzw.content.blocks.production.SoulGenericCrafter.SoulGenericCrafterBuild e) -> {
                if(e.efficiency > 0){
                    e.soulWarmup = arc.math.Mathf.lerpDelta(e.soulWarmup, e.efficiency, 0.02f);
                }else{
                    e.soulWarmup = arc.math.Mathf.lerpDelta(e.soulWarmup, 0f, 0.02f);
                }

                if(!arc.math.Mathf.zero(e.soulWarmup)){
                    float f = e.soulf();
                    if(e.timer.get(effectTimer, 45f - f * 15f)){
                        zzw.content.graphics.UnityFx.monolithRingEffect.at(e.x, e.y, e.rotation, e.soulWarmup);
                    }

                    if(arc.math.Mathf.chanceDelta(e.soulWarmup * 0.5f)){
                        mindustry.entities.Lightning.create(
                            e.team,
                            mindustry.graphics.Pal.lancerLaser,
                            1f,
                            e.x, e.y,
                            arc.math.Mathf.randomSeed((int)arc.util.Time.time + e.id, 360f),
                            (int)(e.soulWarmup * 4f) + arc.math.Mathf.random(3)
                        );
                    }
                }
            });
        }};
    }

    /**
     * 强化器 supercharger (PU132 UnityBlocks L373-380, Reinforcer 完整移植)
     * <p>旋转炮口对准范围内未装甲化的友方单位, 发射激光施加永久 plated 状态
     * (血量x2/伤害x1.5/装填x1.2/速度x0.75), 每次消耗辐照电涌x10。</p>
     */
    private static void createReinforcer() {
        superCharger = new zzw.content.blocks.effect.Reinforcer("supercharger") {{
            requirements(Category.effect, ItemStack.with(Items.titanium, 60, Items.lead, 20, Items.silicon, 30));
            size = 2;
            itemCapacity = 15;
            laserColor = Items.surgeAlloy.color;
            consumePower(0.4f);
            consumeItem(Z_Items.irradiantSurge, 10);
        }};
    }

    // ===== PU132 移植: 大地核心 (TerraCore, 召唤世界单位) =====
    // 点击按钮召唤 terra 世界单位, 单位携带 8x18 子世界可放置建筑物
        private static void createTerraCore () {
            terraCore = new TerraCore("terra-core") {{
                requirements(Category.units, ItemStack.with(Items.lead, 200, Items.silicon, 150, Items.thorium, 100, Items.phaseFabric, 50, Z_Items.advanceAlloy, 80));
                size = 2;
                health = 2000;
                // 绑定召唤的单位类型 (Z_Units.terra 必须已加载)
                type = Z_Units.terra;
            }};
        }

    // ===== PU_V8 移植: 地板 (vanilla Floor / OverlayFloor) =====
    private static void createPUFloors() {
        // electro-tile: 电子地板 (vanilla Floor, 默认 3 variants)
        electroTile = new Floor("electro-tile");

        // sharpslate: 锐板岩 (variants=3)
        sharpslate = new Floor("sharpslate") {{
            variants = 3;
        }};

        // infused-sharpslate: 灌注锐板岩 (variants=3, 发光)
        infusedSharpslate = new Floor("infused-sharpslate") {{
            variants = 3;
            emitLight = true;
            lightRadius = 24f;
            lightColor = mindustry.graphics.Pal.darkMetal.cpy().a(0.1f);
        }};

        // archaic-sharpslate: 远古锐板岩 (variants=3, 发光)
        archaicSharpslate = new Floor("archaic-sharpslate") {{
            variants = 3;
            emitLight = true;
            lightRadius = 24f;
            lightColor = mindustry.graphics.Pal.darkMetal.cpy().a(0.12f);
        }};

        // archaic-energy: 远古能量覆盖层 (OverlayFloor, variants=3, 发光)
        archaicEnergy = new OverlayFloor("archaic-energy") {{
            variants = 3;
            emitLight = true;
            lightRadius = 24f;
            lightColor = mindustry.graphics.Pal.darkMetal.cpy().a(0.24f);
        }};

        // concrete 系列 (vanilla Floor)
        concreteBlank = new Floor("concrete-blank");
        concreteFill = new Floor("concrete-fill") {{
            variants = 0;
        }};
        concreteNumber = new Floor("concrete-number") {{
            variants = 10;
        }};
        concreteStripe = new Floor("concrete-stripe");
        concrete = new Floor("concrete");

        // stone-* 系列 (vanilla Floor)
        stoneFullTiles = new Floor("stone-full-tiles");
        stoneFull = new Floor("stone-full");
        stoneHalf = new Floor("stone-half");
        stoneTiles = new Floor("stone-tiles");
    }

    private static void registerEventListeners() {
        Events.on(EventType.BlockBuildEndEvent.class, event -> {
            if (event.breaking) return;
            if (event.tile.block() == Copper_Block) {
                BlockMerger.checkAndReplace(event.tile, Copper_Block, Large_Copper_Block);
            } else if (event.tile.block() == Iron_Block) {
                BlockMerger.checkAndReplace(event.tile, Iron_Block, Large_Iron_Block);
            }
        });
    }
}
