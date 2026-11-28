package zzw.util;

import arc.scene.ui.Label;
import arc.util.Tmp;
import mindustry.ui.Styles;

/**
 * 持续流动的彩色文本。
 *
 * <p>在给定色相区间内往复渐变，用于终末炮台面板里的“权威”状态行。
 * 每帧只修改控件色调，不重新设置文本，因此不会触发文字重排，开销可以忽略。</p>
 */
public class HueLabel extends Label {
    private final float speed, fromHue, toHue;
    private float time;

    /**
     * @param text    显示文本（不要带颜色标记，颜色由本控件统一驱动）
     * @param speed   渐变速度，越大流动越快
     * @param fromHue 起始色相（0~360）
     * @param toHue   结束色相（0~360），与起始相同则固定色相
     */
    public HueLabel(CharSequence text, float speed, float fromHue, float toHue){
        super(text);
        this.speed = speed;
        this.fromHue = fromHue;
        this.toHue = toHue;
        setStyle(Styles.outlineLabel);
        color.set(Tmp.c1.fromHsv(fromHue, 0.72f, 1f));
    }

    @Override
    public void act(float delta){
        super.act(delta);
        time += delta;
        float hue = fromHue + (toHue - fromHue) * (0.5f + 0.5f * arc.math.Mathf.sin(time * speed));
        color.set(Tmp.c1.fromHsv(hue, 0.72f, 1f));
    }
}
