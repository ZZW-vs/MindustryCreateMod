package zzw.content;

import arc.math.Mathf;
import arc.struct.ObjectMap;
import arc.struct.Seq;
import arc.util.Log;
import mindustry.Vars;
import mindustry.entities.bullet.BulletType;
import mindustry.entities.bullet.ContinuousBulletType;
import mindustry.type.UnitType;
import mindustry.type.Weapon;
import mindustry.world.Block;
import mindustry.world.blocks.defense.turrets.*;
import mindustry.world.meta.BuildVisibility;
import zzw.content.type.UnityUnitType;
import zzw.content.units.anticheat.EndCheatVars;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * 原版对标平衡层 (2.5.0)。在全部内容加载完毕后执行一次。
 *
 * <p>参照 v160 原版: 炮台 1~4 格 DPS 约 60 / 450 / 750 / 1900, 生命约 260 / 1200 / 2000 / 4000;
 * T5 单位生命 18000~24000、护甲 9~30、DPS 约 2500。本层只做"封顶", 低于上限的内容保持原样。</p>
 */
public class Z_Balance{
    private static final Set<BulletType> done = Collections.newSetFromMap(new IdentityHashMap<>());

    /** {生命, 护甲, DPS 上限}; DPS 上限 0 = 按生命档位推算。 */
    private static final ObjectMap<String, float[]> units = new ObjectMap<>();

    private static void unit(String name, float health, float armor, float dps){
        units.put("create-" + name, new float[]{health, armor, dps});
    }

    static{
        // End 首领: 约为原版 T5 的 5~10 倍, 依靠反作弊机制而非天文数值体现强度
        unit("devourer-of-eldrich-gods", 150000, 40, 5000);
        unit("oppression", 200000, 50, 6000);
        unit("oppression-segment", 200000, 50, 6000);
        unit("apocalypse", 140000, 45, 6000);
        unit("thalassophobia", 180000, 50, 6500);
        unit("despondency", 240000, 50, 7000);
        unit("ravager", 120000, 40, 5000);
        unit("desolation", 100000, 40, 4500);
        unit("opticaecus", 30000, 24, 3000);
        unit("chronos", 15000, 18, 2000);
        unit("void-vessel", 12000, 14, 1600);
        unit("enigma", 1200, 6, 450);
        // 其他阵营超大型单位
        unit("anomaly", 60000, 30, 3800);
        unit("deviation", 24000, 20, 465);
        unit("terra", 24000, 18, 0);
        unit("bastion", 70000, 34, 5000);
        unit("colossus", 42000, 28, 4000);
        unit("monument", 26000, 24, 3000);
        unit("pylon", 14400, 20, 2200);
        unit("empire", 80000, 36, 4500);
        unit("citadel", 45000, 28, 3800);
        unit("sagittarius", 70000, 34, 591);
        unit("cygnus", 40000, 26, 790);
        unit("theraphosidae", 65000, 34, 3939);
        unit("araneidae", 30000, 24, 2945);
        unit("aphelion", 80000, 36, 4500);
        unit("mantle", 45000, 28, 3800);
        unit("trigintaduo", 60000, 34, 0);
        unit("sedec", 30000, 24, 0);
        unit("blue", 65000, 34, 5000);
        unit("fin", 35000, 26, 3000);
        unit("mantodea", 32000, 24, 3500);
        unit("excelsus", 40000, 28, 3800);
        unit("rex", 22000, 18, 2600);
        // 小型但输出离谱的单位
        unit("arcnelidia", 800, 5, 420);
        unit("toxobyte", 200, 0, 90);
        unit("liminality", 1100, 8, 550);
    }

    public static void apply(){
        done.clear();
        // 原版弹药 (可能被本模组复用) 永远不改
        for(Block b : Vars.content.blocks()){
            if(b.minfo.mod == null) for(BulletType t : ammo(b)) markVanilla(t);
        }
        for(UnitType u : Vars.content.units()){
            if(u.minfo.mod == null) for(Weapon w : u.weapons) markVanilla(w.bullet);
        }
        for(Block b : Vars.content.blocks()){
            if(b.minfo.mod != null && b instanceof BaseTurret t) turret(t);
        }
        for(UnitType u : Vars.content.units()){
            if(u.minfo.mod != null) balanceUnit(u);
        }
        done.clear();
        Log.info("[Create] 原版对标平衡层已应用");
    }

    private static Seq<BulletType> ammo(Block b){
        Seq<BulletType> out = new Seq<>();
        if(b instanceof ItemTurret t) for(BulletType v : t.ammoTypes.values()) out.add(v);
        else if(b instanceof LiquidTurret t) for(BulletType v : t.ammoTypes.values()) out.add(v);
        else if(b instanceof PowerTurret t) out.add(t.shootType);
        else if(b instanceof ContinuousTurret t) out.add(t.shootType);
        return out;
    }

    private static void markVanilla(BulletType t){
        if(t == null || !done.add(t)) return;
        markVanilla(t.fragBullet);
        markVanilla(t.intervalBullet);
    }

    private static void turret(BaseTurret t){
        // 湮灭类终极炮台的秒杀是写在逻辑里的, 无法按数值平衡: 仅限沙盒
        if(t.name.equals("create-endgame")){
            t.buildVisibility = BuildVisibility.sandboxOnly;
            return;
        }
        int s = t.size;
        float dps = s <= 1 ? 120 : s == 2 ? 400 : s == 3 ? 800 : s == 4 ? 1500 : s == 5 ? 2400
            : s == 6 ? 3000 : s == 7 ? 3500 : s <= 9 ? 4500 : 6000;
        float hp = s <= 1 ? 500 : s == 2 ? 1300 : s == 3 ? 2400 : s == 4 ? 4500 : s == 5 ? 6500
            : s == 6 ? 8500 : s == 7 ? 10000 : s <= 9 ? 13000 : 20000;
        float range = s <= 1 ? 240 : s == 2 ? 300 : s == 3 ? 360 : s == 4 ? 450 : s == 5 ? 480
            : s <= 7 ? 520 : s <= 9 ? 550 : 640;
        // 短射程炮台允许更高输出 (与原版 scorch / diffuse 一致)
        if(t.range < 170f) dps *= 1.5f;

        if(t.health > hp) t.health = (int)hp;
        if(t.range > range) t.range = range;

        float reload = t instanceof Turret tu ? tu.reload : 1f;
        float shots = t instanceof Turret tu ? tu.shoot.shots : 1f;
        float best = 0f;
        Seq<BulletType> types = ammo(t);
        for(BulletType b : types){
            if(b == null) continue;
            float v;
            if(t instanceof ContinuousTurret){
                v = perSecond(b);
            }else if(b instanceof ContinuousBulletType){
                float dur = t instanceof LaserTurret lt ? lt.shootDuration : b.lifetime;
                v = perSecond(b) * dur / (dur + reload) * shots;
            }else{
                v = hit(b, 0) * shots * 60f / Math.max(reload / Math.max(b.reloadMultiplier, 0.01f), 1f);
            }
            best = Math.max(best, v);
        }
        if(best > dps) for(BulletType b : types) scale(b, dps / best, 0);
    }

    private static void balanceUnit(UnitType u){
        float[] v = units.get(u.name);
        if(v != null){
            u.health = v[0];
            u.armor = Math.min(u.armor, v[1]);
        }
        float cap = v != null && v[2] > 0 ? v[2]
            : u.health < 500 ? 180 : u.health < 1000 ? 420 : u.health < 4000 ? 900
            : u.health < 12000 ? 1600 : u.health < 30000 ? 2800 : u.health < 70000 ? 4200 : 6000;

        if(u.name.equals("create-terra")){
            u.speed = 0.7f;
        }

        if(u instanceof UnityUnitType ut && ut.antiCheatType != null){
            EndCheatVars o = ut.antiCheatType;
            float h = u.health, single = Math.max(h / 100f, 500f);
            ut.antiCheatType = new EndCheatVars(single, single * 3f, o.curveType, single,
                o.resistStart > h ? h / 25f : Math.max(h / 25f, 200f),
                Math.min(o.resistScl, 0.6f), o.resistDuration, o.resistTime,
                Math.min(o.invincibilityDuration, 20f), o.invincibilityArray);
        }

        // 踩踏与能力伤害不计入 dpsEstimate, 单独封顶 (原版 toxopid 踩踏约 80)
        if(u.legSplashDamage > 200f) u.legSplashDamage = 200f;
        for(mindustry.entities.abilities.Ability a : u.abilities) capDamage(a, 600f);

        // 引擎算出的 dpsEstimate 不含段身武器, 按武器表复核
        float sum = 0f;
        for(Weapon w : u.weapons){
            if(w.bullet == null || w.noAttack) continue;
            BulletType b = w.bullet;
            sum += b instanceof ContinuousBulletType
                ? perSecond(b) * b.lifetime / (b.lifetime + Math.max(w.reload, 1f))
                : hit(b, 0) * Math.max(w.shoot.shots, 1) * 60f / Math.max(w.reload, 1f);
        }
        float dps = Math.max(sum, u.dpsEstimate);
        if(dps > cap && !Float.isNaN(dps)){
            float f = Float.isInfinite(dps) ? 0.01f : cap / dps;
            for(Weapon w : u.weapons) scale(w.bullet, f, 0);
            u.dpsEstimate = cap;
        }
    }

    private static void capDamage(Object target, float cap){
        for(Class<?> c = target.getClass(); c != null && c != Object.class; c = c.getSuperclass()){
            for(Field field : c.getDeclaredFields()){
                String n = field.getName();
                if(field.getType() != float.class || Modifier.isStatic(field.getModifiers())
                    || Modifier.isFinal(field.getModifiers()) || !(n.equals("damage") || n.endsWith("Damage"))) continue;
                try{
                    field.setAccessible(true);
                    if(field.getFloat(target) > cap) field.setFloat(target, cap);
                }catch(Throwable ignored){
                    // 个别字段不可访问时跳过
                }
            }
        }
    }

    private static float perSecond(BulletType b){
        float interval = b instanceof ContinuousBulletType c ? Math.max(c.damageInterval, 1f) : 5f;
        return b.damage * 60f / interval;
    }

    private static float hit(BulletType b, int depth){
        if(b == null) return 0f;
        float d = b.damage + Math.max(b.splashDamage, 0f);
        if(b.fragBullet != null && depth < 2) d += hit(b.fragBullet, depth + 1) * b.fragBullets * 0.5f;
        if(b.lightning > 0) d += b.lightning * Math.max(b.lightningDamage < 0 ? b.damage : b.lightningDamage, 0f) * 0.5f;
        return d;
    }

    /** 缩放子弹上所有名为 damage / *Damage 的伤害字段, 并递归处理子弹药。 */
    private static void scale(BulletType b, float f, int depth){
        if(b == null || depth > 4 || !done.add(b)) return;
        f = Mathf.clamp(f, 0.0005f, 1f);
        for(Class<?> c = b.getClass(); c != null && c != Object.class; c = c.getSuperclass()){
            for(Field field : c.getDeclaredFields()){
                if(Modifier.isStatic(field.getModifiers()) || Modifier.isFinal(field.getModifiers())) continue;
                try{
                    String n = field.getName();
                    if(field.getType() == float.class && (n.equals("damage") || n.endsWith("Damage"))){
                        field.setAccessible(true);
                        float old = field.getFloat(b);
                        if(old > 0f && old < 1e9f) field.setFloat(b, old * f);
                        else if(old >= 1e9f) field.setFloat(b, 10000f);
                    }else if(BulletType.class.isAssignableFrom(field.getType())){
                        field.setAccessible(true);
                        scale((BulletType)field.get(b), f, depth + 1);
                    }
                }catch(Throwable ignored){
                    // 个别字段不可访问时跳过
                }
            }
        }
    }
}
