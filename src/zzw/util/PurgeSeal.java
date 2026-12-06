package zzw.util;

import arc.struct.IntMap;
import arc.struct.IntSeq;
import arc.util.Log;
import arc.util.Time;
import mindustry.gen.Unit;

/**
 * 统一复活封印表。
 *
 * <p>被 {@link PurgeService} 湮灭、或被 Null Field / 处决标记等新玩法命中的单位,
 * 在封印期内不允许任何代码复活。End 单位实体的 {@code denyDeath / kill / destroy /
 * remove / dead 回填} 统一查询本表。</p>
 *
 * <p>封印按单位 id + 时间戳记录, 默认 10 秒后自动失效, 避免 id 被回收后误封新单位;
 * 也支持永久封印, 供 Boss 处决与禁复活场使用。</p>
 */
public final class PurgeSeal{

    /** 默认封印时长 (tick)。 */
    public static final float DURATION = 600f;

    /** 调试开关: -Dzzw.debugSeal=true 时打印封印/解除日志。 */
    public static boolean debugSeal = Boolean.getBoolean("zzw.debugSeal");

    private static final IntMap<Seal> sealed = new IntMap<>();

    private PurgeSeal(){
    }

    /** 默认时长封印。 */
    public static void seal(Unit u){
        seal(u, DURATION, null);
    }

    /** 指定时长封印。 */
    public static void seal(Unit u, float durationTicks){
        seal(u, durationTicks, null);
    }

    /** 指定时长与原因封印。重复封印会刷新计时并延长/升级为永久。 */
    public static void seal(Unit u, float durationTicks, String reason){
        if(u == null) return;

        Seal s = sealed.get(u.id);
        if(s == null){
            s = new Seal();
            sealed.put(u.id, s);
        }
        s.start = Time.time;
        s.duration = durationTicks > 0f ? durationTicks : DURATION;
        s.reason = reason;

        if(debugSeal){
            Log.info("[PurgeSeal] seal id=@ duration=@ reason=@", u.id, s.duration, reason);
        }
    }

    /** 永久封印 (直到手动 clear / clearAll)。 */
    public static void sealPermanent(Unit u, String reason){
        if(u == null) return;

        Seal s = sealed.get(u.id);
        if(s == null){
            s = new Seal();
            sealed.put(u.id, s);
        }
        s.start = Time.time;
        s.duration = DURATION;
        s.permanent = true;
        s.reason = reason;

        if(debugSeal){
            Log.info("[PurgeSeal] sealPermanent id=@ reason=@", u.id, reason);
        }
    }

    /** 单位是否处于封印期内。 */
    public static boolean isSealed(Unit u){
        if(u == null || sealed.size == 0) return false;

        Seal s = sealed.get(u.id);
        if(s == null) return false;
        if(s.permanent) return true;

        if(Time.time - s.start > s.duration){
            sealed.remove(u.id);
            if(debugSeal){
                Log.info("[PurgeSeal] expire id=@ reason=@", u.id, s.reason);
            }
            return false;
        }
        return true;
    }

    /** 只读查询: 不清理过期条目, 供 DryRun/调试使用。 */
    public static boolean peek(Unit u){
        if(u == null) return false;
        Seal s = sealed.get(u.id);
        if(s == null) return false;
        return s.permanent || Time.time - s.start <= s.duration;
    }

    /** 是否为永久封印。 */
    public static boolean isPermanent(Unit u){
        if(u == null) return false;
        Seal s = sealed.get(u.id);
        return s != null && s.permanent;
    }

    /** 解除单个单位的封印 (调试/测试用)。 */
    public static void clear(Unit u){
        if(u != null) sealed.remove(u.id);
    }

    /** 清空全部封印 (世界重置时调用, 避免 id 复用到下一局)。 */
    public static void clearAll(){
        sealed.clear();
    }

    /** 清理过期封印, 避免禁复活场长期运行后表项堆积。 */
    public static void cleanupExpired(){
        if(sealed.size == 0) return;

        IntSeq expired = new IntSeq();
        for(IntMap.Entry<Seal> entry : sealed){
            Seal s = entry.value;
            if(!s.permanent && Time.time - s.start > s.duration){
                expired.add(entry.key);
            }
        }
        for(int i = 0; i < expired.size; i++){
            sealed.remove(expired.get(i));
        }
    }

    private static class Seal{
        float start;
        float duration;
        boolean permanent;
        String reason;
    }
}
