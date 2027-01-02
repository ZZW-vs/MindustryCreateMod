package zzw.content.blocks.units;

import arc.Core;
import arc.func.Intc;
import arc.func.Prov;
import arc.math.Mathf;
import arc.scene.style.Drawable;
import arc.scene.style.TextureRegionDrawable;
import arc.scene.ui.ButtonGroup;
import arc.scene.ui.ImageButton;
import arc.scene.ui.ImageButton.ImageButtonStyle;
import arc.scene.ui.Label;
import arc.scene.ui.TextButton;
import arc.scene.ui.Tooltip;
import arc.scene.ui.layout.Scl;
import arc.scene.ui.layout.Table;
import arc.struct.Seq;
import arc.util.Scaling;
import arc.util.Strings;
import mindustry.Vars;
import mindustry.core.UI;
import mindustry.game.Team;
import mindustry.gen.Icon;
import mindustry.gen.Tex;
import mindustry.graphics.Pal;
import mindustry.type.UnitType;
import mindustry.ui.Styles;
import mindustry.ui.dialogs.BaseDialog;
import zzw.content.Faction;
import zzw.content.FactionMeta;
import zzw.content.units.flame.FlameOutSFX;

import static mindustry.Vars.tilesize;
import static mindustry.Vars.world;

/**
 * 单位生成器的全部界面 (客户端)。
 *
 * <p>布局原则:
 * <ul>
 *   <li>方块内只放"快捷卡片" (当前单位 / 快捷队伍 / 生成 / 打开完整配置), 避免浮动面板过高过窄;</li>
 *   <li>完整配置对话框按窗口宽度自适应: 宽屏双栏 (单位网格 + 右侧配置), 窄屏单栏四页签;</li>
 *   <li>尺寸统一用 {@code 物理像素 / Scl.scl()} 换算成 UI 单位, 手机与桌面都不会溢出;</li>
 *   <li>控件高度 38~52、图标 40~104, 采用原版 {@code Tex.pane} / {@code Styles} 视觉。</li>
 * </ul></p>
 */
public final class UnitSpawnerUI{
    /** 对话框判定为宽屏的 UI 宽度阈值 */
    private static final float WIDE_BREAKPOINT = 820f;
    /** 列表格列宽 (图标按钮 48 + 间距) */
    private static final float CELL = 52f;

    /** 当前筛选 (0 全部 / 1 地面 / 2 空中 / 3 海军), UI 级偏好, 全局共享 */
    private static int filterKind;
    /** 单位搜索词, UI 级偏好, 全局共享 */
    private static String searchText = "";

    private UnitSpawnerUI(){
    }

    private static String t(String key){
        return Core.bundle.get(key);
    }

    private static String f(String key, Object... args){
        return Core.bundle.format(key, args);
    }

    /** 当前 UI 宽度 (场景单位) */
    private static float uiWidth(){
        return Core.graphics.getWidth() / Scl.scl();
    }

    /** 当前 UI 高度 (场景单位) */
    private static float uiHeight(){
        return Core.graphics.getHeight() / Scl.scl();
    }

    // ==================== 方块内快捷面板 ====================

    public static void buildConfig(UnitSpawner.UnitSpawnerBuild build, Table table){
        table.margin(0f);

        float width = Mathf.clamp(uiWidth() * 0.40f, 320f, 380f);
        width = Math.min(width, uiWidth() - 24f);

        Table card = new Table(Tex.pane);
        card.margin(10f);
        card.defaults().padBottom(6f);

        card.add(unitHeader(build, 56f)).growX().row();

        // 快捷队伍色块
        Table teams = new Table();
        teams.left();
        for(Team team : Team.baseTeams){
            teamButton(teams, build, team, 40f);
        }
        card.add(teams).left().row();

        // 生成
        TextButton spawn = card.button("", Styles.flatBordert, build::requestSpawn).growX().height(48f).get();
        int[] lastBatch = {-1};
        spawn.update(() -> {
            if(lastBatch[0] != build.batch){
                lastBatch[0] = build.batch;
                spawn.setText(f("ui.spawner.spawn", build.batch));
            }
        });
        spawn.setText(f("ui.spawner.spawn", build.batch));
        card.row();

        // 完整配置
        card.button(t("ui.spawner.open-config"), Styles.flatBordert, () -> openDialog(build)).growX().height(40f);

        table.add(card).width(width);
    }

    /** 顶部单位卡: 强调色条 + 大图标 + 名称/队伍 + 实时属性块。 */
    private static Table unitHeader(UnitSpawner.UnitSpawnerBuild build, float icon){
        Table box = new Table(Styles.black6);
        box.margin(8f);
        box.image().color(Pal.accent).width(5f).growY().padRight(8f);
        Table info = new Table();
        info.left();
        info.table(top -> {
            top.left();
            top.table(Tex.pane, i -> i.image(() -> build.unit().uiIcon).size(icon).scaling(Scaling.fit)).padRight(10f);
            top.table(txt -> {
                txt.left();
                Label name = txt.label(() -> "[accent]" + build.unit().localizedName).growX().left().get();
                name.setFontScale(1.15f);
                name.setEllipsis(true);
                txt.row();
                txt.label(() -> "[#" + build.spawnTeam().color + "]■ " + build.spawnTeam().localized()
                    + "[]  [lightgray]× " + build.batch).left();
            }).growX().left();
        }).growX().row();
        info.table(stats -> {
            stats.defaults().growX().uniformX().pad(2f);
            statTile(stats, t("ui.spawner.health"), Pal.health, () -> UI.formatAmount((long)build.unit().health));
            statTile(stats, t("ui.spawner.armor"), Pal.accent, () -> Strings.autoFixed(build.unit().armor, 0));
            statTile(stats, t("ui.spawner.dps"), Pal.lightOrange, () -> UI.formatAmount((long)FlameOutSFX.inst.getUnitDps(build.unit())));
        }).growX().padTop(6f);
        box.add(info).growX();
        return box;
    }

    private static void statTile(Table parent, String label, arc.graphics.Color color, Prov<String> value){
        parent.table(Styles.black3, c -> {
            c.margin(4f);
            c.label(() -> value.get()).color(color).row();
            c.add(label).color(arc.graphics.Color.gray).fontScale(0.8f);
        });
    }

    // ==================== 完整配置对话框 ====================

    public static void openDialog(UnitSpawner.UnitSpawnerBuild build){
        float uiW = uiWidth();
        boolean wide = uiW >= WIDE_BREAKPOINT;
        float width = Math.min(uiW * 0.94f, 1100f);
        float height = Math.min(uiHeight() * 0.84f, 700f);

        BaseDialog dialog = new BaseDialog(t("ui.spawner.title"));
        dialog.cont.margin(6f);

        Table root = new Table();
        root.top();
        root.add(unitHeader(build, 64f)).growX().padBottom(8f).row();

        Table main = new Table();
        main.top();

        if(wide){
            Table left = new Table();
            left.top();
            buildUnitPicker(left, build, Math.max(360f, width - 400f));

            Table side = new Table();
            side.top();
            buildSidePanel(side, build);

            main.add(left).grow().top();
            main.pane(Styles.smallPane, pane -> pane.add(side).top().growX())
                .width(360f).growY().top().padLeft(8f);
        }else{
            buildTabbed(main, build, width - 20f, height - 190f);
        }

        root.add(main).grow().row();
        root.add(actionBar(build, dialog)).growX().padTop(8f).row();

        dialog.cont.add(root).size(width, height);
        dialog.update(() -> {
            if(!build.isValid()) dialog.hide();
        });
        dialog.closeOnBack();
        dialog.show();
    }

    /** 单位选择区: 搜索 + 类型筛选 + 大图标网格 (自适应列数) */
    private static void buildUnitPicker(Table parent, UnitSpawner.UnitSpawnerBuild build, float width){
        parent.top();

        Table grid = new Table();
        grid.top().left();

        Runnable[] rebuild = new Runnable[1];

        parent.table(search -> {
            search.image(Icon.zoom).size(22f).padRight(6f).color(Pal.gray);
            search.field(searchText, text -> {
                searchText = text;
                rebuild[0].run();
            }).growX().height(40f);
        }).growX().padBottom(6f).row();

        Table filters = new Table();
        filters.left();
        String[] keys = {"ui.spawner.all", "ui.spawner.ground", "ui.spawner.air", "ui.spawner.naval"};
        for(int i = 0; i < keys.length; i++){
            final int mode = i;
            TextButton button = filters.button(t(keys[i]), Styles.flatTogglet, () -> {
                filterKind = mode;
                rebuild[0].run();
            }).height(38f).padRight(4f).get();
            button.update(() -> button.setChecked(filterKind == mode));
        }
        parent.add(filters).left().padBottom(6f).row();
        parent.pane(Styles.smallPane, pane -> pane.add(grid).top().left()).grow().row();

        int columns = Mathf.clamp((int)((width - 24f) / CELL), 4, 14);

        rebuild[0] = () -> {
            grid.clearChildren();

            ButtonGroup<ImageButton> group = new ButtonGroup<>();
            group.setMinCheckCount(0);
            group.setMaxCheckCount(1);

            String query = searchText.trim().toLowerCase();
            int count = 0;
            for(UnitType unit : filteredUnits()){
                if(!query.isEmpty()
                    && !unit.localizedName.toLowerCase().contains(query)
                    && !unit.name.toLowerCase().contains(query)) continue;

                ImageButton button = new ImageButton(new TextureRegionDrawable(unit.fullIcon), Styles.clearTogglei);
                button.getImageCell().size(36f).scaling(Scaling.fit);
                button.clicked(() -> {
                    button.setChecked(true);
                    build.configure(UnitSpawner.config(UnitSpawner.KIND_UNIT, unit.id));
                });
                button.addListener(unitTooltip(unit));
                group.add(button);
                button.setChecked(unit.id == build.unitId);

                grid.add(button).size(48f).pad(2f);
                if(++count % columns == 0) grid.row();
            }

            if(count == 0){
                grid.add("[lightgray]" + t("ui.spawner.no-match")).pad(16f);
            }
        };
        rebuild[0].run();
    }

    private static Tooltip unitTooltip(UnitType unit){
        return new Tooltip(tip -> {
            tip.background(Tex.pane);
            tip.margin(6f);
            tip.add("[accent]" + unit.localizedName).left().row();
            tip.add("[lightgray]" + typeName(unit) + "  []"
                + t("ui.spawner.health") + " " + Mathf.round(unit.health)
                + "  " + t("ui.spawner.armor") + " " + Mathf.round(unit.armor)).left();
        });
    }

    /** 窄屏单位页底部的精简属性条 */
    private static Table unitSummary(UnitSpawner.UnitSpawnerBuild build){
        Table bar = new Table(Tex.pane);
        bar.margin(6f);
        bar.image(() -> build.unit().uiIcon).size(36f).padRight(8f);

        Label label = bar.add("").left().growX().get();
        label.setEllipsis(true);

        Runnable refresh = () -> {
            UnitType unit = build.unit();
            label.setText("[accent]" + unit.localizedName + "[]  [lightgray]"
                + t("ui.spawner.health") + " " + Mathf.round(unit.health)
                + "  " + t("ui.spawner.armor") + " " + Mathf.round(unit.armor)
                + "  " + t("ui.spawner.dps") + " " + Mathf.round(FlameOutSFX.inst.getUnitDps(unit)));
        };
        refresh.run();

        int[] lastUnit = {build.unitId};
        label.update(() -> {
            if(lastUnit[0] != build.unitId){
                lastUnit[0] = build.unitId;
                refresh.run();
            }
        });

        return bar;
    }

    /** 窄屏: 四个页签共用一块内容区 */
    private static void buildTabbed(Table parent, UnitSpawner.UnitSpawnerBuild build, float width, float height){
        int[] mode = {0};
        String[] keys = {"ui.spawner.units", "ui.spawner.team", "ui.spawner.position", "ui.spawner.batch"};

        Table tabs = new Table();
        tabs.left();
        for(int i = 0; i < keys.length; i++){
            final int index = i;
            TextButton button = tabs.button(t(keys[i]), Styles.flatTogglet, () -> mode[0] = index)
                .height(40f).padRight(4f).get();
            button.update(() -> button.setChecked(mode[0] == index));
        }
        parent.add(tabs).left().padBottom(6f).row();

        Table unitPanel = new Table();
        Table teamPanel = new Table();
        Table posPanel = new Table();
        Table batchPanel = new Table();
        unitPanel.top();
        teamPanel.top();
        posPanel.top();
        batchPanel.top();

        unitPanel.visible(() -> mode[0] == 0);
        teamPanel.visible(() -> mode[0] == 1);
        posPanel.visible(() -> mode[0] == 2);
        batchPanel.visible(() -> mode[0] == 3);

        buildUnitPicker(unitPanel, build, width);
        unitPanel.add(unitSummary(build)).growX().padTop(6f).row();
        buildTeamPanel(teamPanel, build, width);
        buildPositionPanel(posPanel, build, width);
        buildBatchPanel(batchPanel, build, width);

        parent.stack(unitPanel, teamPanel, posPanel, batchPanel).grow();
    }

    // ==================== 右侧 / 页签内容 ====================

    private static void buildSidePanel(Table side, UnitSpawner.UnitSpawnerBuild build){
        Table preview = card(side, t("ui.spawner.preview"));
        buildPreview(preview, build);

        Table teams = card(side, t("ui.spawner.team"));
        Table base = new Table();
        int i = 0;
        for(Team team : Team.baseTeams){
            teamButton(base, build, team, 42f);
            if(++i % 3 == 0) base.row();
        }
        teams.add(base).left().row();
        teams.label(() -> "[lightgray]" + f("ui.spawner.current-team", build.spawnTeam().localized()))
            .left().padTop(2f).row();
        teams.button(t("ui.spawner.more-teams"), Styles.cleart, () -> openTeamDialog(build))
            .growX().height(40f).padTop(4f).row();

        Table pos = card(side, t("ui.spawner.position"));
        buildPositionRows(pos, build);

        Table batch = card(side, t("ui.spawner.batch"));
        buildBatchRows(batch, build);
    }

    private static void buildTeamPanel(Table parent, UnitSpawner.UnitSpawnerBuild build, float width){
        Table base = new Table();
        for(Team team : Team.baseTeams){
            teamButton(base, build, team, 46f);
        }
        parent.add(base).left().padBottom(4f).row();
        parent.label(() -> "[lightgray]" + f("ui.spawner.current-team", build.spawnTeam().localized()))
            .left().padBottom(6f).row();

        parent.add("[accent]" + t("ui.spawner.all-teams")).left().padBottom(4f).row();

        int columns = Mathf.clamp((int)(width / 48f), 6, 14);
        parent.pane(Styles.smallPane, pane -> {
            int j = 0;
            for(Team team : Team.all){
                teamButton(pane, build, team, 40f);
                if(++j % columns == 0) pane.row();
            }
            pane.top();
        }).grow().row();

        parent.table(actions -> {
            actions.button(t("ui.spawner.reset-team"), Styles.cleart,
                () -> build.configure(UnitSpawner.config(UnitSpawner.KIND_TEAM, build.team.id)))
                .growX().height(46f).padRight(6f);
            actions.button(t("ui.spawner.set-team-id"), Styles.cleart, () -> showTeamIdInput(build))
                .growX().height(46f);
        }).growX().padTop(8f).left();
    }

    private static void buildPositionPanel(Table parent, UnitSpawner.UnitSpawnerBuild build, float width){
        Table card = new Table(Tex.pane);
        card.margin(10f);
        card.defaults().padBottom(8f);
        buildPositionRows(card, build);
        card.table(actions -> {
            actions.button(t("ui.spawner.reset-position"), Styles.cleart, () -> resetPosition(build))
                .growX().height(46f).padRight(6f);
            actions.button(t("ui.spawner.set-position"), Styles.cleart, () -> showPositionInput(build))
                .growX().height(46f);
        }).growX().padTop(4f).left();

        parent.add(card).width(Math.min(width, 460f));
    }

    private static void buildBatchPanel(Table parent, UnitSpawner.UnitSpawnerBuild build, float width){
        Table card = new Table(Tex.pane);
        card.margin(10f);
        buildBatchRows(card, build);
        card.label(() -> "[lightgray]" + t("ui.spawner.spacing-hint"))
            .wrap().width(Math.min(width - 40f, 420f)).left().padTop(4f).row();

        parent.add(card).width(Math.min(width, 460f));
    }

    private static void buildPositionRows(Table parent, UnitSpawner.UnitSpawnerBuild build){
        parent.add(positionRow(build, UnitSpawner.KIND_X, "ui.spawner.x", Icon.left, Icon.right)).growX().row();
        parent.add(positionRow(build, UnitSpawner.KIND_Y, "ui.spawner.y", Icon.down, Icon.up)).growX().row();
    }

    private static Table positionRow(UnitSpawner.UnitSpawnerBuild build, int kind, String labelKey, Drawable leftIcon, Drawable rightIcon){
        Table row = new Table();
        row.add("[lightgray]" + t(labelKey) + "[]").width(46f).left();

        Label value = row.add("").width(64f).center().get();
        value.setText("[white]" + Mathf.round((kind == UnitSpawner.KIND_X ? build.unitX : build.unitY) / tilesize));
        int[] last = {Integer.MIN_VALUE};
        value.update(() -> {
            int current = Mathf.round((kind == UnitSpawner.KIND_X ? build.unitX : build.unitY) / tilesize);
            if(last[0] != current){
                last[0] = current;
                value.setText("[white]" + current);
            }
        });

        row.button(leftIcon, Styles.cleari, 26f, () -> stepPosition(build, kind, -tilesize)).size(52f, 44f);
        row.button(rightIcon, Styles.cleari, 26f, () -> stepPosition(build, kind, tilesize)).size(52f, 44f);
        return row;
    }

    private static void buildBatchRows(Table parent, UnitSpawner.UnitSpawnerBuild build){
        stepper(parent, "ui.spawner.amount", () -> build.batch,
            value -> build.configure(UnitSpawner.config(UnitSpawner.KIND_BATCH, value)),
            1, UnitSpawner.MAX_BATCH, 1);

        stepper(parent, "ui.spawner.spacing", () -> build.spread,
            value -> build.configure(UnitSpawner.config(UnitSpawner.KIND_SPREAD, value)),
            0, UnitSpawner.MAX_SPREAD, 1);
    }

    /** 单位属性预览, 仅在选中单位变化时重建 */
    private static void buildPreview(Table parent, UnitSpawner.UnitSpawnerBuild build){
        Table info = new Table();
        Runnable[] refresh = new Runnable[1];
        refresh[0] = () -> {
            info.clearChildren();
            UnitType unit = build.unit();

            info.image(unit.fullIcon).size(104f).scaling(Scaling.fit).padBottom(6f).row();
            Label title = info.add("[accent]" + unit.localizedName).padBottom(6f).growX().get();
            title.setEllipsis(true);

            Table grid = new Table();
            grid.defaults().left().padBottom(3f);
            statPair(grid, "ui.spawner.health", String.valueOf(Mathf.round(unit.health)),
                "ui.spawner.armor", String.valueOf(Mathf.round(unit.armor)));
            grid.row();
            statPair(grid, "ui.spawner.speed", Strings.fixed(unit.speed, 2),
                "ui.spawner.size", String.valueOf(Mathf.round(unit.hitSize)));
            grid.row();
            statPair(grid, "ui.spawner.weapons", String.valueOf(unit.weapons.size),
                "ui.spawner.dps", String.valueOf(Mathf.round(FlameOutSFX.inst.getUnitDps(unit))));
            grid.row();
            statPair(grid, "ui.spawner.type", typeName(unit),
                "ui.spawner.source", sourceName(unit));

            info.add(grid).growX().row();
        };
        refresh[0].run();

        int[] lastUnit = {build.unitId};
        parent.update(() -> {
            if(lastUnit[0] != build.unitId){
                lastUnit[0] = build.unitId;
                refresh[0].run();
            }
        });

        parent.add(info).growX();
    }

    private static void statPair(Table table, String keyA, String valueA, String keyB, String valueB){
        table.add("[lightgray]" + t(keyA) + "[]").width(64f);
        table.add("[white]" + valueA).width(78f);
        table.add("[lightgray]" + t(keyB) + "[]").width(64f);
        Label value = table.add("[white]" + valueB).left().growX().get();
        value.setEllipsis(true);
    }

    private static String typeName(UnitType unit){
        return unit.flying ? t("ui.spawner.air") : unit.naval ? t("ui.spawner.naval") : t("ui.spawner.ground");
    }

    private static String sourceName(UnitType unit){
        Faction faction = FactionMeta.map(unit);
        if(faction == null) return t("ui.spawner.vanilla");
        return faction.localizedName == null ? faction.name : faction.localizedName;
    }

    // ==================== 队伍对话框 ====================

    private static void openTeamDialog(UnitSpawner.UnitSpawnerBuild build){
        float width = Math.min(uiWidth() * 0.90f, 680f);
        float height = Math.min(uiHeight() * 0.72f, 600f);

        BaseDialog dialog = new BaseDialog(t("ui.spawner.select-team"));
        dialog.cont.margin(6f);

        Table root = new Table();
        root.top();
        root.add(unitHeader(build, 64f)).growX().padBottom(8f).row();

        Table base = new Table();
        int i = 0;
        for(Team team : Team.baseTeams){
            teamButton(base, build, team, 64f);
            if(++i % 3 == 0) base.row();
        }
        root.add(base).padBottom(8f).row();
        root.label(() -> "[lightgray]" + f("ui.spawner.current-team", build.spawnTeam().localized()))
            .left().padBottom(8f).row();

        root.add("[accent]" + t("ui.spawner.all-teams")).left().padBottom(4f).row();

        int columns = Mathf.clamp((int)(width / 48f), 6, 14);
        root.pane(Styles.smallPane, pane -> {
            int j = 0;
            for(Team team : Team.all){
                teamButton(pane, build, team, 40f);
                if(++j % columns == 0) pane.row();
            }
            pane.top();
        }).grow().row();

        root.table(actions -> {
            actions.button(t("ui.spawner.reset-team"), Styles.cleart,
                () -> build.configure(UnitSpawner.config(UnitSpawner.KIND_TEAM, build.team.id)))
                .growX().height(46f).padRight(6f);
            actions.button(t("ui.spawner.set-team-id"), Styles.cleart, () -> showTeamIdInput(build))
                .growX().height(46f);
        }).growX().padTop(8f).left();

        dialog.cont.add(root).size(width, height);
        dialog.update(() -> {
            if(!build.isValid()) dialog.hide();
        });
        dialog.closeOnBack();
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

    // ==================== 通用部件 ====================

    private static Table card(Table parent, String title){
        Table card = new Table(Tex.pane);
        card.margin(8f);
        card.top();
        card.add("[accent]" + title).left().padBottom(4f).row();
        card.image().color(Pal.gray).height(2f).growX().padBottom(6f).row();
        parent.add(card).growX().padBottom(8f).row();
        return card;
    }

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

    private static void stepper(Table parent, String labelKey, Prov<Integer> get, Intc set, int min, int max, int step){
        Table row = new Table(Tex.pane);
        row.margin(8f);
        row.add("[lightgray]" + t(labelKey) + "[]").left().growX();
        row.button("-", Styles.defaultt, () -> set.get(Math.max(min, get.get() - step))).size(54f, 44f);

        Label value = row.add("").width(64f).center().get();
        value.setText("[white]" + get.get());
        int[] last = {Integer.MIN_VALUE};
        value.update(() -> {
            int current = get.get();
            if(last[0] != current){
                last[0] = current;
                value.setText("[white]" + current);
            }
        });

        row.button("+", Styles.defaultt, () -> set.get(Math.min(max, get.get() + step))).size(54f, 44f);
        parent.add(row).growX().padBottom(8f).row();
    }

    private static Table actionBar(UnitSpawner.UnitSpawnerBuild build, BaseDialog dialog){
        Table bar = new Table(Tex.pane);
        bar.margin(6f);

        Table summary = new Table();
        summary.left();
        summary.image(() -> build.unit().uiIcon).size(36f).padRight(8f);
        Label summaryText = summary.label(() -> "[accent]" + build.unit().localizedName + "  [lightgray]"
            + build.spawnTeam().localized() + " · x" + build.batch).left().get();
        summaryText.setEllipsis(true);
        bar.add(summary).growX().left();

        TextButton spawn = bar.button("", Styles.defaultt, build::requestSpawn).size(200f, 50f).get();
        int[] lastBatch = {-1};
        spawn.update(() -> {
            if(lastBatch[0] != build.batch){
                lastBatch[0] = build.batch;
                spawn.setText(f("ui.spawner.spawn", build.batch));
            }
        });
        spawn.setText(f("ui.spawner.spawn", build.batch));

        ImageButton close = bar.button(Icon.cancel, Styles.cleari, 24f, dialog::hide)
            .size(50f, 50f).padLeft(6f).get();
        close.addListener(new Tooltip(tip -> {
            tip.background(Tex.pane);
            tip.margin(6f);
            tip.label(() -> t("ui.spawner.close"));
        }));

        return bar;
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
