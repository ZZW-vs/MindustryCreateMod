package zzw.content.units.flame.unit;

import arc.graphics.g2d.Draw;
import mindustry.Vars;
import mindustry.entities.bullet.BulletType;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;
import mindustry.graphics.Pal;
import mindustry.type.Weapon;
import mindustry.world.meta.Env;
import zzw.content.units.flame.FlameSounds;
import zzw.content.units.flame.bullets.EndCreepLaserBulletType;
import zzw.content.units.flame.bullets.EndNukeBulletType;
import zzw.content.units.flame.bullets.EndRailBulletType;
import zzw.content.units.flame.unit.weapons.EndAntiAirWeapon;
import zzw.content.units.flame.unit.weapons.EndDespondencyWeapon;
import zzw.content.units.flame.unit.weapons.EndLauncherWeapon;
import zzw.content.units.flame.unit.weapons.LaserWeapon;
import zzw.content.units.types.DesolationUnitType;

/**
 * 消沉 UnitType (移植自 flame.unit.DespondencyUnitType)。
 *
 * <p>继承 {@link DesolationUnitType} 以复用其 FO 腿阴影绘制
 * ({@code -leg-shadow} / {@code -leg-base-shadow})，再补上：
 * 主武器索引、FO 的 {@code drawShadow} 行为与完整武器组。</p>
 *
 * <p>★ 数值: 血量 875 万 (FO 原值减半) / 200 甲 / 速度 0.55 (与 create-desolation 一致) /
 * hitSize 217 / 攻击范围统一 200 格。
 * 按项目约定仍继承 EndGroundUnit，因此防作弊参数由
 * {@code antiCheatType} 控制，并在 Z_EndUnits 注册时配置。</p>
 */
public class DespondencyUnitType extends DesolationUnitType{
    /** 消沉统一攻击范围: 200 格 (1 格 = 8 世界单位)。 */
    public static final float DES_RANGE = 200f * 8f;
    public int mainWeaponIdx = -1;

    public DespondencyUnitType(String name){
        super(name);

        envDisabled = 0;
        envEnabled = Env.any;

        outlines = false;
        flying = true;
        drawCell = false;
        hovering = true;

        lowAltitude = true;
        canDrown = false;

        shadowElevation = 8f;
        groundLayer = Layer.darkness + 1f;

        health = 8750000f;  // 用户要求: 血量在原 1750 万基础上减半
        speed = 0.55f;  // 与 create-desolation 一致 (用户要求)
        drag = 0.16f;
        armor = 200f;
        hitSize = 217f;
        rotateSpeed = 0.5f;

        constructor = DespondencyUnit::create;
        aiController = DespondencyAI::new;
        controller = u -> aiController.get();

        legForwardScl = 0.75f;
        legLength = 672f;
        legExtension = -48f;
        legCount = 8;
        legGroupSize = 2;
        legPairOffset = 1f;
        legMoveSpace = 0.33f;
        legBaseOffset = 51.25f / 4f;
        legLengthScl = 0.9f;
        lockLegBase = true;

        baseLegStraightness = 1f;
        legStraightness = 0.01f;
        legStraightLength = 4f;

        legSplashRange = 100f;
        legSplashDamage = 5400f;

        // ★ 与 FO 的 9999999 不同: 按项目性能约定收紧裁剪盒
        clipSize = 2000f;

        weapons.addAll(
                new EndAntiAirWeapon(this.name + "-anti-air"){{
                    x = 45.75f;
                    y = 15.5f;
                    mirror = true;

                    reload = 3f * 60f;

                    // ★ 面板伤害随普通伤害削弱同步下调 (实际伤害见 EndAntiAirWeapon)。
                    bullet = new BulletType(0f, 9000f * zzw.content.units.flame.FlameUtils.DES_DAMAGE_SCALE);
                }},

                new LaserWeapon(this.name + "-laser"){{
                    x = 54.5f;
                    y = -15f;
                    mirror = true;

                    continuous = true;
                    rotate = true;
                    alternate = false;
                    reload = 8f * 60f;

                    rotationLimit = 190f;
                    rotateSpeed = 3.5f;

                    shootCone = 2f;
                    shootSound = FlameSounds.desLaser;
                    laserShootSound = FlameSounds.desLaserShoot;

                    bullet = new EndCreepLaserBulletType();
                }},

                new Weapon(this.name + "-railgun"){{
                    x = 63f;
                    y = -34f;
                    shootY = 12f;
                    mirror = true;

                    rotate = true;
                    alternate = true;
                    reload = 110f;

                    rotateSpeed = 1.6f;

                    shootCone = 2.5f;
                    shootSound = FlameSounds.desRailgun;

                    bullet = new EndRailBulletType();
                }},

                new Weapon(this.name + "-cannon"){{
                    x = 56f;
                    y = -62.75f;
                    shootY = 12f;
                    mirror = true;

                    rotate = true;
                    alternate = true;
                    reload = 8.5f * 60 * 2f;

                    rotateSpeed = 1.2f;

                    shootCone = 5f;
                    shootSound = FlameSounds.desNukeShoot;

                    bullet = new EndNukeBulletType();
                }},

                // 与 FO 相同: 主处决武器排在常规武器之后，保证手臂绘制层级
                new EndDespondencyWeapon(this.name + "-main"),

                new EndLauncherWeapon(this.name + "-missile")
        );
    }

    @Override
    public void load(){
        super.load();

        // ★ 修复"炮台不显示": 武器贴图名可能带/不带 create- 前缀, 这里统一用
        //   FlameUtils.atlasRegion 重新解析并显式赋给 Weapon.region, 两种打包方式都能命中。
        for(Weapon w : weapons){
            arc.graphics.g2d.TextureRegion r = zzw.content.units.flame.FlameUtils.atlasRegion(w.name);
            if(r != null && r.found()) w.region = r;

            arc.graphics.g2d.TextureRegion o = zzw.content.units.flame.FlameUtils.atlasRegion(w.name + "-outline");
            w.outlineRegion = (o != null && o.found()) ? o : w.region;

            // ★ 用户要求: 攻击范围统一为 200 格 (= 200 × 8 世界单位)。
            //   load() 在 init() 之后执行, 这里覆盖的 range 不会被重算覆盖。
            if(w.bullet != null){
                w.bullet.range = DES_RANGE;
                if(w.bullet instanceof zzw.content.units.flame.bullets.EndCreepLaserBulletType laser){
                    laser.length = DES_RANGE * 2f;  // 激光 calculateRange() = length / 2
                }
            }
        }
    }

    /**
     * 面板攻击距离: 消沉所有武器统一 200 格。
     *
     * <p>★ 修复"面板数值还是很高": 主激光的实际射程是 {@code length / 2} (200 格),
     * 但 {@link zzw.content.blocks.turrets.TurretRangeUtil#reach} 会把
     * {@code ContinuousBulletType.length} (3200) 当成射程, 面板因此显示 400 格。</p>
     */
    @Override
    public float maxWeaponReach(){
        return DES_RANGE;
    }

    @Override
    public void init(){
        super.init();

        // 消沉免疫所有状态效果 (FO 原行为)
        immunities.addAll(Vars.content.statusEffects());

        int idx = 0;
        for(Weapon w : weapons){
            if(w instanceof EndDespondencyWeapon){
                mainWeaponIdx = idx;
                break;
            }
            idx++;
        }
    }

    /** FO 固定的投影位置: 不跟随 elevation 缩放，始终使用配置的阴影偏移。 */
    @Override
    public void drawShadow(Unit unit){
        float e = shadowElevation * (1f - unit.drownTime);
        Draw.color(Pal.shadow);

        Draw.rect(shadowRegion, unit.x + shadowTX * e, unit.y + shadowTY * e, unit.rotation - 90);
        Draw.color();
    }
}
