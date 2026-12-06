package zzw.content.units;

import arc.graphics.Color;
import mindustry.ai.types.GroundAI;
import mindustry.content.Fx;
import mindustry.entities.bullet.ShrapnelBulletType;
import mindustry.gen.UnitEntity;
import mindustry.type.UnitType;
import zzw.content.units.abilities.MonkeyExecuteAbility;
import zzw.content.units.abilities.MonkeySlamAbility;
import zzw.content.units.weapons.BlankWeapon;

/**
 * 猴子线单位。当前只包含猴子王, 使用原版 UnitEntity + GroundAI,
 * 特殊行为由 Ability 实现, 避免额外实体注册。
 */
public class Z_MonkeyUnits{
    public static UnitType monkeyKing;

    public static void load(){
        monkeyKing = new UnitType("monkey-king"){{
            health = 1800f;
            armor = 10f;
            hitSize = 22f;
            speed = 1.5f;
            accel = 0.08f;
            drag = 0.12f;
            rotateSpeed = 2.8f;
            flying = false;
            faceTarget = true;
            targetAir = true;
            targetGround = true;
            range = 110f;
            shadowElevation = 2f;

            constructor = UnitEntity::create;
            aiController = () -> new GroundAI();

            weapons.add(new BlankWeapon(){{
                reload = 45f;
                x = 0f;
                y = 0f;
                shootY = 12f;
                bullet = new ShrapnelBulletType(){{
                    length = 110f;
                    width = 22f;
                    damage = 95f;
                    pierceCap = 3;
                    fromColor = Color.valueOf("ffd84d");
                    toColor = Color.valueOf("ff9f1a");
                    hitEffect = Fx.hitLancer;
                    shootEffect = Fx.none;
                }};
            }});

            abilities.add(new MonkeySlamAbility(180f, 90f, 100f));
            abilities.add(new MonkeyExecuteAbility(360f, 140f, 0.30f));
        }};
    }
}
