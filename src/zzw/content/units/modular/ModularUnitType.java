package zzw.content.units.modular;

import arc.graphics.Texture;
import arc.func.Boolf;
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

    /**
     * 模块化单位没有固定的整图贴图, 这里按模板蓝图把每个零件的图层 (底盘 / 格面装饰 / 顶层装饰)
     * 用与游戏内 draw 相同的顺序烘焙成一张图标贴图, 让 UI 里的单位图标就是实际拼装后的样子。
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

            int cell = 16;
            int w = c.parts.length * cell, h = c.parts[0].length * cell;
            Pixmap pix = new Pixmap(w, h);

            //底盘: 逐格平铺 panelling 并按邻接关系取 autotile 变体, 整车轮廓才铺得满
            //(此前每个零件只画锚点一格, 3x3 大板 9 格只盖住 1 格, 图标大片空白)
            Boolf<ModularPart> closed = b -> b != null && !b.type.open;
            for(int gx = 0; gx < c.parts.length; gx++){
                for(int gy = 0; gy < c.parts[0].length; gy++){
                    ModularPart p = c.parts[gx][gy];
                    if(p == null || p.type.open || p.type.panelling == null) continue;
                    int idx = TilingUtils.getTilingIndex(c.parts, gx, gy, closed);
                    drawLayer(pix, p.type.panelling[idx], (gx + 0.5f) * cell, (gy + 0.5f) * cell, cell, cell);
                }
            }
            //开放部件(轮子/履带)是程序化绘制, 图标里用部件图标占位整个占位区
            for(ModularPart part : c.partlist){
                if(part.type.open && part.type.icon != null && part.type.icon.found()){
                    drawLayer(pix, part.type.icon, w * 0.5f + part.cx * cell, h * 0.5f + part.cy * cell,
                        part.type.w * cell, part.type.h * cell);
                }
            }
            //格面装饰
            for(ModularPart part : c.partlist){
                ModularPartType t = part.type;
                if(t.hasCellDecal && t.cell != null && t.cell.length > 0){
                    drawLayer(pix, t.cell[Math.abs(part.cx) < 0.01f ? 1 : 0],
                        w * 0.5f + part.cx * cell, h * 0.5f + part.cy * cell, t.w * cell, t.h * cell);
                }
            }
            //顶层装饰
            for(ModularPart part : c.partlist){
                ModularPartType t = part.type;
                if(t.hasExtraDecal && t.top != null && t.top.length > 0){
                    drawLayer(pix, t.top[part.front],
                        w * 0.5f + part.cx * cell, h * 0.5f + part.cy * cell, t.w * cell, t.h * cell);
                }
            }

            Texture tex = new Texture(pix);
            tex.setFilter(Texture.TextureFilter.linear);
            uiIcon = fullIcon = new TextureRegion(tex);
            pix.dispose();
            Log.info("[modular] 已为 @ 生成拼装图标 (@x@)", name, w, h);
        }catch(Throwable t){
            Log.warn("[modular] 生成单位图标失败: @", t.toString());
        }
    }

    private static void drawLayer(Pixmap dst, TextureRegion reg, float cx, float cy, float tw, float th){
        if(reg == null || !reg.found()) return;
        PixmapRegion pr = Core.atlas.getPixmap(reg);
        Pixmap scaled = Pixmaps.resize(
            Pixmaps.crop(pr.pixmap, pr.x, pr.y, pr.width, pr.height),
            Math.max(1, (int)tw), Math.max(1, (int)th)
        );
        dst.draw(scaled, Math.round(cx - tw * 0.5f), Math.round(cy - th * 0.5f));
        scaled.dispose();
    }
}
