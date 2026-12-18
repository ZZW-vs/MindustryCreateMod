package arrowlaser;

import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.math.Mathf;
import arc.util.Tmp;
import mindustry.entities.Effect;
import mindustry.graphics.Drawf;

import static arc.graphics.g2d.Draw.color;
import static arc.graphics.g2d.Fill.circle;
import static arc.graphics.g2d.Lines.stroke;
import static arc.math.Angles.randLenVectors;

/**
 * 箭头激光专用的两个矢量特效 (开火 / 命中)。
 *
 * <p>原实现依赖宿主模组的 CombatFx / ScarFx / UnityPal, 这里全部内联成
 * 只依赖原版 arc + mindustry API 的自包含小类, 供第三方模组直接使用。</p>
 *
 * <p>两个特效都从 {@code e.color} 取色: 弹体命中时引擎传入
 * {@code BulletType.hitColor}, 武器开火时传入同一颜色, 因此换色只需要改
 * {@code hitColor}。</p>
 */
public final class ArrowLaserFx{

    /**
     * 炮口开火 (21 tick): 四向旋转白芯三角, 按 finpow 展开 112°, 收尾一枚弹色小圆。
     */
    public static final Effect shoot = new Effect(21f, e -> {
        color(hi(e.color, e.fout()));
        for(int i = 0; i < 4; i++){
            Drawf.tri(e.x, e.y, 4f * e.fout(), 29f, e.rotation + 90f * i + e.finpow() * 112f);
        }
        color(hi(e.color, 0.45f));
        circle(e.x, e.y, e.fout() * 5f);
    });

    /**
     * 命中 (21 tick): 白→弹色渐变的脉冲圆环 + 6 条沿弹道反向的 45° 扇形火花。
     */
    public static final Effect hit = new Effect(21f, e -> {
        Draw.color(hi(e.color, 0.35f), e.color, e.fin());
        e.scaled(8f, s -> {
            stroke(0.5f + s.fout());
            Lines.circle(e.x, e.y, s.fin() * 11f);
        });
        stroke(0.5f + e.fout());
        randLenVectors(e.id, 6, e.fin() * 35f, e.rotation + 180f, 45f,
            (x, y) -> Lines.lineAngle(e.x + x, e.y + y, Mathf.angle(x, y), e.fout() * 7f + 1f));
    });

    /** 提亮基色 (最多 35% 白), 共用 Tmp.c1, 只在绘制期使用。 */
    private static Color hi(Color base, float amount){
        return Tmp.c1.set(base).lerp(Color.white, Mathf.clamp(amount, 0f, 1f) * 0.35f);
    }

    private ArrowLaserFx(){
    }
}
