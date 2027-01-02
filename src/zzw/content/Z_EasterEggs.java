package zzw.content;

import mindustry.world.Block;
import mindustry.world.meta.BuildVisibility;
import zzw.content.blocks.Z_Blocks;
import zzw.content.mechanics.Z_Mechanics;

/**
 * 彩蛋内容: 不进入正常游戏流程与科技树, 仅沙盒 (无限资源) 可建造。
 * 彩蛋物品没有矿脉和正常生产来源; 猴王只能通过沙盒单位生成器召唤。
 */
public final class Z_EasterEggs{
    private Z_EasterEggs(){}

    /** 必须在全部方块注册之后调用。 */
    public static void apply(){
        Block[] blocks = {
            Z_Factory.Plate_Maker_Iron, Z_Factory.Plate_Maker_Gold, Z_Factory.Plate_Maker_Copper,
            Z_Factory.Large_Plate_Maker_Iron, Z_Factory.Large_Plate_Maker_Gold, Z_Factory.Large_Plate_Maker_Copper,
            // 南瓜钻机只产出彩蛋物品南瓜种子, 一并归入彩蛋
            Z_Factory.Pumpkin_Drill,
            Z_Mechanics.cogwheel, Z_Mechanics.transmissionBox, Z_Mechanics.stressSource,
            Z_Blocks.Copper_Block, Z_Blocks.Large_Copper_Block, Z_Blocks.Iron_Block, Z_Blocks.Large_Iron_Block,
            Z_Blocks.Pumpkin, Z_Blocks.Carved_Pumpkin
        };
        for(Block b : blocks){
            b.buildVisibility = BuildVisibility.sandboxOnly;
        }
    }
}
