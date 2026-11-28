package zzw.util;

import arc.scene.ui.Label;
import mindustry.ui.Styles;

/**
 * 故障风格动态文本。
 *
 * <p>按固定间隔在多帧文本之间循环，用于终末系炮台信息面板的“协议状态”行，
 * 让面板看起来像正在实时接收一段不稳定的信号。</p>
 *
 * <p>动画由 UI 自身的 {@link #act(float)} 驱动，不依赖游戏计时器，
 * 面板关闭后随控件一起销毁，不会留下后台任务。</p>
 */
public class GlitchLabel extends Label {
    private final CharSequence[] frames;
    private final float interval;
    private float acc;
    private int index;

    public GlitchLabel(float interval, CharSequence... frames){
        super(frames.length == 0 ? "" : frames[0]);
        this.frames = frames;
        this.interval = interval;
        setStyle(Styles.outlineLabel);
    }

    @Override
    public void act(float delta){
        super.act(delta);
        if(frames.length < 2) return;

        acc += delta;
        if(acc < interval) return;

        acc %= interval;
        index = (index + 1) % frames.length;
        setText(frames[index]);
    }
}
