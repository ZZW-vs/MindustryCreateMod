package arrowlaser;

import mindustry.content.StatusEffects;
import mindustry.gen.Sounds;
import mindustry.graphics.Pal;
import mindustry.type.Weapon;

/**
 * 最小可用的加速激光武器配置 (示例, 可整个类删掉)。
 *
 * <p>可以直接在 Java 里 {@code new ArrowLaserWeapon()}, 也可以在 content JSON
 * 里用 {@code "type": "arrowlaser.ArrowLaserWeapon"} 让引擎反射实例化,
 * 再用 JSON 字段覆盖。</p>
 *
 * <p>★ 连续光束必须 {@code continuous = true}, 否则激光只打一发就消失:
 * 该弹体的伤害是按"每 5 tick 结算一次"算的, 需要光束在场上持续存活。</p>
 *
 * <p>★ 贴图: {@code Weapon.name} 决定炮管贴图名, 且必须带模组前缀
 * (引擎直接 {@code Core.atlas.find(name)}, 不会自动补前缀)。示例故意留空 ——
 * 没有独立炮管贴图时武器不绘制, 但照常开火; 需要贴图时改成
 * {@code super("<你的模组名>-arrow-laser")} 并放同名 png。</p>
 */
public class ArrowLaserWeapon extends Weapon{

    public ArrowLaserWeapon(){
        super("");

        x = 0f;
        y = 0f;
        shootY = 6f;
        shootCone = 2f;
        mirror = false;
        rotate = false;
        recoil = 0f;

        // ★ 连续光束: 必须为 true; reload 决定"一发激光"的间隔, 弹体寿命决定光束持续多久
        continuous = true;
        reload = 6f * 60f;
        cooldownTime = 5f * 60f;

        shootSound = Sounds.beamMeltdown;
        shootStatus = StatusEffects.slow;
        shootStatusDuration = 6f * 60f;

        bullet = new ArrowLaserBulletType(320f){{
            lifetime = 6f * 60f;
            maxLength = 430f;
            width = 37f;
            collisionWidth = 16f;
            accel = 200f;
            laserSpeed = 9f;
            fadeTime = 90f;
            retractFade = true;
            hitColor = Pal.meltdownHit;
        }};
    }
}
