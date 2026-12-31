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
        // 端口坐标以"方块锚点格"为原点 —— 即 Building.tileX()/tileY() 那一格。
        // 所有消费方都是这个基准: Tile.nearby(toPos)、canConnect() 里的 toPos + tileX()、
        // GraphTorque.drawPlace 里的 x/y, 所以这里绝不能换成"占地内 0..size-1 的索引"。
        // 锚点格与占地的关系 (见 Tile.setBlock / Edges.getEdges):
        //   占地 = [锚点 - (size-1)/2, 锚点 + size/2]
        //   奇数 size 锚点就是占地中心格; 偶数 size 锚点是占地左下角格。
        // ★ 修复: 上一版把端口写成占地内索引 (0..size-1 起点, 再外推一格),
        //   只有 size 1/2 恰好与"锚点偏移"重合, size >= 3 会整体外推 (size-1)/2 格,
        //   端口落到方块外两三格 → 3×3 的装配臂/涡轮/飞轮端口全部落空、接不上网络也收不到转速。
        int lo = -(size - 1) / 2, hi = size / 2;
        // fromPos = 端口所在面上的那一格; toPos = 面外一格 (真正与邻居对接的格)。
        // 切线方向从 lo 排到 hi, 与 Edges.getEdges(size) 的包围盒逐点一致。
        int fromX, fromY;
        switch(side){
            case 0 -> { fromX = hi; fromY = lo + t; }
            case 1 -> { fromX = hi - t; fromY = hi; }
            case 2 -> { fromX = lo; fromY = hi - t; }
            default -> { fromX = lo + t; fromY = lo; }
        }
        return new GraphData(fromX, fromY, fromX + d4x(side), fromY + d4y(side), side, index);
    }
}
