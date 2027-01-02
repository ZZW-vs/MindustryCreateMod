package zzw.content.blocks;

import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.math.Angles;
import arc.math.Mathf;
import mindustry.Vars;
import mindustry.content.Fx;
import mindustry.content.Items;
import mindustry.entities.Effect;
import mindustry.entities.bullet.*;
import mindustry.entities.pattern.ShootAlternate;
import mindustry.entities.pattern.ShootSpread;
import mindustry.gen.Sounds;
import mindustry.graphics.Pal;
import mindustry.type.Category;
import mindustry.type.ItemStack;
import mindustry.world.blocks.defense.turrets.ItemTurret;
import mindustry.world.blocks.defense.turrets.LaserTurret;
import mindustry.world.blocks.defense.turrets.PowerTurret;
import mindustry.world.consumers.ConsumeLiquidFilter;
import zzw.content.Z_Bullets;
import zzw.content.Z_Bullets.*;
import zzw.content.Z_Items;
import zzw.content.Z_Sounds;
import zzw.content.Z_StatusEffects;
import zzw.content.Z_VanillaAmmo;
import zzw.content.blocks.modular.ModularTurret;
import zzw.content.blocks.turrets.*;
import zzw.content.units.bullets.ChangeTeamLaserBulletType;
import zzw.content.units.effects.ChargeFx;
import zzw.content.units.effects.CombatFx;
import zzw.content.units.effects.HitEffect;
import zzw.content.units.effects.ParticleFx;
import zzw.content.units.effects.ShootEffect;

import static mindustry.Vars.tilesize;

/**
 * PU_V8 炮台注册 (非经验系统炮台)
 * 参考: PU132源代码 main/src/unity/content/UnityBlocks.java
 * 
 * 主要功能:
 * 1. PU_V8科技炮台: 完整移植光子科技体系的28个炮台
 * 2. 自定义炮台系统: 包括吸收器、多管、护盾等特殊炮台
 * 3. 多样化子弹类型: 支持激光、粒子、重力、护盾等多种效果
 * 4. 能源系统: 电力炮台、充能炮台、能量炮台等
 * 
 * 炮台分类:
 * - flight faction (光子科技): electron, proton, neutron, gluon, photon, graviton
 * - 简单炮台 (7个): apparition, electrobomb, celsius, kelvin, current, muon, higgsBoson
 * - 中级炮台 (7个): positron, pion, kaon, hypernucleus, omega, charm, bottom
 * - 高级炮台 (7个): tau, neutrino, strange, antimatter, darkMatter, plasma, quark
 * - 特殊炮台 (7个): wBoson, zBoson, higgsBoson, graviton, photon, neutrino, tau
 * 
 * 技术特点:
 * - 使用Builder模式简化炮台创建
 * - 支持多种射击模式（交替、散射、连发）
 * - 集成自定义子弹类型系统
 * - 支持液体/能源消耗系统
 * - 兼容v158的特效和声音系统
 * 
 * 简化策略 (v158 兼容):
 * - PU132 自定义特效 → v158 原生特效
 * - PU132 自定义声音 → v158 原生声音
 * - PU132 自定义物品 → Z_Items (已移植)
 * - PU132 自定义颜色 → v158 Pal
 * - 复杂子弹类型 → BasicBulletType 简化
 * - "unity-electric-shell" 贴图 → electric-shell.png (已有)
 */
public class Z_Turrets {

    // ===== flight faction (光子科技) =====
    // electron: T1 电力炮 (BasicBulletType 电球)
    public static PowerTurret electron;
    // proton: T2 质子炮 (ArtilleryBulletType 电球+闪电)
    public static PowerTurret proton;
    // neutron: T3 中子炮 (FlakBulletType 电球)
    public static PowerTurret neutron;
    // gluon: T4 胶子炮 (BasicBulletType 能量球)
    public static PowerTurret gluon;
    // photon: 激光炮 (LaserTurret)
    public static LaserTurret photon;
    // graviton: 重力子激光炮 (LaserTurret)
    public static LaserTurret graviton;

    // ===== 28个新增炮台 (PU_V8 移植) =====
    // 简单 (7): apparition, electrobomb, celsius, kelvin, current, muon, higgsBoson
    public static ItemTurret apparition, electrobomb;
    public static PowerTurret celsius, kelvin, fahrenheit, current, muon, higgsBoson;
    // 中等 (21): caster, storm, eclipse, wBoson, singularity, orb, plasma, shockwire, shielder,
    //           zBoson, ephemeron, ghost, banshee, fallout, catastrophe, calamity, extinction,
    //           absorber, orbTurret
    public static PowerTurret caster, storm, wBoson, singularity, orb, plasma, ephemeron;
    public static LaserTurret eclipse, shockwire, fallout;
    public static BigLaserTurret catastrophe, calamity, extinction;
    public static RampupPowerTurret zBoson;
    public static ShieldTurret shielder;
    public static BarrelsItemTurret ghost, banshee;
    public static AbsorberTurret absorber;
    public static OrbTurret orbTurret;
    // 西诺腐蚀者 (LaserTurret + ChangeTeamLaserBulletType)
    public static LaserTurret xenoCorruptor;

    // ===== 模块化炮台 (PU132 younggamExperimental ModularTurret) =====
    public static ModularTurret smallTurretBase, medTurretBase;


    /**
     * 全量加载 (兼容入口): 按 PU132 原版 UnityBlocks 的派系顺序注册全部炮台。
     * <p>
     * ★ 物品栏顺序 = 方块注册顺序。TestMod 按 PU132 派系顺序调用各分组方法:
     * dark → light → imber → advance (monolith 炮台在 Z_SoulTurrets/Z_AdvTurrets,
     * koruh 经验炮台在 Z_Exp, 由 TestMod 交错编排)。
     */
    public static void load() {
        loadDark();
        loadLight();
        loadImber();
        loadAdvance();
        loadPower();
        loadModular();
    }

    /**
     * 射程统一校准 (显示圈 = 索敌 = 实际可达)。
     *
     * <p>以 PU132 射程为基准整体上调 10%，同时把每门炮台的弹药寿命/激光长度
     * 同步到 {@code range}。此前只有 banshee 调用了原版 limitRange，
     * 其余炮台的手写 lifetime/length 与 range 逐渐脱钩，导致玩家看到的目标在圈内却打不到。</p>
     */
    public static void applyRanges() {
        for (PowerTurret turret : new PowerTurret[]{
                electron, proton, neutron, gluon, photon, graviton,
                celsius, kelvin, fahrenheit, current, muon, higgsBoson,
                caster, storm, eclipse, wBoson, singularity, orb, plasma, shockwire, zBoson, xenoCorruptor
        }) {
            TurretRangeUtil.scale(turret, 1.1f);
        }
        for (ItemTurret turret : new ItemTurret[]{electrobomb}) {
            TurretRangeUtil.scale(turret, 1.1f);
        }
        // ★ 用户指定: apparition / ghost / banshee 三台炮台射程固定 (格 × 8), 不参与 ×1.1 缩放。
        //   统一走 TurretRangeUtil.set —— 同一条数据同时决定显示圈、索敌与弹药实际弹程,
        //   banshee 的终末物质弹药额外 +30 格由该弹的 rangeChange 提供 (TurretBuild.range() 自动叠加)。
        TurretRangeUtil.set(apparition, 42f * tilesize);
        TurretRangeUtil.set(ghost, 52f * tilesize);
        TurretRangeUtil.set(banshee, 62f * tilesize);

        // 缓速/蓄力类特殊弹按原机制保留
        TurretRangeUtil.scale(ephemeron, 1.1f);   // scaleLife 由炮台按目标距离自动缩放
        TurretRangeUtil.scale(shielder, 1f);      // 护盾弹靠 drag 停驻，距离由弹体决定

        // orb-turret 原本漏设 range，补上并校准
        TurretRangeUtil.set(orbTurret, 170f);

        applyEffects();
    }

    /**
     * 开火/命中特效补齐。
     *
     * <p>此前光子/重力/希格斯/μ子等激光炮台只有弹体命中特效，炮口默认白色闪光，
     * 与各自的蓝色/紫色弹道割裂。这里按弹体主色逐个配置炮口，高频小炮台
     * (celsius/kelvin/fahrenheit) 维持无特效以控制开销。</p>
     */
    private static void applyEffects() {
        // 光子科技: 蓝白激光系
        photon.shootEffect = CombatFx.laserShoot;
        photon.shootType.hitColor = Color.valueOf("9fe4ff");
        graviton.shootEffect = CombatFx.railShoot;   // 重力子: 重炮冲击环
        graviton.shootType.hitColor = Color.valueOf("9a7dff");
        higgsBoson.shootEffect = CombatFx.muzzleFlash; // 希格斯: 能量球爆发
        higgsBoson.shootType.hitColor = Pal.lancerLaser;
        muon.shootEffect = CombatFx.laserShoot;
        muon.shootType.hitColor = Pal.lancerLaser;
        current.shootEffect = CombatFx.laserShoot;
        current.shootType.hitColor = Pal.lancerLaser;
        xenoCorruptor.shootEffect = CombatFx.laserShoot;
        xenoCorruptor.shootType.hitColor = Color.valueOf("59a7ff");

        // imber 电系: 电弧炮口 + 绿色光束命中
        shockwire.shootEffect = CombatFx.lightningShoot;
        shockwire.shootType.hitColor = Pal.heal;

        // 高能/等离子/浮游球: 更大更厚的炮口火焰
        singularity.shootEffect = CombatFx.muzzleFlash;
        singularity.shootType.hitColor = Pal.sapBullet;
        ephemeron.shootEffect = CombatFx.laserShoot;
        plasma.shootEffect = CombatFx.muzzleFlashSmokeBig;
        plasma.shootType.hitColor = Pal.surge;
        orbTurret.shootType.hitColor = Pal.surge;   // OrbTurret 自绘发射逻辑，不使用 block.shootEffect
    }

    /**
     * 模块化炮台注册 (PU132 younggamExperimental ModularTurret)。
     *
     * <p>蓝图 3x3 / 5x5 (奇数网格, 核心正居中), 零件表见 {@link ModularTurret#addDefaultParts()}。</p>
     */
    public static void loadModular() {
        smallTurretBase = new ModularTurret("small-turret-base") {{
            requirements(Category.turret, ItemStack.with(Items.copper, 180, Items.lead, 120, Z_Items.nickel, 80, Items.silicon, 60));
            size = 2;
            health = 1150;
            range = 152f;
            reload = 35f;
            rotateSpeed = 6.5f;
            setGridW(3);
            setGridH(3);
            addDefaultParts();
        }};
        medTurretBase = new ModularTurret("med-turret-base") {{
            requirements(Category.turret, ItemStack.with(Items.copper, 400, Items.lead, 260, Z_Items.nickel, 180, Items.silicon, 140, Items.titanium, 120));
            size = 3;
            health = 2900;
            range = 240f;
            reload = 35f;
            rotateSpeed = 5f;
            shootSound = Sounds.shootArtillerySmall;
            setGridW(5);
            setGridH(5);
            centerPortOnly = true;
            addDefaultParts();
        }};
    }

    /** dark 派系 7 个炮台 (PU132 UnityBlocks 顺序: apparition, ghost, banshee, fallout, catastrophe, calamity, extinction) */
    public static void loadDark() {
        // ===== apparition (PU_V8 L384-409, ItemTurret 多发交替) =====
        // ★完整移植 PU_V8: spread=12, shots=2, alternate=true, standardDenseLarge 等 Large 子弹
        // ★ Large 子弹 = Spectre 子弹 (v7 standardDenseBig 等) × Large 倍率 (v155.4 内联实现)
        //   - standardDenseLarge: damage*1.4, speed*1.1, width*1.12, height*1.12
        //   - standardHomingLarge: damage*1.23, speed*1.1, width*1.12, height*1.12, homingPower=0.09, reloadMult=1.3
        //   - standardIncendiaryLarge: damage*1.4, speed*1.1, width*1.12, height*1.12
        //   - standardThoriumLarge: damage*1.4, speed*1.1, width*1.12, height*1.12
        apparition = new BoostItemTurret("apparition") {{
            requirements(Category.turret, ItemStack.with(Items.copper, 350, Items.graphite, 380, Items.silicon, 360, Items.plastanium, 200, Items.thorium, 220, Z_Items.umbrium, 370, Items.surgeAlloy, 290));
            size = 5;
            health = 4300;  // ★ 梯度调整: 3975 → 4300 (dark 5 格基础档)
            range = 42f * tilesize;  // ★ 用户指定: 固定 42 格 (applyRanges 精确校准)
            // ★ PU132 原版: reloadTime=6 + alternate=true + shots=2 + spread=12
            //   → 每次只发 1 颗, 左右炮管交替 (v158 用 ShootAlternate + shots=1 复刻)
            reload = 5.4f;  // ★ 用户调整: 射速小幅提升 (原 6f)
            inaccuracy = 3f;
            shoot = new ShootAlternate(12f);
            shootSound = Sounds.shootSpectre;  // v155.4 无 Sounds.shootBig, 用 shootSpectre 替代
            recoil = 3f;
            rotateSpeed = 4.5f;
            // ★ 使用游戏内置液体强化系统: 水 60/秒 → 120%, 冷冻液 60/秒 → 145%
            // 计算公式: 实际冷却效果 = 液体热容量 × coolantMultiplier
            // 水: 0.4f × 2.5f = 1.0x (100%) → 120% reload speed
            // 冷冻液: 0.9f × 2.5f = 2.25x (225%) → 145% reload speed
            coolantMultiplier = 2.5f;
            coolant = consume(new ConsumeLiquidFilter(l -> l == mindustry.content.Liquids.water || l == mindustry.content.Liquids.cryofluid, 1f));
            // ★ 自定义液体强化效果: 水 120%, 冷冻液 145% (末尾0或5的整数百分比)
            coolantBoost.put(mindustry.content.Liquids.water, 0.20f);  // 120%
            coolantBoost.put(mindustry.content.Liquids.cryofluid, 0.45f);  // 145%
            // ★ Large 子弹 (基于 v155.4 Spectre 内联 standardDenseBig 等的属性 + PU_V8 Large 倍率)
            // ★ 已恢复 PU 原版伤害 (去掉之前额外加的 +10 偏移)
            ammo(Items.graphite, new BasicBulletType(7.5f * 1.1f, 50f * 1.4f * 1.25f) {{
                // standardDenseLarge (石墨弹)  ★ 用户调整: 全弹药伤害 ×1.25
                lifetime = 32f;   // ★ 档位射程差异: 最低档 (≈264px)
                width = 15f * 1.12f;
                height = 21f * 1.12f;
                hitSize = 4.8f;
                // ★ 开火火焰对齐原版 Spectre: 固定黄色枪焰 (Fx.shootBig + shootBigSmoke),
                //   不再用随弹药颜色变化的 CombatFx.muzzleFlash (用户 2026-10-18 指定)
                shootEffect = Fx.shootBig;
                smokeEffect = Fx.shootBigSmoke;
                ammoMultiplier = 4;
                reloadMultiplier = 1.7f;
                knockback = 0.3f;
                hitEffect = despawnEffect = CombatFx.bulletHit;
                hitColor = backColor = trailColor = Pal.graphiteAmmoBack;
                frontColor = Pal.graphiteAmmoFront;
            }}, Items.silicon, new BasicBulletType(7.5f * 1.1f, 50f * 1.23f * 1.25f) {{
                // standardHomingLarge (硅弹, 追踪型)  ★ 用户调整: 全弹药伤害 ×1.25
                lifetime = 35f;   // ★ 档位射程差异: 第二档 (≈289px)
                width = 15f * 1.12f;
                height = 21f * 1.12f;
                hitSize = 4.8f;
                // ★ 开火火焰对齐原版 Spectre: 固定黄色枪焰 (Fx.shootBig + shootBigSmoke),
                //   不再用随弹药颜色变化的 CombatFx.muzzleFlash (用户 2026-10-18 指定)
                shootEffect = Fx.shootBig;
                smokeEffect = Fx.shootBigSmoke;
                ammoMultiplier = 4;
                reloadMultiplier = 1.3f;
                knockback = 0.3f;
                homingPower = 0.09f;
                hitEffect = despawnEffect = CombatFx.bulletHit;
                hitColor = backColor = trailColor = Pal.graphiteAmmoBack;
                frontColor = Pal.graphiteAmmoFront;
            }}, Items.pyratite, new BasicBulletType(7f * 1.1f, 70f * 1.4f * 1.25f) {{
                // standardIncendiaryLarge (火成岩弹, 燃烧型)  ★ 用户调整: 全弹药伤害 ×1.25
                lifetime = 38f;   // ★ 档位射程差异: 第三档 (≈293px)
                width = 16f * 1.12f;
                height = 21f * 1.12f;
                hitSize = 5f;
                // ★ 开火火焰对齐原版 Spectre: 固定黄色枪焰 (Fx.shootBig + shootBigSmoke),
                //   不再用随弹药颜色变化的 CombatFx.muzzleFlash (用户 2026-10-18 指定)
                shootEffect = Fx.shootBig;
                smokeEffect = Fx.shootBigSmoke;
                frontColor = Pal.lightishOrange;
                backColor = Pal.lightOrange;
                status = mindustry.content.StatusEffects.burning;
                hitEffect = new mindustry.entities.effect.MultiEffect(CombatFx.bulletHitSmall, CombatFx.fireHitSpark);
                makeFire = true;
                pierceCap = 2;
                pierceBuilding = true;
                knockback = 0.6f;
                ammoMultiplier = 3;
                splashDamage = 25f;  // ★ 用户调整: 溅射同步 ×1.25 (原 20f)
                splashDamageRadius = 25f;
            }}, Items.thorium, new BasicBulletType(8f * 1.1f, 80f * 1.4f * 1.25f) {{
                // standardThoriumLarge (钍弹, 穿透型)
                lifetime = 41f;   // ★ 档位射程差异: 第四档 (≈361px)
                width = 16f * 1.12f;
                height = 23f * 1.12f;
                hitSize = 5f;
                // ★ 开火火焰对齐原版 Spectre: 固定黄色枪焰 (Fx.shootBig + shootBigSmoke),
                //   不再用随弹药颜色变化的 CombatFx.muzzleFlash (用户 2026-10-18 指定)
                shootEffect = Fx.shootBig;
                smokeEffect = Fx.shootBigSmoke;
                pierceCap = 2;
                pierceBuilding = true;
                knockback = 0.7f;
                backColor = hitColor = trailColor = Pal.thoriumAmmoBack;
                frontColor = Pal.thoriumAmmoFront;
            }}, Z_Items.dirium, new BasicBulletType(8f * 1.1f, 189f) {{
                // ★ create-dirium 顶档 (显式): 钍弹模板 ×1.35, 无追踪/无射速削减, dirium 本色
                lifetime = 44f;   // ★ 档位射程差异: 顶档 (≈387px)
                width = 16f * 1.12f;
                height = 23f * 1.12f;
                hitSize = 5f;
                // ★ 开火火焰对齐原版 Spectre: 固定黄色枪焰 (Fx.shootBig + shootBigSmoke),
                //   不再用随弹药颜色变化的 CombatFx.muzzleFlash (用户 2026-10-18 指定)
                shootEffect = Fx.shootBig;
                smokeEffect = Fx.shootBigSmoke;
                pierceCap = 2;
                pierceBuilding = true;
                knockback = 0.7f;
                backColor = hitColor = trailColor = Z_Items.dirium.color.cpy();
                frontColor = Color.valueOf("e9fff4");
            }});
        }};

        // ===== ghost (PU_V8 L411-428, BarrelsItemTurret) =====
        // ★完整移植 PU_V8: spread=21, addBarrel(8f, 18.75f, 6f), standardDenseHeavy 等 Heavy 子弹
        // ★ Heavy 子弹 = Spectre 子弹 (v7 standardDenseBig 等) × Heavy 倍率 (v155.4 内联实现)
        //   - standardDenseHeavy: damage*1.7, speed*1.3, width*1.32, height*1.32
        //   - standardHomingHeavy: damage*1.4, speed*1.3, width*1.19, height*1.19, homingPower=0.09, reloadMult=1.3
        //   - standardIncendiaryHeavy: damage*1.7, speed*1.3, width*1.32, height*1.32
        //   - standardThoriumHeavy: damage*1.7, speed*1.3, width*1.32, height*1.32
        ghost = new BarrelsItemTurret("ghost") {{
            size = 8;
            health = 11500;  // ★ 梯度调整: 9750 → 11500 (dark 8 格档)
            range = 52f * tilesize;  // ★ 用户指定: 固定 52 格
            reload = 8.5f;  // ★ 用户调整: 射速微加 (原 9f)
            coolantMultiplier = 0.5f;
            inaccuracy = 3f;
            // ★ PU_V8: spread=21, shots=2, alternate=true
            shoot = new ShootAlternate(21f) {{ shots = 2; }};
            shootSound = Sounds.shootSpectre;  // v155.4 无 Sounds.shootBig, 用 shootSpectre 替代
            recoil = 5.5f;
            rotateSpeed = 3.5f;
            addBarrel(8f, 18.75f, 6f);
            // ★ 自定义液体强化: 水 120%, 冷冻液 145% (由 BarrelsItemTurret.coolantBoost 直接指定)
            coolant = consume(new ConsumeLiquidFilter(l -> l == mindustry.content.Liquids.water || l == mindustry.content.Liquids.cryofluid, 1f));
            coolantBoost.put(mindustry.content.Liquids.water, 0.20f);      // 120%
            coolantBoost.put(mindustry.content.Liquids.cryofluid, 0.45f);  // 145%
            // ★ Heavy 子弹 (基于 v155.4 Spectre 内联 standardDenseBig 等的属性 + PU_V8 Heavy 倍率)
            // ★ 已恢复 PU 原版伤害 (去掉之前额外加的 +20 偏移)
            ammo(Items.graphite, new BasicBulletType(7.5f * 1.3f, 50f * 1.7f * 1.1f) {{
                // standardDenseHeavy (石墨弹)  ★ 用户调整: 全弹药伤害 ×1.1
                lifetime = 40f;
                width = 15f * 1.32f;
                height = 21f * 1.32f;
                hitSize = 4.8f;
                // ★ 开火火焰对齐原版 Spectre: 固定黄色枪焰 (Fx.shootBig + shootBigSmoke),
                //   不再用随弹药颜色变化的 CombatFx.muzzleFlash (用户 2026-10-18 指定)
                shootEffect = Fx.shootBig;
                smokeEffect = Fx.shootBigSmoke;
                ammoMultiplier = 4;
                reloadMultiplier = 1.7f;
                knockback = 0.3f;
                hitEffect = despawnEffect = CombatFx.bulletHit;
                hitColor = backColor = trailColor = Pal.graphiteAmmoBack;
                frontColor = Pal.graphiteAmmoFront;
            }}, Items.silicon, new BasicBulletType(7.5f * 1.3f, 50f * 1.4f * 1.1f) {{
                // standardHomingHeavy (硅弹, 追踪型)  ★ 用户调整: 全弹药伤害 ×1.1
                lifetime = 40f;
                width = 15f * 1.19f;
                height = 21f * 1.19f;
                hitSize = 4.8f;
                // ★ 开火火焰对齐原版 Spectre: 固定黄色枪焰 (Fx.shootBig + shootBigSmoke),
                //   不再用随弹药颜色变化的 CombatFx.muzzleFlash (用户 2026-10-18 指定)
                shootEffect = Fx.shootBig;
                smokeEffect = Fx.shootBigSmoke;
                ammoMultiplier = 4;
                reloadMultiplier = 1.3f;
                knockback = 0.3f;
                homingPower = 0.09f;
                hitEffect = despawnEffect = CombatFx.bulletHit;
                hitColor = backColor = trailColor = Pal.graphiteAmmoBack;
                frontColor = Pal.graphiteAmmoFront;
            }}, Items.pyratite, new BasicBulletType(7f * 1.3f, 70f * 1.7f * 1.1f) {{
                // standardIncendiaryHeavy (火成岩弹, 燃烧型)  ★ 用户调整: 全弹药伤害 ×1.1
                lifetime = 40f;
                width = 16f * 1.32f;
                height = 21f * 1.32f;
                hitSize = 5f;
                // ★ 开火火焰对齐原版 Spectre: 固定黄色枪焰 (Fx.shootBig + shootBigSmoke),
                //   不再用随弹药颜色变化的 CombatFx.muzzleFlash (用户 2026-10-18 指定)
                shootEffect = Fx.shootBig;
                smokeEffect = Fx.shootBigSmoke;
                frontColor = Pal.lightishOrange;
                backColor = Pal.lightOrange;
                status = mindustry.content.StatusEffects.burning;
                hitEffect = new mindustry.entities.effect.MultiEffect(CombatFx.bulletHitSmall, CombatFx.fireHitSpark);
                makeFire = true;
                pierceCap = 2;
                pierceBuilding = true;
                knockback = 0.6f;
                ammoMultiplier = 3;
                splashDamage = 22f;  // ★ 用户调整: 溅射同步 ×1.1 (原 20f)
                splashDamageRadius = 25f;
            }}, Items.thorium, new BasicBulletType(8f * 1.3f, 80f * 1.7f * 1.1f) {{
                // standardThoriumHeavy (钍弹, 穿透型)
                lifetime = 40f;
                width = 16f * 1.32f;
                height = 23f * 1.32f;
                hitSize = 5f;
                // ★ 开火火焰对齐原版 Spectre: 固定黄色枪焰 (Fx.shootBig + shootBigSmoke),
                //   不再用随弹药颜色变化的 CombatFx.muzzleFlash (用户 2026-10-18 指定)
                shootEffect = Fx.shootBig;
                smokeEffect = Fx.shootBigSmoke;
                pierceCap = 2;
                pierceBuilding = true;
                knockback = 0.7f;
                backColor = hitColor = trailColor = Pal.thoriumAmmoBack;
                frontColor = Pal.thoriumAmmoFront;
            }}, Z_Items.dirium, new BasicBulletType(8f * 1.3f, 202f) {{
                // ★ create-dirium 顶档 (显式): 钍弹模板 ×1.35, 无追踪/无射速削减, dirium 本色
                lifetime = 40f;
                width = 16f * 1.32f;
                height = 23f * 1.32f;
                hitSize = 5f;
                // ★ 开火火焰对齐原版 Spectre: 固定黄色枪焰 (Fx.shootBig + shootBigSmoke),
                //   不再用随弹药颜色变化的 CombatFx.muzzleFlash (用户 2026-10-18 指定)
                shootEffect = Fx.shootBig;
                smokeEffect = Fx.shootBigSmoke;
                pierceCap = 2;
                pierceBuilding = true;
                knockback = 0.7f;
                backColor = hitColor = trailColor = Z_Items.dirium.color.cpy();
                frontColor = Color.valueOf("e9fff4");
            }});
            requirements(Category.turret, ItemStack.with(Items.copper, 1150, Items.graphite, 1420, Items.silicon, 960, Items.plastanium, 800, Items.thorium, 1230, Z_Items.darkAlloy, 380));
        }};

        // ===== banshee (PU_V8 L430-449, BarrelsItemTurret + focus) =====
        // ★完整移植 PU_V8: spread=37, addBarrel×2, focus=true, standardDenseMassive 等 Massive 子弹
        // ★ Massive 子弹 = Spectre 子弹 (v7 standardDenseBig 等) × Massive 倍率 (v155.4 内联实现)
        //   - standardDenseMassive: damage*1.8, speed*1.3, width*1.34, height*1.34, lifetime*1.1
        //   - standardHomingMassive: damage*1.6, speed*1.3, width*1.21, height*1.21, lifetime*1.1, homingPower=0.09, reloadMult=1.3
        //   - standardIncendiaryMassive: damage*1.8, speed*1.3, width*1.34, height*1.34, lifetime*1.1
        //   - standardThoriumMassive: damage*1.8, speed*1.3, width*1.34, height*1.34, lifetime*1.1
        banshee = new BarrelsItemTurret("banshee") {{
            size = 12;
            health = 28000;  // ★ 梯度调整: 22000 → 28000 (dark 12 格档)
            // ★ 用户调整回归原版写法: 基础射程恢复 PU_V8 原值 370f, create-terminium 弹
            //   的射程延伸改用原版 {@code BulletType.rangeChange} 机制 (+224f → 594f),
            //   索敌/放置预览/子弹存活时间全套跟随原版 {@code TurretBuild.range()} 与
            //   {@code limitRange()} 自动换算 (见块尾 limitRange 调用)
            range = 62f * tilesize;  // ★ 用户指定: 固定 62 格 (终末物质弹药再 +30 格)
            reload = 12f;
            coolantMultiplier = 0.5f;
            inaccuracy = 3f;
            // ★ PU_V8: spread=37, shots=2, alternate=true
            shoot = new ShootAlternate(37f) {{ shots = 2; }};
            shootSound = Sounds.shootSpectre;  // v155.4 无 Sounds.shootBig, 用 shootSpectre 替代 (同为大型炮弹音效)
            recoil = 5.5f;
            rotateSpeed = 3.0f;  // ★ 用户调整: 转动速度上限稍微改小 (3.5 → 3.0, 幅度很小)
            focus = true;
            addBarrel(23.5f, 36.5f, 9f);
            addBarrel(8.5f, 24.5f, 6f);
            // ★ 自定义液体强化: 水 120%, 冷冻液 145% (由 BarrelsItemTurret.coolantBoost 直接指定)
            coolant = consume(new ConsumeLiquidFilter(l -> l == mindustry.content.Liquids.water || l == mindustry.content.Liquids.cryofluid, 1f));
            coolantBoost.put(mindustry.content.Liquids.water, 0.20f);      // 120%
            coolantBoost.put(mindustry.content.Liquids.cryofluid, 0.45f);  // 145%
            // ★ Massive 子弹 (基于 v155.4 Spectre 内联 standardDenseBig 等的属性 + PU_V8 Massive 倍率)
            // ★ 已恢复 PU 原版伤害 (去掉之前额外加的 +40 偏移)
            ammo(Items.graphite, new BasicBulletType(7.5f * 1.3f, 145) {{
                // standardDenseMassive (石墨弹) — 存活时间由 limitRange 按射程自动换算 (PU_V8 原值 40*1.1)
                lifetime = 40f * 1.1f;
                // ★ 用户调整: 子弹整体尺寸稍微加大 (×1.15)
                width = 15f * 1.34f * 1.15f;
                height = 21f * 1.34f * 1.15f;
                hitSize = 4.8f;
                // ★ 开火火焰对齐原版 Spectre: 固定黄色枪焰 (Fx.shootBig + shootBigSmoke),
                //   不再用随弹药颜色变化的 CombatFx.muzzleFlash (用户 2026-10-18 指定)
                shootEffect = Fx.shootBig;
                smokeEffect = Fx.shootBigSmoke;
                ammoMultiplier = 4;
                reloadMultiplier = 1.7f;
                knockback = 0.3f;
                hitEffect = despawnEffect = CombatFx.bulletHit;
                hitColor = backColor = trailColor = Pal.graphiteAmmoBack;
                frontColor = Pal.graphiteAmmoFront;
            }}, Items.silicon, new BasicBulletType(7.5f * 1.3f, 125) {{
                // standardHomingMassive (硅弹, 追踪型) — 存活时间由 limitRange 自动换算
                lifetime = 40f * 1.1f;
                width = 15f * 1.21f * 1.15f;
                height = 21f * 1.21f * 1.15f;
                hitSize = 4.8f;
                // ★ 开火火焰对齐原版 Spectre: 固定黄色枪焰 (Fx.shootBig + shootBigSmoke),
                //   不再用随弹药颜色变化的 CombatFx.muzzleFlash (用户 2026-10-18 指定)
                shootEffect = Fx.shootBig;
                smokeEffect = Fx.shootBigSmoke;
                ammoMultiplier = 4;
                reloadMultiplier = 1.3f;
                knockback = 0.3f;
                homingPower = 0.09f;
                hitEffect = despawnEffect = CombatFx.bulletHit;
                hitColor = backColor = trailColor = Pal.graphiteAmmoBack;
                frontColor = Pal.graphiteAmmoFront;
            }}, Items.pyratite, new BasicBulletType(7f * 1.3f, 193) {{
                // standardIncendiaryMassive (火成岩弹, 燃烧型) — 存活时间由 limitRange 自动换算
                lifetime = 40f * 1.1f;
                width = 16f * 1.34f * 1.15f;
                height = 21f * 1.34f * 1.15f;
                hitSize = 5f;
                // ★ 开火火焰对齐原版 Spectre: 固定黄色枪焰 (Fx.shootBig + shootBigSmoke),
                //   不再用随弹药颜色变化的 CombatFx.muzzleFlash (用户 2026-10-18 指定)
                shootEffect = Fx.shootBig;
                smokeEffect = Fx.shootBigSmoke;
                frontColor = Pal.lightishOrange;
                backColor = Pal.lightOrange;
                status = mindustry.content.StatusEffects.burning;
                hitEffect = new mindustry.entities.effect.MultiEffect(CombatFx.bulletHitSmall, CombatFx.fireHitSpark);
                makeFire = true;
                pierceCap = 2;
                pierceBuilding = true;
                knockback = 0.6f;
                ammoMultiplier = 3;
                splashDamage = 20f;
                splashDamageRadius = 25f;
            }}, Items.thorium, new BasicBulletType(8f * 1.3f, 213) {{
                // standardThoriumMassive (钍弹, 穿透型) — 存活时间由 limitRange 自动换算
                lifetime = 40f * 1.1f;
                width = 16f * 1.34f * 1.15f;
                height = 23f * 1.34f * 1.15f;
                hitSize = 5f;
                // ★ 开火火焰对齐原版 Spectre: 固定黄色枪焰 (Fx.shootBig + shootBigSmoke),
                //   不再用随弹药颜色变化的 CombatFx.muzzleFlash (用户 2026-10-18 指定)
                shootEffect = Fx.shootBig;
                smokeEffect = Fx.shootBigSmoke;
                pierceCap = 2;
                pierceBuilding = true;
                knockback = 0.7f;
                backColor = hitColor = trailColor = Pal.thoriumAmmoBack;
                frontColor = Pal.thoriumAmmoFront;
            }}, Z_Items.dirium, new BasicBulletType(8f * 1.3f, 287.55f) {{
                // ★ create-dirium 顶档 (显式): 钍弹模板 ×1.35, 无追踪/无射速削减, dirium 本色
                //   (存活时间由 limitRange 自动换算)
                lifetime = 40f * 1.1f;
                width = 16f * 1.34f * 1.15f;
                height = 23f * 1.34f * 1.15f;
                hitSize = 5f;
                // ★ 开火火焰对齐原版 Spectre: 固定黄色枪焰 (Fx.shootBig + shootBigSmoke),
                //   不再用随弹药颜色变化的 CombatFx.muzzleFlash (用户 2026-10-18 指定)
                shootEffect = Fx.shootBig;
                smokeEffect = Fx.shootBigSmoke;
                pierceCap = 2;
                pierceBuilding = true;
                knockback = 0.7f;
                backColor = hitColor = trailColor = Z_Items.dirium.color.cpy();
                frontColor = Color.valueOf("e9fff4");
            }}, Z_Items.terminum, new BasicBulletType(7.5f * 1.3f * 1.3f, 6666.6f) {{
                // ★★ create-terminum 顶档弹药 (用户定制, 全炮台最强):
                //    6666.6 伤害/发 · 6x 穿透 · 无射速削减 · 强追踪 (~320°/s, 12 格索敌) · 专属命中特效
                // ★ 射程延伸改用原版机制: {@code rangeChange} —— 索敌射程 ({@code TurretBuild.range()})
                //   / 放置预览圈 / limitRange 存活时间换算全部自动跟随, 无需手调寿命
                //   (原手调 lifetime=75f 只延长弹程, 索敌仍锁在炮台 range 上, 两套数值互相打架)
                // ★ 用户指定: 射程加成 30 格 (30 × 8 = 240f), 即 62 + 30 = 92 格
                rangeChange = 30f * tilesize;  // 由 TurretBuild.range() 自动叠加到显示圈/索敌
                width = 18f;
                height = 27f;
                hitSize = 6f;
                // ★ 开火火焰对齐原版 Spectre: 固定黄色枪焰 (Fx.shootBig + shootBigSmoke),
                //   不再用随弹药颜色变化的 CombatFx.muzzleFlash (用户 2026-10-18 指定)
                shootEffect = Fx.shootBig;
                smokeEffect = Fx.shootBigSmoke;
                // ★ 用户调整: 装填倍率 4 → 8 (每份终末可装填的弹药量翻倍)
                ammoMultiplier = 8;
                homingPower = 0.09f;        // ★ 强追踪 ≈320°/s (moveToward 速度 = homingPower × 60°/tick)
                homingRange = 96f;          // ★ 追踪索敌 12 格
                pierce = true;
                pierceCap = 6;              // ★ 6x 穿透
                pierceBuilding = true;
                knockback = 1.2f;
                hitEffect = despawnEffect = CombatFx.terminumBlast;  // ★ 专属特效
                hitColor = backColor = trailColor = Color.valueOf("f53036");  // terminum 红
                frontColor = Color.valueOf("ff8a75");
            }});
            requirements(Category.turret, ItemStack.with(Items.copper, 2800, Items.graphite, 2980, Items.silicon, 2300, Items.titanium, 1900, Items.phaseFabric, 1760, Items.thorium, 1780, Z_Items.darkAlloy, 1280));
            // ★ 原版写法 (同原版 Blocks.java duo/scatter 的块尾 limitRange 调用):
            //   对全部弹药按「炮台射程 + 该弹 rangeChange + 裕量」自动换算存活时间 ——
            //   石墨/硅/火成岩/钍/迪里姆 → 370f+裕量; terminum → 594f+裕量
            limitRange(12f);
        }};

        // ===== fallout (PU_V8 L451-481, BoostLaserTurret + SparkingContinuousLaserBulletType) =====
        fallout = new BoostLaserTurret("fallout") {{
            size = 5;
            health = 4300;  // ★ 梯度调整: 3975 → 4300 (dark 5 格基础档)
            range = 215f;
            reload = 110f;
            coolantMultiplier = 0.8f;
            shootCone = 40f;
            shootDuration = 230f;
            consumePower(19f);
            shake = 3f;
            firingMoveFract = 0.2f;
            shootEffect = CombatFx.muzzleFlashSmokeBig;
            recoil = 4f;
            shootSound = Sounds.shootMeltdown;  // ★ 原版 Sounds.laserbig, v158 用 shootMeltdown 替代
            heatColor = Color.valueOf("e04300");
            rotateSpeed = 3.5f;
            loopSound = Sounds.beamPlasma;
            loopSoundVolume = 2.1f;
            requirements(Category.turret, ItemStack.with(Items.copper, 450, Items.lead, 350, Items.graphite, 390, Items.silicon, 360, Items.titanium, 250, Z_Items.umbrium, 370, Items.surgeAlloy, 360));
            shootType = new SparkingContinuousLaserBulletType(125f) {{
                length = 230f;
                width = 7f;  // ★ 激光粗细分级: fallout 最细 (用户调整: 8f → 7f)
                fromBlockChance = 0.12f;
                fromBlockDamage = 23f;
                fromLaserAmount = 0;
                incendChance = 0f;
                fromBlockLen = 2;
                fromBlockLenRand = 5;
            }};
            // ★ 使用游戏内置液体强化系统: 水 60/秒 → 120%, 冷冻液 60/秒 → 145%
            coolantMultiplier = 2.5f;
            coolant = consume(new ConsumeLiquidFilter(l -> l == mindustry.content.Liquids.water || l == mindustry.content.Liquids.cryofluid, 1f));
        }};

        // ===== catastrophe (PU_V8 L483-505, BigLaserTurret + SparkingContinuousLaserBulletType) =====
        catastrophe = new BigLaserTurret("catastrophe") {{
            size = 8;
            health = 11500;  // ★ 梯度调整: 9750 → 11500 (dark 8 格档)
            range = 300f;
            reload = 190f;
            coolantMultiplier = 0.6f;
            shootCone = 40f;
            shootDuration = 320f;
            consumePower(39f);
            shake = 4f;
            firingMoveFract = 0.16f;
            shootEffect = CombatFx.muzzleFlashSmokeBig;
            recoil = 7f;
            heatColor = Pal.lancerLaser;  // ★ 跟随激光弹色, 避免开火时炮管过曝发白
            rotateSpeed = 1.9f;
            shootSound = Sounds.shootSpectre;
            loopSound = Sounds.beamPlasma;
            loopSoundVolume = 2.2f;
            requirements(Category.turret, ItemStack.with(Items.copper, 1250, Items.lead, 1320, Items.graphite, 1100, Items.titanium, 1340, Items.surgeAlloy, 1240, Items.silicon, 1350, Items.thorium, 770, Z_Items.darkAlloy, 370));
            // ★ 使用游戏内置液体强化系统: 水 60/秒 → 120%, 冷冻液 60/秒 → 145%
            coolantMultiplier = 2.5f;
            coolant = consume(new ConsumeLiquidFilter(l -> l == mindustry.content.Liquids.water || l == mindustry.content.Liquids.cryofluid, 1f));
            shootType = new SparkingContinuousLaserBulletType(310f) {{
                length = 340f;
                width = 12f;  // ★ 激光粗细分级: catastrophe (fallout 7 < calamity 11 < catastrophe 12 < extinction 18); 用户调整: 14f → 12f
                // PU132: 四层光束描边 = 基类默认 {2, 1.5, 1, 0.3} × 1.4 (描边层相对光束变细后更显层次)
                strokes = new float[]{2 * 1.4f, 1.5f * 1.4f, 1 * 1.4f, 0.3f * 1.4f};
                incendSpread = 7f;
                incendAmount = 2;
            }};
        }};

        // ===== calamity (PU_V8 L507-529, BigLaserTurret + SparkingContinuousLaserBulletType) =====
        calamity = new BigLaserTurret("calamity") {{
            size = 12;
            health = 28000;  // ★ 梯度调整: 22000 → 28000 (dark 12 格档)
            range = 420f;
            reload = 320f;
            coolantMultiplier = 0.6f;
            shootCone = 23f;
            shootDuration = 360f;
            consumePower(87f);
            shake = 4f;
            firingMoveFract = 0.09f;
            shootEffect = CombatFx.muzzleFlashSmokeBig;
            recoil = 7f;
            heatColor = Pal.lancerLaser;  // ★ 跟随激光弹色, 避免开火时炮管过曝发白
            rotateSpeed = 0.97f;
            shootSound = Sounds.shootMeltdown;  // ★ 原版 Sounds.laserbig, v158 用 shootMeltdown 替代
            loopSound = Sounds.beamPlasma;
            loopSoundVolume = 2.6f;
            requirements(Category.turret, ItemStack.with(Items.copper, 2800, Items.lead, 2970, Items.graphite, 2475, Items.titanium, 3100, Items.surgeAlloy, 2790, Items.silicon, 3025, Items.thorium, 1750, Z_Items.darkAlloy, 1250));
            // ★ 使用游戏内置液体强化系统: 水 60/秒 → 120%, 冷冻液 60/秒 → 145%
            coolantMultiplier = 2.5f;
            coolant = consume(new ConsumeLiquidFilter(l -> l == mindustry.content.Liquids.water || l == mindustry.content.Liquids.cryofluid, 1f));
            shootType = new SparkingContinuousLaserBulletType(750f) {{
                length = 450f;
                width = 11f;  // ★ 激光粗细分级: calamity (fallout 8 < calamity 11 < catastrophe 14 < extinction 18)
                // PU132: 四层光束描边 = {2, 1.5, 1, 0.3} × 1.7, 层间距 70
                strokes = new float[]{2 * 1.7f, 1.5f * 1.7f, 1 * 1.7f, 0.3f * 1.7f};
                spaceMag = 70f;
                lightStroke = 70f;
                fromBlockChance = 0.5f;
                fromBlockDamage = 34f;
                fromLaserChance = 0.8f;
                fromLaserDamage = 32f;
                fromLaserAmount = 3;
                fromLaserLen = 5;
                fromLaserLenRand = 7;
                incendChance = 0.6f;
                incendSpread = 9f;
                incendAmount = 2;
            }};
        }};

        // ===== extinction (PU_V8 L531-554, BigLaserTurret + SparkingContinuousLaserBulletType) =====
        extinction = new BigLaserTurret("extinction") {{
            requirements(Category.turret, ItemStack.with(Items.copper, 3800, Items.lead, 4100, Items.graphite, 3200, Items.titanium, 4200, Items.surgeAlloy, 3800, Items.silicon, 4300, Items.thorium, 2400, Z_Items.darkAlloy, 1700, Z_Items.terminum, 900, Z_Items.terminaAlloy, 500));
            size = 14;
            health = 38000;  // ★ 梯度调整: 29500 → 38000 (dark 14 格终档)
            range = 520f;
            reload = 380f;
            coolantMultiplier = 0.4f;
            shootCone = 12f;
            shootDuration = 360f;
            consumePower(175f);
            shake = 4f;
            firingMoveFract = 0.09f;
            shootEffect = CombatFx.muzzleFlashSmokeBig;
            recoil = 7f;
            heatColor = Pal.lancerLaser;  // ★ 跟随激光弹色, 避免开火时炮管过曝发白
            rotateSpeed = 0.82f;
            shootSound = Z_Sounds.extinctionShoot;  // ★ 原版 UnitySounds.extinctionShoot (dark/extinction-shoot.ogg)
            loopSound = Z_Sounds.beamIntenseHighpitchTone;  // ★ 原版 UnitySounds.beamIntenseHighpitchTone (dark/beam-intense-highpitch-tone.ogg)
            loopSoundVolume = 2f;
            // ★ 使用游戏内置液体强化系统: 水 60/秒 → 120%, 冷冻液 60/秒 → 145%
            coolantMultiplier = 2.5f;
            coolant = consume(new ConsumeLiquidFilter(l -> l == mindustry.content.Liquids.water || l == mindustry.content.Liquids.cryofluid, 1f));
            shootType = new SparkingContinuousLaserBulletType(1000f) {{
                length = 560f;
                // PU132: 四层光束描边 = {2, 1.5, 1, 0.3} × 2.2, 层间距 70
                strokes = new float[]{2f * 2.2f, 1.5f * 2.2f, 2.2f, 0.3f * 2.2f};
                spaceMag = 70f;
                lightStroke = 90f;
                width = 18f;  // ★ 激光粗细分级: extinction 最粗 (fallout 8 < calamity 11 < catastrophe 14 < extinction 18)
                fromBlockChance = 0.5f;
                fromBlockDamage = 76f;
                fromBlockAmount = 4;  // ★ 补齐 PU132: extinction 一次从炮口引 4 道闪电
                fromLaserChance = 0.8f;
                fromLaserDamage = 46f;
                fromLaserAmount = 4;
                fromLaserLen = 10;
                fromLaserLenRand = 7;
                incendChance = 0.7f;
                incendSpread = 9f;
                incendAmount = 2;
                extinction = true;
            }};
        }};

        // ★ create-dirium 顶档弹药已显式写进三座炮台的弹药表 (apparition 189 / ghost 202 /
        //   banshee 287.55, 各为自身钍弹 ×1.35, dirium 本色, 无追踪/无射速削减)。
        //   不再走 Z_VanillaAmmo.injectStrongest 自动扫描: banshee 弹药表含 create-terminum
        //   超模定制弹 (6666.6), 自动扫描会误把它当"最强模板"拷贝 —— dirium 弹因此继承
        //   追踪/穿透/射速削减且颜色被 40% 混色染花 (此问题已修, 显式定义杜绝复发)。
    }

    /** light 派系 12 个炮台 (PU132 顺序: photon, graviton, electron, proton, neutron, gluon, w-boson, z-boson, higgs-boson, singularity, muon, ephemeron) */
    public static void loadLight() {
        // ===== photon (激光炮, PU132 L590-610) =====
        // PU132: LaserTurret + LaserBulletType
        photon = new LaserTurret("photon") {{
            requirements(Category.turret, ItemStack.with(Items.lead, 50, Items.silicon, 35, Z_Items.luminum, 65, Items.titanium, 65));
            size = 2;
            health = 1280;
            reload = 100f;
            shootCone = 30f;
            range = 120f;
            consumePower(4.5f);
            heatColor = Pal.turretHeat;
            loopSound = Sounds.beamLustre;  // ★ 原版 Sounds.respawning, v158 无此音效用 beamLustre 替代
            shootType = new ContinuousLaserBulletType(12f) {{  // ★ 梯度调整: 16 → 12 (T1 基线上限)
                incendChance = -1f;
                length = 130f;
                width = 4f;
                colors = new Color[]{Pal.lancerLaser.cpy().a(3.75f), Pal.lancerLaser, Color.valueOf("cfe6ff")};
                // ★ PU132 原版三层细光束 strokes = {0.92, 0.6, 0.28}
                //   v158 原生类用 lerp(strokeFrom, strokeTo, i/(n-1)) 表示各层粗细:
                //   0.92 / 0.6 / 0.28 → strokeFrom=0.92, strokeTo=0.28 (中层自动=0.6)
                strokeFrom = 0.92f;
                strokeTo = 0.28f;
                lightColor = hitColor = Pal.lancerLaser;
            }};
        }};

        // ===== graviton (重力子激光炮, PU132 L611-631) =====
        // ★完整移植 PU132: GravitonLaserBulletType - 牵引激光 (吸引敌方单位)
        graviton = new LaserTurret("graviton") {{
            requirements(Category.turret, ItemStack.with(Items.lead, 110, Items.graphite, 90, Items.silicon, 70, Z_Items.luminum, 180, Items.titanium, 135));
            size = 3;
            health = 3200;  // ★ 梯度调整: 2780 → 3200
            reload = 140f;  // ★ 梯度调整: 150 → 140 (牵引光束小幅加速)
            recoil = 2f;  // ★ 原版 recoilAmount=2f
            shootCone = 30f;
            range = 230f;
            consumePower(5.75f);
            heatColor = Pal.turretHeat;
            loopSound = Z_Sounds.xenoBeam;  // ★ 原版 UnitySounds.xenoBeam (advance/xeno-beam.ogg)
            shootType = new GravitonLaserBulletType(8f) {{
                length = 260f;
                knockback = -5f;  // ★ 重力吸引: 负值拉向炮台
                incendChance = -1f;
                // ★ PU132 原版: 较细的半透明激光 colors = {advanceDark.a(0.1f), lancerLaser.a(0.2f)}
                colors = new Color[]{Color.valueOf("3a3a4c").cpy().a(0.1f), Pal.lancerLaser.cpy().a(0.2f)};
                strokes = new float[]{2.4f, 1.8f};
                width = 9f;
            }};
        }};

        // ===== electron (T1 电力炮, PU132 L632-662) =====
        // PU132: BasicBulletType(9f, 34f) + electric-shell 贴图 + lancerLaser 颜色
        // 简化: 移除 blueTriangleTrail 特效 (PU132 自定义)
        electron = new BoostPowerTurret("electron") {{
            requirements(Category.turret, ItemStack.with(Items.lead, 110, Items.silicon, 75, Z_Items.luminum, 165, Items.titanium, 125));
            size = 3;
            health = 2540;
            reload = 40f;  // ★ 梯度调整: 60 → 40 (T2 输出必须高于 T1 photon)
            range = 170f;
            consumePower(6.6f);
            heatColor = Pal.turretHeat;
            shootEffect = ShootEffect.blueTriangleShoot;
            shootSound = Sounds.shootArc;  // ★ v158 无 Sounds.pew, 用 shootArc (电弧炮音效) 替代
            // ★ 自定义液体强化: 水 135%, 冷冻液 185%
            coolant = consume(new ConsumeLiquidFilter(l -> l == mindustry.content.Liquids.water || l == mindustry.content.Liquids.cryofluid, 1f));
            coolantBoost.put(mindustry.content.Liquids.water, 0.35f);      // 135%
            coolantBoost.put(mindustry.content.Liquids.cryofluid, 0.85f);  // 185%
            shootType = new BasicBulletType(9f, 65f) {{
                lifetime = 22f;
                // ★ 用户调整: 子弹加大 (12×19 → 17×26), 伤害 34 → 65
                width = 17f;
                height = 26f;
                shrinkX = 0f;
                shrinkY = 0f;
                backColor = lightColor = hitColor = Pal.lancerLaser;
                frontColor = Color.white;
                hitEffect = HitEffect.electronHit;
                // ★ 用户调整: 命中施加 create-weaken 状态 2 秒
                status = Z_StatusEffects.weaken;
                statusDuration = 2f * 60f;
            }

            // PU132: 飞行中每 2~3.5tick 撒蓝三角拖尾
            @Override
            public void update(mindustry.gen.Bullet b){
                super.update(b);
                if(b.timer(0, 2f + b.fslope() * 1.5f)){
                    ParticleFx.blueTriangleTrail.at(b.x, b.y, b.rotation());
                }
            }
        };
        }};

        // ===== proton (T2 质子炮, PU132 L664-705) =====
        // PU132: ArtilleryBulletType(8f, 44f) + electric-shell + 闪电扩散
        // 简化: 保留 lightning 字段 (v158 支持)
        proton = new PowerTurret("proton") {{
            requirements(Category.turret, ItemStack.with(Items.lead, 110, Items.silicon, 75, Z_Items.luminum, 165, Items.titanium, 135));
            size = 4;
            health = 3200;  // ★ 梯度调整: 2540 → 3200
            reload = 50f;  // ★ 梯度调整: 60 → 50
            range = 245f;
            shootCone = 20f;
            heatColor = Pal.turretHeat;
            // ★ 用户调整: 转速比原版 (1.5) 稍快一点点
            rotateSpeed = 1.85f;
            recoil = 4f;
            consumePower(4.9f);
            targetAir = false;
            shootEffect = ShootEffect.blueTriangleShoot;
            shootType = new ArtilleryBulletType(8f, 90f) {{
                lifetime = 35f;
                width = 18f;
                splashDamage = 125f;
                splashDamageRadius = 45f;
                height = 27f;
                shrinkX = 0f;
                shrinkY = 0f;
                hitSize = 15f;
                hitEffect = HitEffect.protonHit;
                hittable = false;
                // ★ 修复"炮弹只能飞到射程最远处": 原 collides=false 使炮弹穿过沿途目标,
                //   只有落点爆炸才能造成伤害。开启碰撞后沿弹道命中敌人/建筑,
                //   scaleLife 仍保证没有碰撞时在瞄准点起爆。
                collides = true;
                collidesTiles = true;
                collidesAir = false;
                backColor = lightColor = hitColor = lightningColor = Pal.lancerLaser;
                frontColor = Color.white;
                lightning = 3;
                lightningDamage = 25f;
                lightningLength = 10;
                lightningLengthRand = 6;
            }

            // PU132: 飞行中每 2~3.5tick 撒蓝三角拖尾
            @Override
            public void update(mindustry.gen.Bullet b){
                super.update(b);
                if(b.timer(0, 2f + b.fslope() * 1.5f)){
                    ParticleFx.blueTriangleTrail.at(b.x, b.y, b.rotation());
                }
            }
        };
        }};

        // ===== neutron (T3 中子炮, PU132 L707-746) =====
        // PU132: FlakBulletType(8.7f, 7f) + electric-shell
        neutron = new PowerTurret("neutron") {{
            requirements(Category.turret, ItemStack.with(Items.lead, 110, Items.silicon, 75, Z_Items.luminum, 165, Items.titanium, 135));
            size = 4;
            health = 3600;  // ★ 梯度调整: 2520 → 3600
            reload = 9f;  // ★ 梯度调整: 10 → 9
            range = 235f;
            shootCone = 20f;
            heatColor = Pal.turretHeat;
            rotateSpeed = 3.9f;
            recoil = 4f;
            consumePower(4.9f);
            inaccuracy = 3.4f;
            shootEffect = ShootEffect.blueTriangleShoot;
            shootType = new FlakBulletType(8.7f, 18f) {{
                lifetime = 30f;
                width = 8f;
                height = 14f;
                splashDamage = 28f;
                splashDamageRadius = 34f;
                shrinkX = 0f;
                shrinkY = 0f;
                hitSize = 7f;
                hitEffect = HitEffect.neutronHit;
                collides = true;
                collidesGround = true;
                hittable = false;
                backColor = lightColor = hitColor = Pal.lancerLaser;
                frontColor = Color.white;
            }

            // PU132: 飞行中每 2~3.5tick 撒蓝三角拖尾
            @Override
            public void update(mindustry.gen.Bullet b){
                super.update(b);
                if(b.timer(0, 2f + b.fslope() * 1.5f)){
                    ParticleFx.blueTriangleTrail.at(b.x, b.y, b.rotation());
                }
            }
        };
        }};

        // ===== gluon (T4 胶子炮, PU132 L748-763) =====
        // PU132: UnityBullets.gluonEnergyBall (复杂自定义子弹)
        // 简化: 用 BasicBulletType 替代, 移除自定义特效
        gluon = new PowerTurret("gluon") {{
            requirements(Category.turret, ItemStack.with(Items.silicon, 300, Z_Items.luminum, 430, Items.titanium, 190, Items.thorium, 110, Z_Items.lightAlloy, 15));
            size = 4;
            health = 6500;  // ★ 梯度调整: 5000 → 6500 (T5 能量球)
            reload = 60f;  // ★ 梯度调整: 90 → 60
            coolantMultiplier = 3f;
            shootCone = 30f;
            range = 480f;  // 统一改为60格显示  // 统一改为50格显示
            heatColor = Pal.turretHeat;
            rotateSpeed = 4.3f;
            recoil = 2f;
            consumePower(14f);  // ★ 梯度调整: 1.9 → 14 (4 格长射程炮台耗电过低)
            shootSound = Z_Sounds.gluonShoot;  // ★ 原版 UnitySounds.gluonShoot (light/gluon-shoot.ogg)
            // ★ 使用游戏内置液体强化系统: 水 60/秒 → 120%, 冷冻液 60/秒 → 145%
            coolantMultiplier = 2.5f;
            coolant = consume(new ConsumeLiquidFilter(l -> l == mindustry.content.Liquids.water || l == mindustry.content.Liquids.cryofluid, 1f));
            shootType = new BasicBulletType(8f, 100f) {{
                // ★ 射程一致性修复: PU132 原版 drag=0.03f + hitSize=9f, 移植时丢失导致
                //   弹丸无减速直飞 8*60=480 (超出 range=200 的显示圈两倍多);
                //   补回 drag 后实际飞行 ≈8*(1-0.97^50)/0.03 ≈ 208, 与显示圈吻合
                drag = 0.03f;
                hitSize = 9f;
                lifetime = 50f;
                width = 16f;
                height = 16f;
                // ★ 用户调整: 伤害 60 → 100, 命中/消散时小范围爆炸
                splashDamage = 80f;  // ★ 梯度调整: 60 → 80
                splashDamageRadius = 60f;
                // ★ PU132 原版: 能量球命中/消散后变为一个小漩涡 (GluonWhirlBulletType),
                //   而不是爆炸闪电; 漩涡会持续吸引并伤害范围内单位。
                shrinkX = 0f;
                shrinkY = 0f;
                backColor = lightColor = hitColor = Pal.lancerLaser;
                frontColor = Color.white;
                hitEffect = CombatFx.laserHit;
                despawnEffect = Fx.none;
            }

            @Override
            public void update(mindustry.gen.Bullet b) {
                super.update(b);
                // ★ 特殊目标(targetable/hittable=false 的支援单位)不会触发引擎碰撞判定,
                //   能量球会直接穿过它们; 这里补一次"任意敌方单位"接近判定,
                //   让漩涡在特殊目标处也能正常生成 (remove → despawned → 生成漩涡)
                if (b.isAdded() && Z_Bullets.anyEnemyWithin(b.team, b.x, b.y, 20f)) {
                    b.remove();
                }
            }

            @Override
            public void despawned(mindustry.gen.Bullet b) {
                super.despawned(b);
                Z_Bullets.gluonWhirl.create(b, b.x, b.y, 0f);
            }
        };
        }};

        // ===== wBoson (PU_V8 L765-838, PowerTurret + DecayBasicBulletType) =====
        wBoson = new PowerTurret("w-boson") {{
            requirements(Category.turret, ItemStack.with(Items.silicon, 300, Z_Items.luminum, 430, Items.titanium, 190, Items.thorium, 110, Z_Items.lightAlloy, 15));
            health = 5200;  // ★ 梯度调整: 4000 → 5200
            size = 5;
            reload = 50f;  // ★ 梯度调整: 90 → 50 (T5 输出必须高于 T3/T4)
            range = 275f;  // ★ 档位重排: 原 250, 抬到 275 保证 5 格炮台 > proton(245)/neutron(235)
            rotateSpeed = 2.5f;
            shootCone = 20f;
            heatColor = Pal.turretHeat;
            // v158 无 chargeTime/chargeEffect/chargeBeginEffect 字段, 用 shoot.firstShotDelay 替代充能时间
            shoot.firstShotDelay = 38f;
            // ★ 用户调整: 原版无蓄力音效, 删除 chargeSound (仅保留发射音)
            // ★ 修复: shootSound 之前未设置, 导致充能音结束后子弹静默发射
            shootSound = Z_Sounds.wbosonShoot;
            consumePower(8.6f);
            shootType = new DecayBasicBulletType(8.5f, 100f) {{  // ★ 梯度调整: 80 → 100 (T5 主弹)
                drag = 0.026f;
                lifetime = 48f;
                hittable = absorbable = collides = false;
                backColor = trailColor = hitColor = lightColor = Pal.lancerLaser;
                shootEffect = smokeEffect = Fx.none;
                hitEffect = CombatFx.laserHit;
                despawnEffect = HitEffect.lightHitLarge;
                frontColor = Color.white;
                // PU132 decayEffect: 主弹沿途撒衰变小拖尾
                decayEffect = ParticleFx.wBosonEffectLong;
                height = 13f;
                width = 12f;
                decayBullet = new BasicBulletType(4.8f, 40f) {{  // ★ 梯度调整: 30 → 40 (衰变碎片)
                    drag = 0.04f;
                    lifetime = 18f;
                    pierce = true;
                    pierceCap = 3;
                    height = 9f;
                    width = 8f;
                    backColor = trailColor = hitColor = lightColor = Pal.lancerLaser;
                    hitEffect = CombatFx.laserHit;
                    despawnEffect = HitEffect.wBosonDecayHit;
                    frontColor = Color.white;
                    hittable = false;
                }

                // PU132: 衰变子弹 80% 概率撒短拖尾
                @Override
                public void update(mindustry.gen.Bullet b){
                    super.update(b);
                    if(Mathf.chance(0.8f)){
                        ParticleFx.wBosonEffect.at(b, b.rotation() + 180f);
                    }
                }};
                fragBullet = decayBullet;
                fragBullets = 12;
                fragVelocityMin = 0.75f;
                fragVelocityMax = 1.25f;
                fragLifeMin = 1.2f;
                fragLifeMax = 1.3f;
            }};
        }};

        // ===== zBoson (PU_V8 L840-889, RampupPowerTurret + VelocityLaserBoltBulletType) =====
        zBoson = new RampupPowerTurret("z-boson") {{
            requirements(Category.turret, ItemStack.with(Items.silicon, 290, Z_Items.luminum, 430, Items.titanium, 190, Items.thorium, 120, Z_Items.lightAlloy, 15));
            health = 5200;  // ★ 梯度调整: 4000 → 5200
            size = 5;
            reload = 40f;
            range = 265f;  // ★ 档位重排: 原 230, 抬到 265 (原值比 4 格的 proton/neutron 还低)
            shootCone = 20f;
            heatColor = Pal.turretHeat;
            rotateSpeed = 2.7f;
            recoil = 2f;
            consumePower(10f);  // ★ 梯度调整: 3.6 → 10 (5 格炮台耗电不应低于 3 格)
            targetAir = true;
            shootSound = Z_Sounds.zbosonShoot;  // ★ 原版 UnitySounds.zbosonShoot (light/zboson-shoot.ogg)
            // ★ 用户调整: 射速增长 (ramp) 调慢, speedInc 0.2 → 0.12 (每次装填累计的射速加成减半)
            speedInc = 0.12f;
            shoot = new ShootAlternate(2);
            shoot.shots = 2;
            ((ShootAlternate)shoot).spread = 14f;
            inaccuracy = 2.3f;
            // ★ 自定义液体强化: 水 135%, 冷冻液 185%
            coolant = consume(new ConsumeLiquidFilter(l -> l == mindustry.content.Liquids.water || l == mindustry.content.Liquids.cryofluid, 1f));
            coolantBoost.put(mindustry.content.Liquids.water, 0.35f);      // 135%
            coolantBoost.put(mindustry.content.Liquids.cryofluid, 0.85f);  // 185%

            lightning = true;
            lightningThreshold = 12f;
            baseLightningLength = 16;
            lightningLengthDec = 1;
            baseLightningDamage = 18f;
            lightningDamageDec = 1f;

            barBaseY = -10.75f;
            barLength = 20f;

            shootType = new VelocityLaserBoltBulletType(9.5f, 80f) {{  // ★ 梯度调整: 60 → 80 (双管 T5)
                splashDamage = 8f;
                splashDamageRadius = 16f;
                drag = 0.005f;
                lifetime = 27f;
                hitSize = 8f;
                shootEffect = smokeEffect = Fx.none;
                hitEffect = CombatFx.laserHit;
                hittable = false;
            }};
        }};

        // ===== higgsBoson (PU_V8 L891-924, PowerTurret + RoundLaserBulletType) =====
        higgsBoson = new BoostPowerTurret("higgs-boson") {{
            requirements(Category.turret, ItemStack.with(Items.silicon, 290, Z_Items.luminum, 430, Items.titanium, 190, Items.thorium, 120, Z_Items.lightAlloy, 20));
            size = 6;
            health = 8000;  // ★ 梯度调整: 6000 → 8000
            // ★ PU132 原版: reloadTime=13 + alternate=true + shots=2 + spread=17.25
            //   → 每次只发 1 颗, 双炮管交替 (v158 用 ShootAlternate + shots=1 复刻)
            reload = 13f;
            shoot = new ShootAlternate(17.25f);
            range = 300f;  // ★ 档位重排: 原 260, 抬到 300 保证 6 格炮台 > 5 格的 wBoson(275)/zBoson(265)
            shootCone = 20f;
            heatColor = Pal.turretHeat;
            rotateSpeed = 2.2f;
            recoil = 1.5f;
            consumePower(16f);  // ★ 梯度调整: 10.4 → 16 (6 格以上耗电抬升)
            shootSound = Z_Sounds.higgsBosonShoot;  // ★ 原版 UnitySounds.higgsBosonShoot (light/higgs-boson-shoot.ogg)
            // ★ 自定义液体强化: 水 135%, 冷冻液 185%
            coolant = consume(new ConsumeLiquidFilter(l -> l == mindustry.content.Liquids.water || l == mindustry.content.Liquids.cryofluid, 1f));
            coolantBoost.put(mindustry.content.Liquids.water, 0.35f);      // 135%
            coolantBoost.put(mindustry.content.Liquids.cryofluid, 0.85f);  // 185%
            shootType = new RoundLaserBulletType(165f) {{  // ★ 用户调整: 伤害 120 → 165 (加强)
                length = 270f;
                width = 5.8f;
                hitSize = 13f;
                drawSize = 460f;
                shootEffect = Fx.none;
                smokeEffect = Fx.none;
            }};
        }};

        // ===== singularity (PU_V8 L926-949, PowerTurret + singularityEnergyBall -> 黑洞子弹) =====
        // ★完整移植 PU_V8 singularityEnergyBall + SingularityBulletType:
        //  - 能量球飞向目标位置, 接近敌人(20f内)或到达寿命终点时移除
        //  - despawned() 创建黑洞子弹 (SingularityBulletType)
        //  - 黑洞: 吸引范围内敌方单位 + 摧毁建筑 + 多层旋转尖刺光球渲染
        //  - 添加着色器扭曲效果，参考FlameOut BlackHoleAttack
        singularity = new BoostPowerTurret("singularity") {{
            requirements(Category.turret, ItemStack.with(Items.silicon, 290, Z_Items.luminum, 430, Items.titanium, 190, Items.thorium, 120, Z_Items.lightAlloy, 20));
            size = 7;
            health = 12000;  // ★ 梯度调整: 9800 → 12000
            reload = 180f;  // ★ 梯度调整: 220 → 180
            shootCone = 30f;
            range = 310f;
            heatColor = Pal.turretHeat;
            rotateSpeed = 3.3f;
            // ★ 自定义液体强化: 水 135%, 冷冻液 185%
            coolant = consume(new ConsumeLiquidFilter(l -> l == mindustry.content.Liquids.water || l == mindustry.content.Liquids.cryofluid, 1f));
            coolantBoost.put(mindustry.content.Liquids.water, 0.35f);      // 135%
            coolantBoost.put(mindustry.content.Liquids.cryofluid, 0.85f);  // 185%
            recoil = 6f;
            consumePower(39.3f);
            shootSound = Z_Sounds.singularityShoot;
            shootType = new BasicBulletType(6.6f, 700f) {  // ★ 用户调整: 伤害 500 → 700 (加强); 速度保持 PU 原版 6.6
                {
                    lifetime = 110f;
                    drag = 0.018f;
                    pierce = pierceBuilding = true;
                    hitSize = 9f;
                    despawnEffect = hitEffect = Fx.none;
                    backColor = Pal.lancerLaser;
                    frontColor = Color.white;
                }

                @Override
                public void update(mindustry.gen.Bullet b) {
                    super.update(b);
                    // 接近敌人时移除, 触发 despawned() 创建黑洞
                    // ★ 特殊目标(targetable/hittable=false 的支援单位)不会被碰撞判定和 closestTarget 看到,
                    //   改用"半径内任意敌方单位"判定, 保证黑洞在特殊目标处也能正常生成
                    if (Z_Bullets.anyEnemyWithin(b.team, b.x, b.y, 20f)) {
                        b.remove();
                    }
                    // PU132: 每 2~3.5tick 撒六边形光尾 (半径随速度)
                    if (b.timer.get(0, 2f + b.fslope() * 1.5f)) {
                        ParticleFx.lightHexagonTrail.at(b.x, b.y, 1f + b.fslope() * 4f, backColor);
                    }
                }

                @Override
                public void despawned(mindustry.gen.Bullet b) {
                    super.despawned(b);
                    // 创建黑洞子弹 (原版: singularityBlackHole.create(b, b.x, b.y, 0f))
                    SingularityBulletType blackHole = new SingularityBulletType(700f);  // ★ 用户调整: 伤害 500 → 700 (加强)
                    blackHole.lifetime = 3.5f * 60f;
                    blackHole.hitSize = 19f;
                    blackHole.radius = 230f;  // 黑洞影响范围
                    blackHole.tileDamage = 200f;  // ★ 用户调整: 建筑伤害 150 → 200
                    blackHole.force = 8f;  // 吸引力
                    blackHole.scaledForce = 5f;  // 飞行单位额外吸引力
                    blackHole.create(b, b.x, b.y, 0f);
                }

                @Override
                public void draw(mindustry.gen.Bullet b) {
                    arc.graphics.g2d.Draw.color(Pal.lancerLaser);
                    arc.graphics.g2d.Fill.circle(b.x, b.y, 7f + b.fout() * 1.5f);
                    arc.graphics.g2d.Draw.color(Color.valueOf("cfe6ff"));
                    arc.graphics.g2d.Fill.circle(b.x, b.y, 5.5f + b.fout());
                    
                    // 应用黑洞着色器扭曲效果
                    if (Vars.state.isPaused() || Vars.state.isEditor()) return;
                    
                    // 简化的着色器效果：在黑洞周围添加扭曲视觉效果
                    arc.graphics.g2d.Draw.color(Pal.lancerLaser, 0.3f);
                    for (int i = 0; i < 3; i++) {
                        float radius = 15f + i * 10f + arc.util.Time.time * 20f;
                        arc.graphics.g2d.Lines.circle(b.x, b.y, radius);
                    }
                    Draw.color();
                }
            };
        }};

        // ===== muon (PU_V8 L951-987, PowerTurret + RoundLaserBulletType) =====
        muon = new BoostPowerTurret("muon") {{
            requirements(Category.turret, ItemStack.with(Items.silicon, 290, Z_Items.luminum, 430, Items.titanium, 190, Items.thorium, 120, Z_Items.lightAlloy, 25));
            size = 8;
            health = 15000;  // ★ 梯度调整: 9800 → 15000 (T8 必须明显高于 T7)
            range = 340f;  // ★ 档位重排: 原 310 (与 7 格的 singularity 相同), 抬到 340
            shoot = new ShootSpread(9, 12f);
            shoot.shots = 9;
            reload = 90f;
            shootCone = 80f;
            consumePower(44f);  // ★ 梯度调整: 18 → 44 (T8 火力对应耗电)
            shake = 5f;
            recoil = 8f;
            shootY = size * tilesize / 2f - 8f;
            shootSound = Z_Sounds.muonShoot;  // ★ 原版 UnitySounds.muonShoot (light/muon-shoot.ogg)
            // ★ 自定义液体强化: 水 135%, 冷冻液 185%
            coolant = consume(new ConsumeLiquidFilter(l -> l == mindustry.content.Liquids.water || l == mindustry.content.Liquids.cryofluid, 1f));
            coolantBoost.put(mindustry.content.Liquids.water, 0.35f);      // 135%
            coolantBoost.put(mindustry.content.Liquids.cryofluid, 0.85f);  // 185%
            rotateSpeed = 1.9f;
            heatColor = Pal.turretHeat;
            shootType = new RoundLaserBulletType(400f) {{
                length = 330f;
                width = 3.8f;
                hitSize = 13f;
                hitEffect = CombatFx.laserHit;
                despawnEffect = Fx.none;
                drawSize = 460f;
                shootEffect = CombatFx.lightningShoot;
                smokeEffect = Fx.none;
            }};
        }};

        // ===== ephemeron (PU_V8 L989-1035, PowerTurret + EphemeronBulletType) =====
        ephemeron = new BoostPowerTurret("ephemeron") {{
            requirements(Category.turret, ItemStack.with(Items.silicon, 290, Z_Items.luminum, 430, Items.titanium, 190, Items.thorium, 120, Z_Items.lightAlloy, 25));
            size = 8;
            health = 15000;  // ★ 梯度调整: 9800 → 15000 (T8 必须明显高于 T7)
            range = 440f;   // ★ 55 格 (55 × 8px); 配合下方 scaleLife=true, 子弹在瞄准点即消散
            reload = 70f;
            consumePower(48f);  // ★ 梯度调整: 26 → 48 (T8 火力对应耗电)
            shake = 2f;
            recoil = 4f;
            shootSound = Z_Sounds.ephemeronShoot;  // ★ 原版 UnitySounds.ephemeronShoot (light/ephemeron-shoot.ogg)
            rotateSpeed = 1.9f;
            heatColor = Pal.turretHeat;
            // v158 无 chargeTime/chargeBeginEffect 字段, 用 shoot.firstShotDelay 替代充能时间
            shoot.firstShotDelay = 80f;
            //chargeSound = Sounds.shootLancer;
            // ★ 自定义液体强化: 水 135%, 冷冻液 185%
            coolant = consume(new ConsumeLiquidFilter(l -> l == mindustry.content.Liquids.water || l == mindustry.content.Liquids.cryofluid, 1f));
            coolantBoost.put(mindustry.content.Liquids.water, 0.35f);      // 135%
            coolantBoost.put(mindustry.content.Liquids.cryofluid, 0.85f);  // 185%

            // ★ 自定义建造实体: 让充能光球跟随炮塔转动
            //   原版 TurretBuild.shoot() 生成 chargeEffect 时调用 at(x, y, rotation) (不带 data),
            //   特效因此得不到父实体, 充能期间炮塔转动但光球留在原地。
            //   这里临时把 chargeEffect 置为 Fx.none 屏蔽父类的生成, 再由本方法带 this(炮塔) 重新生成。
            buildType = () -> new BoostPowerTurretBuild(){
                @Override
                protected void shoot(BulletType type){
                    Effect charge = type.chargeEffect;
                    type.chargeEffect = Fx.none;
                    super.shoot(type);
                    type.chargeEffect = charge;

                    if(charge != null && charge != Fx.none && shoot.firstShotDelay > 0f){
                        charge.at(
                            x + Angles.trnsx(rotation - 90f, shootX, shootY),
                            y + Angles.trnsy(rotation - 90f, shootX, shootY),
                            rotation, this);
                    }
                }
            };

            shootType = new EphemeronBulletType(7.7f, 210f) {{
                lifetime = 150f;
                hitSize = 12f;
                pierce = true;
                collidesTiles = false;
                // ★ PU132 原版此弹设了 scaleVelocity = true (v159 改名为 scaleLife):
                //   子弹寿命按"炮口到瞄准点距离 / 射程"缩放, 落点正好在瞄准点,
                //   不会按 speed × lifetime 一路飞出射程圈 (攻击距离 = 速度 × 存在时间)。
                scaleLife = true;
                shootEffect = CombatFx.lightningShoot;
                hitEffect = CombatFx.laserHit;
                despawnEffect = smokeEffect = Fx.none;
                // v158 充能特效在 BulletType.chargeEffect 上 (原 PU_V8 block.chargeBeginEffect)
                chargeEffect = ChargeFx.ephmeronCharge;

                positive = new EphemeronPairBulletType(60f) {{  // ★ 梯度调整: 45 → 60 (正离子分裂弹)
                    positive = true;
                    frontColor = Pal.lancerLaser;
                    backColor = Color.white;
                    lifetime = 90f + Mathf.random(120f);  // 1.5~3秒随机存在时间
                }};

                negative = new EphemeronPairBulletType(60f) {{  // ★ 梯度调整: 45 → 60 (负离子分裂弹)
                    frontColor = Color.white;
                    backColor = Pal.lancerLaser;
                    lifetime = 90f + Mathf.random(120f);  // 1.5~3秒随机存在时间
                }};
            }};
        }};
    }

    /** imber 派系 7 个炮台 (PU132 顺序: orb, shockwire, current, plasma, electrobomb, shielder, orb-turret) */
    public static void loadImber() {
        // ===== orb (PU_V8 L1164-1186, PowerTurret + 自定义orb子弹) =====
        // PU_V8: orb 子弹带闪电攻击附近敌人
        orb = new BoostPowerTurret("orb") {{
            requirements(Category.turret, ItemStack.with(Items.copper, 55, Items.lead, 30, Items.graphite, 25, Items.silicon, 35, Z_Items.imberium, 20));
            size = 2;
            health = 560;  // ★ 梯度调整: 480 → 560
            range = 145f;
            reload = 120f;  // ★ 梯度调整: 130 → 120
            shootCone = 0.1f;
            shoot.shots = 1;
            inaccuracy = 12f;
            // v158 无 chargeTime/chargeEffects/chargeMaxDelay/chargeEffect/chargeBeginEffect 字段, 用 shoot.firstShotDelay 替代充能时间
            shoot.firstShotDelay = 65f;
            //chargeSound = Sounds.shootLancer;  // 移除蓄力音效，原版PU没有
            consumePower(4.2069f);
            targetAir = false;
            // ★ 自定义液体强化: 水 135%, 冷冻液 185%
            coolant = consume(new ConsumeLiquidFilter(l -> l == mindustry.content.Liquids.water || l == mindustry.content.Liquids.cryofluid, 1f));
            coolantBoost.put(mindustry.content.Liquids.water, 0.35f);      // 135%
            coolantBoost.put(mindustry.content.Liquids.cryofluid, 0.85f);  // 185%
            shootType = new BulletType() {
                {
                    lifetime = 240;
                    speed = 1.24f;
                    damage = 23;
                    pierce = true;
                    hittable = false;
                    hitEffect = HitEffect.orbHit;
                    trailEffect = ParticleFx.orbTrail;
                    trailChance = 0.4f;
                    // PU132 chargeBeginEffect: 充能完成瞬间在炮口播收缩圆点 (v158 充能循环特效不可复刻, 取发射时刻近似)
                    // ★ 改用带 followParent 的版本, 让光球跟随炮台转动/移动 (见下方 buildType 覆写)
                    chargeEffect = ChargeFx.orbCharge;
                }

                @Override
                public void draw(mindustry.gen.Bullet b) {
                    arc.graphics.g2d.Draw.color(Pal.surge);
                    arc.graphics.g2d.Fill.circle(b.x, b.y, 4);
                    arc.graphics.g2d.Draw.color();
                    arc.graphics.g2d.Fill.circle(b.x, b.y, 2.5f);
                }

                @Override
                public void update(mindustry.gen.Bullet b) {
                    super.update(b);
                    if (b.timer.get(1, 7)) {
                        mindustry.entities.Units.nearbyEnemies(b.team, b.x - 5 * tilesize, b.y - 5 * tilesize, 5 * tilesize * 2, 5 * tilesize * 2,
                            unit -> mindustry.entities.Lightning.create(b.team, Pal.surge, Mathf.random(17, 33), b.x, b.y, b.angleTo(unit), Mathf.random(7, 13)));
                    }
                }

                @Override
                public void drawLight(mindustry.gen.Bullet b) {}
            };

            // ★ 自定义建造实体: 让蓄力光球跟随炮台转动/移动
            //   父类 TurretBuild.shoot() 生成 chargeEffect 时调用 at(x, y, rotation) (不带 data),
            //   特效因此得不到父实体, 充能期间炮台转动但光球留在原地。
            //   这里临时把 chargeEffect 置为 Fx.none 屏蔽父类的生成, 再由本方法带 this(炮台) 重新生成。
            buildType = () -> new BoostPowerTurretBuild(){
                @Override
                protected void shoot(BulletType type){
                    Effect charge = type.chargeEffect;
                    type.chargeEffect = Fx.none;
                    super.shoot(type);
                    type.chargeEffect = charge;

                    if(charge != null && charge != Fx.none && shoot.firstShotDelay > 0f){
                        charge.at(
                            x + Angles.trnsx(rotation - 90f, shootX, shootY),
                            y + Angles.trnsy(rotation - 90f, shootX, shootY),
                            rotation, this);
                    }
                }
            };
            shootSound = Sounds.shootLancer;
            heatColor = Pal.turretHeat;
            shootEffect = ShootEffect.orbShoot;
            smokeEffect = Fx.none;
        }};

        // ===== shockwire (PU_V8 L1188-1202, LaserTurret + BeamBulletType) =====
        shockwire = new BoostLaserTurret("shockwire") {{
            requirements(Category.turret, ItemStack.with(Items.copper, 150, Items.lead, 145, Items.titanium, 160, Items.silicon, 130, Z_Items.imberium, 70));
            size = 2;
            health = 1100;  // ★ 梯度调整: 860 → 1100
            range = 165f;  // ★ 射程档位修正: 125 → 165 (原低于 T1 的 orb 145)
            reload = 110f;  // ★ 梯度调整: 140 → 110
            shootCone = 1f;
            inaccuracy = 0f;
            consumePower(6.9420f);
            targetAir = false;
            shootType = new BeamBulletType(120f, 35f) {{
                status = mindustry.content.StatusEffects.shocked;
                statusDuration = 3f * 60f;
                beamWidth = 0.62f;
                lifetime = 24f;  // ★ 梯度调整: 16 → 24 (电弧持续时间, 提升实际覆盖)
                hitEffect = CombatFx.liquidHit;
                castsLightning = true;
                minLightningDamage = damage / 1.8f;
                maxLightningDamage = damage / 1.2f;
                color = Pal.surge;
            }};
            shootSound = Sounds.shootLancer;  // ★ 原版 Sounds.thruster, v158 无此音效
            // ★ 自定义液体强化: 水 135%, 冷冻液 185%
            coolant = consume(new ConsumeLiquidFilter(l -> l == mindustry.content.Liquids.water || l == mindustry.content.Liquids.cryofluid, 1f));
            coolantBoost.put(mindustry.content.Liquids.water, 0.35f);      // 135%
            coolantBoost.put(mindustry.content.Liquids.cryofluid, 0.85f);  // 185%
        }};

        // ===== current (PU_V8 L1204-1222, PowerTurret + LaserBulletType) =====
        // PU_V8: currentStroke = LaserBulletType(450) with lightning
        current = new BoostPowerTurret("current") {{
            requirements(Category.turret, ItemStack.with(Items.copper, 280, Items.lead, 295, Items.silicon, 260, Z_Items.sparkAlloy, 65));
            size = 3;
            health = 3200;  // ★ 梯度调整: 2400 → 3200
            range = 220f;
            reload = 120f;
            shootCone = 0.01f;
            inaccuracy = 0f;
            // v158 无 chargeTime/chargeEffects/chargeMaxDelay 字段, 用 shoot.firstShotDelay 替代充能时间
            shoot.firstShotDelay = 60f;
            consumePower(6.8f);
            // ★ 自定义液体强化: 水 135%, 冷冻液 185%
            coolant = consume(new ConsumeLiquidFilter(l -> l == mindustry.content.Liquids.water || l == mindustry.content.Liquids.cryofluid, 1f));
            coolantBoost.put(mindustry.content.Liquids.water, 0.35f);      // 135%
            coolantBoost.put(mindustry.content.Liquids.cryofluid, 0.85f);  // 185%
            shootType = new LaserBulletType(450f) {{
                lifetime = 65f;
                width = 20f;
                // ★ 射程一致性修复: PU132 原版 length=430 远超 range=220 显示圈 (v132 无
                //   rangeChange 接口, 原版显示圈就骗人); v158 以显示圈为准, 收 length=225
                //   (惯例 range+5), 伤害/宽度不变
                length = 225f;
                lightningSpacing = 35f;
                lightningLength = 5;
                lightningDelay = 1.1f;
                lightningLengthRand = 15;
                lightningDamage = 50f;
                lightningAngleRand = 40f;
                largeHit = true;
                lightColor = lightningColor = Pal.surge;
                sideAngle = 15f;
                sideWidth = 0f;
                sideLength = 0f;
                colors = new Color[]{Pal.surge.cpy(), Pal.surge, Color.valueOf("f4ffc0")};
                // PU132 chargeBeginEffect: 充能圈在发射时刻播 (v158 充能循环特效不可复刻, 取近似)
                // ★ 改用带 followParent 的版本, 让光球跟随炮台转动/移动 (见下方 buildType 覆写)
                chargeEffect = ChargeFx.currentCharge;
            }};

            // ★ 自定义建造实体: 让蓄力光球跟随炮台转动/移动 (原理同 orb)
            buildType = () -> new BoostPowerTurretBuild(){
                @Override
                protected void shoot(BulletType type){
                    Effect charge = type.chargeEffect;
                    type.chargeEffect = Fx.none;
                    super.shoot(type);
                    type.chargeEffect = charge;

                    if(charge != null && charge != Fx.none && shoot.firstShotDelay > 0f){
                        charge.at(
                            x + Angles.trnsx(rotation - 90f, shootX, shootY),
                            y + Angles.trnsy(rotation - 90f, shootX, shootY),
                            rotation, this);
                    }
                }
            };
            shootSound = Sounds.shootMeltdown;  // ★ 原版 Sounds.laserbig, v158 用 shootMeltdown (大型激光射击) 替代
        }};

        // ===== plasma (PU_V8 L1224-1239, PowerTurret + TriangleBulletType) =====
        plasma = new BoostPowerTurret("plasma") {{
            requirements(Category.turret, ItemStack.with(Items.copper, 580, Items.lead, 520, Items.graphite, 410, Items.silicon, 390, Items.surgeAlloy, 180, Z_Items.sparkAlloy, 110));
            size = 4;
            health = 3800;  // ★ 梯度调整: 2800 → 3800
            range = 520f;  // ★ 用户调整: 射击范围改为 65 格 (65 × tilesize 8 = 520)
            reload = 300f;  // ★ 梯度调整: 360 → 300
            recoil = 4f;
            liquidCapacity = 20f;
            shootCone = 1f;
            inaccuracy = 0f;
            consumePower(8.2f);
            // ★ 自定义液体强化: 水 135%, 冷冻液 185%
            coolant = consume(new ConsumeLiquidFilter(l -> l == mindustry.content.Liquids.water || l == mindustry.content.Liquids.cryofluid, 1f));
            coolantBoost.put(mindustry.content.Liquids.water, 0.35f);      // 135%
            coolantBoost.put(mindustry.content.Liquids.cryofluid, 0.85f);  // 185%
            shootType = new TriangleBulletType(13, 10, 4f, 380f) {{
                // ★ 射程一致性: 主子弹飞行距离 = speed 4 × lifetime 130 = 520, 与 range 显示圈吻合
                lifetime = 130f;
                trailWidth = 3.5f;
                trailLength = 14;
                homingPower = 0.06f;
                hitSound = Sounds.explosion;
                hitEffect = HitEffect.plasmaTriangleHit;
                despawnEffect = Fx.none;
                castsLightning = true;
                fragBullet = new TriangleBulletType(11, 10, 4.5f, 90f) {{
                    lifetime = 160f;
                    lifetimeRand = 40f;
                    trailWidth = 3f;
                    trailLength = 8;
                    drag = 0.05f;
                    collides = false;
                    castsLightning = true;
                    shootEffect = ParticleFx.plasmaFragAppear;
                    hitEffect = despawnEffect = ParticleFx.plasmaFragDisappear;
                }};
                fragBullets = 8;
            }};
            shootSound = Sounds.shootToxopidShotgun;
        }};

        // ===== electrobomb (PU_V8 L1241-1266, ItemTurret + surgeBomb) =====
        // PU_V8: ammo(sparkAlloy, surgeBomb) + powerCond
        electrobomb = new BoostItemTurret("electrobomb") {{
            requirements(Category.turret, ItemStack.with(Items.titanium, 360, Items.thorium, 630, Items.silicon, 240, Z_Items.sparkAlloy, 420));
            health = 4600;  // ★ 梯度调整: 3650 → 4600
            size = 5;
            range = 520f;  // ★ 档位重排: 原 480, 抬到 520, 保证 5 格炮台射程不低于 4 格的 plasma(520)
            minRange = 60f;
            reload = 320f;
            shootCone = 20f;
            inaccuracy = 0f;
            targetAir = false;
            shootEffect = Fx.none;
            smokeEffect = Fx.none;
            // ★ 用户调整: 加金色蓄力特效 (与子弹同色 Pal.surge), 充能 60f 后开火
            shoot.firstShotDelay = 60f;
            consumePowerCond(10f, b -> ((mindustry.world.blocks.defense.turrets.Turret.TurretBuild)b).isActive());
            shootSound = Sounds.shootLaser;  // ★ 原版 Sounds.laser, v158 无 laser 用 shootLaser 替代
            // ★ 自定义液体强化: 水 135%, 冷冻液 185%
            coolant = consume(new ConsumeLiquidFilter(l -> l == mindustry.content.Liquids.water || l == mindustry.content.Liquids.cryofluid, 1f));
            coolantBoost.put(mindustry.content.Liquids.water, 0.35f);      // 135%
            coolantBoost.put(mindustry.content.Liquids.cryofluid, 0.85f);  // 185%
            ammo(Z_Items.sparkAlloy, new BasicBulletType(7f, 100f, "large-bomb") {{  // ★ sprite=large-bomb
                width = height = 36f;  // ★ 用户调整: 子弹尺寸调大 (30 → 36)
                backColor = Pal.surge;
                frontColor = Color.white;
                // ★ 用户调整: 金色发光蓄力特效 (颜色与子弹一致)
                chargeEffect = ChargeFx.electrobombCharge;
                mixColorTo = Color.white;  // ★ 原版 mixColorTo
                hitSound = Sounds.explosionTitan;  // ★ v158 无 Sounds.plasmaboom, 用 explosionTitan (钛爆炸) 替代
                despawnShake = 4f;
                collidesAir = false;
                lifetime = 70f;
                despawnEffect = ParticleFx.surgeSplash;
                // ★ 用户调整: 命中特效改 PU132 原版金色涌浪 (与消散特效统一) ——
                //   原 massiveExplosion 自带白色扩散圆 (硬编码白) + 六边形轮廓多边形, 观感难看
                hitEffect = ParticleFx.surgeSplash;
                // ★ 用户调整: 加大碰撞盒 (默认 ~5) —— 子弹接近目标即在命中点爆炸,
                //   不再因擦身而过飞到射程极限 (490px) 才引爆
                hitSize = 16f;
                keepVelocity = false;
                // ★ 修复"锁不到敌人/只打到最远处": scaleLife=true 后, 炮台在发射时按
                //   到目标点的实际距离缩放 lifetime (Turret.shoot → lifeScl), 炮弹正好在
                //   目标位置耗尽寿命并引爆, 而不是固定飞满 70 tick (≈射程末端) 才炸.
                //   配合下方碰撞判定, 沿途擦到目标也会立即引爆, 伤害结算在命中点.
                scaleLife = true;
                // ★ 修复"炮弹只能射到射程最远处": 原先 collides=false 使炮弹不与任何目标碰撞,
                //   只能飞到寿命尽头 (≈射程最远处) 才引爆, 射程内的单位/建筑全部穿过不受伤.
                //   改为允许碰撞: 与地面单位/建筑碰撞即在命中点爆炸.
                //   collidesTiles 必须为 true —— 它同时开启"建筑碰撞检测"(tileRaycast),
                //   设为 false 会让炮弹直接穿过敌方建筑, 只在射程末端爆炸 (表现为"只打到最远处").
                //   地形不会被挡下: 地形阻挡由 collideTerrain/collideFloor 控制 (默认 false).
                collides = true;
                collidesTiles = true;
                splashDamage = 680f;
                splashDamageRadius = 120f;
                lightning = 10;
                lightningDamage = 136f;
                lightningLength = 20;
                spin = 2f;  // ★ 原版 spin (旋转动画)
                shrinkX = 0.7f; shrinkY = 0.7f;  // ★ 原版 shrinkX/Y
                // ★ frag 子弹 (8 个 plasmaFragTriangle)
                fragBullets = 8;
                fragLifeMin = 0.8f; fragLifeMax = 1.1f;
                // ★ v158 BulletType 无 scaleVelocity 字段, 省略 (效果: fragBullet 继承母弹速度)
                fragBullet = new TriangleBulletType(11, 10, 4.5f, 90f) {{
                    lifetime = 160f;
                    lifetimeRand = 40f;
                    trailWidth = 3f; trailLength = 8;
                    drag = 0.05f;
                    collides = false;
                    castsLightning = true;
                    shootEffect = ParticleFx.plasmaFragAppear;
                    hitEffect = despawnEffect = ParticleFx.plasmaFragDisappear;
                }};
            }});
        }};

        // ===== shielder (PU_V8 L1268-1287, ShieldTurret + ShieldBulletType) =====
        shielder = new ShieldTurret("shielder") {{
            requirements(Category.turret, ItemStack.with(Items.copper, 300, Items.lead, 100, Items.titanium, 160, Items.silicon, 240, Z_Items.sparkAlloy, 90));
            size = 3;
            health = 900;
            range = 260;
            reload = 800;
            shootCone = 60;
            inaccuracy = 0;
            consumePower(6.4f);
            targetAir = false;
            // ★ 使用游戏内置液体强化系统: 水 60/秒 → 120%, 冷冻液 60/秒 → 145%
            coolantMultiplier = 2.5f;
            coolant = consume(new ConsumeLiquidFilter(l -> l == mindustry.content.Liquids.water || l == mindustry.content.Liquids.cryofluid, 1f));
            shootType = new ShieldBulletType(8f) {{
                drag = 0.03f;
                shootEffect = Fx.none;
                despawnEffect = Fx.none;
                collides = false;
                hitSize = 0;
                hittable = false;
                hitEffect = CombatFx.liquidHit;
                maxRadius = 10f;
                shieldHealth = 3000f;
                // breakSound = Sounds.wave; // TODO: PU132 原版护盾破碎音效, v158 无此音效
                // v158 充能特效在 BulletType.chargeEffect 上 (原 PU_V8 block.chargeEffect)
                chargeEffect = new mindustry.entities.Effect(38f, e -> {
                    arc.graphics.g2d.Draw.color(Pal.accent);
                    arc.math.Angles.randLenVectors(e.id, 2, 1 + 20 * e.fout(), e.rotation, 120, (x, y) -> arc.graphics.g2d.Lines.lineAngle(e.x + x, e.y + y, arc.math.Mathf.angle(x, y), e.fslope() * 3 + 1));
                });
            }};
            shootSound = Sounds.shoot;
            // v158 无 chargeEffect/chargeBeginEffect 字段, 用 shoot.firstShotDelay + BulletType.chargeEffect 替代
            shoot.firstShotDelay = 38f;
            // ★ 用户调整: 移除 chargeSound (原在充能开始时响, 听上去像"开火音效在蓄力阶段响");
            //   真正的开火音效由 ShieldTurret.ShieldTurretBuild#bullet() 在实际发射时播放 shootSound。
            consume(new ConsumeLiquidFilter(liquid -> liquid.temperature <= 0.5f && liquid.flammability <= 0.1f, 0.4f)).boost().update(false);
        }};

        // ===== orbTurret (PU_V8 L1289-1319, OrbTurret) =====
        orbTurret = new OrbTurret("orb-turret") {{
            requirements(Category.turret, ItemStack.with(Items.copper, 1));

            size = 2;

            consumePower(0.3f);
            shootType = new BasicBulletType() {
                {
                    damage = 20f;
                    lifetime = 120f;
                    pierce = true;
                    hittable = false;
                    hitEffect = CombatFx.laserHit;
                    despawnEffect = Fx.none;
                }

                @Override
                public void draw(mindustry.gen.Bullet b) {
                    arc.graphics.g2d.Draw.color(Pal.accent);
                    arc.graphics.g2d.Fill.circle(b.x, b.y, 3f);
                    arc.graphics.g2d.Draw.color(Color.valueOf("ffd8a8"));
                    arc.graphics.g2d.Fill.circle(b.x, b.y, 2f);
                }
            };
        }};
    }

    /** advance 派系 6 个炮台 (PU132 顺序: celsius, kelvin, arc-caster, arc-storm, blue-eclipse, xeno-corruptor; the-cube/wavefront 在 Z_AdvTurrets.load3D) */
    public static void loadAdvance() {
        // ===== celsius (PU_V8 L3211-3230, PowerTurret + SmokeBulletType) =====
        celsius = new PowerTurret("celsius") {{
            requirements(Category.turret, ItemStack.with(Items.silicon, 20, Z_Items.xenium, 15, Items.titanium, 30, Z_Items.advanceAlloy, 25));
            health = 780;
            size = 1;
            reload = 3f;
            range = 47f;
            shootCone = 50f;
            heatColor = Color.valueOf("ccffff");
            inaccuracy = 9.2f;
            rotateSpeed = 7.5f;
            shoot = new ShootSpread(2, 0f);
            shoot.shots = 2;
            recoil = 1f;
            consumePower(13.9f);
            targetAir = true;
            shootSound = Sounds.shootFlame;
            shootType = new SmokeBulletType(4.7f, 26f) {{
                drag = 0.034f;
                lifetime = 18f;
                hitSize = 4f;
                shootEffect = Fx.none;
                smokeEffect = Fx.none;
                hitEffect = CombatFx.liquidHit;
                despawnEffect = Fx.none;
                collides = true;
                collidesTiles = true;
                collidesAir = true;
                pierce = true;
                statusDuration = 770f;
                status = Z_StatusEffects.blueBurn;  // PU132 原版 blueBurn (已移植到 Z_StatusEffects)
                hitEffect = HitEffect.hitAdvanceFlame;
            }};
        }};

        // ===== kelvin (PU_V8 L3232-3252, PowerTurret + SmokeBulletType) =====
        kelvin = new PowerTurret("kelvin") {{
            requirements(Category.turret, ItemStack.with(Items.silicon, 80, Z_Items.xenium, 35, Items.titanium, 90, Z_Items.advanceAlloy, 50));
            health = 2680;
            size = 2;
            reload = 3f;
            range = 100f;
            shootCone = 50f;
            heatColor = Color.valueOf("ccffff");
            inaccuracy = 9.2f;
            rotateSpeed = 6.5f;
            shoot = new ShootSpread(2, 6f);
            recoil = 1f;
            consumePower(13.9f);
            targetAir = true;
            shootSound = Sounds.shootFlame;
            shootType = new SmokeBulletType(4.7f, 36f) {{
                drag = 0.016f;
                lifetime = 32f;
                hitSize = 4f;
                shootEffect = Fx.none;
                smokeEffect = Fx.none;
                hitEffect = CombatFx.liquidHit;
                despawnEffect = Fx.none;
                collides = true;
                collidesTiles = true;
                collidesAir = true;
                pierce = true;
                statusDuration = 770f;
                status = Z_StatusEffects.blueBurn;  // PU132 原版 blueBurn
                hitEffect = HitEffect.hitAdvanceFlame;
            }};
        }};

        // ===== fahrenheit (温度炮第三级: 三管高温烟雾弹, 对齐 celsius/kelvin 手感) =====
        fahrenheit = new PowerTurret("fahrenheit") {{
            requirements(Category.turret, ItemStack.with(Items.silicon, 200, Z_Items.xenium, 90, Items.titanium, 230, Z_Items.advanceAlloy, 130));
            health = 6200;
            size = 3;
            reload = 3f;
            range = 150f;
            shootCone = 50f;
            heatColor = Color.valueOf("ccffff");
            inaccuracy = 9.2f;
            rotateSpeed = 5.5f;
            shoot = new ShootSpread(3, 8f);
            recoil = 1.2f;
            consumePower(27.8f);
            targetAir = true;
            shootSound = Sounds.shootFlame;
            shootType = new SmokeBulletType(4.7f, 52f) {{
                drag = 0.012f;
                lifetime = 42f;
                hitSize = 4f;
                shootEffect = Fx.none;
                smokeEffect = Fx.none;
                hitEffect = CombatFx.liquidHit;
                despawnEffect = Fx.none;
                collides = true;
                collidesTiles = true;
                collidesAir = true;
                pierce = true;
                statusDuration = 770f;
                status = Z_StatusEffects.blueBurn;
                hitEffect = HitEffect.hitAdvanceFlame;
            }};
        }};

        // ===== caster (PU_V8 L3254-3284, PowerTurret + ArcBulletType) =====
        caster = new ArcChargeTurret("arc-caster") {{
            requirements(Category.turret, ItemStack.with(Items.silicon, 20, Z_Items.xenium, 15, Items.titanium, 30, Z_Items.advanceAlloy, 25));
            size = 3;
            health = 4600;
            range = 190f;
            reload = 120f;
            shootCone = 30f;
            inaccuracy = 9.2f;
            rotateSpeed = 5.5f;
            recoil = 1f;
            consumePower(9.4f);
            heatColor = Pal.turretHeat;
            shootSound = Sounds.shootLancer;
            shootEffect = Fx.none;
            // v158 无 chargeTime/chargeMaxDelay/chargeEffects/chargeEffect 字段, 用 shoot.firstShotDelay 替代
            shoot.firstShotDelay = 51f;
            shootType = new ArcBulletType(4.6f, 8f) {{
                lifetime = 43f;
                hitSize = 21f;
                // PU132 arcCharge: 充能六边形群在发射时刻播 (v158 充能循环特效不可复刻, 取近似)
                chargeEffect = ParticleFx.arcCharge;
                lightningChance1 = 0.5f;
                lightningDamage1 = 29f;
                lightningChance2 = 0.2f;
                lightningDamage2 = 14f;
                length1 = 11;
                lengthRand1 = 7;
            }};
        }};

        // ===== storm (PU_V8 L3286-3318, PowerTurret + ArcBulletType) =====
        storm = new ArcChargeTurret("arc-storm") {{
            requirements(Category.turret, ItemStack.with(Items.silicon, 80, Z_Items.xenium, 35, Items.titanium, 90, Z_Items.advanceAlloy, 50));
            size = 4;
            health = 7600;
            range = 210f;
            reload = 180f;
            shoot = new ShootSpread(5, 0f);
            shoot.shots = 5;
            shootCone = 30f;
            inaccuracy = 11.2f;
            rotateSpeed = 5.5f;
            recoil = 2f;
            consumePower(33.4f);
            heatColor = Pal.turretHeat;
            shootSound = Sounds.shootLancer;
            shootEffect = Fx.none;
            // v158 无 chargeTime/chargeMaxDelay/chargeEffects/chargeEffect 字段, 用 shoot.firstShotDelay 替代充能时间
            shoot.firstShotDelay = 51f;
            //chargeSound = Sounds.shootLancer;
            shootType = new ArcBulletType(4.6f, 8.6f) {{
                lifetime = 53f;
                hitSize = 28f;
                radius = 13f;
                chargeEffect = ParticleFx.arcCharge;
                lightningChance1 = 0.7f;
                lightningDamage1 = 31f;
                lightningChance2 = 0.3f;
                lightningDamage2 = 17f;
                length1 = 13;
                lengthRand1 = 9;
            }};
        }};

        // ===== eclipse (PU_V8 L3320-3367, LaserTurret + AcceleratingLaserBulletType) =====
        eclipse = new BoostLaserTurret("blue-eclipse") {{
            requirements(Category.turret, ItemStack.with(Items.lead, 620, Items.titanium, 520, Items.surgeAlloy, 720, Items.silicon, 760, Items.phaseFabric, 120, Z_Items.xenium, 620, Z_Items.advanceAlloy, 680));
            size = 7;
            health = 9000;
            range = 490f;  // ★ 与激光实际长度一致 (shootType.maxLength = 490f)
            reload = 280f;
            shootCone = 40f;
            consumePower(19f);
            shake = 3f;
            shootEffect = CombatFx.muzzleFlashSmokeBig;
            recoil = 8f;
            shootSound = Sounds.shootLancer;  // ★ v158 无 Sounds.laser, 用 shootLancer (激光炮射击) 替代
            loopSound = Z_Sounds.eclipseBeam;  // ★ 原版 UnitySounds.eclipseBeam (advance/eclipse-beam.ogg)
            loopSoundVolume = 2.5f;
            heatColor = Pal.lancerLaser;
            rotateSpeed = 1.9f;
            shootDuration = 320f;
            firingMoveFract = 0.12f;
            shootY = size * tilesize / 2f - recoil;
            // ★ 使用游戏内置液体强化系统: 水 60/秒 → 120%, 冷冻液 60/秒 → 145%
            coolantMultiplier = 2.5f;
            coolant = consume(new ConsumeLiquidFilter(l -> l == mindustry.content.Liquids.water || l == mindustry.content.Liquids.cryofluid, 1f));
            shootType = new AcceleratingLaserBulletType(390f) {{
                colors = new Color[]{Color.valueOf("59a7ff55"), Color.valueOf("59a7ffaa"), Color.valueOf("a3e3ff"), Color.valueOf("cfe6ff")};
                width = 29.2f;
                collisionWidth = 12f;
                knockback = 2.2f;
                lifetime = 18f;
                accel = 0f;
                fadeInTime = 0f;
                fadeTime = 18f;
                maxLength = 490f;
                shootEffect = Fx.none;
                smokeEffect = Fx.none;
                hitEffect = HitEffect.eclipseHit;
            }};
        }};

        // ===== xenoCorruptor (PU_V8 L3369-3409, LaserTurret + ChangeTeamLaserBulletType) =====
        // PU_V8: 发射连续激光, 将生命值低于阈值的敌方单位转化为己方, 转化后单位会被削弱
        // v158 适配: powerUse→consumePower, reloadTime→reload, UnitySounds.xenoBeam→Z_Sounds.xenoBeam,
        //           UnityPal.advanceDark→暗蓝色, UnityStatusEffects.teamConverted→StatusEffects.none,
        //           consumes.add→consume, baseRegion查找由DrawTurret自动处理
        xenoCorruptor = new LaserTurret("xeno-corruptor") {{
            requirements(Category.turret, ItemStack.with(Items.lead, 640, Items.graphite, 740, Items.titanium, 560, Items.surgeAlloy, 650, Items.silicon, 720, Items.thorium, 400, Z_Items.xenium, 340, Z_Items.advanceAlloy, 640));
            health = 9500;  // ★ 梯度调整: 7900 → 9500 (T7 不应低于 T6 eclipse)
            size = 7;
            reload = 230f;
            range = 330f;  // ★ 梯度调整: 290 → 330 (T7 转化激光射程过短)
            shootCone = 40f;
            shootDuration = 310f;
            firingMoveFract = 0.16f;
            consumePower(45f);
            shake = 3f;
            recoil = 8f;
            shootSound = Sounds.shootLancer;
            loopSound = Z_Sounds.xenoBeam;
            loopSoundVolume = 2f;
            heatColor = Color.valueOf("3a4a7a");
            rotateSpeed = 2f;
            // ★ 预先强化配方: 冷冻液 120/秒 → 145%, 水 120/秒 → 125%
            coolant = consume(new ConsumeLiquidFilter(l -> l == mindustry.content.Liquids.water || l == mindustry.content.Liquids.cryofluid, 2.1f));
            shootType = new ChangeTeamLaserBulletType(120f) {{
                length = 300f;
                lifetime = 18f;
                shootEffect = Fx.none;
                smokeEffect = Fx.none;
                hitEffect = CombatFx.laserHit;
                incendChance = -1f;
                lightColor = Color.valueOf("59a7ff");
                conversionStatusEffect = mindustry.content.StatusEffects.none;
                convertBlocks = false;
                colors = new Color[]{Color.valueOf("59a7ff55"), Color.valueOf("59a7ffaa"), Color.valueOf("a3e3ff"), Color.valueOf("cfe6ff")};
            }};
            consume(new ConsumeLiquidFilter(liquid -> liquid.temperature <= 0.4f && liquid.flammability < 0.1f, 2.1f)).boost().update(false);
        }};
    }

    /** absorber 吸收器 (power 类别, PU132 imber 派系发电方块) */
    public static void loadPower() {
        // ===== absorber (PU_V8 L1352-1366, AbsorberTurret) =====
        absorber = new AbsorberTurret("absorber") {{
            requirements(Category.power, ItemStack.with(Z_Items.imberium, 20, Items.lead, 20));

            consumesPower = false;

            // 最高 82 电力/秒 (内部按 tick: 82/60)
            powerProduction = 82f / 60f;
            // 范围 +5 格 (1 格 = 8 单位), 50 + 40 = 90
            range = 90f;

            targetUnits = true;
            // ★ 偏离 PU132 原版: 原版 absorber 只吸收单位 (吸弹留给 monolith 的 absorber-aura),
            //   此处按需求开启吸收敌方子弹, 使"吸收者"名副其实
            targetBullets = true;
            status = mindustry.content.StatusEffects.slow;

            rotateSpeed = 2f;
            shootCone = 2f;
            damage = 0.6f;
        }};
    }
}
