package zzw.content.units.modular;

import arc.graphics.Texture;
import arc.graphics.Pixmap;
import arc.graphics.Pixmaps;
import arc.graphics.g2d.*;
import arc.math.geom.*;
import arc.struct.*;
import arc.Core;
import arc.util.Log;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.type.*;

import zzw.content.units.modular.PanelDoodadType.PanelDoodad;

import java.util.Base64;

/** 模块化单位类型: 绘制完全由 construct 的部件组成. */
public class ModularUnitType extends UnitType{
    public Seq<String> templates = new Seq<>();

    public ModularUnitType(String name){
        super(name);
        outlines = false;
        // PU 原版由注解处理器把 ModularUnitComp 生成的实体绑定到单位类型;
        // 这里必须手动指定, 否则 UnitType 默认造出普通 UnitEntity,
        // 既不会走 ModularUnitEntity.add() 构建部件, 也不会进入 drawModularBody 分支,
        // 表现为单位只有空壳/无贴图。
        constructor = ModularUnitEntity::create;
    }

    @Override
    public void drawCell(Unit unit){
        if(unit instanceof ModularUnitc m){
            if(unit.isAdded()){
                drawModularCell((Unit & ModularUnitc)unit);
                return;
            }else{
                drawModularBody((Unit & ModularUnitc)unit);
                drawModularCell((Unit & ModularUnitc)unit);
                drawWeapons(unit);
                return;
            }
        }
        super.drawCell(unit);
    }

    @Override
    public void drawBody(Unit unit){
        if(unit instanceof ModularUnitc){
            drawModularBody((Unit & ModularUnitc)unit);
            return;
        }
        super.drawBody(unit);
    }

    @Override
    public void drawSoftShadow(Unit unit, float alpha){
        if(unit instanceof ModularUnitc){
            drawModularBodySoftShadow((Unit & ModularUnitc)unit, alpha);
            return;
        }
        super.drawSoftShadow(unit, alpha);
    }

    public <T extends Unit & ModularUnitc> void drawModularBodySoftShadow(T unit, float alpha){
        Draw.color(0, 0, 0, 0.4f * alpha);
        float rad = 1.6f;
        float size = unit.hitSize;
        Draw.rect(softShadowRegion, unit, size * rad * Draw.xscl, size * rad * Draw.yscl, unit.rotation - 90);
        Draw.color();
    }

    public <T extends Unit & ModularUnitc> void drawModularBody(T unit){
        // 队伍色底盘光环 + 车头灯, 在混乱战场里更容易辨认
        if(unit.isAdded()){
            float pz = Draw.z();
            Draw.z(pz - 0.02f);
            float r = unit.hitSize * 0.72f;
            Draw.color(unit.team.color, 0.16f + arc.math.Mathf.absin(arc.util.Time.time, 12f, 0.07f));
            Fill.circle(unit.x, unit.y, r);
            Lines.stroke(1.4f, unit.team.color);
            for(int i = 0; i < 3; i++) Lines.arc(unit.x, unit.y, r + 2f, 0.16f, arc.util.Time.time * 0.8f + i * 120f);
            for(int s : new int[]{-1, 1}){
                float hx = unit.x + arc.math.Angles.trnsx(unit.rotation, unit.hitSize * 0.5f, s * unit.hitSize * 0.25f);
                float hy = unit.y + arc.math.Angles.trnsy(unit.rotation, unit.hitSize * 0.5f, s * unit.hitSize * 0.25f);
                mindustry.graphics.Drawf.light(hx, hy, 34f, mindustry.graphics.Pal.lightishOrange, 0.55f);
            }
            Draw.reset();
            Draw.z(pz);
        }
        applyColor(unit);
        DrawTransform dt = new DrawTransform(new Vec2(unit.x, unit.y), unit.rotation);
        ModularConstruct construct = unit.construct();
        if(construct != null){
            unit.doodadlist().each(d -> {
                d.drawOutline(dt);
            });
            construct.hasCustomDraw.each(p -> {
                p.type.drawOutline(dt, p, unit);
            });
            construct.hasCustomDraw.each(p -> {
                p.type.draw(dt, p, unit);
            });
            unit.doodadlist().each(d -> {
                d.drawTop(dt);
            });
            construct.hasCustomDraw.each(p -> {
                p.type.drawTop(dt, p);
            });
        }else{
            if(unit.constructdata() != null && unit.constructdata().length > 0){
                unit.construct(ModularConstruct.get(unit.constructdata()));
                UnitDoodadGenerator.initDoodads(unit.construct().parts.length, unit.doodadlist(), unit.construct());
            }
        }
        Draw.reset();
    }

    public <T extends Unit & ModularUnitc> void drawModularCell(T unit){
        applyColor(unit);
        Draw.color(cellColor(unit));
        DrawTransform dt = new DrawTransform(new Vec2(unit.x, unit.y), unit.rotation);
        ModularConstruct construct = unit.construct();
        if(construct != null){
            construct.hasCustomDraw.each(p -> {
                p.type.drawCell(dt, p);
            });
        }
        Draw.reset();
    }

    public Unit spawn(Team t, float x, float y, ModularConstruct data){
        Unit unit = this.create(t);
        unit.set(x, y);
        ModularConstruct.cache.put(unit, data);
        unit.add();
        return unit;
    }

    /** 图集里代表"贴图缺失"的占位图, 烘焙时跳过, 免得图标里全是 error 方块. */
    private static TextureRegion errorRegion;

    /**
     * 模块化单位没有固定的整图贴图, 这里按模板蓝图、用与游戏内 drawModularBody / drawModularCell 完全相同的
     * 图层顺序把拼装结果烘焙成一张图标贴图:
     * 涂装描边 → 部件描边 → 底盘 panelling → 涂装正面 → 部件顶层 → 格面装饰。
     * 车体表面视觉主要来自涂装(doodad), 只画 panelling/top 会得到一张几乎空白的图。
     */
    public void generateIcon(){
        if(Core.atlas == null) return;
        if(templates.isEmpty()){
            Log.warn("[modular] @ 没有模板蓝图, 无法生成图标", name);
            return;
        }
        try{
            byte[] data = Base64.getDecoder().decode(templates.first().trim().replaceAll("[\\t\\n\\r]+", ""));
            ModularConstruct c = ModularConstruct.get(data);
            if(c == null || c.parts.length == 0){
                Log.warn("[modular] @ 的模板蓝图解析失败, 无法生成图标", name);
                return;
            }
            errorRegion = Core.atlas.find("error");

            int cell = 16;
            int w = c.parts.length * cell, h = c.parts[0].length * cell;
            Pixmap pix = new Pixmap(w, h);
            //单位图标按"车头朝上"摆放, 与蓝图编辑器的预览方向一致; 图集像素 y 轴向下, 所以 y 要翻转
            float s = cell / 16f;
            float halfW = w * 0.5f, halfH = h * 0.5f;
            float toPix = cell / (float)ModularPartType.partSize;

            Seq<PanelDoodad> doodads = new Seq<>();
            UnitDoodadGenerator.initDoodads(c.parts.length, doodads, c);

            //1. 涂装描边
            for(PanelDoodad d : doodads){
                drawLayer(pix, d.type.outline, halfW + d.x * toPix, halfH - d.y * toPix, s);
            }
            //2. 部件描边
            for(ModularPart p : c.hasCustomDraw){
                if(p.type.hasExtraDecal && p.type.outline != null){
                    drawLayer(pix, p.type.outline[p.front], halfW + p.cx * cell, halfH - p.cy * cell, s);
                }
            }
            //3. 底盘: 与游戏内一致, 每个部件铺一格 panelling, 其余表面交给涂装
            for(ModularPart p : c.hasCustomDraw){
                if(p.type.open){
                    //轮子/履带在游戏里是程序化绘制的履带纹理, 静态图标用部件整图按占位区拉伸占位
                    TextureRegion tread = p.type.iconOnly ? p.type.icon : p.type.top[0];
                    drawScaled(pix, tread, halfW + p.cx * cell, halfH - p.cy * cell, p.type.w * cell, p.type.h * cell);
                }else if(p.type.panelling != null && p.panelingIndexes != null && p.panelingIndexes.length > 0){
                    drawLayer(pix, p.type.panelling[p.panelingIndexes[0]], halfW + p.ax * cell, halfH - p.ay * cell, s);
                }
            }
            //4. 涂装正面
            for(PanelDoodad d : doodads){
                drawLayer(pix, d.type.front, halfW + d.x * toPix, halfH - d.y * toPix, s);
            }
            //5. 部件顶层
            for(ModularPart p : c.hasCustomDraw){
                if(p.type.hasExtraDecal && p.type.top != null){
                    drawLayer(pix, p.type.top[p.front], halfW + p.cx * cell, halfH - p.cy * cell, s);
                }
            }
            //6. 格面装饰
            for(ModularPart p : c.hasCustomDraw){
                if(p.type.hasCellDecal && p.type.cell != null && p.type.cell.length > 0){
                    drawLayer(pix, p.type.cell[Math.abs(p.cx) < 0.01f ? 1 : 0], halfW + p.cx * cell, halfH - p.cy * cell, s);
                }
            }

            boolean empty = true;
            for(int y = 0; y < h && empty; y++){
                for(int x = 0; x < w; x++){
                    if((pix.get(x, y) & 0xff) != 0){
                        empty = false;
                        break;
                    }
                }
            }

            Texture tex = new Texture(pix);
            tex.setFilter(Texture.TextureFilter.linear);
            uiIcon = fullIcon = new TextureRegion(tex);
            pix.dispose();
            if(empty){
                Log.warn("[modular] @ 的图标烘焙结果为空: create-panel / create-part-* / create-doodad-* 零件贴图在 assets 里缺失", name);
            }else{
                Log.info("[modular] 已为 @ 生成拼装图标 (@x@, 涂装 @ 块)", name, w, h, doodads.size);
            }
        }catch(Throwable t){
            Log.warn("[modular] 生成单位图标失败: @", t.getMessage());
        }
    }

    /** 按贴图原始像素尺寸绘制, s = 每个原始像素在图标里的放大倍数. */
    private static void drawLayer(Pixmap dst, TextureRegion reg, float cx, float cy, float s){
        if(reg == null) return;
        drawScaled(dst, reg, cx, cy, reg.width * s, reg.height * s);
    }

    /** 按指定尺寸拉伸绘制. */
    private static void drawScaled(Pixmap dst, TextureRegion reg, float cx, float cy, float tw, float th){
        if(reg == null || reg.texture == null || reg == errorRegion) return;

        Pixmap page;
        int sx, sy, sw, sh;
        if(reg instanceof TextureAtlas.AtlasRegion ar){
            PixmapRegion pr = Core.atlas.getPixmap(ar);
            page = pr.pixmap;
            sx = pr.x;
            sy = pr.y;
            sw = pr.width;
            sh = pr.height;
        }else{
            //panelling 是从图集切出来的普通 TextureRegion, Core.atlas.getPixmap(TextureRegion) 会强转
            //AtlasRegion 抛 ClassCastException, 这里直接用 u/v 换算像素矩形
            page = Core.atlas.getPixmaps().get(reg.texture);
            if(page == null) return;
            int pw = page.getWidth(), ph = page.getHeight();
            sx = Math.round(reg.u * pw);
            sy = Math.round(reg.v * ph);
            sw = Math.max(1, Math.round((reg.u2 - reg.u) * pw));
            sh = Math.max(1, Math.round((reg.v2 - reg.v) * ph));
        }
        if(page == null || page.isDisposed()) return;

        Pixmap crop = Pixmaps.crop(page, sx, sy, sw, sh);
        Pixmap scaled = Pixmaps.resize(crop, Math.max(1, Math.round(tw)), Math.max(1, Math.round(th)));
        dst.draw(scaled, Math.round(cx - tw * 0.5f), Math.round(cy - th * 0.5f));
        scaled.dispose();
        crop.dispose();
    }
}
