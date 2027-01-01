package zzw.content.completion;

import arc.graphics.g2d.TextureRegion;
import arc.math.Mathf;
import arc.scene.ui.layout.Table;
import arc.util.io.Reads;
import arc.util.io.Writes;
import mindustry.world.blocks.production.BeamDrill;
import zzw.content.mechanics.torque.blocks.GraphBlockBase;
import zzw.content.mechanics.torque.graphs.Graphs;
import zzw.content.mechanics.torque.modules.GraphModules;

/** 扭矩驱动的壁钻 (PU SmallWallDrill 的移植): 贴墙开采, 采速随扭矩效率变化。 */
public class TorqueWallDrill extends BeamDrill implements GraphBlockBase{
    protected final Graphs graphs = new Graphs();
    public TorqueWallDrill(String name){
        super(name);
        hasPower = false;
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

    public class TorqueWallDrillBuild extends BeamDrillBuild implements GraphBuildBase{
        protected GraphModules gms;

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
            updatePre();
            gms.updateTile();
            updatePost();
            gms.prevTileRotation(rotation);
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
