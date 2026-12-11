package zzw.content.units.modular;

import arc.struct.*;
import mindustry.gen.*;

/** 模块化单位需要对外暴露的访问器 (对应 PU_V8 的 ModularUnitc 生成接口). */
public interface ModularUnitc extends Unitc{
    ModularConstruct construct();

    void construct(ModularConstruct construct);

    Seq<PanelDoodadType.PanelDoodad> doodadlist();

    byte[] constructdata();

    void constructdata(byte[] data);

    float[] partTransientProp();

    float rotateVel();

    float steerAngle();

    boolean differentialSteer();
}
