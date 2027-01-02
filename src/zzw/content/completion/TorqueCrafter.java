package zzw.content.completion;

import arc.Core;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.TextureRegion;
import arc.math.Mathf;
import arc.scene.ui.layout.Table;
import arc.util.Time;
import arc.util.io.Reads;
import arc.util.io.Writes;
import mindustry.world.blocks.production.GenericCrafter;
import zzw.content.mechanics.torque.blocks.GraphBlockBase;
import zzw.content.mechanics.torque.graphs.Graphs;
import zzw.content.mechanics.torque.modules.GraphModules;

/** 扭矩驱动的工厂 (PU GenericGraphCrafter / BatchPress / BatchMixer 的移植)。 */
public class TorqueCrafter extends GenericCrafter implements GraphBlockBase{
    protected final Graphs graphs = new Graphs();
    public float spinSpeed = 3f;
    /** 压机: 压头往复冲压; 混合机: 双转子反向旋转, 外框在最上层 */
    public boolean press, mixer;
    TextureRegion base2Region, top2Region, baseRegion, floorRegion, spinnerRegion, topRegion;

    public TorqueCrafter(String name){
        super(name);
        hasPower = false;
        rotate = true;
    }

    @Override
    public void load(){
        super.load();
        baseRegion = Core.atlas.find(name + "-base", Core.atlas.find(name + "-base1", region));
        floorRegion = Core.atlas.find(name + "-floor");
        spinnerRegion = Core.atlas.find(name + "-spinner");
        topRegion = Core.atlas.find(name + "-top", Core.atlas.find(name + "-top1"));
        base2Region = Core.atlas.find(name + "-base2", baseRegion);
        top2Region = Core.atlas.find(name + "-top2", topRegion);
    }

    @Override
    public TextureRegion[] icons(){
        return new TextureRegion[]{region};
    }

    @Override
    public void setStats(){
        super.setStats();
        graphs.setStats(stats);
    }

    @Override
    public void drawPlace(int x, int y, int rotation, boolean valid){
        graphs.drawPlace(x, y, size, rotation, valid);
        super.drawPlace(x, y, rotation, valid);
    }

    @Override
    public Graphs graphs(){
        return graphs;
    }

    public class TorqueCrafterBuild extends GenericCrafterBuild implements GraphBuildBase{
        protected GraphModules gms;
        float spin, stroke;

        @Override
        public void created(){
            gms = new GraphModules(this);
            graphs.injectGraphConnector(gms);
            gms.created();
        }

        @Override
        public void updateTile(){
            efficiency *= Mathf.clamp(gms.efficiency(), 0f, 2f);
            super.updateTile();
            spin += Math.min(efficiency, 2f) * warmup * spinSpeed * Time.delta;
            if(press){
                stroke = (stroke + Math.min(efficiency, 2f) * warmup * Time.delta / 45f) % 1f;
            }
            updatePre();
            gms.updateTile();
            updatePost();
            gms.prevTileRotation(rotation);
        }

        @Override
        public void draw(){
            if(mixer){
                Draw.rect(floorRegion, x, y);
                Draw.rect(spinnerRegion, x, y, spin);
                Draw.rect(topRegion, x, y, -spin * 0.6f);
                Draw.rect(baseRegion, x, y);
                drawTeamTop();
                return;
            }
            if(press){
                boolean odd = (rotation & 1) == 1;
                TextureRegion head = odd ? top2Region : topRegion;
                // 前 75% 缓慢抬起, 后 25% 快速砸下
                float lift = stroke < 0.75f ? arc.math.Interp.pow2Out.apply(stroke / 0.75f)
                    : 1f - arc.math.Interp.pow3In.apply((stroke - 0.75f) / 0.25f);
                Draw.rect(odd ? base2Region : baseRegion, x, y);
                Draw.rect(spinnerRegion, x, y, spin * 3f);
                float w = head.width * head.scl() * (1f + lift * 0.18f);
                Draw.color(0f, 0f, 0f, 0.4f);
                Draw.rect(head, x + lift * 2f, y - lift * 2f, w, w);
                Draw.color();
                Draw.rect(head, x, y + lift * 6f, w, w);
                drawTeamTop();
                return;
            }
            Draw.rect(baseRegion, x, y);
            if(floorRegion.found()) Draw.rect(floorRegion, x, y);
            if(spinnerRegion.found()) Draw.rect(spinnerRegion, x, y, spin);
            if(topRegion.found()) Draw.rect(topRegion, x, y);
            drawTeamTop();
        }

        @Override
        public void onRemoved(){
            gms.updateGraphRemovals();
            super.onRemoved();
        }

        @Override
        public void onProximityUpdate(){
            super.onProximityUpdate();
            gms.onProximityUpdate();
        }

        @Override
        public void display(Table table){
            super.display(table);
            gms.display(table);
        }

        @Override
        public void displayBars(Table table){
            super.displayBars(table);
            gms.displayBars(table);
        }

        @Override
        public void write(Writes write){
            super.write(write);
            gms.write(write);
        }

        @Override
        public void read(Reads read, byte revision){
            super.read(read, revision);
            gms.read(read, revision);
        }

        @Override
        public GraphModules gms(){
            return gms;
        }

        @Override
        public void drawSelect(){
            super.drawSelect();
            gms.drawSelect();
        }
    }
}
