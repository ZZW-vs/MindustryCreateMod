package zzw.content.units.modular;

import arc.graphics.*;
import arc.graphics.g2d.*;
import arc.math.*;
import arc.math.geom.*;
import arc.util.*;
import mindustry.entities.*;
import mindustry.graphics.*;

import static arc.graphics.g2d.Draw.color;

/** 模块化坦克用到的特效 (OtherFx / ShootFx 子集). */
public final class ModularFx{
    private ModularFx(){
        throw new AssertionError();
    }

    public static final Effect
    dust = new Effect(70, e -> {
        color(e.color);
        Vec2 v = (Vec2)e.data;
        Fill.circle(e.x + e.finpow() * v.x, e.y + e.finpow() * v.y, (7f - e.fin() * 7f) * 0.5f);
    }).layer(Layer.debris),

    weldspark = new Effect(12, e -> {
        if(e.fin() < 0.5){
            Draw.color(Color.white, e.color, e.fin() * 0.5f);
        }else{
            Draw.color(e.color, Tmp.c1.set(e.color).mul(0.5f), e.fin() * 0.5f + 0.5f);
        }
        Lines.stroke(e.fout() * 0.6f + 0.6f);

        Angles.randLenVectors(e.id, 3, 15 * e.finpow(), e.rotation, 3, (x, y) -> {
            Lines.lineAngle(e.x + x, e.y + y, Mathf.angle(x, y), e.fslope() * 5 + 0.5f);
        });
    }),

    tonkCannon = new Effect(35f, e -> {
        color(Pal.accent);
        for(int sus : Mathf.signs){
            Drawf.tri(e.x, e.y, 8 * e.fout(Interp.pow3Out), 80, e.rotation + 20 * sus);
            Drawf.tri(e.x, e.y, 4 * e.fout(Interp.pow3Out), 30, e.rotation + 60 * sus);
        }
    }),

    tonkCannonSmoke = new Effect(45f, e -> {
        color(Pal.lighterOrange, Color.lightGray, Color.gray, e.fin());
        Angles.randLenVectors(e.id, 14, 0f + 55f * e.finpow(), e.rotation, 25f, (x, y) -> {
            Fill.circle(e.x + x, e.y + y, e.fout(Interp.pow5Out) * 4.5f);
        });
    });
}
