package zzw.content.units.abilities;

import arc.util.Log;
import arc.util.Time;
import mindustry.content.Fx;
import mindustry.entities.abilities.Ability;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import zzw.util.PurgeSeal;

/**
 * 猴子王的范围震击: 周期性击伤周围敌人, 并短暂封印阻止复活。
 */
public class MonkeySlamAbility extends Ability{
    public static boolean debug = Boolean.parseBoolean(System.getProperty("zzw.debugMonkey", "true"));

    public float reload;
    public float range;
    public float damage;

    protected float timer;

    public MonkeySlamAbility(float reload, float range, float damage){
        this.reload = reload;
        this.range = range;
        this.damage = damage;
    }

    @Override
    public void update(Unit unit){
        if(!zzw.util.PurgeService.canMutate()) return;

        timer += Time.delta;
        if(timer < reload) return;
        timer = 0f;

        final float px = unit.x, py = unit.y, r2 = range * range;
        final int[] hits = {0};
        Groups.unit.intersect(px - range, py - range, range * 2f, range * 2f, other -> {
            if(other.team == unit.team || !other.isAdded()) return;
            float dx = other.x - px, dy = other.y - py;
            if(dx * dx + dy * dy > r2) return;

            other.damage(damage);
            PurgeSeal.seal(other, 60f, "monkey-slam");
            hits[0]++;
        });

        if(hits[0] > 0){
            Fx.explosion.at(px, py);
            if(debug){
                Log.info("[Monkey] 猴子王震击命中 @ 个敌人", hits[0]);
            }
        }
    }

}
