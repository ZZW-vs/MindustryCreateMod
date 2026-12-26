package zzw.content.units.modular;

import arc.*;
import arc.graphics.*;
import arc.graphics.g2d.*;
import arc.math.*;
import arc.util.io.*;
import mindustry.*;
import mindustry.gen.*;
import mindustry.graphics.*;
import mindustry.type.*;
import zzw.content.mechanics.torque.blocks.GraphBlock;
import zzw.content.units.modular.ModularUnitAssembler.*;

import static zzw.content.units.modular.ModularFx.weldspark;

public class UnitAssemblerArm extends GraphBlock{
    public float armfoldsize = 8;
    public float constructSpeed = 1.0f;
    TextureRegion[] arm = new TextureRegion[3];
    TextureRegion[] base = new TextureRegion[4];
    TextureRegion spinner;

    public UnitAssemblerArm(String name){
        super(name);
        acceptsItems = true;
        hasItems = true;
        sync = true;
    }

    TextureRegion loadTex(String name){
        return Core.atlas.find(this.name + "-" + name);
    }

    @Override
    public void load(){
        super.load();
        arm[0] = loadTex("end");
        arm[1] = loadTex("mid");
        arm[2] = loadTex("end");
        for(int i = 0; i < 4; i++){
            base[i] = loadTex("base" + (i + 1));
        }
        spinner = loadTex("spinner");
    }

    public class UnitAssemblerArmBuild extends GraphBlock.GraphBuild{
        public ModuleConstructing currentJob;
        public ModularUnitAssemblerBuild attached = null;
        /** 领任务时的机库蓝图版本, 机库换蓝图后旧任务作废. */
        public int jobVersion = -1;
        ZipperArm arm;
        public float buildProgress = 0;

        @Override
        public void created(){
            super.created();
            arm = new ZipperArm(0, 0, armfoldsize, armfoldsize, armfoldsize * 4, 2);
        }

        @Override
        public void placed(){
            super.placed();
            tryConnect();
        }

        float torqueEfficiency(){
            return gms() == null ? 0f : gms().efficiency();
        }

        @Override
        public boolean acceptItem(Building source, Item item){
            if(attached == null){
                return false;
            }
            var itemreq = attached.blueprint.itemRequirements();
            for(var itemstack : itemreq){
                if(itemstack.item == item){
                    return items.get(item) < itemCapacity;
                }
            }
            return false;
        }

        @Override
        public void updateTile(){
            super.updateTile();
            //机库换了蓝图后手里的任务已作废, 及时放掉, 不然会往新蓝图上错记已建格子
            if(currentJob != null && (attached == null || jobVersion != attached.blueprintVersion)){
                currentJob.takenby = -1;
                currentJob = null;
                buildProgress = 0;
            }
            //存档读档后 attached 是空的, 而 onProximityUpdate 不一定触发, 这里定期兜底重连
            if(attached == null && timer(0, 20f)){
                tryConnect();
            }
            if(!enabled){
                buildProgress = 0;
                if(currentJob != null){
                    currentJob.takenby = -1;
                    currentJob = null;
                }
                return;
            }
            Item usedItem = null;
            if(attached != null){
                if(currentJob == null){
                    items.each((item, am) -> {
                        if(currentJob != null){
                            return;
                        }
                        currentJob = attached.getJob(this, item);
                        if(currentJob != null){
                            jobVersion = attached.blueprintVersion;
                        }
                    });
                }else{
                    buildProgress += edelta() * constructSpeed * torqueEfficiency();
                    boolean found = false;

                    for(var is : currentJob.remaining){
                        if(items.has(is.item) && is.amount > 0){
                            found = true;
                            if(buildProgress < is.item.cost){
                                continue;
                            }
                            if(attached.constructModule(currentJob, is.item)){
                                items.remove(is.item, 1);
                                buildProgress -= is.item.cost;
                                usedItem = is.item;
                                break;
                            }
                        }
                    }
                    if(currentJob != null && !Vars.net.client() && currentJob.isComplete()){
                        TankModuleBuiltCallPacket.moduleComplete(attached, this, currentJob);
                        currentJob.takenby = -1;
                        currentJob = null;
                        buildProgress = 0;
                    }else if(!found && currentJob != null){
                        currentJob.takenby = -1;
                        currentJob = null;
                        buildProgress = 0;
                    }
                }
            }
            if(!Vars.net.server()){
                if(currentJob != null){
                    var r = attached.modulePos(currentJob.x + currentJob.type.w * 0.5f, currentJob.y + currentJob.type.h * 0.5f);
                    arm.end.lerp(r.x - x, r.y - y, 0.1f);
                    if(usedItem != null){
                        weldspark.at(r.x, r.y, currentJob.x * 69, usedItem.color);
                    }
                }else{
                    arm.end.lerp(0.1f, 0.1f, 0.1f);
                }
                arm.update();
            }
        }

        @Override
        public void onDestroyed(){
            super.onDestroyed();
            if(currentJob != null){
                currentJob.takenby = -1;
                currentJob = null;
                buildProgress = 0;
            }
        }

        @Override
        public void draw(){
            Draw.rect(base[rotation], x, y);
            Drawf.spinSprite(spinner, x, y, Mathf.radiansToDegrees * Mathf.atan2(arm.jointPositions[0].x - arm.start.x, arm.jointPositions[0].y - arm.start.y));
            Draw.z(Layer.power - 5);
            arm.draw((vec1, vec2, i) -> {
                var reg = UnitAssemblerArm.this.arm[i];
                Lines.stroke(reg.height * 0.25f, Pal.shadow);
                Lines.line(reg, x + vec1.x - i * 2, y + vec1.y - i * 2, x + vec2.x - i * 2 - 2, y + vec2.y - i * 2 - 2, i == 1);
            });
            Draw.color();
            arm.draw((vec1, vec2, integer) -> {
                var reg = UnitAssemblerArm.this.arm[integer];
                Lines.stroke(reg.height * 0.25f);
                Lines.line(reg, x + vec1.x, y + vec1.y, x + vec2.x, y + vec2.y, integer == 1);
            });
            drawTeamTop();
        }

        @Override
        public void onProximityUpdate(){
            super.onProximityUpdate();
            tryConnect();
        }

        public void tryConnect(){
            // 自动分配: 优先挂到机械臂正前方的机库, 没有才退回到四邻里最近的机库,
            // 这样既不用手动连线/正对机库, 又不会在两台机库挨着时抢错目标。
            ModularUnitAssemblerBuild best = null;
            var fb = front();
            if(fb instanceof ModularUnitAssemblerBuild fwb && !fwb.isSandbox()){
                best = fwb;
            }else{
                float bestDst = Float.MAX_VALUE;
                for(int i = 0; i < 4; i++){
                    var t = tile.nearby(i);
                    if(t == null || !(t.build instanceof ModularUnitAssemblerBuild ab) || ab.isSandbox()){
                        continue;
                    }
                    //已配置蓝图(有 construct)的机库优先, 避免挂到旁边没设蓝图的机库上白转
                    float dst = Mathf.dst2(x, y, ab.x, ab.y) + (ab.construct == null ? 1e9f : 0f);
                    if(dst < bestDst){
                        bestDst = dst;
                        best = ab;
                    }
                }
            }
            if(best != attached){
                if(currentJob != null){
                    //换机库或断开时把工位还回去, 否则这个模块会一直被别人占着
                    currentJob.takenby = -1;
                    currentJob = null;
                    buildProgress = 0;
                }
                attached = best;
            }
        }

        @Override
        public void write(Writes write){
            super.write(write);
            write.f(buildProgress);
        }

        @Override
        public void read(Reads read, byte revision){
            super.read(read, revision);
            buildProgress = read.f();
        }
    }
}
