package zzw.content.units.modular;

import arc.*;
import arc.Graphics.Cursor.*;
import arc.func.*;
import arc.graphics.*;
import arc.graphics.g2d.*;
import arc.input.*;
import arc.math.*;
import arc.math.geom.*;
import arc.scene.*;
import arc.scene.event.*;
import arc.scene.style.*;
import arc.scene.ui.*;
import arc.scene.ui.ImageButton.*;
import arc.scene.ui.layout.*;
import arc.struct.*;
import arc.util.*;
import arc.util.pooling.*;
import mindustry.*;
import mindustry.entities.Effect.*;
import mindustry.gen.*;
import mindustry.graphics.*;
import mindustry.input.*;
import mindustry.type.*;
import mindustry.ui.*;
import mindustry.ui.dialogs.*;
import mindustry.world.meta.*;

import zzw.content.units.modular.ModularConstructBuilder.*;
import zzw.content.units.modular.PanelDoodadType.PanelDoodad;

import java.util.*;

import static arc.Core.scene;
import static mindustry.Vars.*;
import static zzw.content.graphics.UnityPal.*;

class PartsEditorElement extends Element{
    private final Rect scissorBounds = new Rect();
    private final Rect widgetAreaBounds = new Rect();
    /** 撤销栈: 每项是一次改动"之前"的完整蓝图快照. */
    Seq<byte[]> undoStack = new Seq<>();
    Seq<byte[]> redoStack = new Seq<>();
    private static final int maxHistory = 64;

    public ModularConstructBuilder builder;
    public ModularPartType selected = null;
    public ModularPartStatMap statmap = null;
    public boolean erasing = false;
    public boolean mirror = true;

    float panx = 0, pany = 0;
    float prevpx, prevpy;

    float mousex, mousey;
    float anchorx, anchory;
    public float scl = 1;
    float targetscl = 1;
    int dragTriggered = 0;

    float minimiseScl = 0.5f;

    public PartsEditorElement(ModularConstructBuilder builder){
        this.builder = builder;

        addListener(new InputListener(){
            @Override
            public boolean touchDown(InputEvent event, float x, float y, int pointer, KeyCode button){
                dragTriggered = 0;
                anchorx = x;
                anchory = y;
                prevpx = panx;
                prevpy = pany;
                mousex = x;
                mousey = y;
                return true;
            }

            @Override
            public void touchUp(InputEvent event, float x, float y, int pointer, KeyCode button){
                if(Mathf.dst(anchorx, anchory, x, y) < 5){
                    onClicked(event, x, y, pointer, button);
                }
            }

            @Override
            public void touchDragged(InputEvent event, float x, float y, int pointer){
                panx = (x - anchorx) + prevpx;
                pany = (y - anchory) + prevpy;
                dragTriggered++;
                mousex = x;
                mousey = y;
            }

            @Override
            public boolean mouseMoved(InputEvent event, float x, float y){
                scene.setScrollFocus(PartsEditorElement.this);
                mousex = x;
                mousey = y;
                Point2 g = uiToGrid(x, y);
                if(!tileValid(g.x, g.y)){
                    Core.graphics.cursor(SystemCursor.hand);
                    return true;
                }
                int b = builder.index(g.x, g.y);
                if((selected != null && builder.parts[b] != 0) ||
                (selected == null && builder.parts[b] == 0)){
                    Core.graphics.cursor(SystemCursor.hand);
                }else{
                    Core.graphics.cursor(SystemCursor.arrow);
                }
                return true;
            }

            @Override
            public boolean scrolled(InputEvent event, float x, float y, float amountX, float amountY){
                zoom(amountY * targetscl * -0.1f);
                return true;
            }

            @Override
            public void exit(InputEvent event, float x, float y, int pointer, Element toActor){
                super.exit(event, x, y, pointer, toActor);
                Core.graphics.cursor(SystemCursor.arrow);
                scene.setScrollFocus(null);
            }

            @Override
            public void enter(InputEvent event, float x, float y, int pointer, Element fromActor){
                scene.setScrollFocus(PartsEditorElement.this);
            }
        });
    }

    public static float maxZoom = 1;
    public static float minZoom = 0.2f;

    public void zoom(float am){
        targetscl += am;
        targetscl = Mathf.clamp(targetscl, minZoom, maxZoom);
    }

    public void onClicked(InputEvent event, float x, float y, int pointer, KeyCode button){
        if(button == KeyCode.mouseRight){
            selected = null;
            return;
        }
        Point2 g = uiToGrid(x, y);
        if(tileValid(g.x, g.y)){
            byte[] before = builder.exportFull();
            boolean changed = false;
            if(selected != null){
                changed = builder.placePart(selected, g.x, g.y);
                placeEffectAt(g.x, g.y, selected.w, selected.h, Color.white);
                if(changed && mirror && mirrorX(g.x) != g.x){
                    builder.placePart(selected, mirrorX(g.x, selected.w), g.y);
                    placeEffectAt(mirrorX(g.x, selected.w), g.y, selected.w, selected.h, Color.white);
                }
            }else{
                ModularPartType type = builder.partTypeAt(g.x, g.y);
                if(type != null){
                    placeEffectAt(g.x, g.y, type.w, type.h, Color.red);
                    builder.deletePartAt(g.x, g.y);

                    if(mirror && mirrorX(g.x) != g.x){
                        type = builder.partTypeAt(mirrorX(g.x), g.y);
                        if(type != null){
                            placeEffectAt(mirrorX(g.x), g.y, type.w, type.h, Color.red);
                            builder.deletePartAt(mirrorX(g.x), g.y);
                        }
                    }
                    changed = true;
                }
            }
            //确实改动了才入栈, 记录的是改动前的状态, 否则第一次撤销永远无效
            if(changed && !Arrays.equals(before, builder.exportFull())){
                onAction(before);
            }
        }
    }

    public boolean tileValid(int x, int y){
        return (x >= 0 && x < builder.w && y >= 0 && y < builder.h);
    }

    public void setBuilder(ModularConstructBuilder builder){
        this.builder = builder;
    }

    float gx = 0, gy = 0;
    LongSeq partsToDraw = new LongSeq();
    LongSeq[] bucketSort = new LongSeq[5];

    @Override
    public void draw(){
        float cx = panx + width * 0.0f;
        float cy = pany + height * 0.0f;
        float pscl = scl;
        scl += (targetscl - scl) * 0.1;

        float scldiff = scl / pscl;

        float dx = cx * (scldiff - 1);
        panx += dx;
        float dy = cy * (scldiff - 1);
        pany += dy;

        gx = gx();
        gy = gy();
        float midx = x + width * 0.5f;
        float midy = y + height * 0.5f;

        Draw.color(bgCol);
        Fill.rect(midx, midy, width, height);

        widgetAreaBounds.set(x, y, width, height);
        scene.calculateScissors(widgetAreaBounds, scissorBounds);
        if(!ScissorStack.push(scissorBounds)){
            return;
        }
        Draw.color(blueprintCol);
        rectCorner(0, 0, builder.w * 32, builder.h * 32);
        Draw.color(blueprintColAccent);
        Lines.stroke(5 * scl);
        rectLine(0, 0, builder.w * 32, builder.h * 32);
        int mid = builder.w / 2;
        if(builder.w % 2 == 1){
            rectLine(mid * 32, 0, 32, builder.h * 32);
        }else{
            line(mid * 32, 0, mid * 32, builder.h * 32);
        }
        mid = builder.h / 2;
        if(builder.h % 2 == 1){
            rectLine(0, mid * 32, builder.w * 32, 32);
        }else{
            line(0, mid * 32, builder.w * 32, mid * 32);
        }
        Draw.reset();

        Point2 minPoint = uiToGrid(0, 0);
        int minx = Mathf.clamp(minPoint.x, 0, builder.w - 1);
        int miny = Mathf.clamp(minPoint.y, 0, builder.h - 1);

        Point2 maxPoint = uiToGrid(width, height);
        int maxx = Mathf.clamp(maxPoint.x, 0, builder.w - 1);
        int maxy = Mathf.clamp(maxPoint.y, 0, builder.h - 1);
        Draw.color(blueprintColAccent);
        for(int i = minx; i <= maxx; i++){
            for(int j = miny; j <= maxy; j++){
                if(i > 0 && j > 0){
                    Fill.square(gx + i * 32 * scl, gy + j * 32 * scl, 3 * scl, 45);
                }
            }
        }
        Point2 cursor = uiToGrid(mousex, mousey);
        if(selected == null){
            rectCorner(cursor.x * 32, cursor.y * 32, 32, 32);
            if(mirror && mirrorX(cursor.x) != cursor.x){
                rectCorner(mirrorX(cursor.x) * 32, cursor.y * 32, 32, 32);
            }
        }

        partsToDraw.clear();
        for(int j = maxy; j >= miny; j--){
            for(int i = minx; i <= maxx; i++){
                long partdata = builder.parts[builder.index(i, j)];
                if(partdata == 0){
                    continue;
                }

                int px = PartData.x(partdata);
                int py = PartData.y(partdata);
                if(!(Mathf.clamp(px, minx, maxx) == i && Mathf.clamp(py, miny, maxy) == j)){
                    continue;
                }
                partsToDraw.add(partdata);
            }
        }
        int px, py;
        long partdata;
        boolean valid;

        if(scl > minimiseScl){
            if(bucketSort[0] == null){
                for(int i = 0; i < 5; i++){
                    bucketSort[i] = new LongSeq();
                }
            }
            for(int i = 0; i < 5; i++){
                bucketSort[i].clear();
            }
            for(int i = 0; i < partsToDraw.size; i++){
                partdata = partsToDraw.get(i);
                bucketSort[PartData.Type(partdata).drawPriority].add(partdata);
            }
            int index = 0;
            for(int i = 0; i < 5; i++){
                System.arraycopy(bucketSort[i].items, 0, partsToDraw.items, index, bucketSort[i].size);
                index += bucketSort[i].size;
            }

            for(int i = 0; i < partsToDraw.size; i++){
                partdata = partsToDraw.get(i);
                ModularPartType type = PartData.Type(partdata);
                px = PartData.x(partdata);
                py = PartData.y(partdata);
                Draw.color();
                type.drawEditorOutline(this, px, py, builder.valid[builder.index(px, py)]);
            }
        }

        for(int i = 0; i < partsToDraw.size; i++){
            partdata = partsToDraw.get(i);
            px = PartData.x(partdata);
            py = PartData.y(partdata);
            ModularPartType type = PartData.Type(partdata);
            valid = builder.valid[builder.index(px, py)];
            if(scl < minimiseScl){
                Draw.color(valid ? Color.white : Color.red);
                type.drawEditorMinimised(this, px, py, valid);
            }else{
                Draw.color(valid ? Color.white : Color.red);
                type.drawEditor(this, px, py, valid);
            }
        }

        if(scl > minimiseScl){
            for(int i = 0; i < partsToDraw.size; i++){
                partdata = partsToDraw.get(i);
                ModularPartType type = PartData.Type(partdata);
                if(!type.drawsTop){
                    continue;
                }
                px = PartData.x(partdata);
                py = PartData.y(partdata);
                Draw.color();
                type.drawEditorTop(this, px, py, builder.valid[builder.index(px, py)]);
            }
        }
        for(int i = 0; i < partsToDraw.size; i++){
            partdata = partsToDraw.get(i);
            ModularPartType type = PartData.Type(partdata);
            if(!type.drawsOverlay){
                continue;
            }
            px = PartData.x(partdata);
            py = PartData.y(partdata);
            type.drawEditorOverlay(this, px, py);
        }

        if(selected != null){
            Color highlight = Color.white;
            PlaceProblem placeError = builder.canPlaceDebug(selected, cursor.x, cursor.y);
            if(placeError != PlaceProblem.NO_PROBLEM){
                highlight = Color.red;
                Vec2 pos = gridToUi((cursor.x + 0.5f) * 32, (cursor.y + 0.5f) * 32);
                Draw.color(highlight, 1f);
                text(Fonts.outline, Core.bundle.get(placeError.text), pos.x, pos.y - 30);
            }
            Draw.color(bgCol, 0.5f);
            rectCorner(cursor.x * 32, cursor.y * 32, selected.w * 32, selected.h * 32);
            selected.drawEditorSelect(this, cursor.x, cursor.y, false);

            if(mirror && mirrorX(cursor.x) != cursor.x){
                Draw.color(bgCol, 0.5f);
                rectCorner(mirrorX(cursor.x, selected.w) * 32, cursor.y * 32, selected.w * 32, selected.h * 32);
                selected.drawEditorSelect(this, mirrorX(cursor.x, selected.w), cursor.y, false);
            }
        }

        for(int i = 0; i < fx.size; i++){
            if(fx.get(i).startime + fx.get(i).effect.duration < Time.time){
                fx.remove(i);
                i--;
                continue;
            }
            fx.get(i).draw();
        }

        if(statmap != null){
            statmap.drawEditor(this);
        }

        ScissorStack.pop();
    }

    public int mirrorX(int x, int w){
        return builder.w - x - w;
    }

    public int mirrorX(int x){
        return builder.w - x - 1;
    }

    public void rect(TextureRegion tr, float x, float y, float sclMul){
        if(tr == null){
            Draw.rect(Core.atlas.white(), gx + (x) * scl, gy + (y) * scl);
        }else{
            Draw.rect(tr, gx + (x) * scl, gy + (y) * scl, tr.width * scl * sclMul, tr.height * scl * sclMul);
        }
    }

    public void rect(TextureRegion tr, float x, float y, float w, float h){
        Draw.rect(tr, gx + (x) * scl, gy + (y) * scl, w * scl, h * scl);
    }

    public void rectCorner(float x, float y, float w, float h){
        Fill.rect(gx + (x + w * 0.5f) * scl, gy + (y + h * 0.5f) * scl, w * scl, h * scl);
    }

    public void rectCorner(TextureRegion tr, float x, float y, float w, float h){
        Draw.rect(tr, gx + (x + w * 0.5f) * scl, gy + (y + h * 0.5f) * scl, w * scl, h * scl);
    }

    public void rectLine(float x, float y, float w, float h, float pad){
        Lines.rect(gx + x * scl, gy + y * scl, w * scl, h * scl, pad * scl, pad * scl);
    }

    public void rectLine(float x, float y, float w, float h){
        Lines.rect(gx + x * scl, gy + y * scl, w * scl, h * scl);
    }

    public void line(float x, float y, float x2, float y2){
        Lines.line(gx + x * scl, gy + y * scl, gx + x2 * scl, gy + y2 * scl);
    }

    public float gx(){
        return x + (width - builder.w * 32 * scl) * 0.5f + panx;
    }

    public float gy(){
        return y + (height - builder.h * 32 * scl) * 0.5f + pany;
    }

    public Point2 uiToGrid(float x, float y){
        return new Point2(Mathf.floor((x - gx() + this.x) / (32f * scl)), Mathf.floor((y - gy() + this.y) / (32f * scl)));
    }

    public Vec2 gridToUi(float x, float y){
        return new Vec2(gx + x * scl, gy + y * scl);
    }

    public enum EditorTextAlign{
        LEFT, CENTER, RIGHT
    }

    public void text(Font font, String str, float x, float y){
        text(font, str, x, y, EditorTextAlign.CENTER);
    }

    public void text(Font font, String str, float x, float y, EditorTextAlign align){
        GlyphLayout lay = Pools.obtain(GlyphLayout.class, GlyphLayout::new);
        lay.setText(font, str);

        font.setColor(Draw.getColor());
        font.getCache().clear();
        switch(align){
            case LEFT:
                font.getCache().addText(str, x, y + lay.height / 2f + 1);
                break;
            case CENTER:
                font.getCache().addText(str, x - lay.width / 2f, y + lay.height / 2f + 1);
                break;
            case RIGHT:
                font.getCache().addText(str, x - lay.width, y + lay.height / 2f + 1);
                break;
        }
        font.getCache().draw(parentAlpha);

        Pools.free(lay);
    }

    @Override
    public float getPrefWidth(){
        return Core.graphics.getWidth();
    }

    @Override
    public float getPrefHeight(){
        return Core.graphics.getHeight();
    }

    @Override
    public float getMinWidth(){
        return 32;
    }

    @Override
    public float getMinHeight(){
        return 32;
    }

    public void select(ModularPartType type){
        selected = type;
    }

    public void deselect(){
        selected = null;
    }

    /** 记录一次改动前的蓝图快照, 在实际修改生效后调用. */
    public void onAction(byte[] before){
        undoStack.add(before);
        if(undoStack.size > maxHistory){
            undoStack.removeRange(0, undoStack.size - maxHistory);
        }
        redoStack.clear();
    }

    public void redo(){
        if(redoStack.isEmpty()){
            return;
        }
        byte[] state = redoStack.pop();
        undoStack.add(builder.exportFull());
        builder.paste(state);
    }

    public void undo(){
        if(undoStack.isEmpty()){
            return;
        }
        byte[] state = undoStack.pop();
        redoStack.add(builder.exportFull());
        builder.paste(state);
    }

    public Seq<EditorEffectWrapper> fx = new Seq<>(false);

    public static class EditorEffect{
        float duration;
        Cons2<EffectContainer, PartsEditorElement> run;

        public EditorEffect(float duration, Cons2<EffectContainer, PartsEditorElement> run){
            this.duration = duration;
            this.run = run;
        }

        public void at(PartsEditorElement e, float x, float y, float rotation, Color c){
            e.effectAt(this, x, y, rotation, c);
        }
    }

    public class EditorEffectWrapper{
        EffectContainer e;
        EditorEffect effect;
        float startime;

        EditorEffectWrapper(EditorEffect eff, float x, float y, float rotation, Color c){
            effect = eff;
            e = new EffectContainer();
            e.x = x;
            e.y = y;
            e.rotation = rotation;
            e.color = c;
            e.lifetime = eff.duration;
            startime = Time.time;
        }

        public void draw(){
            e.time = Time.time - startime;
            effect.run.get(e, PartsEditorElement.this);
        }
    }

    public void effectAt(EditorEffect e, float x, float y, float rotation, Color c){
        fx.add(new EditorEffectWrapper(e, x, y, rotation, c));
    }

    static EditorEffect placeEffect = new EditorEffect(30f, (e, draw) -> {
        Lines.stroke(e.foutpow() * 4 * draw.scl, e.color);
        draw.rectLine(e.x, e.y, (e.rotation % 256) * 32, (Mathf.floor(e.rotation / 256)) * 32, e.finpow() * 8);
    });

    void placeEffectAt(int x, int y, int w, int h, Color c){
        placeEffect.at(this, x * 32, y * 32, w + h * 256, c);
    }
}

class PartsEditorDialog extends BaseDialog{
    public ModularConstructBuilder builder;
    Cons<byte[]> consumer;
    public PartsEditorElement editorElement;
    public Func2<ModularConstructBuilder, Table, ModularPartStatMap> infoViewer;

    public ObjectMap<String, Seq<ModularPartType>> avalibleParts = new ObjectMap<>();
    boolean info = false;

    /** 分类的显示顺序 (partMap 是哈希表, 不能直接拿它的迭代顺序). */
    private static final Seq<String> categoryOrder = Seq.with(
    PartCategories.miscUnit, PartCategories.movementUnit, PartCategories.weaponsUnit, PartCategories.specialUnit
    );

    /** 分类内部件的显示顺序: 从低级到高级, 炮台按强度排列. */
    private static final Seq<String> partOrder = Seq.with(
    //核心 小->大
    "root-small", "root-medium", "root-large",
    //甲板 小->大
    "panel", "medium-panel", "large-panel",
    "storage",
    //引擎 小->大
    "engine-small", "engine",
    //轮子 小->大
    "wheel-small", "wheel-medium", "wheel-large",
    //履带 小->最大
    "tracks-small", "tracks-large", "tank-tracks", "tank-tracks-large",
    "differential",
    //炮台 弱->强
    "gun-bridge", "gun", "flamethrower", "grenade-launcher", "cannon", "point-defense", "howitzer", "arbiter",
    "pipebomb", "pretender"
    );

    private static int orderOf(ModularPartType part){
        int i = partOrder.indexOf(part.name);
        return i < 0 ? Integer.MAX_VALUE : i;
    }

    Cons<Table> partSelectBuilder = table -> {
        table.clearChildren();
        table.top();
        table.add(Core.bundle.get("ui.parts.select")).growX().left().color(Pal.gray);

        for(String cat : categoryOrder){
            Seq<ModularPartType> parts = avalibleParts.get(cat);
            if(parts == null || parts.isEmpty()){
                continue;
            }
            table.row();
            table.add(Core.bundle.get("ui.parts.category." + cat)).growX().left().color(Pal.accent);
            table.row();
            table.image().growX().pad(5).padLeft(0).padRight(0).height(3).color(Pal.accent);
            table.row();
            table.table(list -> {
                int i = 0;
                for(ModularPartType part : parts){
                    if(i != 0 && i % 5 == 0){
                        list.row();
                    }
                    list.left();
                    ImageButton partbutton = list.button(new TextureRegionDrawable(part.icon), Styles.selecti, () -> {
                        if(editorElement.selected == part){
                            editorElement.deselect();
                        }else{
                            editorElement.select(part);
                        }
                    }).pad(3).size(46f).name("part-" + part.name)
                    .tooltip(part::displayTooltip).get();
                    partbutton.resizeImage(iconMed);

                    partbutton.update(() -> {
                        partbutton.setChecked(editorElement.selected == part);
                        partbutton.forEach(elem -> elem.setColor(Color.white));
                        if(builder.rootIndex == -1 && !part.root){
                            partbutton.forEach(elem -> elem.setColor(Color.darkGray));
                        }
                    });
                    i++;
                }
            }).growX().left().padBottom(10);
        }
    };

    Cons<Table> leftSideBuilder = table -> {
        table.clearChildren();
        Table content = new Table();
        Table tabs = new Table();
        // PU 原版这两个按钮用于在“部件选择”和“构造信息”之间切换, 这里把原版注释掉的行为补全。
        int[] tab = {0};
        Runnable showParts = () -> {
            tab[0] = 0;
            builder.onChange = () -> {
            };
            partSelectBuilder.get(content);
        };
        Runnable showConstructInfo = () -> {
            tab[0] = 1;
            infoViewer.get(builder, content);
            builder.onChange = () -> infoViewer.get(builder, content);
        };

        ImageButton partsSelectMenuButton = new ImageButton(Icon.box, Styles.clearTogglei);
        partsSelectMenuButton.clicked(showParts);
        partsSelectMenuButton.update(() -> partsSelectMenuButton.setChecked(tab[0] == 0));
        tabs.add(partsSelectMenuButton).size(64).pad(8);

        ImageButton cosmeticMenuButton = new ImageButton(Icon.pick, Styles.clearTogglei);
        cosmeticMenuButton.clicked(showConstructInfo);
        cosmeticMenuButton.update(() -> cosmeticMenuButton.setChecked(tab[0] == 1));
        tabs.add(cosmeticMenuButton).size(64);

        ScrollPane scrollPane = new ScrollPane(content, Styles.defaultPane);
        partSelectBuilder.get(content);

        Table stats = new Table();
        stats.update(() -> {
            stats.clear();
            stats.top().left().margin(5);
            if(editorElement.selected != null){
                editorElement.selected.display(stats);
            }
        });

        table.align(Align.top);
        table.add(tabs).align(Align.left);
        table.row();
        table.add(scrollPane).
        align(Align.top).growX().left().padBottom(10).growY().minWidth(280).get()
        .setScrollingDisabled(true, false);
        table.row();
        table.add(stats);
    };

    Table selectSide;
    Table infoContent;
    boolean openInfo = false;

    public PartsEditorDialog(){
        super("parts");
        this.builder = new ModularConstructBuilder(3, 3);
        editorElement = new PartsEditorElement(this.builder);
        clearChildren();
        buttons.defaults().size(160f, 64f);
        buttons.button(Icon.flipX, Styles.clearTogglei, () -> {
            editorElement.mirror = !editorElement.mirror;
        }).update(i -> {
            i.setChecked(editorElement.mirror);
        }).tooltip("mirror").width(64);
        buttons.button(Icon.file, () -> {
            byte[] before = builder.exportFull();
            builder.clear();
            if(!Arrays.equals(before, builder.exportFull())){
                editorElement.onAction(before);
            }
        }).tooltip("clear").width(64);
        buttons.button(Icon.copy, () -> {
            Core.app.setClipboardText(Base64.getEncoder().encodeToString(builder.exportAndCompress()));
        }).tooltip("copy").width(64);
        buttons.button(Icon.paste, () -> {
            try{
                byte[] data = Base64.getDecoder().decode(Core.app.getClipboardText().trim().replaceAll("[\\t\\n\\r]+", ""));
                ModularConstructBuilder test = ModularConstructBuilder.decompressAndParse(data);
                byte[] before = builder.exportFull();
                builder.paste(test);
                if(!Arrays.equals(before, builder.exportFull())){
                    editorElement.onAction(before);
                }
            }catch(Exception e){
                Vars.ui.showOkText("Uh", "Your code is poopoo (perhaps it's outdated, copied wrong, or just submit a bug report on discord)", () -> {
                });
            }
        }).tooltip("paste").width(64);
        buttons.button(Icon.undo, () -> {
            editorElement.undo();
        }).name("undo").width(64);
        buttons.button(Icon.redo, () -> {
            editorElement.redo();
        }).name("redo").width(64);
        buttons.button("@back", Icon.left, this::hide).name("back");

        selectSide = new Table();

        Table editorSide = new Table();
        Table editorGroup = new Table();
        editorGroup.add(editorElement).grow();
        infoContent = new Table();
        editorGroup.add(new Table(t -> {
            t.button(Icon.leftSmall, Styles.emptyTogglei, () -> {
                if(openInfo){
                    infoContent.clear();
                    openInfo = false;
                }else{
                    editorElement.statmap = infoViewer.get(builder, infoContent);
                    builder.onChange = () -> {
                        editorElement.statmap = infoViewer.get(builder, infoContent);
                    };
                    openInfo = true;
                }
            }).growY();
            t.add(infoContent);
        }));

        editorSide.add(editorGroup).grow().name("editor");

        editorSide.row();

        editorSide.add(buttons).growX().name("canvas");

        add(selectSide).align(Align.top).growY();
        add(editorSide);

        hidden(() -> consumer.get(builder.exportFull()));

        var cell = editorSide.find("editor");

        update(() -> {
            if(Core.scene != null && Core.scene.getKeyboardFocus() == this){
                if(Core.input.ctrl()){
                    if(Core.input.keyTap(KeyCode.z)){
                        editorElement.undo();
                    }else if(Core.input.keyTap(KeyCode.y)){
                        editorElement.redo();
                    }
                }
            }
        });
    }

    public void show(byte[] data, Cons<byte[]> modified, Func2<ModularConstructBuilder, Table, ModularPartStatMap> viewer, Boolf<ModularPartType> allowed){
        this.builder.paste(data);
        //换一台机库打开时, 上一次的撤销历史与侧栏信息全部作废
        editorElement.undoStack.clear();
        editorElement.redoStack.clear();
        editorElement.statmap = null;
        openInfo = false;
        infoContent.clear();

        avalibleParts.clear();
        for(var part : ModularPartType.partMap){
            if(!allowed.get(part.value)){
                continue;
            }
            if(!avalibleParts.containsKey(part.value.category)){
                avalibleParts.put(part.value.category, new Seq<>());
            }
            avalibleParts.get(part.value.category).add(part.value);
        }
        //partMap 是 IntMap, 迭代顺序不可控, 这里按显式顺序重排每个分类
        for(var entry : avalibleParts){
            entry.value.sort((a, b) -> Integer.compare(orderOf(a), orderOf(b)));
        }

        leftSideBuilder.get(selectSide);
        editorElement.setBuilder(this.builder);
        this.consumer = modified::get;
        this.infoViewer = viewer;
        show();
    }

    public static Func2<ModularConstructBuilder, Table, ModularPartStatMap> unitInfoViewer = (construct, table) -> {
        table.clearChildren();
        ModularUnitStatMap statmap = new ModularUnitStatMap();
        ItemSeq itemcost = construct.itemRequirements();
        ModularConstructBuilder.getStats(construct, statmap);
        table.top();
        table.add(Core.bundle.get("ui.parts.info")).growX().left().color(Pal.gray);

        table.row();
        table.add("[lightgray]" + Stat.buildCost.localized() + ":[] ").left().top();
        table.row();
        table.table(req -> {
            req.top().left();
            int t = 0;
            for(ItemStack stack : itemcost){
                if(t % 5 == 0 && t != 0){
                    req.row();
                }
                req.add(new ItemDisplay(stack.item, stack.amount, false)).padRight(5);
                t++;
            }
        }).growX().left().margin(3);
        table.row();
        table.add("[lightgray]" + Stat.health.localized() + ":[accent] " + statmap.health).left().top();
        table.row();
        float eff = Mathf.clamp(statmap.power / statmap.powerUsage, 0, 1.25f);
        String color = "[green]";
        if(eff < 0.7){
            color = "[red]";
        }else if(eff < 1){
            color = "[yellow]";
        }
        float mass = statmap.mass;

        table.add("[lightgray]" + Stat.powerUse.localized() + ": " + color + Strings.fixed(statmap.powerUsage, 1) + "/" + statmap.power).left().top();
        table.row();
        table.add("[lightgray]" + Core.bundle.get("ui.parts.stat.efficiency") + ": " + color + Strings.fixed(eff * 100, 1) + "%").left().top();
        table.row();
        table.add("[lightgray]" + Core.bundle.get("ui.parts.stat.weight") + ":[accent] " + mass).left().top();

        float wcap = statmap.weightCapacity;
        float speed = eff * Mathf.pow(Mathf.clamp(wcap / mass), 3) * statmap.speed;
        table.row();
        table.add("[lightgray]" + Stat.speed.localized() + ":[accent] " + Core.bundle.format("ui.parts.stat.speed", Strings.fixed(speed * 60f / tilesize, 1))).left().top();
        table.row();
        table.add("[lightgray]" + Core.bundle.get("ui.parts.stat.steerspeed") + ":[accent] " + Core.bundle.format("ui.parts.stattype.steerspeed", Strings.fixed(statmap.turningspeed * 60f, 1))).left().top();
        table.row();
        table.add("[lightgray]" + Core.bundle.get("ui.parts.stat.armour-points") + ":[accent] " + statmap.armourPoints).left().top();
        table.row();
        table.add("[lightgray]" + Stat.armor.localized() + ":[accent] " + Strings.fixed(statmap.armour, 1)).left().top();

        table.row();
        int weaponslots = statmap.weaponSlots;
        int weaponslotsused = statmap.weaponslotuse;
        table.add("[lightgray]" + Core.bundle.get("ui.parts.stat.weapon-slots") + ": " + (weaponslotsused > weaponslots ? "[red]" : "[green]") + weaponslotsused + "/" + weaponslots).left().top().tooltip(Core.bundle.get("ui.parts.stat.weapon-slots-tooltip"));

        table.row();
        int abilityslots = statmap.abilityslots;
        int abilityslotsused = statmap.abilityslotuse;
        table.add("[lightgray]" + Core.bundle.get("ui.parts.stat.ability-slots") + ": " + (abilityslotsused > abilityslots ? "[red]" : "[green]") + abilityslotsused + "/" + abilityslots).left().top().tooltip(Core.bundle.get("ui.parts.stat.ability-slots-tooltip"));
        return statmap;
    };

    public void updateScrollFocus(){
        boolean[] done = {false};

        Core.app.post(() -> forEach(child -> {
            if(done[0]) return;

            if(child instanceof ScrollPane || child instanceof PartsEditorElement){
                Core.scene.setScrollFocus(child);
                done[0] = true;
            }
        }));
    }
}
