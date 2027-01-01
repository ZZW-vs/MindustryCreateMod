package zzw.content.blocks.modular;

import arc.graphics.Color;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.Lines;
import arc.math.Angles;
import arc.math.Interp;
import mindustry.entities.Effect;
import mindustry.graphics.Drawf;
import mindustry.graphics.Pal;

import static arc.graphics.g2d.Draw.color;
import static arc.graphics.g2d.Lines.stroke;

/** 模块化炮台专属特效: 炮口焰 / 冲击波 / 命中。颜色随弹种。 */
public final class ModularTurretFx{
    private ModularTurretFx(){}

    /** 机炮 / 链炮炮口焰 */
    public static final Effect muzzle = new Effect(14f, e -> {
        color(Pal.lighterOrange, e.color, 0.35f + 0.65f * e.fin());
        Drawf.tri(e.x, e.y, 3.4f * e.fout(), 11f * e.fout(), e.rotation);
        for(int s : new int[]{-1, 1}) Drawf.tri(e.x, e.y, 2f * e.fout(), 5f * e.fout(), e.rotation + 70f * s);
        Fill.circle(e.x, e.y, 1.4f * e.fout());
        Angles.randLenVectors(e.id, 4, 18f * e.finpow(), e.rotation, 22f, (x, y) -> Fill.circle(e.x + x, e.y + y, 1.1f * e.fout()));
        Drawf.light(e.x, e.y, 18f * e.fout(), e.color, 0.35f);
    });

    /** 重炮 / 榴弹炮口爆焰 + 冲击环 + 烟 */
    public static final Effect blast = new Effect(34f, 90f, e -> {
        color(Pal.gray, Color.lightGray, e.fin());
        Angles.randLenVectors(e.id, 9, 30f * e.finpow(), e.rotation, 38f, (x, y) -> Fill.circle(e.x + x, e.y + y, 3.4f * e.fout()));
        color(Pal.lighterOrange, e.color, 0.4f + 0.6f * e.fin(Interp.pow2Out));
        Drawf.tri(e.x, e.y, 6f * e.fout(Interp.pow3Out), 19f * e.fout(), e.rotation);
        for(int s : new int[]{-1, 1}) Drawf.tri(e.x, e.y, 3.4f * e.fout(), 10f * e.fout(), e.rotation + 85f * s);
        stroke(1.6f * e.fout());
        Lines.circle(e.x, e.y, 2f + 11f * e.finpow());
        Drawf.light(e.x, e.y, 30f * e.fout(), e.color, 0.4f);
    });

    /** 命中: 扩散环 + 火花 */
    public static final Effect hit = new Effect(22f, e -> {
        color(Color.white, e.color, e.fin());
        stroke(1.4f * e.fout());
        Lines.circle(e.x, e.y, 1f + 7f * e.finpow());
        Angles.randLenVectors(e.id, 7, 3f + 20f * e.finpow(), (x, y) -> Lines.lineAngle(e.x + x, e.y + y, Angles.angle(x, y), 6f * e.fout()));
        Fill.circle(e.x, e.y, 2.2f * e.fout());
        Drawf.light(e.x, e.y, 16f * e.fout(), e.color, 0.3f);
    });

    /** 榴弹爆炸: 火球 + 双冲击环 + 碎片 */
    public static final Effect explosion = new Effect(40f, 160f, e -> {
        color(Pal.gray, Color.darkGray, e.fin());
        Angles.randLenVectors(e.id, 10, 8f + 34f * e.finpow(), (x, y) -> Fill.circle(e.x + x, e.y + y, 5f * e.fout()));
        color(Pal.lightOrange, e.color, e.fin(Interp.pow2Out));
        Fill.circle(e.x, e.y, 9f * e.fout(Interp.pow3Out));
        stroke(2.4f * e.fout());
        Lines.circle(e.x, e.y, 6f + 36f * e.finpow());
        stroke(1.4f * e.fout());
        Lines.circle(e.x, e.y, 4f + 24f * e.fin());
        Angles.randLenVectors(e.id + 1, 12, 10f + 38f * e.finpow(), (x, y) -> Lines.lineAngle(e.x + x, e.y + y, Angles.angle(x, y), 8f * e.fout()));
        Drawf.light(e.x, e.y, 50f * e.fout(), e.color, 0.45f);
    });

    /** 坦克履带扬尘 (颜色取脚下地面) */
    public static final Effect trackDust = new Effect(45f, e -> {
        color(e.color, Color.lightGray, 0.25f);
        arc.graphics.g2d.Draw.alpha(0.7f * e.fout());
        Angles.randLenVectors(e.id, 3, 3f + 12f * e.finpow(), e.rotation, 40f, (x, y) -> Fill.circle(e.x + x, e.y + y, 1.5f + 2.5f * e.fin()));
    }).layer(mindustry.graphics.Layer.debris);

    /** 发动机尾气火星 */
    public static final Effect exhaust = new Effect(24f, e -> {
        color(Pal.lightOrange, Color.gray, e.fin());
        Angles.randLenVectors(e.id, 2, 2f + 14f * e.finpow(), e.rotation, 15f, (x, y) -> Fill.circle(e.x + x, e.y + y, 1.8f * e.fout()));
        Drawf.light(e.x, e.y, 14f * e.fout(), Pal.lightOrange, 0.5f);
    });
}
