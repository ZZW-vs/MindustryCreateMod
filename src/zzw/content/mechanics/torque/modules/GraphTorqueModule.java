package zzw.content.mechanics.torque.modules;

import arc.graphics.*;
import arc.scene.ui.layout.*;
import arc.struct.*;
import arc.util.*;
import arc.util.io.*;
import mindustry.gen.*;
import mindustry.graphics.*;
import mindustry.world.meta.*;
import zzw.content.mechanics.torque.graph.*;
import zzw.content.mechanics.torque.graphs.*;
import zzw.content.mechanics.torque.meta.*;

//_RotPowerPropsCommon
public class GraphTorqueModule<T extends GraphTorque> extends GraphModule<T, GraphTorqueModule<T>, TorqueGraph<T>>{
    static final Color[] pals = new Color[]{Pal.accent, Pal.redSpark, Pal.plasticSmoke, Pal.lancerLaser};
    /** 面板转速的采样间隔 (秒) */
    public static final float displaySampleInterval = 0.25f;
    public float force, inertia;
    final IntFloatMap rots = new IntFloatMap(4);//propsList
    float friction;
    /** 面板显示用的转速 (内部速度单位, 面板 rps = 该值 / 6), 按固定间隔采样取均值, 不参与实际转速计算 */
    float shownVelocity;
    float sampleTimer, sampleSum;
    int sampleFrames;

    @Override
    void applySaveState(TorqueGraph<T> graph, int index){
        graph.lastVelocity = Math.max(graph.lastVelocity, ((Float[])saveCache.get(index))[0]);
    }

    @Override
    void updateExtension(){}

    @Override
    void updateProps(TorqueGraph<T> graph, int index){
        float rot = rots.get(index, 0f);
        rot += graph.lastVelocity;
        rot %= (360f * 24f);
        // 防呆: 累计转角一旦被 NaN 污染就再也回不来, 这里兜底为 0
        if(!Float.isFinite(rot)) rot = 0f;
        rots.put(index, rot);

        // 面板读数: 每帧刷新会让数字乱跳 (转速本身在目标附近抖动), 这里按固定间隔采样取窗口均值,
        // 使信息面板显示稳定可读; 只影响显示, 不改变 graph.lastVelocity 与任何实际转速逻辑
        if(!multi && index == 0){
            sampleTimer += Time.delta;
            sampleSum += graph.lastVelocity;
            sampleFrames++;
            if(sampleTimer >= displaySampleInterval && sampleFrames > 0){
                shownVelocity = sampleSum / sampleFrames;
                sampleTimer = 0f;
                sampleSum = 0f;
                sampleFrames = 0;
            }
        }
    }

    @Override
    void proximityUpdateCustom(){}

    @Override
    void display(Table table){
        TorqueGraph<T> net = networks.get(0);
        if(multi || net == null) return;
        String ps = " " + StatUnit.perSecond.localized();
        table.row();
        table.table(sub -> {
            sub.clearChildren();
            sub.left();
            sub.label(() -> Strings.fixed(shownVelocity / 6f, 2) + "r" + ps).color(Color.lightGray);
        }).left();
    }

    /** 面板稳定显示用的转速 (内部速度单位, rps = 该值 / 6); 供具体方块展示"实际转速" */
    public float displayVelocity(){
        return shownVelocity;
    }

    @Override
    void initStats(){
        friction = graph.baseFriction;
        setInertia(graph.baseInertia);
    }

    @Override
    void displayBars(Table table){}

    @Override
    void drawSelect(){
        for(var graph : networks){
            graph.value.connected.each(module -> Drawf.selected(module.parent.build.<Building>self(), pals[graph.key]));
        }
    }

    @Override
    TorqueGraph<T> newNetwork(){
        return new TorqueGraph<>();
    }

    @Override
    void writeGlobal(Writes write){
        write.f(force);
        write.f(inertia);
        write.f(friction);
    }

    @Override
    void readGlobal(Reads read, byte revision){
        force = read.f();
        inertia = read.f();
        friction = read.f();
    }

    @Override
    void writeLocal(Writes write, TorqueGraph<T> graph){
        write.f(graph.lastVelocity);
    }

    @Override
    Float[] readLocal(Reads read, byte revision){
        return new Float[]{read.f()};
    }

    @Override
    public GraphTorqueModule<T> graph(GraphTorque graph){
        this.graph = (T)graph;
        if(graph.isMultiConnector) multi = true;
        return this;
    }

    @Override
    public GraphType type(){
        return GraphType.torque;
    }

    //torque
    public void setInertia(float iner){
        float diff = iner - inertia;
        if(diff != 0f){
            if(multi){
                for(var i : networks.values()) i.injectInertia(diff);
            }else networks.get(0).injectInertia(diff);
        }
        inertia = iner;
    }

    public float getRotation(){
        return rots.get(0, 0f);
    }

    public float getRotationOf(int index){
        return rots.get(index, 0f);
    }

    public float friction(){
        return friction;
    }

    public void setMotorForceMult(float a){}

    /**
     * 网络转速上限 (内部单位, 与 {@code lastVelocity} 同量纲); {@code < 0} 表示不限制。
     * <p>由 {@link TorqueGraph#updateDirect()} 汇聚到 {@link TorqueGraph#lastSpeedLimit},
     * 并在积分后钳制, 从而使"调速"类方块 (如 infi-torque) 能真正把网络转速压在目标值。
     */
    public float speedLimit(){
        return -1f;
    }

    /** 设置本模块贡献的转速上限; {@code < 0} 表示本模块不限制。 */
    public void setSpeedLimit(float a){}
}
