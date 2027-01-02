package zzw.content.mechanics.torque.blocks.power;

import arc.graphics.Color;
import arc.graphics.g2d.*;
import arc.math.Mathf;
import arc.scene.ui.Slider;
import arc.scene.ui.TextField;
import arc.scene.ui.layout.Table;
import arc.util.Strings;
import arc.util.io.Reads;
import arc.util.io.Writes;
import mindustry.gen.Tex;
import mindustry.ui.Styles;
import zzw.content.mechanics.torque.UnityDrawf;
import zzw.content.mechanics.torque.modules.GraphTorqueGenerateModule;
import zzw.content.mechanics.torque.modules.GraphTorqueModule;

import static arc.Core.*;

/**
 * 电动马达 —— 消耗电力驱动扭矩网络, 转速可调。
 * <p>
 * 点击方块打开配置界面可设置目标转速 (r/s, 0 ~ {@link #maxRps}), 0 表示停转。
 * 设定值经 {@link GraphTorqueGenerateModule#servoTargetSpeed} 交给速度伺服,
 * 由扭矩网络按固定时间常数把实际转速拉到目标; 实际出力仍按电网满足度缩放,
 * 因此供电不足或负载过重时实际转速会低于设定值 (面板同时显示设定与实际)。
 */
public class ElectricMotor extends TorqueGenerator{
    /** 可调转速范围 (r/s) 与默认目标转速 (= 方块面板标注的额定转速) */
    public static final float minRps = 0f, maxRps = 1024f, defaultRps = 1f;

    static float clampRps(float v){
        if(Float.isNaN(v)) return defaultRps;
        return Mathf.clamp(v, minRps, maxRps);
    }

    public final TextureRegion[] overlayRegions = new TextureRegion[2], baseRegions = new TextureRegion[2], coilRegions = new TextureRegion[2];
    public TextureRegion topRegion, movingRegion, bottomRegion, mbaseRegion;

    public ElectricMotor(String name){
        super(name);
        solid = true;

        configurable = saveConfig = copyConfig = true;
        config(Float.class, (ElectricMotorBuild build, Float value) -> build.setTarget(value));
    }

    @Override
    public void load(){
        super.load();

        topRegion = atlas.find(name + "-top");
        movingRegion = atlas.find(name + "-moving");
        bottomRegion = atlas.find(name + "-bottom");
        mbaseRegion = atlas.find(name + "-mbase");

        for(int i = 0; i < 2; i++){
            baseRegions[i] = atlas.find(name + "-base" + (i + 1));
            overlayRegions[i] = atlas.find(name + "-overlay" + (i + 1));
            coilRegions[i] = atlas.find(name + "-coil" + (i + 1));
        }
    }

    public class ElectricMotorBuild extends TorqueGeneratorBuild{
        /** 目标转速 (r/s); 0 = 停转 */
        public float targetRps = defaultRps;

        public void setTarget(float v){
            targetRps = clampRps(v);
        }

        @Override
        protected float generateTorque(){
            // ★ 空值守卫: 未接入电网时 power.graph 为 null, 原实现每帧 NPE 会让整次 updateTile 中止
            if(power == null || power.graph == null) return 0f;
            return power.graph.getSatisfaction();
        }

        @Override
        public void updatePre(){
            GraphTorqueModule<?> tGraph = torque();
            if(tGraph == null || tGraph.getNetwork() == null) return;

            // 出力系数 = 电网友满足度 (伺服力会按它缩放)
            tGraph.setMotorForceMult(generateTorque());
            // 面板 rps = lastVelocity / 6, 故 目标内部速度 = 目标 rps × 6
            if(tGraph instanceof GraphTorqueGenerateModule gen) gen.servoTargetSpeed = targetRps * 6f;
        }

        @Override
        public void displayExt(Table table){
            GraphTorqueModule<?> tGraph = torque();
            table.row();
            table.label(() -> "[lightgray]设定转速:[] " + Strings.fixed(targetRps, 2) + " r/s").left().row();
            table.label(() -> "[lightgray]实际转速:[] "
                + Strings.fixed(tGraph == null ? 0f : tGraph.displayVelocity() / 6f, 2) + " r/s").left();
        }

        @Override
        public Float config(){
            return targetRps;
        }

        @Override
        public void buildConfiguration(Table table){
            table.table(Tex.pane, t -> {
                t.margin(10f);
                t.add("[accent]目标转速").left();
                t.label(() -> "[white]" + Strings.fixed(targetRps, 2) + " r/s").right().growX().row();

                Slider slider = new Slider(minRps, maxRps, 1f, false);
                slider.setValue(targetRps);
                TextField field = new TextField(Strings.fixed(targetRps, 2));
                slider.moved(v -> {
                    configure(v);
                    field.setText(Strings.fixed(v, 2));
                });
                t.add(slider).colspan(2).width(360f).padTop(6f).row();

                t.table(in -> {
                    in.add("精确值 ").color(Color.lightGray);
                    field.changed(() -> {
                        if(Strings.canParseFloat(field.getText())) configure(Strings.parseFloat(field.getText()));
                    });
                    in.add(field).width(120f);
                    in.add(" r/s");
                }).colspan(2).padTop(4f).row();

                float[] presets = {0f, 1f, 16f, 64f, 256f, maxRps};
                t.table(p -> {
                    for(float v : presets){
                        p.button(Strings.fixed(v, 0), Styles.flatt, () -> {
                            configure(v);
                            slider.setValue(v);
                            field.setText(Strings.fixed(v, 2));
                        }).size(56f, 32f).pad(1f).get().getLabel().setFontScale(0.8f);
                    }
                }).colspan(2).padTop(6f).row();

                t.label(() -> "[lightgray]范围 " + Strings.fixed(minRps, 0) + " ~ " + Strings.fixed(maxRps, 0)
                    + " r/s, 0 为停转; 供电不足时实际转速低于设定").colspan(2).padTop(6f);
            });
        }

        @Override
        public byte version(){
            return 1;
        }

        @Override
        public void write(Writes write){
            super.write(write);
            write.f(targetRps);
        }

        @Override
        public void read(Reads read, byte revision){
            super.read(read, revision);
            if(revision >= 1) setTarget(read.f());
        }

        @Override
        public void draw(){
            int variant = (rotation + 1) % 4 >= 2 ? 1 : 0;
            int rotVar = rotation % 2 == 1 ? 1 : 0;

            float shaftRot = torque().getRotation();

            if(variant == 1) shaftRot = 360f - shaftRot;

            Draw.rect(bottomRegion, x, y);
            Draw.rect(baseRegions[rotVar], x, y);
            Draw.rect(coilRegions[rotVar], x, y);
            Draw.rect(mbaseRegion, x, y, rotdeg());

            UnityDrawf.drawRotRect(movingRegion, x, y, 24f, 3.5f, 24f, rotdeg(), shaftRot, shaftRot + 180f);
            Draw.rect(overlayRegions[variant], x, y, rotdeg());
            Draw.rect(topRegion, x, y);

            drawTeamTop();
        }
    }
}
