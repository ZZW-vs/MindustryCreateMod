package zzw.content.ui;

import arc.Core;
import arc.graphics.Color;
import arc.scene.ui.layout.Scl;
import arc.scene.ui.layout.Table;
import arc.struct.Seq;
import arc.util.Scaling;
import arc.util.Strings;
import mindustry.Vars;
import mindustry.gen.Tex;
import mindustry.gen.Unit;
import mindustry.graphics.Pal;
import mindustry.type.UnitType;
import mindustry.ui.Bar;
import mindustry.ui.Styles;
import mindustry.world.Block;
import mindustry.world.blocks.defense.turrets.Turret;
import mindustry.world.meta.Stat;
import zzw.content.Faction;
import zzw.content.FactionMeta;
import zzw.content.units.anticheat.EndInfoPanel;
import zzw.content.units.types.RainbowUnitType;

/** 与终焉单位同款版式的信息面板, 供魂系单位、UV 系列、kami 与特殊炮台使用。 */
public final class PowerPanel{
    public static final Stat panelStat = new Stat("create-power-panel");
    public static final Color soul = Color.valueOf("6fe6ff"), emp = Color.valueOf("b59cff"),
        kami = Color.valueOf("ff7ac8"), turret = Color.valueOf("ffb347");

    private static final String[] turretNames = {"endgame", "tenmeikiri", "longinus", "wavefront", "the-cube",
        "supernova", "extinction", "calamity"};

    private PowerPanel(){}

    /** 在单位类型的 setStats() 末尾调用。 */
    public static void unitStats(UnitType u){
        Color color = colorOf(u);
        if(color != null) addUnit(u, color);
    }

    /** 在炮台的 setStats() 末尾调用, 只对名单内的强力炮台生效。 */
    public static void turretStats(Turret t){
        for(String name : turretNames){
            if(t.name.equals("create-" + name)){
                addTurret(t);
                return;
            }
        }
    }

    /** 需要套用面板的单位返回主题色, 否则返回 null。终焉单位有自己的面板。 */
    public static Color colorOf(UnitType u){
        if(u instanceof PanelUnitType) return emp;
        if(u instanceof RainbowUnitType) return kami;
        if(u.minfo.mod != null && FactionMeta.map(u) == Faction.monolith) return soul;
        return null;
    }

    private static String titleOf(UnitType u){
        if(u instanceof PanelUnitType) return "电磁脉冲机群";
        if(u instanceof RainbowUnitType) return "弹幕首领";
        return "魂系巨构";
    }

    private static float panelWidth(){
        return Math.min(520f, Core.graphics.getWidth() / Scl.scl() - 60f);
    }

    private static void header(Table p, String title, Color color){
        p.table(h -> {
            h.left();
            h.image().color(color).size(5f, 30f).padRight(8f);
            h.add(title).color(color).fontScale(1.15f).left();
        }).row();
    }

    private static void card(Table root, Color color, arc.func.Cons<Table> build){
        root.row();
        root.table(Styles.black6, p -> {
            p.margin(10f).left().defaults().growX().left();
            build.get(p);
        }).width(panelWidth()).pad(4f);
    }

    private static void addUnit(UnitType u, Color color){
        u.stats.remove(Stat.weapons);
        u.stats.add(panelStat, root -> card(root, color, p -> {
            header(p, titleOf(u) + " · " + u.localizedName, color);
            p.table(g -> {
                g.defaults().growX().uniformX().pad(3f);
                EndInfoPanel.tile(g, "生命", EndInfoPanel.compact(u.health), Pal.health);
                EndInfoPanel.tile(g, "护甲", EndInfoPanel.compact(u.armor), turret);
                EndInfoPanel.tile(g, "移速 格/秒", Strings.autoFixed(u.speed * 60f / Vars.tilesize, 1), color);
                EndInfoPanel.tile(g, "射程 格", Strings.autoFixed(u.maxRange / Vars.tilesize, 0), Pal.accent);
            }).padTop(6f).row();
            if(u.description != null){
                EndInfoPanel.section(p, "单位档案");
                p.add("[lightgray]" + u.description).wrap().row();
            }
            if(u.weapons.contains(w -> !w.noAttack && w.bullet != null)){
                EndInfoPanel.section(p, "武器系统");
                EndInfoPanel.weapons(p, u);
            }
        }));
    }

    private static void addTurret(Turret t){
        t.stats.add(panelStat, root -> card(root, turret, p -> {
            header(p, "战略级炮台 · " + t.localizedName, turret);
            p.table(g -> {
                g.defaults().growX().uniformX().pad(3f);
                EndInfoPanel.tile(g, "生命", EndInfoPanel.compact(t.health), Pal.health);
                EndInfoPanel.tile(g, "射程 格", Strings.autoFixed(t.range / Vars.tilesize, 0), Pal.accent);
                EndInfoPanel.tile(g, "装填 秒", Strings.autoFixed(t.reload / 60f, 2), soul);
                EndInfoPanel.tile(g, "占地", t.size + "×" + t.size, turret);
            }).padTop(6f).row();
            p.image(t.uiIcon).size(96f).scaling(Scaling.fit).pad(8f).center().row();
            if(t.description != null){
                EndInfoPanel.section(p, "炮台档案");
                p.add("[lightgray]" + t.description).wrap().row();
            }
        }));
    }

    /** 游戏内选中单位时的卡片。 */
    public static void display(Unit unit, Table table){
        UnitType type = unit.type;
        Color color = colorOf(type);
        if(color == null) return;
        table.row();
        table.table(Styles.black6, p -> {
            p.margin(6f).left().defaults().growX().left();
            p.add(titleOf(type)).color(color).row();
            p.add(new Bar(
                () -> "生命 " + EndInfoPanel.compact(unit.health) + " / " + EndInfoPanel.compact(unit.maxHealth),
                () -> color,
                () -> unit.health / Math.max(unit.maxHealth, 1f))).height(16f).padTop(3f).row();
            p.add("护甲 " + EndInfoPanel.compact(type.armor) + "  ·  射程 " + Strings.autoFixed(type.maxRange / Vars.tilesize, 0) + " 格")
                .color(Color.lightGray).fontScale(0.85f);
        }).growX().padTop(4f);
    }
}
