package zzw.content.blocks.display;

import arc.graphics.Color;
import arc.graphics.Pixmap;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.TextureRegion;
import arc.graphics.gl.FrameBuffer;
import arc.scene.ui.layout.Table;
import arc.util.Time;
import mindustry.gen.Tex;
import mindustry.graphics.Drawf;
import mindustry.graphics.Layer;
import mindustry.ui.Styles;

/**
 * MMD 模型展示台。模型在带深度缓冲的离屏画布里渲染 (不会透视穿插),
 * 且只在画面变化时重绘, 静止时开销等同一张贴图。
 */
public class MmdDisplayBlock extends DisplayBlock{
    static final String[] models = {"miku-white", "miku-black", "teto", "teto-yandere"};
    static final String[] names = {"初音·白", "初音·黑", "重音 Teto", "Teto 病娇"};
    private static final int width = 384, height = 512;

    public MmdDisplayBlock(String name){
        super(name);
    }

    public class MmdDisplayBuild extends DisplayBuild{
        private FrameBuffer buffer;
        private final TextureRegion region = new TextureRegion();
        private String drawnKey;
        private float drawnYaw = Float.NaN, drawnPitch;
        private float spin;

        @Override
        float[] defaults(){
            return new float[]{1f, 0f, 0.5f, 0f, 8f};
        }

        @Override
        String defaultKey(){
            return models[0];
        }

        @Override
        public void updateTile(){
            spin = (spin + params[2] * Time.delta) % 360f;
        }

        @Override
        void drawContent(){
            MmdModel model = MmdModel.get(key);
            if(model == null) return;
            float yaw = params[1] + spin, pitch = params[4];
            float h = 72f * params[0], w = h * width / height;

            Draw.z(Layer.blockOver);
            Drawf.shadow(x, y, w * 0.8f);

            Draw.draw(Layer.flyingUnitLow - 1f, () -> {
                if(buffer == null){
                    buffer = new FrameBuffer(Pixmap.Format.rgba8888, width, height, true);
                    drawnKey = null;
                }
                // 角度变化不足 1 度时直接复用上一帧
                if(!key.equals(drawnKey) || Math.abs(yaw - drawnYaw) >= 1f || pitch != drawnPitch){
                    Draw.flush();
                    buffer.begin(Color.clear);
                    // 高 1.0 的模型占画布 90%; x 方向按画布宽高比换算
                    model.render(yaw, pitch, 1.8f * height / width, 1.8f);
                    buffer.end();
                    drawnKey = key;
                    drawnYaw = yaw;
                    drawnPitch = pitch;
                }
                region.set(buffer.getTexture());
                region.flip(false, true);
                Draw.rect(region, x, y + h * 0.45f + params[3], w, h);
            });
        }

        @Override
        public void remove(){
            super.remove();
            if(buffer != null){
                buffer.dispose();
                buffer = null;
            }
        }

        @Override
        public void buildConfiguration(Table table){
            table.table(Tex.pane, t -> {
                t.margin(10f);
                t.add("[accent]MMD 模型展示台").row();
                t.table(m -> {
                    for(int i = 0; i < models.length; i++){
                        String id = models[i];
                        m.button(names[i], Styles.flatTogglet, () -> select(id))
                            .size(100f, 38f).pad(2f).checked(b -> key.equals(id));
                        if(i % 2 == 1) m.row();
                    }
                }).padTop(6f).row();
                t.table(s -> {
                    slider(s, "大小", 0.2f, 4f, 0.1f, () -> params[0], v -> set(0, v));
                    slider(s, "朝向", -180f, 180f, 5f, () -> params[1], v -> set(1, v));
                    slider(s, "转速", -3f, 3f, 0.1f, () -> params[2], v -> set(2, v));
                    slider(s, "高度", -20f, 80f, 2f, () -> params[3], v -> set(3, v));
                    slider(s, "俯角", -30f, 45f, 1f, () -> params[4], v -> set(4, v));
                }).padTop(6f);
            });
        }
    }
}
