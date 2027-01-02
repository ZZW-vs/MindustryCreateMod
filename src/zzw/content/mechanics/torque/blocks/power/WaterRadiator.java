package zzw.content.mechanics.torque.blocks.power;

import arc.scene.ui.layout.*;
import arc.util.io.*;
import mindustry.content.*;
import mindustry.type.*;
import mindustry.world.consumers.*;
import mindustry.world.meta.*;
import zzw.content.mechanics.torque.blocks.*;
import zzw.content.mechanics.torque.modules.*;
import zzw.content.util.StatUtils;

/**
 * 散热器 (PU132 unity.world.blocks 的 1x1 small-radiator, UnityBlocks L3018 原版配置)
 * <p>
 * 热量网络最基础的耗散端: 把所在热网的热量辐射到环境中 (由 GraphHeat 的 radiativity 决定)。
 * <p>
 * <b>本项目新增的冷却液机制</b>
 * <ul>
 *   <li>温度池永远是环境 20℃: 只向环境散热, 任何情况下都不会把热网压到 20℃ 以下。</li>
 *   <li>通入<b>水</b>: 消耗 6 单位/秒, 散热加快 (总热辐射率 0.05 → 0.15 W/K)。</li>
 *   <li><b>不接受冷冻液</b>: 过滤器只放行水。</li>
 * </ul>
 * 因此它只是一台"散热更快的散热片", 主动制冷请用 {@link Chiller}。
 */
public class WaterRadiator extends GraphBlock{
    /** 散热条件说明的独立面板条目 */
    public static final Stat radiatorStat = new Stat("create-radiator-info", StatCat.function);

    /** 通水后的总热辐射率 (W/K); 不通水时用 GraphHeat 的基础值 0.05 */
    public float waterRadiativity = 0.15f;

    /** 冷却液消耗器 (只允许水) */
    public ConsumeLiquidFilter coolant;

    public WaterRadiator(String name){
        super(name);

        solid = true;

        // 只通水: 6 单位/秒 (冷冻液被过滤掉)
        hasLiquids = true;
        liquidCapacity = 30f;
        coolant = consume(new ConsumeLiquidFilter(l -> l == Liquids.water, 6f / 60f));
    }

    @Override
    public void setStatsExt(Stats stats){
        StatUtils.addInfoBox(stats, radiatorStat, "散热条件",
            "冷却液: 只能通水 (6/秒), 通水后散热 50 → " + (int)(waterRadiativity * 1000f) + " W/K",
            "不接受冷冻液",
            "温度池恒为环境 20℃: 只散热, 没有主动制冷能力");
    }

    public class WaterRadiatorBuild extends GraphBuild{
        /** 当前通入的冷却液 (只有水或 null) */
        Liquid coolantType(){
            return coolant == null ? null : coolant.getConsumed(this);
        }

        @Override
        public void updatePost(){
            GraphHeatModule h = heat();
            if(h == null) return;

            boolean watered = coolantType() != null;

            // 温度池恒为环境 20℃: 只往环境散热, 不做主动制冷
            h.ambientTemp = 293.15f;
            h.radiativityMul = watered
                ? waterRadiativity / Math.max(0.0001f, h.graph.baseHeatRadiativity)
                : 1f;

            if(watered && canConsume()) consume();
        }

        @Override
        public void displayExt(Table table){
            boolean watered = coolantType() != null;

            table.row();
            table.left();
            table.add("[lightgray]冷却液:[]" + (watered ? "[sky]水 (散热加快)" : "无 (仅被动散热)"));
        }
    }
}
