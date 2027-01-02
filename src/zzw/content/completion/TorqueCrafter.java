package zzw.content.completion;

import arc.Core;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.TextureRegion;
import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.scene.ui.layout.Table;
import arc.util.Time;
import arc.util.io.Reads;
import arc.util.io.Writes;
import mindustry.Vars;
import mindustry.graphics.Layer;
import mindustry.world.blocks.production.GenericCrafter;
import zzw.content.mechanics.torque.UnityDrawf;
import zzw.content.mechanics.torque.blocks.GraphBlockBase;
import zzw.content.mechanics.torque.graphs.Graphs;
import zzw.content.mechanics.torque.modules.GraphModules;

/** 扭矩驱动的工厂 (PU GenericGraphCrafter / BatchPress / BatchMixer 的移植)。 */
public class TorqueCrafter extends GenericCrafter implements GraphBlockBase{
    protected final Graphs graphs = new Graphs();
    public float spinSpeed = 3f;
    /** 压机: 盖板掀盖冲压; 混合机: 双转子反向旋转, 外框在最上层 */
    public boolean press, mixer;
    /** 压机: 待压物料在底座上的摆放槽位 (PU BatchPress.itemPlace), 相对方块中心 */
    public Vec2[] itemPlace;
    TextureRegion base2Region, top2Region, baseRegion, floorRegion, spinnerRegion, topRegion, topsideRegion;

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
        topsideRegion = Core.atlas.find(name + "-top-side");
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
        float spin, lidopened;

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
                // PU 同款: 吃不到原料 (待机) 时开盖, 一旦能开工就合盖; 0.1 为逐帧插值系数
                lidopened += ((canConsume() ? 0f : 1f) - lidopened) * 0.1f;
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
                drawPress();
                return;
            }
            Draw.rect(baseRegion, x, y);
            if(floorRegion.found()) Draw.rect(floorRegion, x, y);
            if(spinnerRegion.found()) Draw.rect(spinnerRegion, x, y, spin);
            if(topRegion.found()) Draw.rect(topRegion, x, y);
            drawTeamTop();
        }

        /**
         * 压机绘制 (PU_V8 BatchPress.BatchPressBuild.draw 逐行移植)。
         * <p>层次: 底座 -> 物料 -> 掀起的盖板(含侧厚) -> 盖面压痕 -> 压头 -> 队伍色顶。</p>
         * <p>动画参数全部由 progress / lidopened 驱动, 没有额外的自转累加器:</p>
         * <ul>
         *   <li>progress 0→0.90: 压头旋转 spinprog 0→1.02, 即约 1.04 圈;</li>
         *   <li>progress 0.90→1: spinprog 回落到 1.0, 同时 0.05 进度内抖动衰减 (冲压命中);</li>
         *   <li>lidopened 0=盖平, 1=竖起到左侧合页 (侧厚条此时才可见)。</li>
         * </ul>
         */
        void drawPress(){
            boolean odd = (rotation & 1) == 1;
            Draw.rect(odd ? base2Region : baseRegion, x, y);

            // 底座上堆着的待压物料: 按 itemPlace 槽位依次摆放, 超出的不画 (PU 同)
            if(itemPlace != null){
                int[] index = {0};
                items.each((item, amount) -> {
                    for(int i = 0; i < amount && index[0] < itemPlace.length; i++){
                        Vec2 loc = itemPlace[index[0]++];
                        Draw.rect(item.fullIcon, x + loc.x, y + loc.y, Vars.itemSize, Vars.itemSize);
                    }
                });
            }

            float hittime = 0.90f;
            float spinprog = Mathf.map(progress, 0f, hittime, 0f, 1.02f);
            float shake = 0f;
            if(progress > hittime){
                spinprog = Mathf.map(progress, hittime, 1f, 1.02f, 1f);
                shake = Mathf.clamp(0.05f - (progress - hittime)) * 20f;
            }
            float spinnerrot = Mathf.sqr(spinprog) * 360f;

            Draw.z(Layer.blockOver);
            // 盖板: 绕 x-9 的合页掀起, 2 为离地高度 (倾斜后投影成横向位移)
            UnityDrawf.drawRectOrtho(odd ? top2Region : topRegion,
                x - 9f + Mathf.range(shake), y + Mathf.range(shake),
                9f, 0f, 2f, 18f, 18f, 90f * lidopened, 0f);
            // 盖板侧厚 (带把手): 与盖板同轴再转 90°, 盖平时侧立成一条线, 掀开时才是可见的厚度面
            UnityDrawf.drawRectOrtho(topsideRegion, x - 9f, y,
                -1f, 0f, 18f, 2f, 18f, 90f * lidopened - 90f, 0f);
            // 合盖时叠一层随进度加深的暗色压痕
            if(lidopened < 0.01f){
                Draw.color(Color.black, Mathf.clamp(progress * 0.6f, 0f, 0.22f));
                Draw.rect(spinnerRegion, x - (4f - spinprog * 3f), y - (4f - spinprog * 3f), spinnerrot);
                Draw.color();
            }
            // 压头: 贴在盖板内侧随盖板一起翻转, 自身再绕法线自转
            UnityDrawf.drawRectOrtho(spinnerRegion, x - 9f, y,
                9f, 0f, 2f, 18f, 18f, 90f * lidopened, 0f, -spinnerrot);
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
