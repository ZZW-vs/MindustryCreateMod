package zzw.content.units.modular;

import arc.graphics.*;
import arc.graphics.g2d.*;
import arc.math.*;
import arc.math.geom.*;
import arc.util.*;
import mindustry.*;
import mindustry.entities.abilities.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.*;
import zzw.content.mechanics.torque.UnityDrawf;

import static zzw.content.units.modular.AdditiveStat.*;

/** 模块部件的几种行为子类型. */
class ModularWeaponMountType extends ModularPartType{
    public ModularWeaponMountType(String name){
        super(name);
    }

    Weapon weapon;

    public void weapon(int slots, Weapon weapon){
        stats.add(new WeaponSlotUseStat(slots));
        stats.add(new WeaponMountStat(weapon));
        this.weapon = weapon;
        drawsTop = true;
        drawsOverlay = true;
    }

    @Override
    public void load(){
        super.load();
        weapon.load();
    }

    @Override
    public void appendStats(ModularPartStatMap statmap, ModularPart part, ModularPart[][] grid){
        super.appendStats(statmap, part, grid);
    }

    @Override
    public void drawTop(DrawTransform transform, ModularPart part){
        super.drawTop(transform, part);
    }

    @Override
    public void drawEditor(PartsEditorElement editor, int x, int y, boolean valid){
        super.drawEditor(editor, x, y, valid);
    }

    @Override
    public void drawEditorTop(PartsEditorElement editor, int x, int y, boolean valid){
        editor.rect(weapon.region, (x + w * 0.5f) * 32, (y + h * 0.5f) * 32, 2);
        Lines.stroke(2 * editor.scl, new Color(1, 1, 1, 0.7f));
    }

    @Override
    public void drawEditorOverlay(PartsEditorElement editor, int x, int y){
        Vec2 point = editor.gridToUi((x + w * 0.5f) * 32, (y + h * 0.5f) * 32);
        Lines.circle(point.x, point.y, weapon.range() * editor.scl * 8);
    }

    @Override
    public void drawEditorSelect(PartsEditorElement editor, int x, int y, boolean placed){
        super.drawEditorSelect(editor, x, y, placed);
        if(!placed){
            drawEditorTop(editor, x, y, true);
            drawEditorOverlay(editor, x, y);
        }
    }
}

class ModularWheelType extends ModularPartType{
    public TextureRegion moving;
    public boolean isWheel = false;

    public ModularWheelType(String name){
        super(name);
        open = true;
        drawPriority = 0;
        updates = true;
    }

    @Override
    public void load(){
        super.load();
        moving = getPartSprite("create-part-" + name + "-moving");
    }

    private float steerStr;

    public void wheel(float speedPerRps, float traction, float nominalWeight, float steerStrength){
        stats.add(new WheelStat(speedPerRps, traction, nominalWeight, steerStrength));
        steerStr = steerStrength;
    }

    private final DrawTransform dt = new DrawTransform(new Vec2(0, 0), 0);
    private static final Vec2 drawPos = new Vec2();

    @Override
    public void update(Entityc ent, ModularPart part){
        if(ent instanceof ModularUnitc unit){
            float vellen = unit.vel().len();
            //只在行进且贴地时扬尘; 原条件取反导致静止冒灰、开动反而不冒灰
            if(vellen > 0.01f && unit.elevation() < 0.01){
                dt.setTranslate(unit.x(), unit.y());
                dt.setRotation(unit.rotation());

                float dustvel = 0;
                if(unit.moving()){
                    dustvel = vellen - unit.speed();
                }

                Tmp.v1.set(unit.vel()).scl(dustvel * 40 / vellen);
                boolean dusty = part.getY() - 1 < 0 || (unit.construct().parts[part.getX()][part.getY() - 1] != null && unit.construct().parts[part.getX()][part.getY() - 1].type instanceof ModularWheelType);
                if(Mathf.random() < 0.1 && dusty){
                    Tmp.v2.set(part.cx * ModularPartType.partSize, part.ay * ModularPartType.partSize);
                    dt.transform(Tmp.v2);
                    Tmp.v3.set(Tmp.v1.x + Mathf.range(3), Tmp.v1.y + Mathf.range(3));
                    Tile t = Vars.world.tileWorld(Tmp.v2.x, Tmp.v2.y);
                    if(t != null){
                        ModularFx.dust.at(Tmp.v2.x, Tmp.v2.y, 0, t.floor().mapColor, Tmp.v3);
                    }
                }
            }
            if(part.prop_index >= 0){
                //履带滚动要用"沿车头方向的有符号速度": 用 vellen 恒为正, 倒车时履带会继续向前滚
                float forward = unit.vel().x * Angles.trnsx(unit.rotation(), 1f) + unit.vel().y * Angles.trnsy(unit.rotation(), 1f);
                float relativeMotion = forward + part.cx * Mathf.degreesToRadians * unit.rotateVel() * partSize;
                unit.partTransientProp()[part.prop_index] += relativeMotion;
            }
        }
    }

    @Override
    public void draw(DrawTransform transform, ModularPart part, Entityc entityc){
        super.draw(transform, part, entityc);
        float driveDist = 0;
        float rotationOffset = 0;
        if(entityc instanceof ModularUnitc unit){
            driveDist = unit.partTransientProp() != null ? unit.partTransientProp()[part.prop_index] : 0;
            if(isWheel && part.cy > 0.5){
                rotationOffset = Mathf.clamp(unit.steerAngle(), -steerStr * 20, steerStr * 20);
            }
        }
        drawPos.set(part.cx * partSize, part.cy * partSize);
        transform.transform(drawPos);

        //轮辋也要跟着转向角一起转, 否则只有履带纹理在偏转, 轮子本体看起来不动
        transform.drawRect(outline[0], part.cx * partSize, part.cy * partSize, rotationOffset);
        drawTreads(drawPos.x, drawPos.y, partSize, transform.getRotation() - 90 + rotationOffset, driveDist);
    }

    @Override
    public void drawEditor(PartsEditorElement editor, int x, int y, boolean valid){
        Vec2 point = editor.gridToUi((x + w * 0.5f) * 32, (y + h * 0.5f) * 32);
        float rollspd = editor.statmap != null ? ((ModularUnitStatMap)editor.statmap).rps : 0;
        drawTreads(point.x, point.y, 32f * editor.scl, 0, Time.time * rollspd / 4f);
    }

    void drawTreads(float x, float y, float scl, float rotation, float rollDist){
        if(h <= w){
            float ang = rollDist * 16 / h;
            for(int i = 0; i < 4; i++){
                UnityDrawf.drawRotRect(moving, x, y, w * scl, moving.height * scl / 16f, h * scl, rotation, ang + i * 90, ang + i * 90 + 90);
            }
        }else{
            float r = 0.5f * w;
            float lscl = (moving.height / partSize) * Draw.scl;
            float treadlength = (h - (r * 2) + r * Mathf.pi * 2) * partSize;
            float offset = (rollDist * Draw.scl) % lscl;
            for(float i = 0; i < treadlength; i += lscl){
                ModularUtil.drawTread(moving, x, y, w * scl, (h + 0.5f) * scl, scl * 0.5f * w, rotation, (i + offset) * scl, (i + offset + lscl) * scl);
            }
        }
    }
}

class ModularEngineType extends ModularPartType{
    public ModularEngineType(String name){
        super(name);
    }

    @Override
    public void drawEditor(PartsEditorElement editor, int x, int y, boolean valid){
        float offX = Mathf.range(1);
        float offY = Mathf.range(1);
        editor.rect(top[0], (x + w * 0.5f) * 32 + offX, (y + h * 0.5f) * 32 + offY, 2);
    }
}

class ModularUnitAbilityType extends ModularPartType{
    public ModularUnitAbilityType(String name){
        super(name);
    }

    public void ability(int abilityslots, Ability ability){
        stats.add(new AbilitySlotUseStat(abilityslots));
        stats.add(new AbilityStat(ability));
    }
}
