package zzw.content.blocks.units;

import arc.Core;
import arc.func.Intc;
import arc.func.Prov;
import arc.math.Mathf;
import arc.scene.style.Drawable;
import arc.scene.ui.Button;
import arc.scene.ui.ImageButton;
import arc.scene.ui.ImageButton.ImageButtonStyle;
import arc.scene.ui.TextButton;
import arc.scene.ui.Tooltip;
import arc.scene.ui.layout.Table;
import arc.struct.Seq;
import arc.util.Scaling;
import arc.util.Strings;
import mindustry.Vars;
import mindustry.game.Team;
import mindustry.gen.Icon;
import mindustry.gen.Tex;
import mindustry.type.UnitType;
import mindustry.ui.Styles;
import mindustry.ui.dialogs.BaseDialog;
import mindustry.world.blocks.ItemSelection;
import zzw.content.Faction;
import zzw.content.FactionMeta;
import zzw.content.units.flame.FlameOutSFX;

import static mindustry.Vars.tilesize;
import static mindustry.Vars.world;

/**
 * 单位生成器的全部界面 (客户端)。
 *
 * <p>结构对齐参考模组: 方块配置面板 = 顶栏 + 单位/队伍/位置页签 + 生成按钮;
 * 完整单位选择放在对话框里。所有修改都只调用 {@link UnitSpawner.UnitSpawnerBuild#configure}
 * 发配置包, 不直接改生成结果, 联机时由服务端统一执行。</p>
 */
public final class UnitSpawnerUI{
    /** 当前筛选 (0 全部 / 1 地面 / 2 空中 / 3 海军), UI 级偏好, 全局共享 */
    private static int filterKind;

    private UnitSpawnerUI(){
    }

    private static String t(String key){
        return Core.bundle.get(key);
    }

    private static String f(String key, Object... args){
        return Core.bundle.format(key, args);
    }

    // ==================== 方块内配置面板 ====================

    public static void buildConfig(UnitSpawner.UnitSpawnerBuild build, Table table){
        table.margin(0f);

        // 顶栏: 当前单位 + 批量数量
        Table header = new Table(Tex.pane);
        header.margin(5f);
        header.image(() -> build.unit().uiIcon).size(28f).padRight(6f);
        header.label(() -> "[accent]" + build.unit().localizedName + "[]  [lightgray]x" + build.batch)
            .left().growX();
        table.add(header).growX().padBottom(4f).row();

        // 选择单位 / 立即生成
        Table actions = new Table();
        actions.button(t("ui.spawner.select-unit"), Styles.defaultt, () -> openDialog(build)).growX().height(36f);
        actions.button(Icon.add, Styles.cleari, 26f, build::requestSpawn).size(48f, 36f).padLeft(4f);
        table.add(actions).growX().row();

        // 页签
        Table tabs = new Table();
        Drawable[] icons = {Icon.units, Icon.players, Icon.grid, Icon.settings};
        for(int i = 0; i < icons.length; i++){
            final int mode = i;
            Button button = tabs.button(icons[i], Styles.clearTogglei, 24f, () -> build.uiMode = mode)
                .size(44f, 36f).get();
            button.update(() -> button.setChecked(build.uiMode == mode));
        }
        table.add(tabs).padTop(4f).row();

        Table unitPanel = unitBlock(build);
        Table teamPanel = teamBlock(build);
        Table posPanel = positionBlock(build);
        Table batchPanel = batchBlock(build);

        unitPanel.visible(() -> build.uiMode == 0);
        teamPanel.visible(() -> build.uiMode == 1);
        posPanel.visible(() -> build.uiMode == 2);
        batchPanel.visible(() -> build.uiMode == 3);

        table.stack(unitPanel, teamPanel, posPanel, batchPanel).growX().height(214f).padTop(2f).row();

        TextButton spawn = table.button("", Styles.defaultt, build::requestSpawn).growX().height(42f).padTop(4f).get();
        int[] lastBatch = {-1};
        spawn.update(() -> {
            if(lastBatch[0] != build.batch){
                lastBatch[0] = build.batch;
                spawn.setText(f("ui.spawner.spawn", build.batch));
            }
        });
        spawn.setText(f("ui.spawner.spawn", build.batch));
    }

    /** 单位页: 类型筛选 + 单位图标网格 (ItemSelection 自带搜索) */
    private static Table unitBlock(UnitSpawner.UnitSpawnerBuild build){
        Table panel = new Table();
        panel.top();

        Table holder = new Table();
        Table filters = new Table();
        filters.defaults().height(26f).padRight(2f);

        Runnable[] rebuild = new Runnable[1];
        String[] keys = {"ui.spawner.all", "ui.spawner.ground", "ui.spawner.air", "ui.spawner.naval"};
        for(int i = 0; i < keys.length; i++){
            final int mode = i;
            TextButton button = filters.button(t(keys[i]), Styles.flatTogglet, () -> {
                filterKind = mode;
                rebuild[0].run();
            }).get();
            button.update(() -> button.setChecked(filterKind == mode));
        }

        panel.add(filters).left().row();
        panel.add(holder).growX().top();

        rebuild[0] = () -> {
            holder.clearChildren();
            ItemSelection.buildTable(build.block, holder, filteredUnits(), build::unit,
                unit -> {
                    if(unit != null) build.configure(UnitSpawner.config(UnitSpawner.KIND_UNIT, unit.id));
                },
                false, 3, 5);
        };
        rebuild[0].run();

        return panel;
    }

    /** 队伍页: 16 个快捷队伍色块 + 更多队伍 */
    private static Table teamBlock(UnitSpawner.UnitSpawnerBuild build){
        Table panel = new Table();
        panel.top();

        for(int id = 0; id < 16; id++){
            teamButton(panel, build, Team.all[id], 30f);
            if(id % 8 == 7) panel.row();
        }

        panel.button(t("ui.spawner.more-teams"), Styles.cleart, () -> openTeamDialog(build))
            .growX().height(30f).padTop(4f).colspan(8).row();
        panel.label(() -> "[lightgray]" + f("ui.spawner.current-team", build.spawnTeam().localized())).padTop(4f);

        return panel;
    }

    /** 位置页: 按格步进 + 回中心 + 精确输入 */
    private static Table positionBlock(UnitSpawner.UnitSpawnerBuild build){
        Table panel = new Table();
        panel.top();

        Table xRow = new Table();
        xRow.label(() -> t("ui.spawner.x") + ": [white]" + Mathf.round(build.unitX / tilesize))
            .left().width(78f);
        xRow.button(Icon.left, Styles.cleari, 20f, () -> stepPosition(build, UnitSpawner.KIND_X, -tilesize))
            .size(34f, 30f);
        xRow.button(Icon.right, Styles.cleari, 20f, () -> stepPosition(build, UnitSpawner.KIND_X, tilesize))
            .size(34f, 30f);
        xRow.button(t("ui.spawner.reset-position"), Styles.cleart, () -> resetPosition(build))
            .height(30f).padLeft(4f);
        panel.add(xRow).growX().row();

        Table yRow = new Table();
        yRow.label(() -> t("ui.spawner.y") + ": [white]" + Mathf.round(build.unitY / tilesize))
            .left().width(78f);
        yRow.button(Icon.up, Styles.cleari, 20f, () -> stepPosition(build, UnitSpawner.KIND_Y, tilesize))
            .size(34f, 30f);
        yRow.button(Icon.down, Styles.cleari, 20f, () -> stepPosition(build, UnitSpawner.KIND_Y, -tilesize))
            .size(34f, 30f);
        yRow.button(t("ui.spawner.set-position"), Styles.cleart, () -> showPositionInput(build))
            .height(30f).padLeft(4f);
        panel.add(yRow).growX().row();

        panel.label(() -> "[lightgray]" + f("ui.spawner.position-hint",
            Mathf.round(build.unitX / tilesize), Mathf.round(build.unitY / tilesize)))
            .padTop(4f);

        return panel;
    }

    /** 批量页: 数量与阵型间距 */
    private static Table batchBlock(UnitSpawner.UnitSpawnerBuild build){
        Table panel = new Table();
        panel.top();

        stepper(panel, "ui.spawner.amount", () -> build.batch,
            value -> build.configure(UnitSpawner.config(UnitSpawner.KIND_BATCH, value)),
            1, UnitSpawner.MAX_BATCH, 1);

        stepper(panel, "ui.spawner.spacing", () -> build.spread,
            value -> build.configure(UnitSpawner.config(UnitSpawner.KIND_SPREAD, value)),
            0, UnitSpawner.MAX_SPREAD, 1);

        panel.label(() -> "[lightgray]" + t("ui.spawner.spacing-hint"))
            .wrap().width(280f).padTop(4f);

        return panel;
    }

    private static void stepper(Table parent, String labelKey, Prov<Integer> get, Intc set, int min, int max, int step){
        Table row = new Table(Tex.pane);
        row.margin(4f);
        row.label(() -> t(labelKey) + ": [white]" + get.get()).left().growX();
        row.button("-", Styles.cleart, () -> set.get(Math.max(min, get.get() - step))).size(36f, 30f);
        row.button("+", Styles.cleart, () -> set.get(Math.min(max, get.get() + step))).size(36f, 30f);
        parent.add(row).growX().padBottom(4f).row();
    }

    // ==================== 完整配置对话框 ====================

    public static void openDialog(UnitSpawner.UnitSpawnerBuild build){
        BaseDialog dialog = new BaseDialog(t("ui.spawner.title"));
        dialog.cont.margin(8f);

        // 左: 筛选 + 大网格
        Table left = new Table();
        left.top();

        Table holder = new Table();
        Table filters = new Table();
        filters.defaults().height(30f).padRight(2f);

        Runnable[] rebuild = new Runnable[1];
        String[] keys = {"ui.spawner.all", "ui.spawner.ground", "ui.spawner.air", "ui.spawner.naval"};
        for(int i = 0; i < keys.length; i++){
            final int mode = i;
            TextButton button = filters.button(t(keys[i]), Styles.flatTogglet, () -> {
                filterKind = mode;
                rebuild[0].run();
            }).get();
            button.update(() -> button.setChecked(filterKind == mode));
        }

        left.add(filters).left().padBottom(4f).row();
        left.add(holder).grow().row();

        rebuild[0] = () -> {
            holder.clearChildren();
            ItemSelection.buildTable(build.block, holder, filteredUnits(), build::unit,
                unit -> {
                    if(unit != null) build.configure(UnitSpawner.config(UnitSpawner.KIND_UNIT, unit.id));
                },
                false, 6, 8);
        };
        rebuild[0].run();

        // 右: 预览 + 队伍 + 位置 + 批量 + 生成 (放在滚动面板里, 小屏也能用)
        Table right = new Table();
        right.top();
        right.add(previewBlock(build)).growX().padBottom(6f).row();
        right.add(teamBlock(build)).growX().padBottom(6f).row();
        right.add(positionBlock(build)).growX().padBottom(6f).row();
        right.add(batchBlock(build)).growX().padBottom(6f).row();

        TextButton spawn = right.button("", Styles.defaultt, build::requestSpawn).growX().height(42f).get();
        int[] lastBatch = {-1};
        spawn.update(() -> {
            if(lastBatch[0] != build.batch){
                lastBatch[0] = build.batch;
                spawn.setText(f("ui.spawner.spawn", build.batch));
            }
        });
        spawn.setText(f("ui.spawner.spawn", build.batch));

        dialog.cont.add(left).top().left().width(360f);
        dialog.cont.pane(Styles.smallPane, pane -> pane.add(right).top().growX())
            .width(300f).height(360f).top().padLeft(8f);

        dialog.addCloseButton();
        dialog.show();
    }

    /** 单位属性预览 (生命/护甲/速度/体积/武器/DPS/类型/派系), 仅在选中单位变化时重建 */
    private static Table previewBlock(UnitSpawner.UnitSpawnerBuild build){
        Table block = new Table(Tex.pane);
        block.margin(6f);

        Table info = new Table();
        Runnable[] refresh = new Runnable[1];
        refresh[0] = () -> {
            info.clearChildren();
            UnitType unit = build.unit();
            info.image(unit.fullIcon).size(96f).scaling(Scaling.fit).padBottom(4f).row();
            info.add("[accent]" + unit.localizedName).padBottom(2f).row();
            info.add(statLine(unit)).wrap().width(252f).left().row();
        };
        refresh[0].run();

        int[] lastUnit = {build.unitId};
        block.update(() -> {
            if(lastUnit[0] != build.unitId){
                lastUnit[0] = build.unitId;
                refresh[0].run();
            }
        });

        block.add(info).growX();
        return block;
    }

    private static String statLine(UnitType unit){
        String type = unit.flying ? t("ui.spawner.air") : unit.naval ? t("ui.spawner.naval") : t("ui.spawner.ground");
        Faction faction = FactionMeta.map(unit);
        String source = faction == null ? t("ui.spawner.vanilla")
            : (faction.localizedName == null ? faction.name : faction.localizedName);
        int dps = Mathf.round(FlameOutSFX.inst.getUnitDps(unit));

        return "[lightgray]" + t("ui.spawner.health") + ":[] [white]" + Mathf.round(unit.health)
            + "   [lightgray]" + t("ui.spawner.armor") + ":[] [white]" + Mathf.round(unit.armor)
            + "\n[lightgray]" + t("ui.spawner.speed") + ":[] [white]" + Strings.fixed(unit.speed, 2)
            + "   [lightgray]" + t("ui.spawner.size") + ":[] [white]" + Mathf.round(unit.hitSize)
            + "\n[lightgray]" + t("ui.spawner.weapons") + ":[] [white]" + unit.weapons.size
            + "   [lightgray]DPS≈[] [white]" + dps
            + "\n[lightgray]" + t("ui.spawner.type") + ":[] [white]" + type
            + "\n[lightgray]" + t("ui.spawner.source") + ":[] [white]" + source;
    }

    // ==================== 队伍对话框 ====================

    private static void openTeamDialog(UnitSpawner.UnitSpawnerBuild build){
        BaseDialog dialog = new BaseDialog(t("ui.spawner.select-team"));
        dialog.cont.margin(8f);

        dialog.cont.add(t("ui.spawner.base-teams")).color(arc.graphics.Color.valueOf("ffd37f")).left().row();
        Table base = new Table();
        int i = 0;
        for(Team team : Team.baseTeams){
            teamButton(base, build, team, 34f);
            if(++i % 3 == 0) base.row();
        }
        dialog.cont.add(base).padBottom(6f).row();

        dialog.cont.add(t("ui.spawner.all-teams")).color(arc.graphics.Color.valueOf("ffd37f")).left().row();
        dialog.cont.pane(Styles.smallPane, pane -> {
            int j = 0;
            for(Team team : Team.all){
                teamButton(pane, build, team, 30f);
                if(++j % 8 == 0) pane.row();
            }
            pane.top();
        }).width(300f).height(190f).row();

        dialog.cont.button(t("ui.spawner.reset-team"), Styles.cleart,
            () -> build.configure(UnitSpawner.config(UnitSpawner.KIND_TEAM, build.team.id)))
            .growX().height(36f).padTop(4f).row();
        dialog.cont.button(t("ui.spawner.set-team-id"), Styles.cleart, () -> showTeamIdInput(build))
            .growX().height(36f).row();

        dialog.addCloseButton();
        dialog.show();
    }

    private static void showTeamIdInput(UnitSpawner.UnitSpawnerBuild build){
        Vars.ui.showTextInput(t("ui.spawner.set-team-id"), "ID (0-255)", 3, String.valueOf(build.teamId), true, text -> {
            int id;
            try{
                id = Integer.parseInt(text.trim());
            }catch(NumberFormatException e){
                Vars.ui.showErrorMessage(t("ui.spawner.invalid-team"));
                return;
            }
            if(id < 0 || id > 255){
                Vars.ui.showErrorMessage(t("ui.spawner.invalid-team"));
                return;
            }
            build.configure(UnitSpawner.config(UnitSpawner.KIND_TEAM, id));
        });
    }

    // ==================== 通用工具 ====================

    /** 队伍色块 (每个按钮复制一份样式, 不修改全局 Styles, 避免染色串到其它界面) */
    private static void teamButton(Table parent, UnitSpawner.UnitSpawnerBuild build, Team team, float size){
        ImageButtonStyle style = new ImageButtonStyle(Styles.clearTogglei);
        style.imageUpColor = team.color.cpy();
        style.imageOverColor = team.color.cpy();
        style.imageCheckedColor = team.color.cpy();

        ImageButton button = new ImageButton(Tex.whiteui, style);
        button.clicked(() -> build.configure(UnitSpawner.config(UnitSpawner.KIND_TEAM, team.id)));
        button.update(() -> button.setChecked(build.teamId == team.id));

        Tooltip tooltip = new Tooltip(tip -> {
            tip.background(Tex.pane);
            tip.margin(6f);
            tip.label(() -> team.coloredName() + " [lightgray](" + team.id + ")");
        });
        button.addListener(tooltip);

        parent.add(button).size(size).pad(2f);
    }

    private static Seq<UnitType> filteredUnits(){
        Seq<UnitType> all = UnitSpawner.spawnableUnits();
        Seq<UnitType> result = new Seq<>(all.size);
        for(UnitType unit : all){
            if(filterKind == 1 && (unit.flying || unit.naval)) continue;
            if(filterKind == 2 && !unit.flying) continue;
            if(filterKind == 3 && !unit.naval) continue;
            result.add(unit);
        }
        return result;
    }

    private static void stepPosition(UnitSpawner.UnitSpawnerBuild build, int kind, float delta){
        float value = (kind == UnitSpawner.KIND_X ? build.unitX : build.unitY) + delta;
        float max = kind == UnitSpawner.KIND_X ? world.unitWidth() : world.unitHeight();
        build.configure(UnitSpawner.config(kind, (int)Mathf.clamp(value, 0f, max)));
    }

    private static void resetPosition(UnitSpawner.UnitSpawnerBuild build){
        build.configure(UnitSpawner.config(UnitSpawner.KIND_X, (int)build.x));
        build.configure(UnitSpawner.config(UnitSpawner.KIND_Y, (int)build.y));
    }

    private static void showPositionInput(UnitSpawner.UnitSpawnerBuild build){
        Vars.ui.showTextInput(t("ui.spawner.set-position"), t("ui.spawner.x"), 6,
            String.valueOf(Mathf.round(build.unitX / tilesize)), true, xs -> {
                if(!applyPosition(build, UnitSpawner.KIND_X, xs)) return;
                Vars.ui.showTextInput(t("ui.spawner.set-position"), t("ui.spawner.y"), 6,
                    String.valueOf(Mathf.round(build.unitY / tilesize)), true,
                    ys -> applyPosition(build, UnitSpawner.KIND_Y, ys));
            });
    }

    private static boolean applyPosition(UnitSpawner.UnitSpawnerBuild build, int kind, String text){
        float tile;
        try{
            tile = Float.parseFloat(text.trim());
        }catch(NumberFormatException e){
            Vars.ui.showErrorMessage(t("ui.spawner.invalid-position"));
            return false;
        }

        float max = kind == UnitSpawner.KIND_X ? world.width() : world.height();
        if(tile < 0f || tile > max){
            Vars.ui.showErrorMessage(t("ui.spawner.invalid-position"));
            return false;
        }

        build.configure(UnitSpawner.config(kind, (int)(tile * tilesize)));
        return true;
    }
}
