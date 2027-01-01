package zzw.content.completion;

import arc.Core;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.TextureRegion;
import mindustry.graphics.Drawf;
import zzw.content.mechanics.torque.blocks.production.MechanicalExtractor;

/** 旋转式抽水机 (PU RotaryWaterExtractor): 复用机械抽取器的扭矩逻辑, 换用原版多层转子绘制。 */
public class RotaryWaterExtractor extends MechanicalExtractor{
    TextureRegion bottom, liquid, rotor, top;

    public RotaryWaterExtractor(String name){
        super(name);
    }

    @Override
    public void load(){
        super.load();
        bottom = Core.atlas.find(name + "-bottom1");
        liquid = Core.atlas.find(name + "-liquid1");
        rotor = Core.atlas.find(name + "-rotor");
        top = Core.atlas.find(name + "-top1");
    }

    public class RotaryBuild extends MechanicalExtractorBuild{
        @Override
        public void draw(){
            Draw.rect(bottom, x, y);
            if(liquid.found()) Drawf.liquid(liquid, x, y, liquids.currentAmount() / liquidCapacity, liquids.current().color);
            Draw.rect(rotor, x, y, torque().getRotation());
            Draw.rect(top, x, y);
            drawTeamTop();
        }
    }
}
