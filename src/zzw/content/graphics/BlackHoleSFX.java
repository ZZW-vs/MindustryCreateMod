package zzw.content.graphics;

import arc.ApplicationCore;
import arc.ApplicationListener;
import arc.graphics.Color;
import arc.graphics.gl.FrameBuffer;
import arc.struct.FloatSeq;
import mindustry.Vars;
import mindustry.graphics.Layer;

import static arc.Core.graphics;
import static arc.graphics.g2d.Draw.draw;

public class BlackHoleSFX implements ApplicationListener {
    public static BlackHoleSFX inst;

    public FrameBuffer buffer;
    public FloatSeq blackHoleQueue = new FloatSeq();

    /** 上一次 resize 时的屏幕宽高, 用于避免每帧重复 resize 帧缓冲。 */
    private int lastWidth = -1, lastHeight = -1;

    public BlackHoleSFX() {
        if(Vars.platform instanceof ApplicationCore core){
            core.add(this);
        }
        inst = this;
    }

    public void load() {
        // 着色器由 ShaderLib 统一创建, 这里只负责本系统自己的帧缓冲
        buffer = new FrameBuffer(2, 2);
    }

    public void blackHole(float x, float y, float intensity, float swirl) {
        blackHoleQueue.add(x, y, intensity, swirl);
    }

    @Override
    public void update() {
        // 每帧调用，但真正的绘制在 draw 事件里
    }

    @Override
    public void dispose() {
        // 本类已注册为 ApplicationListener, 在此释放自身帧缓冲与 ShaderLib 的 GL 资源
        if(buffer != null){ buffer.dispose(); buffer = null; }
        ShaderLib.dispose();
    }

    public void render() {
        if(buffer == null) return;
        if(ShaderLib.blackHole == null) return;
        if(blackHoleQueue.isEmpty()) return;

        // 剔除屏幕外 / 合并重叠 / 按强度取前 N 个; 一个都不可见时整个后处理跳过
        prepare(ShaderLib.blackHole);
        blackHoleQueue.clear();
        if(ShaderLib.blackHole.holes.isEmpty()) return;

        // ★ 性能: 仅在窗口尺寸变化时重建帧缓冲 (原实现每帧 resize,
        //   会反复触发 GL 纹理重建); 尺寸不变时直接复用。
        int w = graphics.getWidth(), h = graphics.getHeight();
        if(w != lastWidth || h != lastHeight){
            buffer.resize(w, h);
            lastWidth = w;
            lastHeight = h;
        }

        draw(Layer.floor - 1f, () -> buffer.begin(Color.clear));
        // ★ 捕获范围: 一直捕获到 overlayUI 之前(119), 单位、子弹、激光、特效
        //   全部进入缓冲, blit 后再整体扭曲, 奇异点才能真正弯折周围空间(含光束本身)。
        draw(Layer.overlayUI - 1f, () -> {
            buffer.end();
            buffer.blit(ShaderLib.blackHole);
            ShaderLib.blackHole.holes.clear();
        });
    }

    /** 每帧复用的合并缓冲 (x, y, intensity, swirl)。 */
    private final FloatSeq merged = new FloatSeq();

    private void prepare(ShaderLib.BlackHoleShader shader){
        merged.clear();
        shader.holes.clear();
        float[] q = blackHoleQueue.items;
        arc.math.geom.Vec2 cam = arc.Core.camera.position;
        float hw = arc.Core.camera.width / 2f, hh = arc.Core.camera.height / 2f;

        outer:
        for(int i = 0; i < blackHoleQueue.size; i += 4){
            float x = q[i], y = q[i + 1], in = q[i + 2];
            float reach = 9.1f + in * 20.8f;
            if(in <= 0.02f || Math.abs(x - cam.x) > hw + reach || Math.abs(y - cam.y) > hh + reach) continue;
            for(int j = 0; j < merged.size; j += 4){
                float[] m = merged.items;
                float dx = x - m[j], dy = y - m[j + 1], near = reach * 0.35f;
                if(dx * dx + dy * dy < near * near){
                    if(in > m[j + 2]){
                        m[j] = x; m[j + 1] = y; m[j + 2] = in; m[j + 3] = q[i + 3];
                    }
                    continue outer;
                }
            }
            merged.add(x, y, in, q[i + 3]);
        }

        // 选择排序取最强的 8 个 (数量很小)
        float[] m = merged.items;
        for(int n = 0; n < ShaderLib.BlackHoleShader.maxHoles / 4; n++){
            int best = -1;
            for(int j = 0; j < merged.size; j += 4){
                if(m[j + 2] > 0f && (best < 0 || m[j + 2] > m[best + 2])) best = j;
            }
            if(best < 0) break;
            shader.add(m[best], m[best + 1], m[best + 2], m[best + 3]);
            m[best + 2] = 0f;
        }
    }
}
