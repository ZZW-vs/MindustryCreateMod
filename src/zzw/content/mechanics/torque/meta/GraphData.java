package zzw.content.mechanics.torque.meta;

import arc.math.geom.*;

import static arc.math.geom.Geometry.*;

//오로지 getConnectSidePos 만을 위해서 존재
public class GraphData{
    public final Point2 fromPos, toPos;
    public final int dir, index;

    private GraphData(int fx, int fy, int tx, int ty, int dir, int index){
        fromPos = new Point2(fx, fy);
        toPos = new Point2(tx, ty);
        this.dir = dir;
        this.index = index;
    }

    public static GraphData getConnectSidePos(int index, int size, int rotation){
        int side = index / size;
        side = (side + rotation) % 4;
        int t = size > 1 ? index % size : 0;
        // 端口面在方块本地坐标里的起点与切线方向 (0=+x, 1=+y, 2=-x, 3=-y)。
        // ★ 修复: 原实现用 size/2 推起点再按 size-1 步进, 只有 size 1/2 恰好落在面上;
        //   size >= 3 时会整体偏移一格 (端口落到方块中线甚至方块外一格),
        //   中型模块化炮台等大型扭矩方块因此永远接不上传动网络。
        //   size 1/2 的结果与旧实现完全一致, 不影响已经接对的方块。
        int originX, originY, stepX, stepY;
        switch(side){
            case 0 -> { originX = size - 1; originY = 0; stepX = 0; stepY = 1; }
            case 1 -> { originX = size - 1; originY = size - 1; stepX = -1; stepY = 0; }
            case 2 -> { originX = 0; originY = size - 1; stepX = 0; stepY = -1; }
            default -> { originX = 0; originY = 0; stepX = 1; stepY = 0; }
        }
        originX += stepX * t;
        originY += stepY * t;
        return new GraphData(originX, originY, originX + d4x(side), originY + d4y(side), side, index);
    }
}
