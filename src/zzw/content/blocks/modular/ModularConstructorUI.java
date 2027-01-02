package zzw.content.blocks.modular;

import arc.Core;
import arc.func.Cons;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.Lines;
import arc.graphics.g2d.TextureRegion;
import arc.input.KeyCode;
import arc.math.Mathf;
import arc.math.geom.Point2;
import arc.scene.Element;
import arc.scene.event.InputEvent;
import arc.scene.event.InputListener;
import arc.scene.ui.Button;
import arc.scene.ui.Button.ButtonStyle;
import arc.scene.ui.ImageButton;
import arc.scene.ui.Label;
import arc.scene.ui.ScrollPane;
import arc.scene.ui.layout.Cell;
import arc.scene.ui.layout.Scl;
import arc.scene.ui.layout.Table;
import arc.struct.GridMap;
import arc.struct.IntSeq;
import arc.struct.OrderedMap;
import arc.struct.OrderedSet;
import arc.struct.Seq;
import arc.util.Align;
import arc.util.Scaling;
import mindustry.gen.Icon;
import mindustry.gen.Tex;
import mindustry.type.Item;
import mindustry.type.ItemStack;
import mindustry.ui.Styles;
import mindustry.ui.dialogs.BaseDialog;
import zzw.content.graphics.UnityPal;

import static mindustry.Vars.*;

/**
 * 模块化构造蓝图编辑 UI (PU132 younggamExperimental.ModularConstructorUI 移植)。
 *
 * <p>Chopper 等模块化方块的蓝图编辑面板: 左侧按类别选择零件, 中间在网格上摆放,
 * 右侧统计总造价, 结果通过 {@link #getPackedSave()} 打包成字符串保存到方块配置。</p>
 */
public class ModularConstructorUI extends Element{
    /** 编辑网格单格像素 */
    static int CELL = 46;
    /** 面板强调色 (标题条 / 选中零件预览框) */
    static final Color accent = Color.valueOf("7fd8ff");
    /** 网格四周留白: 左侧摆选中零件预览, 其余方向留出画框呼吸感 */
    static final float GRID_PAD = 44f;
    static final Color[] colorPorts = new Color[100];
    static ImageButton prevChecked;
    static PartType currentCat;
    Point2 hover;
    final Seq<PartPlaceObj> partList = new Seq<>(), rootList = new Seq<>();
    final GridMap<PartPlaceObj> grid = new GridMap<>();
    Runnable onTileAction;
    TextureRegion partsSprite;
    PartInfo partsSelect;
    KeyCode dragButton;
    float prefHeight = 100f, costAccum = 1f, costAccumRate = 0.2f;
    int gridW = 1, gridH = 1;
    boolean isClickedRN;

    static{
        // 为每个连接端口随机生成一个辨识色
        for(int i = 0; i < 100; i++) colorPorts[i] = Color.HSVtoRGB(360f * Mathf.random(), 100f * Mathf.random(0.3f, 1f), 100f * Mathf.random(0.9f, 1f), 1f);
    }

    /** 创建蓝图编辑元素 (未挂载到面板时使用, 供脚本/测试)。 */
    public static ModularConstructorUI getModularConstructorUI(float pHeight, TextureRegion partsSprite, PartInfo[] partsConfig, IntSeq preConfig, int maxW, int maxH, float cstacc){
        ModularConstructorUI pp = new ModularConstructorUI();
        pp.init();
        pp.prefHeight = pHeight;
        pp.partsSprite = partsSprite;
        pp.gridW = maxW;
        pp.gridH = maxH;
        pp.costAccum = cstacc;
        // 格子尺寸随网格自适应: 5x5 / 7x7 都显示得足够大
        CELL = Math.max(30, Math.min(64, 448 / Math.max(maxW, maxH)));
        if(preConfig.isEmpty()){
            for(var pinfo : partsConfig){
                if(pinfo.prePlace != null) pp.placeTile(pinfo, pinfo.prePlace.x, pinfo.prePlace.y);
            }
        }else pp.loadSave(preConfig, partsConfig);
        return pp;
    }

    /** 当前窗口的 UI 宽度 (已按 UI 缩放换算), 面板自适应都以它为基准。 */
    static float uiWidth(){
        return Core.graphics.getWidth() / Scl.scl();
    }

    /** 当前窗口的 UI 高度 (已按 UI 缩放换算)。 */
    static float uiHeight(){
        return Core.graphics.getHeight() / Scl.scl();
    }

    /**
     * 把蓝图编辑 UI 挂载到指定 Table 上 (方块 buildConfiguration 调用)。
     *
     * <p>版式: 顶栏"标题 + 网格信息", 下方三栏卡片 —— 左栏分类与零件列表、中栏蓝图网格、
     * 右栏合计造价。格子大小由窗口剩余空间反推, 分辨率变化时整体缩放而不溢出屏幕。</p>
     */
    public static ModularConstructorUI applyModularConstructorUI(Table table, TextureRegion partsSprite, int spriteW, int spriteH, PartInfo[] partsConfig, int maxW, int maxH, IntSeq preConfig, PartType[] categories, float cstaccum){
        PartInfo.preCalcConnection(partsConfig);
        PartInfo.assignPartSprites(partsConfig, partsSprite, spriteW, spriteH);

        ModularConstructorUI modElement = getModularConstructorUI(400f, partsSprite, partsConfig, preConfig, maxW, maxH, cstaccum);
        currentCat = null;

        // ===== 尺寸自适应: 按窗口宽度分三栏, 再用剩余空间反推格子大小 =====
        float uiW = uiWidth(), uiH = uiHeight();
        float leftW = Mathf.clamp(uiW * 0.23f, 232f, 312f);
        float rightW = Mathf.clamp(uiW * 0.16f, 168f, 236f);
        float gridAreaW = Math.max(240f, uiW - leftW - rightW - 120f);
        float gridAreaH = Math.max(220f, uiH - 300f);
        CELL = Mathf.clamp((int)Math.min((gridAreaW - GRID_PAD * 2f) / maxW, (gridAreaH - GRID_PAD * 2f) / maxH), 20, 64);
        float elemW = maxW * CELL + GRID_PAD * 2f, elemH = maxH * CELL + GRID_PAD * 2f;
        float listW = leftW - 44f, textW = Math.max(92f, listW - 84f);
        int costCols = listW >= 214f ? 3 : 2;
        float costCellW = listW / costCols - 4f;

        // ===== 左栏: 分类 + 零件卡片列表 =====
        Cons<Table> partSelectCons = scrollTable -> {
            float costInc = modElement.costAccum;
            scrollTable.clearChildren();
            scrollTable.top().left();
            // 分类内按"总造价从低到高"排序 (同价保持注册顺序), 便宜的零件在前, 便于从零搭起
            Seq<PartInfo> list = new Seq<>();
            for(var pinfo : partsConfig){
                if(!pinfo.cannotPlace && pinfo.category == currentCat) list.add(pinfo);
            }
            list.sort((a, b) -> Float.compare(partCost(a), partCost(b)));
            // 自动选中当前分类的第一个可放置零件, 避免"点了网格却没反应"
            if(modElement.partsSelect == null || modElement.partsSelect.cannotPlace || modElement.partsSelect.category != currentCat){
                modElement.partsSelect = list.isEmpty() ? null : list.first();
            }
            for(var pinfo : list){
                scrollTable.row();
                addConsButton(scrollTable, butt -> {
                    butt.top().left().margin(9f).defaults().left().top();
                    // 第一行: 零件图标 + 名称 / 关键属性摘要
                    butt.table(topTable -> {
                        topTable.left();
                        topTable.add(new BorderImage(pinfo.texRegion, 2f)).size(44f).padRight(9f);
                        topTable.table(txt -> {
                            txt.left();
                            txt.add(pinfo.name).left().fontScale(1.05f).padBottom(3f).row();
                            // 直接列出关键属性, 不用每个零件都点 info 才知道它干什么
                            txt.add("[lightgray]" + PartInfo.summary(pinfo)).width(textW).wrap().left().fontScale(0.85f);
                        }).growX().left();
                    }).growX().padBottom(6f).row();
                    // 第二行: 造价网格 + 详情按钮
                    butt.table(botTable -> {
                        botTable.left();
                        addCostGrid(botTable, pinfo.cost, costInc, costCols, costCellW);
                        botTable.button(Tex.whiteui, Styles.clearNonei, 44f, () -> displayPartInfo(pinfo))
                            .size(40f).padLeft(6f).get().getStyle().imageUp = Icon.infoSmall;
                    }).growX();
                }, Styles.defaultb, () -> modElement.partsSelect = pinfo).width(listW).padBottom(7f);
            }
        };
        Table parts = new Table();
        Runnable rebuildParts = () -> partSelectCons.get(parts);
        ScrollPane pane = new ScrollPane(parts, Styles.smallPane);
        pane.setScrollingDisabled(true, false);
        pane.setFadeScrollBars(false);

        prevChecked = null;
        Table catTable = new Table();
        catTable.left();
        ImageButton firstCat = null;
        for(var i : categories){
            // 跳过没有任何可放置零件的空分类 (PU132 原版 saw 分类即为空, 点击只会得到空白列表)
            boolean usable = false;
            for(var p : partsConfig){
                if(p.category == i && !p.cannotPlace){
                    usable = true;
                    break;
                }
            }
            if(!usable) continue;
            ImageButton catButt = new ImageButton(i.region, Styles.clearTogglei);
            catButt.getImageCell().size(38f).scaling(Scaling.fit);
            catButt.clicked(() -> {
                currentCat = i;
                rebuildParts.run();
                catButt.setChecked(true);
                if(prevChecked != null) prevChecked.setChecked(false);
                prevChecked = catButt;
            });
            catTable.add(catButt).size(46f).padRight(6f).tooltip(PartInfo.text("part.category." + i.name(), i.name()));
            if(firstCat == null){
                firstCat = catButt;
                currentCat = i;
                catButt.setChecked(true);
                prevChecked = catButt;
            }
        }

        Table leftCard = new Table(Styles.black6);
        leftCard.margin(10f);
        leftCard.top().left();
        leftCard.add(catTable).left().growX().padBottom(8f).row();
        leftCard.add(pane).grow().row();

        // ===== 右栏: 合计造价 =====
        Cons<Table> costCons = cstTable -> {
            cstTable.clearChildren();
            cstTable.top().left();
            OrderedMap<Item, Integer> csTot = modElement.getTotalCost();
            if(csTot.size == 0){
                cstTable.add("[gray]" + PartInfo.text("bar.blueprint.empty", "尚未放置零件")).left().fontScale(0.9f);
                return;
            }
            int i = 0;
            for(var cost : csTot){
                if(i % 2 == 0) cstTable.row();
                cstTable.table(cell -> {
                    cell.left();
                    cell.image(cost.key.uiIcon).size(iconSmall).padRight(4f);
                    cell.add("[lightgray]" + cost.value).minWidth(26f).left();
                }).width(70f).left().padBottom(2f);
                i++;
            }
        };
        Table totals = new Table();
        Runnable rebuildTotals = () -> costCons.get(totals);

        Table rightCard = new Table(Styles.black6);
        rightCard.margin(10f);
        rightCard.top().left();
        rightCard.add("[accent]" + PartInfo.text("bar.blueprint.totalcost", "合计造价")).left().padBottom(5f).row();
        rightCard.image().color(Color.darkGray).height(2f).growX().padBottom(6f).row();
        rightCard.pane(Styles.smallPane, p -> p.add(totals).top().left()).grow().row();

        // ===== 顶栏: 标题 + 网格信息 =====
        table.table(head -> {
            head.left();
            head.image().color(accent).size(5f, 34f).padRight(10f);
            head.table(txt -> {
                txt.left();
                txt.add(PartInfo.text("bar.blueprint.workbench", "蓝图工作台")).color(accent).fontScale(1.2f).left().row();
                // 操作提示: 原来面板上没有文字说明, 玩家不知道能右键删零件
                txt.add("[gray]" + PartInfo.text("bar.blueprint.hint", "左键放置 / 右键移除")).fontScale(0.85f).left();
            }).growX().left();
            head.table(chip -> {
                chip.right();
                chip.add("[lightgray]" + PartInfo.text("bar.blueprint.grid", "网格") + "  [white]" + maxW + " × " + maxH)
                    .right().fontScale(0.95f).row();
                Label placed = chip.add("").right().fontScale(0.95f).get();
                int[] lastPlaced = {-1};
                placed.update(() -> {
                    if(lastPlaced[0] == modElement.partList.size) return;
                    lastPlaced[0] = modElement.partList.size;
                    placed.setText("[lightgray]" + PartInfo.text("bar.blueprint.placed", "已放置") + "  [white]" + lastPlaced[0]);
                });
            }).right().padLeft(16f);
        }).growX().colspan(3).padBottom(10f).row();

        // ===== 三栏主体 =====
        table.add(leftCard).width(leftW).height(elemH).top().padRight(10f);
        table.add(modElement).size(elemW, elemH).top();
        table.add(rightCard).width(rightW).height(elemH).top().padLeft(10f);

        rebuildParts.run();
        modElement.onTileAction = () -> {
            rebuildParts.run();
            rebuildTotals.run();
        };
        rebuildTotals.run();
        return modElement;
    }

    /** 零件总造价 (各材料数量之和), 用于零件列表排序。 */
    static float partCost(PartInfo part){
        float sum = 0f;
        for(var stack : part.cost) sum += stack.amount;
        return sum;
    }

    /** 配方网格: 图标 + 数量按固定列宽对齐, 超过 columns 个自动换行。 */
    static void addCostGrid(Table table, ItemStack[] costs, float costInc, int columns){
        addCostGrid(table, costs, costInc, columns, 70f);
    }

    /** 同上, 列宽由调用方给定 (窄面板里放不下 70 的固定列宽)。 */
    static void addCostGrid(Table table, ItemStack[] costs, float costInc, int columns, float cellW){
        int i = 0;
        for(var cst : costs){
            if(i % columns == 0) table.row();
            table.table(cell -> {
                cell.left();
                cell.image(cst.item.uiIcon).size(iconSmall).padRight(3f);
                cell.add("[gray]" + Mathf.floor(cst.amount * costInc)).minWidth(26f).left();
            }).width(cellW).left();
            i++;
        }
    }

    static Cell<Button> addConsButton(Table table, Cons<Button> consFunc, ButtonStyle style, Runnable runnable){
        Button button = new Button(style);
        button.clearChildren();
        button.clicked(runnable);
        consFunc.get(button);
        return table.add(button);
    }

    static void displayPartInfo(PartInfo part){
        BaseDialog dialog = new BaseDialog(part.name);
        dialog.setFillParent(false);
        Table cont = dialog.cont;
        cont.margin(12f);
        float width = Math.min(470f, uiWidth() - 140f);
        cont.table(Styles.black6, p -> {
            p.margin(12f).left().defaults().left();
            // 标题: 零件图 + 名称 / 说明
            p.table(h -> {
                h.left();
                if(part.texRegion != null) h.add(new BorderImage(part.texRegion, 2f)).size(40f).padRight(10f);
                h.table(txt -> {
                    txt.left();
                    txt.add(part.name).color(accent).fontScale(1.15f).left().padBottom(3f).row();
                    txt.add("[lightgray]" + part.desc).width(width - 80f).wrap().fontScale(0.9f).left();
                }).growX().left();
            }).growX().padBottom(8f).row();
            p.image().color(Color.darkGray).height(2f).growX().padBottom(4f).row();
            p.add("[accent]" + Core.bundle.get("bar.blueprint.partstats", "属性")).left().padBottom(4f).row();
            // 名称定宽 + 数值左对齐, 双列排布, 多行属性也保持整齐
            int[] n = {0};
            p.table(t -> {
                for(var stat : part.stats){
                    if(n[0]++ % 2 == 0) t.row();
                    t.table(cell -> {
                        cell.left();
                        cell.add("[lightgray]" + PartInfo.text(stat.key.name, stat.key.name())).width(92f).left();
                        cell.add("[white]" + PartInfo.valueText(stat.value.value)).left();
                    }).left().padRight(20f).padBottom(4f);
                }
            }).width(width).left();
        }).width(width + 24f);
        dialog.buttons.button("@ok", dialog::hide).size(130f, 54f);
        dialog.show();
    }

    @Override
    public void draw(){
        float amx = x + width * 0.5f;
        float amy = y + height * 0.5f;
        int gw = gridW * CELL;
        int gh = gridH * CELL;
        float gamx = amx - gw * 0.5f;
        float gamy = amy - gh * 0.5f;
        Draw.color(UnityPal.bgCol);
        Fill.rect(amx, amy, width, height);
        boolean turretGrid = partList.contains(p -> p.part.icon != null);
        Draw.color(turretGrid ? Color.valueOf("18263a") : UnityPal.blueprintCol);
        Fill.rect(amx, amy, gw, gh);
        // 网格线
        Lines.stroke(1f, Color.white);
        Draw.alpha(0.22f);
        for(int i = 0; i <= gridW; i++) Lines.line(gamx + i * CELL, gamy, gamx + i * CELL, gamy + gh);
        for(int j = 0; j <= gridH; j++) Lines.line(gamx, gamy + j * CELL, gamx + gw, gamy + j * CELL);
        Draw.color();
        // 蓝图外框
        Lines.stroke(3f, UnityPal.blueprintCol.cpy().lerp(Color.white, 0.6f));
        Lines.rect(gamx - 4f, gamy - 4f, gw + 8f, gh + 8f);
        // 核心格高亮 (炮台核心固定在正中央, 也是旋转中心)
        for(var p : partList){
            if(!p.part.isRoot || p.part.icon == null) continue;
            float rx = gamx + (p.x + 0.5f) * CELL, ry = gamy + (p.y + 0.5f) * CELL;
            Draw.color(mindustry.graphics.Pal.accent, 0.12f);
            Fill.rect(rx, gamy + gh / 2f, CELL, gh);
            Fill.rect(gamx + gw / 2f, ry, gw, CELL);
            Lines.stroke(3f, mindustry.graphics.Pal.accent);
            Lines.square(rx, ry, CELL * 0.5f + 3f + arc.math.Mathf.absin(arc.util.Time.time, 8f, 3f));
        }
        Draw.color();
        boolean turret = partList.contains(p -> p.part.icon != null);
        if(turret){
            // 炮口朝向 + 每根炮管的炮道 (绿=畅通, 红=被遮挡)
            for(var p : partList){
                if(p.part.icon == null || !p.part.icon.endsWith("breach")) continue;
                int top = p.y + p.part.th;
                boolean blocked = false;
                for(int i = p.x; i < p.x + p.part.tw; i++){
                    for(int j = top; j < gridH; j++) blocked |= getPartAt(i, j) != null;
                }
                Draw.color(blocked ? Color.scarlet : Color.lime, 0.28f);
                Fill.crect(gamx + p.x * CELL + 3f, gamy + top * CELL, p.part.tw * CELL - 6f, (gridH - top) * CELL);
            }
            Draw.color(Color.white);
            for(int i = -1; i <= 1; i++) Fill.tri(amx + i * 30f - 9f, gamy + gh + 3f, amx + i * 30f + 9f, gamy + gh + 3f, amx + i * 30f, gamy + gh + 15f);
        }
        Draw.color();
        for(var p : partList){
            if(!p.valid){
                Draw.color(p.flash % 10 < 5 ? Color.pink : Color.white);
                p.flash++;
            }else Draw.color();
            if(p.part.icon != null){
                Color tint = partTint(p.part.icon);
                float bx = p.x * CELL + gamx + 3f, by = p.y * CELL + gamy + 3f, bw = p.part.tw * CELL - 6f, bh = p.part.th * CELL - 6f;
                Draw.color(tint, 0.32f);
                Fill.crect(bx, by, bw, bh);
                Lines.stroke(2f, tint);
                Lines.rect(bx, by, bw, bh);
                Draw.color();
            }
            Draw.rect(p.part.texRegion, p.x * CELL + gamx + p.part.tw * CELL / 2f, p.y * CELL + gamy + p.part.th * CELL / 2f, p.part.tw * CELL, p.part.th * CELL);
            // 炮台零件四向通用, 常驻端口菱形只会糊住画面, 仅其它模块化方块显示
            if(p.part.icon == null) drawOpenConnectionPorts(p.part, p.x, p.y, gamx, gamy);
        }
        // 左下角: 当前选中零件预览 (画在网格外的留白里, 不遮挡蓝图)
        float pvx = x + GRID_PAD * 0.5f + 2f, pvy = y + GRID_PAD * 0.5f + 2f;
        Draw.color(Color.black, 0.55f);
        Fill.rect(pvx, pvy, 32f, 32f);
        Lines.stroke(1.5f, partsSelect != null ? accent : Color.darkGray);
        Lines.rect(pvx - 17f, pvy - 17f, 34f, 34f);
        Draw.color();
        if(partsSelect != null){
            Draw.rect(partsSelect.texRegion, pvx, pvy, 26f, 26f);
            if(hover != null){
                Draw.color(canPlace(partsSelect, hover.x, hover.y) ? Color.white : Color.red, 0.3f);
                Draw.rect(partsSelect.texRegion, hover.x * CELL + gamx + partsSelect.tw * CELL / 2f, hover.y * CELL + gamy + partsSelect.th * CELL / 2f, partsSelect.tw * CELL, partsSelect.th * CELL);
                drawOpenConnectionPorts(partsSelect, hover.x, hover.y, gamx, gamy);
            }
        }
    }

    void drawOpenConnectionPorts(PartInfo ps, int x, int y, float offx, float offy){
        for(var conout : ps.connInList){
            int opcx = x + conout.x + conout.dir.x;
            int opcy = y + conout.y + conout.dir.y;
            if(getPartAt(opcx, opcy) == null){
                float brcx = (opcx - conout.dir.x * 0.5f + 0.5f) * CELL + offx;
                float brcy = (opcy - conout.dir.y * 0.5f + 0.5f) * CELL + offy;
                Draw.color(Color.black);
                Fill.square(brcx, brcy, 6f, 45f);
                Draw.color(colorPorts[conout.id - 1]);
                Fill.square(brcx, brcy, 2f, 45f);
                Draw.color();
            }
        }
        for(var conout : ps.connOutList){
            int opcx = x + conout.x + conout.dir.x;
            int opcy = y + conout.y + conout.dir.y;
            if(getPartAt(opcx, opcy) == null){
                float brcx = (opcx - conout.dir.x * 0.5f + 0.5f) * CELL + offx;
                float brcy = (opcy - conout.dir.y * 0.5f + 0.5f) * CELL + offy;
                Draw.color(Color.black);
                Fill.square(brcx, brcy, 6f, 45f);
                Draw.color(colorPorts[conout.id - 1]);
                Lines.stroke(2f);
                Lines.poly(brcx, brcy, 4, 3f, 0f);
                Draw.color();
            }
        }
    }

    static Color partTint(String icon){
        return switch(icon){
            case "gbreach" -> mindustry.graphics.Pal.lightOrange;
            case "grbreach" -> mindustry.graphics.Pal.remove;
            case "cbreach" -> mindustry.graphics.Pal.lancerLaser;
            case "clbreach" -> mindustry.graphics.Pal.heal;
            case "apacker" -> mindustry.graphics.Pal.accent;
            case "firemod" -> mindustry.graphics.Pal.lightFlame;
            case "homingmod" -> mindustry.graphics.Pal.sapBullet;
            case "rad" -> Color.sky;
            default -> mindustry.graphics.Pal.lightishGray;
        };
    }

    @Override
    public float getPrefHeight(){
        return prefHeight;
    }

    boolean inBounds(PartInfo partType, int x, int y){
        return partType != null && inBoundsRect(x, y, partType.tw, partType.th);
    }

    boolean inBoundsRect(int x, int y, int w, int h){
        return !(x < 0 || x + w > gridW || y < 0 || y + h > gridH);
    }

    /**
     * 是否可以在指定格放置零件。
     *
     * <p>只校验边界与占用, 不强制要求与已有零件连通 —— 否则网格边角格 (与中心根零件
     * 斜对角、无法正交连通) 将永远放不下零件。连接端口仍会绘制出来作为拼装提示。</p>
     */
    boolean canPlace(PartInfo partType, int x, int y){
        return canPlaceConn(partType, x, y, false);
    }

    boolean canPlaceConn(PartInfo partType, int x, int y, boolean chkConnection){
        if(!inBounds(partType, x, y)) return false;
        for(int px = 0, lenX = partType.tw; px < lenX; px++){
            for(int py = 0, lenY = partType.th; py < lenY; py++){
                if(getPartAt(x + px, y + py) != null) return false;
            }
        }
        if(chkConnection){
            boolean hasConnection = partType.connInList.isEmpty();
            for(var i : partType.connInList){
                PartPlaceObj fromPart = getPartAt(x + i.x + i.dir.x, y + i.y + i.dir.y);
                if(fromPart != null) hasConnection |= partCanConnectOut(fromPart, i.x + x, i.y + y, i.id);
            }
            if(!hasConnection){
                for(var i : partType.connOutList){
                    PartPlaceObj fromPart = getPartAt(x + i.x + i.dir.x, y + i.y + i.dir.y);
                    if(fromPart != null) hasConnection |= partCanConnectIn(fromPart, i.x + x, i.y + y, i.id);
                }
            }
            return hasConnection;
        }
        return true;
    }

    void rebuildFromRoots(){
        // 允许自由摆放: 所有已放置零件都视为有效并保存
        for(int i = 0, len = partList.size; i < len; i++) partList.get(i).valid = true;
    }

    boolean removeTile(PartPlaceObj part){
        if(part == null) return false;
        PartInfo prt = part.part;
        if(prt.isRoot) return false;
        for(var i : part.parents){
            i.children.remove(part);
        }
        int lenX = prt.tw;
        int lenY = prt.th;
        for(int px = 0; px < lenX; px++){
            for(int py = 0; py < lenY; py++) grid.remove(part.x + px, part.y + py);
        }
        partList.remove(part);
        rebuildFromRoots();
        costAccum -= costAccumRate * lenX * lenY;
        return true;
    }

    boolean placeTile(PartInfo partType, int x, int y){
        if(!canPlace(partType, x, y)) return false;
        placeTileDirect(partType, x, y);
        return true;
    }

    boolean placeTileDirect(PartInfo partType, int x, int y){
        PartPlaceObj partPlaceObj = new PartPlaceObj(x, y, partType);
        for(var i : partType.connInList){
            PartPlaceObj fromPart = getPartAt(x + i.x + i.dir.x, y + i.y + i.dir.y);
            if(fromPart != null && partCanConnectOut(fromPart, i.x + x, i.y + y, i.id)){
                partPlaceObj.parents.add(fromPart);
                fromPart.children.add(partPlaceObj);
            }
        }
        for(var i : partType.connOutList){
            PartPlaceObj fromPart = getPartAt(x + i.x + i.dir.x, y + i.y + i.dir.y);
            if(fromPart != null && partCanConnectOut(fromPart, i.x + x, i.y + y, i.id)){
                partPlaceObj.children.add(fromPart);
                fromPart.parents.add(partPlaceObj);
            }
        }
        int xLen = partType.tw;
        int yLen = partType.th;
        for(int px = 0; px < xLen; px++){
            for(int py = 0; py < yLen; py++) grid.put(x + px, y + py, partPlaceObj);
        }
        if(partType.isRoot) rootList.add(partPlaceObj);
        partList.add(partPlaceObj);
        rebuildFromRoots();
        costAccum += costAccumRate * xLen * yLen;
        return true;
    }

    void onIsClicked(InputEvent event, float x, float y, int point, KeyCode butt){
        isClickedRN = true;
        Point2 gPos = uiToGridPos(x, y);
        boolean success;
        if(butt == KeyCode.mouseRight) success = removeTile(getPartAt(gPos.x, gPos.y));
        else success = placeTile(partsSelect, gPos.x, gPos.y);
        dragButton = butt;
        if(onTileAction != null && success) onTileAction.run();
    }

    void onIsDragged(InputEvent event, float x, float y, int point){
        if(isClickedRN){
            Point2 gPos = uiToGridPos(x, y);
            boolean success;
            if(dragButton == KeyCode.mouseRight) success = removeTile(getPartAt(gPos.x, gPos.y));
            else success = placeTile(partsSelect, gPos.x, gPos.y);
            if(onTileAction != null && success) onTileAction.run();
        }
    }

    boolean onIsHovering(InputEvent event, float x, float y){
        if(x < 0f || x > width || y < 0f || y > height){
            hover = null;
            return false;
        }
        hover = uiToGridPos(x, y);
        return true;
    }

    void init(){
        addListener(new InputListener(){
            @Override
            public boolean touchDown(InputEvent event, float x, float y, int pointer, KeyCode button){
                onIsClicked(event, x, y, pointer, button);
                return true;
            }

            @Override
            public boolean mouseMoved(InputEvent event, float x, float y){
                return onIsHovering(event, x, y);
            }

            @Override
            public void touchUp(InputEvent event, float x, float y, int pointer, KeyCode button){
                isClickedRN = false;
            }

            @Override
            public void touchDragged(InputEvent event, float x, float y, int pointer){
                onIsDragged(event, x, y, pointer);
            }
        });
    }

    OrderedMap<Item, Integer> getTotalCost(){
        OrderedMap<Item, Integer> cst = new OrderedMap<>(partList.size);
        for(var i : partList){
            for(var p : i.part.cost){
                int cur = cst.get(p.item, 0);
                cst.put(p.item, cur + Mathf.floor(p.amount * (costAccum - costAccumRate)));
            }
        }
        return cst;
    }

    PartPlaceObj getPartAt(int x, int y){
        if(!inBoundsRect(x, y, 1, 1)) return null;
        return grid.get(x, y);
    }

    boolean partCanConnectOut(PartPlaceObj part, int x, int y, byte portId){
        for(var i : part.part.connOutList){
            if(i.id == portId && x == part.x + i.x + i.dir.x && y == part.y + i.y + i.dir.y) return true;
        }
        return false;
    }

    boolean partCanConnectIn(PartPlaceObj part, int x, int y, byte portId){
        for(var i : part.part.connInList){
            if(i.id == portId && x == part.x + i.x + i.dir.x && y == part.y + i.y + i.dir.y) return true;
        }
        return false;
    }

    Point2 uiToGridPos(float x, float y){
        int gw = gridW * CELL;
        int gh = gridH * CELL;
        float gamx = (width - gw) * 0.5f;
        float gamy = (height - gh) * 0.5f;
        return new Point2(Mathf.floor((x - gamx) / (float)CELL), Mathf.floor((y - gamy) / (float)CELL));
    }

    /** 把当前蓝图打包为字符串 (存进方块配置)。 */
    public String getPackedSave(){
        IntPacker packer = new IntPacker();
        for(int px = 0; px < gridW; px++){
            for(int py = 0; py < gridH; py++){
                PartPlaceObj p = getPartAt(px, py);
                if(p != null && p.x == px && p.y == py && p.valid) packer.add(p.part.id + 1);
                else packer.add(0);
            }
        }
        packer.end();
        return packer.toStringPack();
    }

    void loadSave(IntSeq array, PartInfo[] partList){
        for(int i = 0, len = array.size; i < len; i++){
            int temp = array.get(i);
            if(temp == 0) continue;
            int px = i / gridH;
            int py = i % gridH;
            // 蓝图允许自由摆放, 读取时只校验边界与占用, 不再要求与根件连通
            PartInfo part = partList[temp - 1];
            if(canPlaceConn(part, px, py, false)) placeTileDirect(part, px, py);
        }
    }

    static class PartPlaceObj{
        final PartInfo part;
        final int x, y;
        int flash;
        boolean valid;
        final OrderedSet<PartPlaceObj> parents = new OrderedSet<>(12), children = new OrderedSet<>(12);

        PartPlaceObj(int x, int y, PartInfo part){
            this.x = x;
            this.y = y;
            this.part = part;
        }
    }
}