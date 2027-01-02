package zzw.content.mechanics.torque.modules;

import arc.math.*;
import arc.scene.ui.layout.*;
import arc.util.*;
import mindustry.graphics.*;
import mindustry.ui.*;
import zzw.content.mechanics.torque.Utils;
import zzw.content.mechanics.torque.graph.*;
import zzw.content.mechanics.torque.graphs.*;

import static arc.Core.*;

public class GraphTorqueGenerateModule extends GraphTorqueModule<GraphTorqueGenerate>{
    final WindowedMean smoothedForce = new WindowedMean(40);
    float motorForceMult = 1f, maxMotorForceMult = 1f;
    /** 网络转速上限 (内部单位); < 0 表示不限制, 由调速方块设置 */
    public float motorSpeedLimit = -1f;
    /** 速度伺服目标 (内部速度单位, 面板 rps × 6); < 0 表示不使用伺服, 沿用原线性扭矩曲线 */
    public float servoTargetSpeed = -1f;
    /** 速度伺服响应时间 (秒): 转速约在这个时间内跟上目标 */
    public float servoResponseTime = 0.5f;

    @Override
    void updateExtension(){
        TorqueGraph<GraphTorqueGenerate> net = networks.get(0);
        if(servoTargetSpeed >= 0f){
            // 速度伺服 (电动马达等可调速方块): 力 = 惯量 × 速度误差 / 响应时间,
            // 与网络大小无关地按固定时间常数逼近目标转速; 误差为负时主动制动 (设定 0 即停转).
            // 电力/效率由 motorForceMult 缩放, 所以供电不足时实际转速会低于设定值
            force = (servoTargetSpeed - net.lastVelocity) * net.lastInertia / Math.max(servoResponseTime, 0.05f)
                * motorForceMult * maxMotorForceMult;
        }else{
            force = Utils.linear(net.lastVelocity, graph.maxSpeed, graph.maxTorque, graph.torqueCoeff)
                * parent.build.asBuilding().edelta() * motorForceMult * maxMotorForceMult;
        }
        smoothedForce.add(force);
    }

    @Override
    void displayBars(Table table){
        TorqueGraph<GraphTorqueGenerate> net = networks.get(0);
        if(servoTargetSpeed >= 0f && net != null){
            // 伺服模式下扭矩可以远超额定值 (为在任意网络上都跟上目标), 只显示转速设定/实际更直观
            table.add(new Bar(
                () -> bundle.get("stat.unity.shaftSpd", "Shaft Speed") + ": " + Strings.fixed(displayVelocity() / 6f, 2) + "/" + Strings.fixed(servoTargetSpeed / 6f, 2),
                () -> Pal.darkishGray,
                () -> servoTargetSpeed <= 0.001f ? 0f : net.lastVelocity / servoTargetSpeed
            )).growX().row();
            return;
        }
        table.add(new Bar(
            () -> bundle.get("stat.unity.torque") + ": " + Strings.fixed(smoothedForce.mean(), 1) + "/" + Strings.fixed(graph.maxTorque * maxMotorForceMult, 1),
            () -> Pal.darkishGray,
            () -> smoothedForce.mean() / graph.maxTorque / maxMotorForceMult
        )).growX().row();
    }

    @Override
    public GraphTorqueGenerateModule graph(GraphTorqueGenerate graph){
        this.graph = graph;
        if(graph.isMultiConnector) multi = true;
        return this;
    }

    @Override
    public void setMotorForceMult(float a){
        motorForceMult = a;
    }

    @Override
    public float speedLimit(){
        return motorSpeedLimit;
    }

    @Override
    public void setSpeedLimit(float a){
        motorSpeedLimit = a;
    }
}
