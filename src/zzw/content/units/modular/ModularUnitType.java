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
     * 模块化单位没有固定的整图贴图, 这里用模板蓝图里的零件在运行时拼一张图标贴图,
     * 让 UI 里的单位图标就是实际拼装出来的样子 (否则 uiIcon/fullIcon 是空白/error)。
     */
    public void generateIcon(){
        if(templates.isEmpty() || Core.atlas == null) return;
        try{
            byte[] data = Base64.getDecoder().decode(templates.first().trim().replaceAll("[\\t\\n\\r]+", ""));
            ModularConstruct c = ModularConstruct.get(data);
            if(c == null || c.parts.length == 0) return;

            int cell = 16;
            int w = c.parts.length * cell, h = c.parts[0].length * cell;
            Pixmap pix = new Pixmap(w, h);
            for(ModularPart part : c.partlist){
                TextureRegion reg = part.type.top != null && part.type.top.length > 0 ? part.type.top[0] : null;
                if(reg == null || !reg.found()) continue;
                PixmapRegion pr = Core.atlas.getPixmap(reg);
                Pixmap scaled = Pixmaps.resize(
                    Pixmaps.crop(pr.pixmap, pr.x, pr.y, pr.width, pr.height),
                    Math.max(1, (int)(part.type.w * cell)),
                    Math.max(1, (int)(part.type.h * cell))
                );
                int px = (int)(w * 0.5f + part.cx * cell - scaled.width * 0.5f);
                int py = (int)(h * 0.5f + part.cy * cell - scaled.height * 0.5f);
                pix.draw(scaled, px, py);
                scaled.dispose();
            }

            Texture tex = new Texture(pix);
            tex.setFilter(Texture.TextureFilter.linear);
            uiIcon = fullIcon = new TextureRegion(tex);
            pix.dispose();
        }catch(Throwable t){
            Log.warn("[modular] 生成单位图标失败: @", t.toString());
        }
    }
}
