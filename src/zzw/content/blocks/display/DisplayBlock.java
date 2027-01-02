package zzw.content.blocks.display;

import arc.Core;
import arc.func.Floatc;
import arc.func.Floatp;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.TextureRegion;
import arc.math.Mathf;
import arc.scene.ui.layout.Table;
import arc.util.Strings;
import arc.util.io.Reads;
import arc.util.io.Writes;
import mindustry.gen.Building;
import mindustry.type.Category;
import mindustry.type.ItemStack;
import mindustry.content.Items;
import mindustry.world.Block;
import mindustry.world.meta.BuildVisibility;

/** 展示台基类: 设置以字符串配置同步与存档, 联机/蓝图/复制均可用。 */
public abstract class DisplayBlock extends Block{
    TextureRegion baseRegion;

    public DisplayBlock(String name){
        super(name);
        size = 3;
        update = true;
        solid = true;
        destructible = true;
        configurable = true;
        saveConfig = true;
        copyConfig = true;
        alwaysUnlocked = true;
        clipSize = 400f;
        requirements(Category.effect, BuildVisibility.shown, ItemStack.with(Items.copper, 120, Items.lead, 80));
        config(String.class, (DisplayBuild b, String s) -> b.parse(s));
    }

    @Override
    public void load(){
        super.load();
        baseRegion = Core.atlas.find("ripple-base", "block-3");
    }

    @Override
    protected TextureRegion[] icons(){
        return new TextureRegion[]{baseRegion};
    }

    /** 一行带数值显示的滑条 */
    static void slider(Table t, String name, float min, float max, float step, Floatp get, Floatc set){
        t.add(name).left().padRight(6f);
        t.slider(min, max, step, get.get(), set).width(200f);
        t.label(() -> "[lightgray]" + Strings.autoFixed(get.get(), 2)).width(50f).right().row();
    }

    public abstract class DisplayBuild extends Building{
        /** 参数: 0 缩放, 1 旋转角, 2 旋转速度(度/帧), 3 高度偏移, 4 俯角或透明度 */
        final float[] params = defaults();
        String key = defaultKey();

        abstract float[] defaults();
        abstract String defaultKey();

        String pack(){
            StringBuilder b = new StringBuilder(key);
            for(float f : params) b.append(';').append(f);
            return b.toString();
        }

        void parse(String s){
            String[] p = s.split(";");
            if(p.length < 1) return;
            key = p[0];
            for(int i = 0; i < params.length && i + 1 < p.length; i++){
                float v = Strings.parseFloat(p[i + 1], params[i]);
                if(Float.isFinite(v)) params[i] = v;
            }
            params[0] = Mathf.clamp(params[0], 0.2f, 4f);
        }

        /** 改一个参数并同步 */
        void set(int index, float value){
            params[index] = value;
            configure(pack());
        }

        void select(String name){
            key = name;
            configure(pack());
        }

        @Override
        public void draw(){
            Draw.rect(baseRegion, x, y);
            drawContent();
        }

        abstract void drawContent();

        @Override
        public String config(){
            return pack();
        }

        @Override
        public void write(Writes write){
            super.write(write);
            write.str(pack());
        }

        @Override
        public void read(Reads read, byte revision){
            super.read(read, revision);
            parse(read.str());
        }
    }
}
