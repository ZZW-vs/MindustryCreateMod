package zzw.content.units.anticheat;

import arc.graphics.Color;
import arc.scene.ui.layout.Table;
import arc.struct.ObjectMap;
import arc.util.Strings;
import mindustry.Vars;
import mindustry.entities.bullet.BulletType;
import mindustry.entities.bullet.ContinuousBulletType;
import mindustry.gen.Tex;
import mindustry.gen.Unit;
import mindustry.graphics.Pal;
import mindustry.type.Weapon;
import mindustry.ui.Bar;
import mindustry.ui.Styles;
import mindustry.world.meta.Stat;
import mindustry.world.meta.Stats;
import zzw.content.type.UnityUnitType;

import java.lang.reflect.Field;

/** End 系列单位的信息面板 (数据库详情页 + 游戏内选中面板)。 */
public final class EndInfoPanel{
    private static final Color red = Color.valueOf("ff4b5c"), amber = Color.valueOf("ffb347"),
        cyan = Color.valueOf("7fd8ff");
    private static final ObjectMap<Class<?>, Field> stateFields = new ObjectMap<>(), reviveFields = new ObjectMap<>();

    private EndInfoPanel(){}

    // ===== 数据库详情页 =====

    public static void setStats(UnityUnitType type, Stats stats){
        EndCheatVars ac = type.antiCheatType;
        int revives = Math.min(type.reviveLimit, EndCheatVars.MAX_REVIVES);
        stats.remove(Stat.weapons);

        stats.add(UnityUnitType.endClassStat, root -> {
            root.row();
            root.table(Styles.black6, p -> {
                p.margin(10f).left().defaults().growX().left();

                p.table(h -> {
                    h.left();
                    h.image().color(red).size(5f, 30f).padRight(8f);
                    h.add("终焉单位 · " + type.endRankName()).color(red).fontScale(1.15f).left();
                }).row();

                p.table(g -> {
                    g.defaults().growX().uniformX().pad(3f);
                    tile(g, "生命", compact(type.health), Pal.health);
                    tile(g, "护甲", compact(type.armor), amber);
                    tile(g, "移速 格/秒", Strings.autoFixed(type.speed * 60f / Vars.tilesize, 1), cyan);
                    tile(g, "射程 格", Strings.autoFixed(type.maxWeaponReach() / Vars.tilesize, 0), Pal.accent);
                }).padTop(6f).row();

                section(p, "防御协议");
                line(p, cyan, "单次全额伤害", compact(ac.maxDamageTaken), "超出部分按曲线衰减");
                line(p, cyan, "衰减归零点", compact(ac.maxDamageThreshold), "单发超过此值收益为零");
                line(p, amber, "抗性累积", "≥ " + compact(ac.resistStart), "持续 " + Strings.autoFixed(ac.resistTime / 60f, 1) + " 秒后衰减");
                line(p, amber, "无敌帧", ac.invincibilityArray + " 槽", "每槽 " + Strings.autoFixed(ac.invincibilityDuration / 60f, 2) + " 秒");
                line(p, red, "复活协议", revives > 0 ? revives + " 次" : "无",
                    revives > 0 ? "回复 25% 生命并无敌 2 秒" : "血量归零即阵亡");

                section(p, "应对建议");
                p.add("[lightgray]• 多座中等单发的炮台持续射击, 比单发超重火力更有效\n"
                    + "• 护甲 " + compact(type.armor) + ", 单发低于此值的弹药几乎无效\n"
                    + (revives > 0 ? "• 击倒后保持火力, 等无敌结束立即补上" : "• 不会复活, 集火速杀即可"))
                    .wrap().row();

                section(p, "武器系统");
                weapons(p, type);
            }).width(Math.min(520f, arc.Core.graphics.getWidth() / arc.scene.ui.layout.Scl.scl() - 60f)).pad(4f);
        });
    }

    private static void weapons(Table p, UnityUnitType type){
        ObjectMap<String, Integer> count = new ObjectMap<>();
        arc.struct.Seq<Weapon> unique = new arc.struct.Seq<>();
        for(Weapon w : type.weapons){
            if(w.bullet == null || w.noAttack) continue;
            String key = w.name + "|" + w.bullet.id;
            if(!count.containsKey(key)) unique.add(w);
            count.put(key, count.get(key, 0) + 1);
        }
        p.table(Tex.underline, t -> {
            t.defaults().pad(2f, 6f, 2f, 6f);
            for(String s : new String[]{"武器", "单发", "次/秒", "射程", "DPS"}) t.add(s).color(Color.gray);
            t.row();
            int index = 1;
            for(Weapon w : unique){
                BulletType b = w.bullet;
                int n = count.get(w.name + "|" + b.id, 1);
                float damage = b.damage + Math.max(b.splashDamage, 0f);
                float rate = 60f / Math.max(w.reload, 1f) * Math.max(w.shoot.shots, 1);
                float dps = b instanceof ContinuousBulletType c
                    ? b.damage * 60f / Math.max(c.damageInterval, 1f) * b.lifetime / (b.lifetime + Math.max(w.reload, 1f))
                    : damage * rate;
                t.add("#" + index++ + (n > 1 ? " ×" + n : "")).left();
                t.add(compact(damage));
                t.add(b instanceof ContinuousBulletType ? "持续" : Strings.autoFixed(rate, 2));
                float reach = zzw.content.blocks.turrets.TurretRangeUtil.reach(b);
                float r = Math.max(reach, b.range) / Vars.tilesize;
                t.add(r >= 1f ? Strings.autoFixed(r, 0) : "—");
                t.add(compact(dps * n)).color(amber);
                t.row();
            }
        }).padTop(2f).row();
    }

    private static void tile(Table g, String label, String value, Color color){
        g.table(Styles.black3, c -> {
            c.margin(6f);
            c.add(value).color(color).fontScale(1.2f).row();
            c.add(label).color(Color.gray).fontScale(0.8f);
        });
    }

    private static void section(Table p, String title){
        p.table(s -> {
            s.left();
            s.add(title).color(Pal.accent).left().padRight(8f);
            s.image().color(Pal.accent).height(2f).growX();
        }).padTop(10f).padBottom(3f).row();
    }

    private static void line(Table p, Color color, String name, String value, String note){
        p.table(l -> {
            l.left();
            l.image().color(color).size(4f, 16f).padRight(6f);
            l.add(name).width(120f).left();
            l.add(value).color(color).width(80f).left();
            l.add(note).color(Color.gray).fontScale(0.85f).growX().wrap().left();
        }).padTop(2f).row();
    }

    // ===== 游戏内选中面板 =====

    public static void display(Unit unit, UnityUnitType type, Table table){
        int limit = Math.min(type.reviveLimit, EndCheatVars.MAX_REVIVES);
        table.row();
        table.table(Styles.black6, p -> {
            p.margin(6f).left().defaults().growX().left();
            p.add("终焉单位 · " + type.endRankName()).color(red).row();
            p.add(new Bar(
                () -> "台账生命 " + compact(health(unit)) + " / " + compact(unit.maxHealth),
                () -> red,
                () -> health(unit) / Math.max(unit.maxHealth, 1f))).height(16f).padTop(3f).row();
            p.add(new Bar(
                () -> "抗性减伤 " + Math.round(resist(unit) * 100f) + "%",
                () -> amber,
                () -> resist(unit))).height(16f).padTop(3f).row();
            p.label(() -> {
                if(limit <= 0) return "[gray]复活协议: 无";
                int left = Math.max(limit - used(unit), 0);
                StringBuilder pips = new StringBuilder("复活协议 [scarlet]");
                for(int i = 0; i < limit; i++){
                    if(i == left) pips.append("[gray]");
                    pips.append(i < left ? "◆" : "◇");
                }
                return pips;
            }).padTop(3f).row();
            p.add("护甲 " + compact(type.armor) + "  ·  单次全额 " + compact(type.antiCheatType.maxDamageTaken))
                .color(Color.lightGray).fontScale(0.85f);
        }).growX().padTop(4f);
    }

    private static Field find(ObjectMap<Class<?>, Field> cache, Class<?> start, String name){
        if(cache.containsKey(start)) return cache.get(start);
        Field found = null;
        for(Class<?> c = start; c != null && found == null; c = c.getSuperclass()){
            try{
                found = c.getDeclaredField(name);
                found.setAccessible(true);
            }catch(NoSuchFieldException ignored){
                // 继续查父类
            }
        }
        cache.put(start, found);
        return found;
    }

    private static EndCheatState state(Unit unit){
        Field f = find(stateFields, unit.getClass(), "cheat");
        try{
            return f != null && f.get(unit) instanceof EndCheatState s ? s : null;
        }catch(IllegalAccessException e){
            return null;
        }
    }

    private static float health(Unit unit){
        EndCheatState s = state(unit);
        return s != null && s.trueHealth() > 0f ? s.trueHealth() : unit.health;
    }

    private static float resist(Unit unit){
        EndCheatState s = state(unit);
        return s != null ? s.resistReduction() : 0f;
    }

    private static int used(Unit unit){
        EndCheatState s = state(unit);
        if(s != null) return s.revivesUsed();
        Field f = find(reviveFields, unit.getClass(), "revivesUsed");
        try{
            return f != null ? f.getInt(unit) : 0;
        }catch(IllegalAccessException e){
            return 0;
        }
    }

    private static String compact(float v){
        if(v >= 10000f) return Strings.autoFixed(v / 10000f, 1) + "万";
        return Strings.autoFixed(v, 0);
    }
}
