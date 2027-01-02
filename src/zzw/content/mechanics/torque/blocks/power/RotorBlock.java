package zzw.content.mechanics.torque.blocks.power;

import arc.Core;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.TextureRegion;
import arc.math.Mathf;
import arc.scene.ui.layout.Table;
import arc.util.Strings;
import arc.util.io.Reads;
import arc.util.io.Writes;
import mindustry.graphics.Pal;
import mindustry.ui.Bar;
import mindustry.world.blocks.power.PowerGenerator;
import zzw.content.mechanics.torque.blocks.GraphBlockBase;
import zzw.content.mechanics.torque.blocks.GraphBlockBase.GraphBuildBase;
import zzw.content.mechanics.torque.graphs.Graphs;
import zzw.content.mechanics.torque.graph.TorqueGraph;
import zzw.content.mechanics.torque.modules.GraphFluxModule;
import zzw.content.mechanics.torque.modules.GraphModules;
import zzw.content.mechanics.torque.modules.GraphTorqueModule;

/**
 * 电力转子 (PU132 unity.world.blocks.power.RotorBlock 完整移植)
 *
 * <p>磁力系统的做功端: 消费电力启动, 在磁通网络中感应出扭矩
 * (force = 磁通 * 基础扭矩 * (效率-转速比) * delta), 扭矩驱动传动轴;
 * 反过来传动轴转速决定发电效率 (productionEfficiency = 转速比*盈亏平衡)。</p>
 *
 * <p>物理关系:
 * <ul>
 *   <li>topSpeed = baseTopSpeed / (1 + 磁通/fluxEfficiency) —— 磁通越强限速越低</li>
 *   <li>rotNeg = clamp(网络转速/topSpeed, 0, 2/盈亏平衡) —— 转速越接近限速反电动势越强</li>
 *   <li>发电效率 = rotNeg * 盈亏平衡 * rotPowerEfficiency (上限 2)</li>
 * </ul></p>
 */
public class RotorBlock extends PowerGenerator implements GraphBlockBase{
    protected final Graphs graphs = new Graphs();
    protected float baseTopSpeed = 20f, baseTorque = 5f, torqueEfficiency = 1f, fluxEfficiency = 1f, rotPowerEfficiency = 1f;
    /** 大型(3x3)与小型(1x1)两种贴图方案 */
    protected boolean big;

    public final TextureRegion[] topRegions = new TextureRegion[4];
    public TextureRegion overlayRegion, rotorRegion, bottomRegion, topRegion, overRegion, spinRegion;

    public RotorBlock(String name){
        super(name);

        rotate = consumesPower = outputsPower = true;
        configurable = true;
        saveConfig = true;
        copyConfig = true;
        config(Integer.class, (RotorBuild b, Integer v) -> b.mode = Mathf.clamp(v, 0, 2));
    }

    @Override
    public void load(){
        super.load();

        if(big){
            for(int i = 0; i < 4; i++) topRegions[i] = Core.atlas.find(name + "-top" + (i + 1));

            overlayRegion = Core.atlas.find(name + "-overlay");
            rotorRegion = Core.atlas.find(name + "-rotor");
            bottomRegion = Core.atlas.find(name + "-bottom");
        }else{
            topRegion = Core.atlas.find(name + "-top");
            overRegion = Core.atlas.find(name + "-over");
            spinRegion = Core.atlas.find(name + "-spin");
        }
    }

    @Override
    public void setStats(){
        super.setStats();

        graphs.setStats(stats);
        setStatsExt(stats);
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

    public class RotorBuild extends GeneratorBuild implements GraphBlockBase.GraphBuildBase{
        protected GraphModules gms;
        float topSpeed;
        /** 0 = 自动 (电动/发电双向), 1 = 仅电动, 2 = 仅发电 */
        int mode;
        /** 平滑后的感应扭矩系数, 避免扭矩突变导致传动网抖动 */
        float drive;

        /** 无磁场时转子做不了功, 不再空耗电力; 发电模式不取电 */
        @Override
        public boolean shouldConsume(){
            return mode != 2 && flux().getNetwork() != null && flux().getNetwork().flux() > 0.001f && super.shouldConsume();
        }

        @Override
        public Integer config(){
            return mode;
        }

        @Override
        public void buildConfiguration(Table table){
            table.table(mindustry.gen.Tex.pane, t -> {
                t.margin(8f);
                String[] names = {"自动", "电动机", "发电机"};
                String[] tips = {"低于限速时耗电输出扭矩, 超过时发电", "只输出扭矩, 不反向制动", "不耗电, 从传动轴取力发电"};
                for(int i = 0; i < 3; i++){
                    int m = i;
                    t.button(names[i], mindustry.ui.Styles.flatTogglet, () -> configure(m))
                        .size(90f, 38f).pad(2f).checked(b -> mode == m);
                }
                t.row();
                t.label(() -> "[lightgray]" + tips[mode]).colspan(3).padTop(6f);
            });
        }

        @Override
        public byte version(){
            return 2;
        }

        @Override
        public void created(){
            gms = new GraphModules(this);
            graphs.injectGraphConnector(gms);
            gms.created();
        }

        @Override
        public void onRemoved(){
            gms.updateGraphRemovals();
            onDelete();

            super.onRemoved();
            onDeletePost();
        }

        @Override
        public void updateTile(){
            // 适配 v155.4: efficiency 字段化, 在 super 前乘图效率 (同 GraphBuild 方案)
            efficiency *= gms.efficiency();
            if(graphs.useOriginalUpdate()) super.updateTile();

            updatePre();
            gms.updateTile();

            updatePost();
            gms.prevTileRotation(rotation);
        }

        @Override
        public void onProximityUpdate(){
            super.onProximityUpdate();

            gms.onProximityUpdate();
            proxUpdate();
        }

        @Override
        public void display(Table table){
            super.display(table);

            gms.display(table);
            displayExt(table);
        }

        @Override
        public void displayBars(Table table){
            super.displayBars(table);

            gms.displayBars(table);
            displayBarsExt(table);
        }

        @Override
        public void write(Writes write){
            super.write(write);

            gms.write(write);
            writeExt(write);
            write.b(mode);
        }

        @Override
        public void read(Reads read, byte revision){
            byte base = (byte)Math.min(revision, 1);
            super.read(read, base);

            gms.read(read, base);
            readExt(read, base);
            if(revision >= 2) mode = read.b();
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

        @Override
        public void displayBarsExt(Table table){
            GraphTorqueModule<?> tGraph = torque();
            float mTorque = flux().getNetwork().flux() * torqueEfficiency * baseTorque;

            // 适配 v155.4: consumes.getPower().usage → consPower.usage
            float usage = consPower != null ? consPower.usage : 0f;
            table.add(new Bar(
                () -> arc.Core.bundle.format("bar.poweroutput", Strings.fixed((getPowerProduction() - (shouldConsume() ? usage * efficiency : 0f)) * 60f * timeScale, 1)),
                () -> Pal.powerBar,
                () -> productionEfficiency
            )).growX().row();
            table.add(new Bar(
                () -> arc.Core.bundle.get("stat.unity.torque", "Torque") + ": " + Strings.fixed(tGraph.force, 1) + "/" + Strings.fixed(mTorque, 1),
                () -> Pal.darkishGray,
                () -> tGraph.force / Math.max(mTorque, 0.001f)
            )).growX().row();
            table.add(new Bar(
                () -> arc.Core.bundle.get("stat.unity.maxspeed", "Max Speed") + ":" + Strings.fixed(topSpeed / 6f, 1) + "r/s",
                () -> Pal.darkishGray,
                () -> topSpeed / baseTopSpeed
            )).growX().row();
        }

        @Override
        public void updatePre(){
            float flux = flux().getNetwork().flux();
            topSpeed = baseTopSpeed / (1f + flux / fluxEfficiency);
            float usage = consPower != null ? consPower.usage : 0f;
            float breakEven = usage / powerProduction;

            GraphTorqueModule<?> tGraph = torque();
            TorqueGraph<?> net = tGraph.getNetwork();
            float netVel = net != null ? net.lastVelocity : 0f;
            float rotNeg = Mathf.clamp(netVel / topSpeed, 0f, 2f / Math.max(breakEven, 0.0001f));

            // supply: 电网给转子的"驱动力"; 发电模式恒为 0, 传动轴纯做功
            float supply = mode == 2 || !shouldConsume() ? 0f : efficiency;
            float out = mode == 1 ? Math.min(rotNeg, supply) : rotNeg;
            productionEfficiency = flux > 0.001f ? Mathf.clamp(out * breakEven, 0f, 2f) * rotPowerEfficiency : 0f;

            // 感应扭矩: 磁通 * 基础扭矩 * (驱动 - 转速比) * delta (PU132 原版公式)
            float want = supply - rotNeg;
            if(mode == 1) want = Math.max(want, 0f);
            drive = Mathf.lerpDelta(drive, want, 0.15f);
            tGraph.force = flux * baseTorque * drive * delta();
        }

        @Override
        public void draw(){
            float fixedRot = (rotdeg() + 90f) % 180f - 90f;
            GraphTorqueModule<?> tGraph = torque();
            float graphRot = tGraph.getRotation();
            float shaftRot = (rotation + 1) % 4 >= 2 ? 360f - graphRot : graphRot;

            if(big){
                Draw.rect(bottomRegion, x, y, fixedRot);

                zzw.content.mechanics.torque.UnityDrawf.drawRotRect(rotorRegion, x, y, 24f, 15f, 24f, rotdeg(), shaftRot, shaftRot + 90f);
                zzw.content.mechanics.torque.UnityDrawf.drawRotRect(rotorRegion, x, y, 24f, 15f, 24f, rotdeg(), shaftRot + 120f, shaftRot + 210f);
                zzw.content.mechanics.torque.UnityDrawf.drawRotRect(rotorRegion, x, y, 24f, 15f, 24f, rotdeg(), shaftRot + 240f, shaftRot + 330f);

                Draw.rect(overlayRegion, x, y, fixedRot);
                Draw.rect(topRegions[rotation], x, y);
            }else{
                zzw.content.mechanics.torque.UnityDrawf.drawRotRect(spinRegion, x, y, 8f, 3.5f, 8f, rotdeg(), shaftRot, shaftRot + 180f);
                zzw.content.mechanics.torque.UnityDrawf.drawRotRect(spinRegion, x, y, 8f, 3.5f, 8f, rotdeg(), shaftRot + 180f, shaftRot + 360f);

                Draw.rect(overRegion, x, y, fixedRot);
                Draw.rect(topRegion, x, y, fixedRot);
            }

            drawTeamTop();
        }

        protected GraphFluxModule flux(){
            return gms().flux();
        }
    }
}