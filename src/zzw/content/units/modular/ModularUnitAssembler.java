package zzw.content.units.modular;

import arc.*;
import arc.graphics.g2d.*;
import arc.math.geom.*;
import arc.scene.ui.layout.*;
import arc.struct.*;
import arc.util.*;
import arc.util.io.*;
import mindustry.*;
import mindustry.Vars;
import mindustry.game.EventType.*;
import mindustry.gen.*;
import mindustry.graphics.*;
import mindustry.type.*;
import mindustry.ui.*;
import mindustry.world.blocks.payloads.*;
import zzw.content.units.modular.PanelDoodadType.PanelDoodad;

import java.util.Arrays;

import static mindustry.Vars.content;
import static zzw.content.units.modular.ModularPartType.*;

public class ModularUnitAssembler extends PayloadBlock{
    public int unitModuleWidth = 255;
    public int unitModuleHeight = 255;
    public boolean sandbox = false;
    public NinePatch chasis;
    /** 4x4 以上的尺寸没有原版 block-N-out 贴图, outRegion 会退化成 error 占位图, 这里记下能否绘制。 */
    boolean hasOutRegion;
    /** 蓝图每格在方块内的像素尺寸, 由框架内可绘区域与网格行列数反算, load 时确定。 */
    public float cellSize = partSize;
    /** 位置缩放 (cellSize / partSize), 让方格间距与每格像素一致。 */
    public float renderScale = 1f;

    public ModularUnitAssembler(String name){
        super(name);
        solid = false;
        configurable = true;
        config(byte[].class, (ModularUnitAssemblerBuild build, byte[] data) -> {
            //编辑器每次关闭都会回传一次蓝图, 内容没变时直接忽略, 否则一开一关就白清一遍建造进度
            if(Arrays.equals(data, build.blueprint.exportFull())){
                return;
            }
            build.blueprint.paste(data);
            build.doodads.clear();
            build.built.clear();
            //换蓝图后旧的工位任务全部作废, 版本号自增让挂着的机械臂自行放掉手里的活
            build.blueprintVersion++;
            build.construct = build.blueprint.createConstruct(true);
            for(ModuleConstructing c : build.currentlyConstructing){
                c.complete();
            }
            build.currentlyConstructing.clear();
        });
        config(Boolean.class, (ModularUnitAssemblerBuild build, Boolean data) -> {
            if(data){
                build.spawnUnit();
            }
        });
        clipSize = Math.max(unitModuleWidth, unitModuleHeight) * partSize;
        outputsPayload = !sandbox;
    }

    @Override
    public void load(){
        super.load();
        chasis = new NinePatch(Core.atlas.find("create-chasis-panel"), 6, 6, 6, 6);
        chasis.scale(0.25f, 0.25f);
        hasOutRegion = outRegion != null && outRegion.found();
        if(!hasOutRegion){
            // 原版只有 factory-out-1..3, 大尺寸会退化成 error 占位图; 这里改回 3x3 的原版出口贴图,
            // 绘制时按方块占地等比拉伸, 于是每一级机库都有真正的开口, 而不是 error 图。
            outRegion = Core.atlas.find("factory-out-3");
            hasOutRegion = outRegion != null && outRegion.found();
        }
        // 框架两侧各留约 20% 内边距, 取占地 60% 作为内部可绘区域, 再按网格行列数反算每格像素:
        // 这样任何一级机库、任何网格尺寸都不会画出边框, 也不用依赖固定倍数。
        float inner = size * Vars.tilesize * 0.6f;
        int gw = Math.max(1, unitModuleWidth), gh = Math.max(1, unitModuleHeight);
        cellSize = Math.min(inner / gw, inner / gh);
        renderScale = cellSize / partSize;
    }

    public static class ModuleConstructing{
        public short x, y;
        public ItemStack[] remaining;
        public ModularPartType type;
        boolean modulePlaced = false;
        public int takenby = -1;

        ModuleConstructing(ModularPart mp){
            this.x = (short)mp.getX();
            this.y = (short)mp.getY();
            remaining = new ItemStack[mp.type.cost.length];
            for(int i = 0; i < remaining.length; i++){
                remaining[i] = new ItemStack(mp.type.cost[i].item, mp.type.cost[i].amount);
            }
            type = mp.type;
            modulePlaced = mp.type.moduleCost == null;
        }

        public void write(Writes write){
            write.s(x);
            write.s(y);
            write.s(type.id);
            write.s(remaining.length);

            for(int i = 0; i < remaining.length; i++){
                write.s(remaining[i].item.id);
                write.i(remaining[i].amount);
            }
            write.bool(modulePlaced);
            write.i(takenby);
        }

        public ModuleConstructing(Reads read, byte revision){
            x = read.s();
            y = read.s();
            type = ModularPartType.getPartFromId(read.s());
            remaining = new ItemStack[read.s()];
            for(int i = 0; i < remaining.length; i++){
                remaining[i] = new ItemStack(content.item(read.s()), read.i());
            }
            modulePlaced = read.bool();
            takenby = read.i();
        }

        public int total(){
            int t = 0;
            for(int i = 0; i < remaining.length; i++){
                t += remaining[i].amount;
            }
            return t;
        }

        public boolean submitItem(Item s){
            for(int i = 0; i < remaining.length; i++){
                if(s == remaining[i].item && remaining[i].amount > 0){
                    remaining[i].amount--;
                    if(remaining[i].amount == 0 && total() == 0){
                        remaining = new ItemStack[0];
                    }
                    return true;
                }
            }
            return false;
        }

        public Item any(){
            for(int i = 0; i < remaining.length; i++){
                if(remaining[i].amount > 0){
                    return remaining[i].item;
                }
            }
            return null;
        }

        public boolean isComplete(){
            return remaining.length == 0;
        }

        public void complete(){
            remaining = new ItemStack[0];
        }
    }

    public class ModularUnitAssemblerBuild extends PayloadBlockBuild<UnitPayload>{
        public ModularConstructBuilder blueprint;
        public Seq<ModuleConstructing> currentlyConstructing;
        public Seq<PanelDoodad> doodads;
        IntSet built = new IntSet();
        public ModularConstruct construct;
        /** 每次换蓝图自增, 机械臂据此识别手里的任务是否已随旧蓝图作废. */
        public int blueprintVersion = 0;

        public ModularUnitAssemblerBuild(){
            blueprint = new ModularConstructBuilder(unitModuleWidth, unitModuleHeight);
            currentlyConstructing = new Seq<>();
            doodads = new Seq<>();
        }

        @Override
        public void buildConfiguration(Table table){
            var configureButtonCell = table.button(Tex.whiteui, Styles.cleari, 50,
            (() -> {
                Z_ModularUnits.partsEditor().show(blueprint.exportFull(),
                (data) -> {
                    this.configure(data);
                },
                PartsEditorDialog.unitInfoViewer,
                part -> part.visible && part.w <= unitModuleWidth && part.h <= unitModuleHeight);
            }));
            configureButtonCell.size(50);
            configureButtonCell.get().getStyle().imageUp = Icon.pencil;

            if(sandbox){
                var spawnUnitButtonCell = table.button(Tex.whiteui, Styles.cleari, 50,
                (() -> {
                    configure(true);
                })).size(50);
                spawnUnitButtonCell.get().getStyle().imageUp = Icon.add;
            }

            if(this.block.hasItems){
                Vars.control.input.inv.showFor(this);
            }
        }

        void rebuildItemCost(Table req){
            req.clear();
            req.top().left();
            int i = 0;
            for(ItemStack stack : blueprint.itemRequirements()){
                req.add(new ItemDisplay(stack.item, stack.amount, false)).padRight(5);
                i++;
                if(i % 6 == 0){
                    req.row();
                }
            }
        }

        @Override
        public void displayBars(Table table){
            super.displayBars(table);
            ModularConstruct[] curcon = {construct};
            table.table(t -> {
                t.update(() -> {
                    if(curcon[0] != construct){
                        rebuildItemCost(t);
                        curcon[0] = construct;
                    }
                });
                rebuildItemCost(t);
            }).minHeight(35 * (1 + blueprint.itemRequirements().toArray().length / 6)).growY().top();
        }

        public void spawnUnit(){
            if(Vars.net.client()){
                return;
            }
            Unit t = ((ModularUnitType)Z_ModularUnits.modularUnitSmall).spawn(team, x, y, blueprint.createConstruct(true));
            t.rotation = rotdeg();
            Events.fire(new UnitCreateEvent(t, this));
        }

        public void createUnit(){
            //客户端只做本地预测, 真正的 payload 由服务器同步下发, 不然会造出两份
            if(Vars.net.client()){
                return;
            }
            Unit t = Z_ModularUnits.modularUnitSmall.create(team);
            ModularConstruct.cache.put(t, blueprint.createConstruct(true));
            ((ModularUnitc)t).constructdata(ModularConstruct.cache.get(t).compressedData);
            payload = new UnitPayload(t);
            payVector.setZero();
            Events.fire(new UnitCreateEvent(payload.unit, this));
        }

        public ModuleConstructing currentMod = null;

        @Override
        public void updateTile(){
            super.updateTile();
            if(blueprint.rootIndex != -1 && !sandbox){
                if(doodads.isEmpty() && !Vars.headless){
                    UnitDoodadGenerator.initDoodads(blueprint.parts.length, doodads, construct);
                }
                if(construct == null){
                    construct = blueprint.createConstruct(true);
                }
                if(built.size >= construct.partlist.size && payload == null){
                    createUnit();
                    built.clear();
                    currentlyConstructing.clear();
                }
                for(int i = 0; i < currentlyConstructing.size; i++){
                    var task = currentlyConstructing.get(i);
                    var claimer = task.takenby == -1 ? null : Vars.world.tile(task.takenby).build;
                    if(task.takenby != -1 && claimer == null){
                        task.takenby = -1;
                        currentlyConstructing.remove(i);
                        i--;
                    }else if(claimer instanceof UnitAssemblerArm.UnitAssemblerArmBuild arm && arm.attached != this){
                        //认领它的机械臂已经改挂别的机库或断开了, 放出工位, 否则这条任务永远没人做
                        task.takenby = -1;
                    }
                }
            }
            moveOutPayload();
        }

        public ModuleConstructing getJob(Building b, Item e){
            if(construct == null || payload != null){
                return null;
            }
            if(e == null){
                for(var c : currentlyConstructing){
                    if(c.takenby == b.pos()){
                        return c;
                    }
                    if(c.takenby == -1){
                        c.takenby = b.pos();
                        return c;
                    }
                }
                for(var part : construct.partlist){
                    if(!built.contains(Point2.pack(part.getX(), part.getY()))){
                        var con = new ModuleConstructing(part);
                        con.takenby = b.pos();
                        currentlyConstructing.add(con);
                        return con;
                    }
                }
            }else{
                for(var c : currentlyConstructing){
                    if(c.takenby == b.pos()){
                        return c;
                    }
                    if(c.takenby == -1){
                        for(var istack : c.remaining){
                            if(istack.item.equals(e) && istack.amount > 0){
                                c.takenby = b.pos();
                                return c;
                            }
                        }
                    }
                }
                for(var part : construct.partlist){
                    if(!built.contains(Point2.pack(part.getX(), part.getY()))
                    && currentlyConstructing.find(bpart -> bpart.x == part.getX() && bpart.y == part.getY()) == null){
                        boolean hasItem = false;
                        for(var istack : part.type.cost){
                            if(istack.item.equals(e)){
                                hasItem = true;
                                break;
                            }
                        }
                        if(hasItem){
                            var con = new ModuleConstructing(part);
                            con.takenby = b.pos();
                            currentlyConstructing.add(con);
                            return con;
                        }
                    }
                }
            }
            return null;
        }

        public void finishModule(Point2 module){
            //换蓝图后旧位置可能越界或已经没有零件, 直接忽略, 防止把没造的格子误标成已建
            if(construct == null || module.x < 0 || module.y < 0
            || module.x >= construct.parts.length || module.y >= construct.parts[0].length
            || construct.parts[module.x][module.y] == null){
                return;
            }
            if(!built.contains(Point2.pack(module.x, module.y))){
                built.add(Point2.pack(module.x, module.y));
            }
            for(var c : currentlyConstructing){
                if(c.x == module.x && c.y == module.y){
                    c.complete();
                }
            }
        }

        public boolean constructModule(ModuleConstructing module, Item item){
            //蓝图更换后旧任务已从列表移除, 机械臂手里可能还捏着引用, 不许再给它计入 built
            if(!currentlyConstructing.contains(module)){
                return false;
            }
            boolean b = module.submitItem(item);
            if(module.total() == 0){
                currentlyConstructing.remove(module);
                built.add(Point2.pack(module.x, module.y));
            }
            return b;
        }

        @Override
        public void draw(){
            Draw.rect(region, x, y);
            if(!sandbox && hasOutRegion){
                //按占地等比放大出口贴图, 四向变体由 rotdeg() 旋转得到, 与方块朝向一致
                Draw.rect(outRegion, x, y, size * Vars.tilesize, size * Vars.tilesize, rotdeg());
            }
            drawTeamTop();
            DrawTransform dt = new DrawTransform();
            dt.setTranslate(x, y);
            dt.setRotation(rotdeg());
            dt.setScale(renderScale);
            //DrawTransform 的位置已按 renderScale 缩放, 贴图尺寸必须同倍缩放(内部再乘 Draw.scl 把
            //16 像素/格的原始贴图折算成 world 单位); 原先写成 cellSize/16f 会让 0.25 被乘两次, 零件只有 1/4 大
            dt.texScale = renderScale;
            if(construct != null && !sandbox && payload == null){
                for(var part : construct.partlist){
                    if(built.contains(Point2.pack(part.getX(), part.getY()))){
                        part.type.draw(dt, part, null);
                    }else{
                        float dx = x + (part.ax - 0.5f) * cellSize;
                        float dy = y + (part.ay - 0.5f) * cellSize;
                        chasis.draw(dx, dy, x - dx, y - dy, part.type.w * cellSize, part.type.h * cellSize, 1, 1, rotdeg() - 90);
                    }
                }
            }
            Draw.z(Layer.blockOver);
            payRotation = rotdeg();
            drawPayload();
        }

        public Vec2 modulePos(float x, float y){
            if(construct == null){
                return new Vec2(x, y);
            }
            var v = new Vec2((x - construct.parts.length * 0.5f) * cellSize, (y - construct.parts[0].length * 0.5f) * cellSize);
            v.rotate(90 * (rotation - 1));
            return v.add(this.x, this.y);
        }

        @Override
        public byte[] config(){
            return blueprint.exportFull();
        }

        @Override
        public void configured(Unit builder, Object value){
            super.configured(builder, value);
        }

        @Override
        public void write(Writes write){
            super.write(write);
            var data = blueprint.exportFull();
            write.i(data.length);
            write.b(data);
            write.i(built.size);
            built.each(write::i);
            write.i(currentlyConstructing.size);
            for(int i = 0; i < currentlyConstructing.size; i++){
                currentlyConstructing.get(i).write(write);
            }
        }

        @Override
        public void read(Reads read, byte revision){
            super.read(read, revision);
            byte[] data = new byte[read.i()];
            read.b(data);
            blueprint.paste(data);
            int builtlen = read.i();
            for(int i = 0; i < builtlen; i++){
                built.add(read.i());
            }
            int clen = read.i();
            for(int i = 0; i < clen; i++){
                currentlyConstructing.add(new ModuleConstructing(read, revision));
            }
        }

        public boolean isSandbox(){
            return sandbox;
        }
    }
}
