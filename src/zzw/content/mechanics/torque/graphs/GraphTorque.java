package zzw.content.mechanics.torque.graphs;

import arc.graphics.*;
import arc.graphics.g2d.*;
import arc.math.geom.*;
import arc.scene.ui.layout.*;
import mindustry.graphics.*;
import zzw.content.mechanics.torque.meta.*;
import zzw.content.mechanics.torque.modules.*;

import static arc.Core.*;
import static mindustry.Vars.*;

public class GraphTorque extends Graph{
    public final float baseFriction, baseInertia;

    public GraphTorque(float friction, float inertia){
        baseFriction = friction;
        baseInertia = inertia;
    }

    public GraphTorque(){
        this(0.1f, 10f);
    }

    @Override
    public void setStats(Table table){
        table.row().left();
        // ★ 汉化: 原版硬编码 "Torque system"
        table.add("扭矩系统").color(Pal.accent).fillX();
        table.row().left();
        table.add("[lightgray]" + bundle.get("stat.unity.friction") + ":[] ").left();
        table.row().left();
        table.add("[lightgray]" + bundle.get("stat.unity.inertia") + ":[] ").left();
        table.add(baseInertia + "t m^2");
        setStatsExt(table);
    }

    @Override
    public void setStatsExt(Table table){}

    @Override
    void drawPlace(int x, int y, int size, int rotation, boolean valid){
        for(int i = 0, len = accept.length; i < len; i++){
            if(accept[i] == 0) continue;
            Lines.stroke(3.5f, Color.white);
            GraphData outPos = GraphData.getConnectSidePos(i, size, rotation);
            // ★ 修复: toPos 是整数格索引而非像素中心, 直接乘 tilesize 会把提示画在格子左下角,
            //   沿切线方向恒定偏 0.5 格 (3×3 端口位于面中央时最明显)。补半格换算成格子中心。
            //   rotation 已在 getConnectSidePos 内折算进 side/dir, 半格偏移在格坐标系里恒等, 四个朝向一致。
            float dx = (outPos.toPos.x + x + 0.5f) * tilesize;
            float dy = (outPos.toPos.y + y + 0.5f) * tilesize;
            Point2 dir = Geometry.d4(outPos.dir);
            Lines.line(dx - dir.x, dy - dir.y, dx - dir.x * 2, dy - dir.y * 2);
        }
    }

    @Override
    public GraphType type(){
        return GraphType.torque;
    }

    @Override
    public GraphTorqueModule module(){
        return new GraphTorqueModule<>().graph(this);
    }

    @Override
    boolean canBeMulti(){
        return true;
    }
}
