package zzw.content.units.anticheat;

import arc.Core;
import arc.graphics.Color;
import arc.graphics.g2d.TextureRegion;
import arc.scene.ui.layout.Scl;
import arc.scene.ui.layout.Table;
import arc.struct.ObjectMap;
import arc.struct.Seq;
import arc.util.Scaling;
import arc.util.Strings;
import mindustry.Vars;
import mindustry.entities.bullet.BulletType;
import mindustry.entities.bullet.ContinuousBulletType;
import mindustry.gen.Icon;
import mindustry.gen.Tex;
import mindustry.gen.Unit;
import mindustry.graphics.Pal;
import mindustry.type.UnitType;
import mindustry.type.Weapon;
import mindustry.ui.Bar;
import mindustry.ui.Styles;
import mindustry.world.meta.Stat;
import mindustry.world.meta.Stats;
import zzw.content.blocks.turrets.TurretRangeUtil;
import zzw.content.type.UnityUnitType;
import zzw.content.units.entities.SegmentWormEntity;
import zzw.content.units.flame.unit.weapons.EndDespondencyWeapon;
import zzw.util.GlitchLabel;

import java.lang.reflect.Field;

/** End 系列单位的信息面板 (数据库详情页 + 游戏内选中面板)。 */
public final class EndInfoPanel{
    private static final Color
        crimson = Color.valueOf("ff3b4e"),
        deepRed = Color.valueOf("6e121e"),
        amber = Color.valueOf("ffb347"),
        cyan = Color.valueOf("7fd8ff"),
        emerald = Color.valueOf("6ee7b7"),
        muted = Color.valueOf("9aa4b2");

    private static final ObjectMap<Class<?>, Field>
        stateFields = new ObjectMap<>(),
        reviveFields = new ObjectMap<>();

    private EndInfoPanel(){}

    // ===== 数据库详情页 =====

    public static void setStats(UnityUnitType type, Stats stats){
        EndCheatVars ac = type.antiCheatType;
        int revives = Math.min(type.reviveLimit, EndCheatVars.MAX_REVIVES);
        stats.remove(Stat.weapons);

        float panelWidth = Math.min(560f, Core.graphics.getWidth() / Scl.scl() - 48f);

        stats.add(UnityUnitType.endClassStat, root -> {
            root.row();
            root.table(Styles.black8, p -> {
                p.margin(0f).left().defaults().growX().left();

                // 顶部猩红警示线
                p.image(Tex.whiteui).color(crimson).height(2.5f).growX().row();

                p.table(body -> {
                    body.margin(12f).left().defaults().growX().left();

                    // 头部横幅: 单位徽标 + 故障风协议状态 + 威胁等级徽章
                    body.table(Styles.black5, hdr -> {
                        hdr.margin(8f, 10f, 8f, 10f).left();

                        hdr.table(Styles.black3, iconBox -> {
                            iconBox.margin(4f);
                            TextureRegion unitIcon = type.uiIcon != null && type.uiIcon.found() ? type.uiIcon : type.fullIcon;
                            if(unitIcon != null && unitIcon.found()){
                                iconBox.image(unitIcon).size(44f).scaling(Scaling.bounded);
                            }else{
                                iconBox.image(Icon.units).size(36f).color(crimson);
                            }
                        }).size(54f).padRight(10f);

                        hdr.table(mid -> {
                            mid.left().defaults().left();
                            String title = type.localizedName != null && !type.localizedName.isEmpty()
                                ? "终焉档案 · " + type.localizedName : "终焉单位";
                            mid.add(title).style(Styles.outlineLabel).color(crimson).fontScale(1.12f).row();
                            mid.add(new GlitchLabel(0.55f,
                                "[#ff5a5a]// END-PROTOCOL: ONLINE //[]",
                                "[#ffb347]// 真实血量台账: 已接管 //[]",
                                "[#ff3b4e]// 威胁等级: " + type.endRankName() + " //[]",
                                "[#7fd8ff]// 信号链路: 稳定 //[]"
                            )).fontScale(0.84f).padTop(3f);
                        }).growX().left();

                        hdr.table(Styles.black3, badge -> {
                            badge.margin(5f, 9f, 5f, 9f).right();
                            badge.add(type.endRankName()).style(Styles.outlineLabel).color(crimson).fontScale(0.95f).row();
                            badge.add(revivePipsText(revives)).fontScale(0.8f).padTop(2f);
                        }).right().padLeft(8f);
                    }).row();

                    // 核心数值四联卡
                    body.table(g -> {
                        g.defaults().growX().uniformX().pad(3f);
                        tile(g, "生命", compact(type.health), Pal.health);
                        tile(g, "护甲", compact(type.armor), amber);
                        tile(g, "移速 (格/秒)", Strings.autoFixed(type.speed * 60f / Vars.tilesize, 1), cyan);
                        tile(g, "射程 (格)", Strings.autoFixed(type.maxWeaponReach() / Vars.tilesize, 0), Pal.accent);
                    }).padTop(8f).row();

                    // 防御协议卡片
                    section(body, "防御协议 // ANTI-CHEAT", crimson);
                    body.table(Styles.grayPanelDark, box -> {
                        box.margin(8f, 10f, 8f, 10f).left().defaults().growX().left();
                        line(box, cyan, "单次全额伤害", compact(ac.damageThreshold), "低于此值按原伤结算，超出后按曲线衰减");
                        line(box, cyan, "衰减归零点", compact(ac.maxDamageThreshold), "单发超过此阈值的部分收益趋近于零");
                        line(box, amber, "台账单次上限", compact(ac.maxDamageTaken), "真实血量台账单次击中最多扣除量");
                        line(box, amber, "抗性累积", "≥ " + compact(ac.resistStart),
                            "叠伤减伤最高约 " + Math.round(ac.resistScl * 100f) + "% · "
                                + Strings.autoFixed(ac.resistTime / 60f, 1) + " 秒后消退");
                        line(box, emerald, "无敌帧阵列", ac.invincibilityArray + " 槽",
                            "每槽 " + Strings.autoFixed(ac.invincibilityDuration / 60f, 2) + " 秒 (限制高频连击)");
                        line(box, crimson, "复活协议", revives > 0 ? revives + " 次" : "无",
                            revives > 0 ? "归零回复 25% 生命并获得 2 秒无敌" : "血量归零即直接阵亡");
                    }).padTop(2f).row();

                    // 应对建议
                    section(body, "战术应对 // TACTICAL BRIEF", amber);
                    body.table(Styles.black5, tip -> {
                        tip.margin(0f).left();
                        tip.image(Tex.whiteui).color(amber).width(3.5f).growY();
                        tip.add("[lightgray]• 建议使用多座中高射速炮台持续施压，单发超重火力会触发衰减上限\n"
                            + "• 目标护甲为 [accent]" + compact(type.armor) + "[]，单发低于护甲的弹药几乎无法造成有效伤害\n"
                            + (revives > 0
                                ? "• 击破当前生命后保持火力衔接，待 2 秒复活无敌结束后立即补足输出"
                                : "• 该目标无复活协议，突破台账后即可直接完成斩杀"))
                            .fontScale(0.88f).wrap().growX().left().pad(8f, 10f, 8f, 10f);
                    }).padTop(2f).row();

                    // 武器系统 (和原版一样显示武器贴图!)
                    section(body, "武器系统 // ARSENAL", cyan);
                    weaponsList(body, type, type.weapons);

                    // 多节蠕虫单位额外展示节段武装
                    SegmentWormEntity.SegmentConfig segCfg = SegmentWormEntity.configs.get(type.name);
                    if(segCfg != null && segCfg.segmentType != null && segCfg.segmentType.weapons.any()){
                        section(body, "节段武装 // SEGMENTS (×" + segCfg.count + " 节)", amber);
                        weaponsList(body, segCfg.segmentType, segCfg.segmentType.weapons);
                    }
                }).growX().row();

                // 底部暗红收尾线
                p.image(Tex.whiteui).color(deepRed).height(1.5f).growX();
            }).width(panelWidth).pad(4f);
        });
    }

    private static void weaponsList(Table parent, UnitType owner, Seq<Weapon> source){
        Seq<WeaponGroup> groups = new Seq<>();
        for(Weapon w : source){
            if(w == null) continue;
            boolean isExec = w instanceof EndDespondencyWeapon;
            if(w.noAttack && !isExec) continue;
            if(w.bullet == null && !isExec) continue;
            if(w.flipSprite) continue;

            String key = weaponKey(w);
            WeaponGroup match = null;
            for(WeaponGroup g : groups){
                if(g.key.equals(key)){
                    match = g;
                    break;
                }
            }
            if(match == null){
                groups.add(new WeaponGroup(key, w));
            }else{
                match.count++;
            }
        }

        if(groups.isEmpty()){
            parent.add("[gray]该节点无独立外置武器").fontScale(0.86f).pad(4f).row();
            return;
        }

        parent.table(list -> {
            list.defaults().growX().padTop(3f).padBottom(3f);
            int idx = 1;
            for(WeaponGroup g : groups){
                Weapon w = g.weapon;
                boolean isExec = w instanceof EndDespondencyWeapon;
                TextureRegion region = resolveWeaponRegion(owner, w);
                String wName = resolveWeaponName(w, idx++);

                list.table(Styles.grayPanelDark, card -> {
                    card.margin(7f, 9f, 7f, 9f).left();

                    // 左侧: 原版风格武器贴图槽 (Scaling.bounded)
                    card.table(Styles.black3, slot -> {
                        slot.margin(4f);
                        if(region != null && region.found()){
                            slot.image(region).size(56f).scaling(Scaling.bounded);
                        }else{
                            slot.image(Icon.turret).size(34f).color(muted);
                        }
                    }).size(64f).padRight(10f);

                    // 右侧: 武器名称 + 数量徽标 + 数值详情
                    card.table(info -> {
                        info.left().defaults().left();

                        // 第一行: 武器名 + ×N + DPS 标签
                        info.table(top -> {
                            top.left();
                            top.add(wName).style(Styles.outlineLabel).color(Color.white).fontScale(0.96f);
                            if(g.count > 1){
                                top.add(" ×" + g.count).style(Styles.outlineLabel).color(amber).fontScale(0.95f).padLeft(4f);
                            }
                            if(isExec){
                                top.add("  [scarlet][三阶段处决][]").fontScale(0.84f);
                            }else if(w.bullet != null){
                                float dps = calcDps(w, w.bullet) * g.count;
                                top.add().growX();
                                top.add("DPS " + compact(dps)).style(Styles.outlineLabel).color(amber).fontScale(0.92f).right();
                            }
                        }).growX().row();

                        // 第二行: 单发 / 射速 / 射程 / 特效标签
                        if(isExec){
                            info.add("[lightgray]清杂冲击波 → 投矛锁定 → 碎片终结处决（无视常规防御）")
                                .fontScale(0.82f).wrap().growX().padTop(4f);
                        }else if(w.bullet != null){
                            BulletType b = w.bullet;
                            float damage = b.damage + Math.max(b.splashDamage, 0f);
                            float rate = 60f / Math.max(w.reload, 1f) * Math.max(w.shoot.shots, 1);
                            float reach = TurretRangeUtil.reach(b);
                            float rTiles = Math.max(reach, b.range) / Vars.tilesize;

                            String rateText = b instanceof ContinuousBulletType ? "持续光束" : Strings.autoFixed(rate, 2) + "/秒";
                            String rangeText = rTiles >= 1f ? Strings.autoFixed(rTiles, 0) + " 格" : "—";

                            info.table(statsRow -> {
                                statsRow.left();
                                statChip(statsRow, "单发", compact(damage), crimson);
                                statChip(statsRow, "射速", rateText, cyan);
                                statChip(statsRow, "射程", rangeText, Pal.accent);
                            }).padTop(4f).row();

                            String tags = bulletTags(b);
                            if(!tags.isEmpty()){
                                info.add(tags).fontScale(0.78f).color(muted).padTop(3f);
                            }
                        }
                    }).growX().left();
                }).row();
            }
        }).row();
    }

    private static TextureRegion resolveWeaponRegion(UnitType owner, Weapon w){
        if(w.name != null && !w.name.isEmpty()){
            TextureRegion preview = Core.atlas.find(w.name + "-preview");
            if(preview != null && preview.found()) return preview;
            if(w.region != null && w.region.found()) return w.region;
            TextureRegion direct = Core.atlas.find(w.name);
            if(direct != null && direct.found()) return direct;
            TextureRegion outline = Core.atlas.find(w.name + "-outline");
            if(outline != null && outline.found()) return outline;
            if(!w.name.startsWith("create-")){
                TextureRegion prefixed = Core.atlas.find("create-" + w.name);
                if(prefixed != null && prefixed.found()) return prefixed;
            }
        }
        if(w.region != null && w.region.found()) return w.region;
        if(owner != null && owner.uiIcon != null && owner.uiIcon.found()) return owner.uiIcon;
        return null;
    }

    private static String resolveWeaponName(Weapon w, int index){
        if(w.name != null && !w.name.isEmpty()){
            String key = "weapon." + w.name + ".name";
            if(Core.bundle.has(key)) return Core.bundle.get(key);
            String clean = w.name.startsWith("create-") ? w.name.substring("create-".length()) : w.name;
            return "#" + index + " " + clean;
        }
        return "#" + index + " 内置核心武装";
    }

    private static String weaponKey(Weapon w){
        String n = w.name == null ? "" : w.name;
        if(w.bullet == null) return n + "|exec";
        float dmg = Math.round(w.bullet.damage + Math.max(w.bullet.splashDamage, 0f));
        float rld = Math.round(w.reload);
        return n + "|" + dmg + "|" + rld + "|" + w.shoot.shots;
    }

    private static float calcDps(Weapon w, BulletType b){
        if(b instanceof ContinuousBulletType c){
            return b.damage * 60f / Math.max(c.damageInterval, 1f) * b.lifetime / (b.lifetime + Math.max(w.reload, 1f));
        }
        float damage = b.damage + Math.max(b.splashDamage, 0f);
        float rate = 60f / Math.max(w.reload, 1f) * Math.max(w.shoot.shots, 1);
        return damage * rate;
    }

    private static String bulletTags(BulletType b){
        StringBuilder sb = new StringBuilder();
        if(b instanceof ContinuousBulletType) sb.append("[#7fd8ff]◆ 持续激光[]  ");
        if(b.splashDamage > 0f && b.splashDamageRadius > 0f){
            sb.append("[#ffb347]◆ 溅射 ").append(Strings.autoFixed(b.splashDamageRadius / Vars.tilesize, 0)).append("格[]  ");
        }
        if(b.homingPower > 0.001f) sb.append("[#6ee7b7]◆ 追踪制导[]  ");
        if(b.lightning > 0) sb.append("[#7fd8ff]◆ 闪电 ×").append(b.lightning).append("[]  ");
        if(b.pierce || b.pierceCap > 0) sb.append("[lightgray]◆ 穿透[]  ");
        if(b.fragBullet != null) sb.append("[#ffb347]◆ 分裂弹×").append(b.fragBullets).append("[]  ");
        return sb.toString().trim();
    }

    private static void statChip(Table parent, String label, String value, Color color){
        parent.table(Styles.black3, chip -> {
            chip.margin(2f, 6f, 2f, 6f);
            chip.add("[gray]" + label + " []").fontScale(0.8f);
            chip.add(value).color(color).fontScale(0.85f);
        }).padRight(5f);
    }

    private static void tile(Table g, String label, String value, Color color){
        g.table(Styles.grayPanelDark, c -> {
            c.margin(0f).top();
            c.image(Tex.whiteui).color(color).height(2.5f).growX().row();
            c.add(value).style(Styles.outlineLabel).color(color).fontScale(1.2f).padTop(5f).row();
            c.add(label).color(muted).fontScale(0.78f).padTop(2f).padBottom(6f);
        });
    }

    private static void section(Table p, String title, Color accent){
        p.table(s -> {
            s.left();
            s.add("◆ ").color(accent).fontScale(0.9f);
            s.add(title).style(Styles.outlineLabel).color(accent).fontScale(0.92f).left().padRight(8f);
            s.image(Tex.whiteui).color(accent.cpy().a(0.45f)).height(1.5f).growX();
        }).padTop(10f).padBottom(4f).row();
    }

    private static void line(Table p, Color color, String name, String value, String note){
        p.table(l -> {
            l.left();
            l.image(Tex.whiteui).color(color).size(3.5f, 16f).padRight(7f);
            l.add(name).color(Color.white).fontScale(0.88f).width(114f).padRight(6f).left();
            l.add(value).style(Styles.outlineLabel).color(color).fontScale(0.9f).minWidth(90f).padRight(10f).left();
            l.add(note).color(muted).fontScale(0.82f).growX().wrap().left();
        }).padTop(3f).padBottom(2f).row();
    }

    private static String revivePipsText(int limit){
        if(limit <= 0) return "[gray]无复活[]";
        StringBuilder sb = new StringBuilder("[scarlet]");
        for(int i = 0; i < limit; i++) sb.append("◆");
        sb.append("[] [lightgray]").append(limit).append("次[]");
        return sb.toString();
    }

    // ===== 游戏内选中面板 =====

    public static void display(Unit unit, UnityUnitType type, Table table){
        int limit = Math.min(type.reviveLimit, EndCheatVars.MAX_REVIVES);
        EndCheatVars ac = type.antiCheatType;
        table.row();
        table.table(Styles.black8, p -> {
            p.margin(0f).left().defaults().growX().left();
            p.image(Tex.whiteui).color(crimson).height(2f).growX().row();

            p.table(inner -> {
                inner.margin(7f, 8f, 7f, 8f).left().defaults().growX().left();

                inner.table(top -> {
                    top.left();
                    top.add("◆ 终焉单位 · " + type.endRankName()).style(Styles.outlineLabel).color(crimson).fontScale(0.95f).left();
                    top.add().growX();
                    top.label(() -> {
                        if(limit <= 0) return "[gray]复活: 无[]";
                        int left = Math.max(limit - used(unit), 0);
                        StringBuilder pips = new StringBuilder("[lightgray]复活 [scarlet]");
                        for(int i = 0; i < limit; i++){
                            if(i == left) pips.append("[gray]");
                            pips.append(i < left ? "◆" : "◇");
                        }
                        return pips;
                    }).fontScale(0.86f).right();
                }).row();

                inner.add(new Bar(
                    () -> "台账生命 " + compact(health(unit)) + " / " + compact(unit.maxHealth),
                    () -> crimson,
                    () -> health(unit) / Math.max(unit.maxHealth, 1f))).height(17f).padTop(4f).row();

                inner.add(new Bar(
                    () -> "抗性减伤 " + Math.round(resist(unit) * 100f) + "%",
                    () -> amber,
                    () -> resist(unit))).height(15f).padTop(3f).row();

                inner.table(Styles.black3, foot -> {
                    foot.margin(3f, 6f, 3f, 6f).left();
                    foot.add("护甲 " + compact(type.armor)
                        + "  ·  单次全额 " + compact(ac.damageThreshold)
                        + "  ·  台账上限 " + compact(ac.maxDamageTaken))
                        .color(muted).fontScale(0.8f).left();
                }).padTop(4f);
            }).growX();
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

    private static final class WeaponGroup{
        final String key;
        final Weapon weapon;
        int count = 1;

        WeaponGroup(String key, Weapon weapon){
            this.key = key;
            this.weapon = weapon;
        }
    }
}
