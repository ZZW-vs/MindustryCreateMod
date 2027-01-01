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
    TextureRegion baseRegion, floorRegion, spinnerRegion, topRegion;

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
        float spin;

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
            updatePre();
            gms.updateTile();
            updatePost();
            gms.prevTileRotation(rotation);
        }

        @Override
        public void draw(){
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
