package zzw.content.mechanics.torque.blocks.power;

import arc.graphics.Color;
import arc.scene.ui.TextField;
import arc.scene.ui.layout.Table;
import arc.util.Strings;
import arc.util.io.Reads;
import arc.util.io.Writes;

/** 可调定子: 点击后输入磁力大小 (Wb), 交互与无限扭矩源一致。 */
public class AdjustableMagnet extends Magnet{
    public float defaultFlux = 250f, maxFlux = 99999f;

    public AdjustableMagnet(String name){
        super(name);
        configurable = saveConfig = true;
        config(Float.class, (AdjustableMagnetBuild build, Float value) -> build.setTarget(value));
    }

    public class AdjustableMagnetBuild extends MagnetBuild{
        public float targetFlux = defaultFlux;

        void setTarget(float v){
            targetFlux = Float.isNaN(v) || v < 0f ? defaultFlux : Math.min(v, maxFlux);
        }

        @Override
        public void updatePre(){
            flux().setFlux(targetFlux);
        }

        @Override
        public void buildConfiguration(Table table){
            TextField field = table.field(Strings.autoFixed(targetFlux, 2), text -> {}).width(120f).get();
            field.setMessageText("磁力 (Wb)");
            field.setMaxLength(8);
            table.button("确定", () -> {
                configure(Strings.parseFloat(field.getText().trim(), defaultFlux));
                field.setText(Strings.autoFixed(targetFlux, 2));
            }).size(64f, 34f).padLeft(4f);
            table.button("默认", () -> {
                configure(defaultFlux);
                field.setText(Strings.autoFixed(defaultFlux, 2));
            }).size(64f, 34f).padLeft(4f);
            table.row();
            table.label(() -> "磁力: " + Strings.autoFixed(targetFlux, 2) + " Wb  (上限 99999)")
                .padTop(4f).color(Color.lightGray);
        }

        @Override
        public Float config(){
            return targetFlux;
        }

        @Override
        public byte version(){
            return 1;
        }

        @Override
        public void write(Writes write){
            super.write(write);
            write.f(targetFlux);
        }

        @Override
        public void read(Reads read, byte revision){
            super.read(read, revision);
            if(revision >= 1) setTarget(read.f());
        }
    }
}
