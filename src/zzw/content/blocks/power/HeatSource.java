package zzw.content.blocks.power;

import arc.graphics.g2d.Draw;
import arc.graphics.g2d.TextureRegion;
import arc.math.Mathf;
import arc.scene.ui.Slider;
import arc.scene.ui.TextField;
import arc.scene.ui.layout.Table;
import arc.util.Strings;
import arc.util.io.Reads;
import arc.util.io.Writes;
import mindustry.gen.Tex;
import mindustry.ui.Styles;
import zzw.content.graphics.UnityDrawf;
import zzw.content.mechanics.torque.graph.HeatGraph;
import zzw.content.mechanics.torque.modules.GraphHeatModule;

import static arc.Core.atlas;

/**
 * 可调温热源/冷源 (基于 PU132 HeatSource)。
 * 方块恒定保持玩家设定的温度: 热源 0 ~ 100000 ℃ (默认 1000),
 * 冷源 绝对零度 ~ 0 ℃ (默认绝对零度)。
 */
public class HeatSource extends HeatGenerator{
    private static final float zeroC = 273.15f;

    /** true = 冷源 */
    public boolean isVoid;
    TextureRegion baseRegion;

    public HeatSource(String name){
        super(name);
        configurable = true;
        saveConfig = true;
        copyConfig = true;
        config(Float.class, (HeatSourceBuild b, Float value) -> b.target = clampTemp(value));
    }

    float minC(){
        return isVoid ? -zeroC : 0f;
    }

    float maxC(){
        return isVoid ? 0f : HeatGraph.MAX_CELSIUS;
    }

    static String fmt(float c){
        return c == (int)c ? Integer.toString((int)c) : String.format(java.util.Locale.ROOT, "%.2f", c);
    }

    float defaultC(){
        return isVoid ? -zeroC : 1000f;
    }

    float clampTemp(float c){
        return Float.isFinite(c) ? Mathf.clamp(c, minC(), maxC()) : defaultC();
    }

    @Override
    public void load(){
        super.load();
        baseRegion = atlas.find(name + "-base");
    }

    public class HeatSourceBuild extends HeatGeneratorBuild{
        /** 设定温度 (℃) */
        public float target = defaultC();

        @Override
        public void updatePost(){
            GraphHeatModule heat = heat();
            if(heat == null) return;
            heat.heat = (target + zeroC) * heat.graph.baseHeatCapacity;
        }

        @Override
        public Float config(){
            return target;
        }

        @Override
        public void buildConfiguration(Table table){
            table.table(Tex.pane, t -> {
                t.margin(10f);
                t.add(isVoid ? "[sky]冷源温度" : "[accent]热源温度").left();
                t.label(() -> "[white]" + fmt(target) + " ℃").right().growX().row();

                Slider slider = new Slider(minC(), maxC(), isVoid ? 0.05f : 100f, false);
                slider.setValue(target);
                TextField field = new TextField(fmt(target));
                slider.moved(v -> {
                    configure(v);
                    field.setText(fmt(v));
                });
                t.add(slider).colspan(2).width(360f).padTop(6f).row();

                t.table(in -> {
                    in.add("精确值 ").color(arc.graphics.Color.lightGray);
                    field.changed(() -> {
                        if(Strings.canParseFloat(field.getText())) configure(clampTemp(Strings.parseFloat(field.getText())));
                    });
                    in.add(field).width(120f);
                    in.add(" ℃");
                }).colspan(2).padTop(4f).row();

                float[] presets = isVoid ? new float[]{-273.15f, -200f, -100f, -50f, 0f} : new float[]{100f, 1000f, 5000f, 20000f, 100000f};
                t.table(p -> {
                    for(float v : presets){
                        p.button(fmt(v), Styles.flatt, () -> {
                            configure(v);
                            slider.setValue(v);
                            field.setText(fmt(v));
                        }).size(72f, 32f).pad(1f).get().getLabel().setFontScale(0.8f);
                    }
                }).colspan(2).padTop(6f);
            });
        }

        @Override
        public void draw(){
            GraphHeatModule heat = heat();
            // 热色叠加按 2000K 封顶, 避免超高温时颜色溢出
            float temp = heat == null ? 0f : Math.min(heat.getTemp(), 2000f);
            Draw.rect(baseRegion, x, y);
            UnityDrawf.drawHeat(heatRegion, x, y, rotdeg(), temp);
            drawTeamTop();
        }

        @Override
        public void write(Writes write){
            super.write(write);
            write.f(target);
        }

        @Override
        public void read(Reads read, byte revision){
            super.read(read, revision);
            if(revision >= 1) target = clampTemp(read.f());
        }

        @Override
        public byte version(){
            return 1;
        }
    }
}
