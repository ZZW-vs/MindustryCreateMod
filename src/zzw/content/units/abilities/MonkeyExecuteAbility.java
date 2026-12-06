package zzw.content.units.abilities;

import arc.util.Log;
import arc.util.Time;
import mindustry.content.Fx;
import mindustry.entities.abilities.Ability;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import zzw.util.PurgeService;

/**
 * 猴子王的处决技能: 找到范围内低血量敌人, 直接走通用湮灭链。
 *
 * <p>处决阈值与冷却受三选一强化影响; 使用 purgeNow 保证当场生效,
 * 不进入批量队列。</p>
 */
public class MonkeyExecuteAbility extends Ability{
    public static boolean debug = Boolean.parseBoolean(System.getProperty("zzw.debugMonkey", "true"));

    public float reload;
    public float range;
    public float baseThreshold;

    protected float timer;

    public MonkeyExecuteAbility(float reload, float range, float baseThreshold){
        this.reload = reload;
        this.range = range;
        this.baseThreshold = baseThreshold;
    }

    @Override
    public void update(Unit unit){
        if(!PurgeService.canMutate()) return;

        timer += Time.delta;
        if(timer < reload) return;

        final float px = unit.x, py = unit.y, r2 = range * range;
        final float threshold = Math.min(0.9f, baseThreshold);
        final Unit[] target = {null};
        final float[] best = {Float.MAX_VALUE};

        Groups.unit.intersect(px - range, py - range, range * 2f, range * 2f, other -> {
            if(other.team == unit.team || !other.isAdded()) return;
            float dx = other.x - px, dy = other.y - py;
            float dst = dx * dx + dy * dy;
            if(dst > r2 || dst >= best[0]) return;

            float max = other.maxHealth();
            if(max <= 0f) return;
            if(other.health() / max > threshold) return;

            best[0] = dst;
            target[0] = other;
        });

        if(target[0] == null) return;

        timer = 0f;
        Unit victim = target[0];
        Fx.explosion.at(victim.x, victim.y);
        PurgeService.purgeNow(victim, null);
        if(debug){
            Log.info("[Monkey] 猴子王处决 @ (血量 @/@, 阈值 @)",
                victim.type.name, (int)victim.health(), (int)victim.maxHealth(), threshold);
        }
    }
}
