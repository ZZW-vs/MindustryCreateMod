package zzw.content.monkey;

import arc.math.Mathf;
import arc.util.Log;
import mindustry.Vars;
import mindustry.game.EventType.UnitDestroyEvent;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import zzw.content.Z_Items;

import static mindustry.Vars.tilesize;

/**
 * 香蕉经济: 敌方单位死在猴子村/猴王雕像附近时, 把香蕉直接记入最近的猴子建筑。
 *
 * <p>不做地面掉落实体, 避免与原版物品运输/拾取逻辑冲突。香蕉进入方块库存后,
 * 由猴子村/雕像消耗来维持光环或开启试炼。</p>
 */
public final class MonkeyEconomy{
    /** 击杀点与猴子建筑的最大距离。 */
    public static float dropRange = 30f * tilesize;
    public static boolean debug = Boolean.parseBoolean(System.getProperty("zzw.debugMonkey", "true"));

    private static boolean setup;

    private MonkeyEconomy(){
    }

    public static void setup(){
        if(setup) return;
        setup = true;
        arc.Events.on(UnitDestroyEvent.class, MonkeyEconomy::onUnitDestroy);
    }

    /** 由猴子村/雕像的 Build 实现, 接收香蕉。 */
    public interface BananaSink{
        void addBananas(int amount);
    }

    private static void onUnitDestroy(UnitDestroyEvent event){
        if(!zzw.util.PurgeService.canMutate()) return;
        Unit unit = event.unit;
        if(unit == null || unit.team == Team.derelict) return;
        if(Vars.state == null || unit.team == Vars.state.rules.defaultTeam) return;

        Building sink = nearestSink(unit.x, unit.y, unit.team);
        if(sink == null) return;

        int amount = 1 + Mathf.random(1);
        amount = Math.max(1, Math.round(amount * MonkeyUpgrades.bananaMultiplier()));
        ((BananaSink)sink).addBananas(amount);

        if(debug){
            Log.info("[Monkey] 击杀 @ 掉落 @ 香蕉 -> @ (@,@)", unit.type.name, amount,
                sink.block.name, (int)sink.x, (int)sink.y);
        }
    }

    /** 找到离击杀点最近、且不属于死者阵营的猴子建筑。 */
    public static Building nearestSink(float x, float y, Team deadTeam){
        Building[] best = {null};
        float[] bestDst = {dropRange * dropRange};

        Groups.build.each(build -> {
            if(!(build instanceof BananaSink) || !build.isValid() || build.team == deadTeam) return;
            float dx = build.x - x, dy = build.y - y;
            float dst = dx * dx + dy * dy;
            if(dst < bestDst[0]){
                bestDst[0] = dst;
                best[0] = build;
            }
        });

        return best[0];
    }

    public static void addBananas(Building building, int amount){
        if(building instanceof BananaSink sink){
            sink.addBananas(amount);
            if(debug){
                Log.info("[Monkey] 试炼奖励 @ 香蕉 -> @", amount, building.block.name);
            }
        }
    }

    public static int bananaCount(Building building){
        if(building == null || building.items == null) return 0;
        return building.items.get(Z_Items.banana);
    }
}
