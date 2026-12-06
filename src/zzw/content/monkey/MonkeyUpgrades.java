package zzw.content.monkey;

import arc.Core;
import arc.math.Mathf;
import arc.util.Log;
import mindustry.type.StatusEffect;
import zzw.content.Z_StatusEffects;

/**
 * 猴子试炼的三选一强化。
 *
 * <p>强化等级是全局的 (单局有效), 直接影响猴子村/雕像使用的状态效果倍率,
 * 以及香蕉掉落、猴子王技能伤害与处决阈值。世界重置时调用 {@link #reset()}。</p>
 */
public final class MonkeyUpgrades{
    public static boolean debug = Boolean.parseBoolean(System.getProperty("zzw.debugMonkey", "true"));

    public enum Upgrade{
        DAMAGE,
        RELOAD,
        SPEED,
        BANANA,
        EXECUTE
    }

    private static final int[] levels = new int[Upgrade.values().length];

    private MonkeyUpgrades(){
    }

    public static int level(Upgrade upgrade){
        return levels[upgrade.ordinal()];
    }

    public static void reset(){
        for(int i = 0; i < levels.length; i++) levels[i] = 0;
        refresh();
    }

    public static void apply(Upgrade upgrade){
        levels[upgrade.ordinal()]++;
        refresh();
        if(debug){
            Log.info("[MonkeyUpgrades] 选择强化 @ -> Lv.@", upgrade, level(upgrade));
        }
    }

    /** 把等级同步到状态效果和技能倍率。状态尚未加载时安全跳过。 */
    public static void refresh(){
        StatusEffect village = Z_StatusEffects.monkeyBlessing;
        StatusEffect royal = Z_StatusEffects.monkeyRoyalBlessing;
        if(village == null || royal == null) return;

        int damage = level(Upgrade.DAMAGE);
        int reload = level(Upgrade.RELOAD);
        int speed = level(Upgrade.SPEED);

        village.damageMultiplier = 1.08f + 0.06f * damage;
        village.reloadMultiplier = 1.06f + 0.04f * reload;
        village.speedMultiplier = 1.04f + 0.03f * speed;

        royal.damageMultiplier = 1.18f + 0.08f * damage;
        royal.reloadMultiplier = 1.14f + 0.05f * reload;
        royal.speedMultiplier = 1.08f + 0.04f * speed;
    }

    public static float bananaMultiplier(){
        return 1f + 0.25f * level(Upgrade.BANANA);
    }

    public static float unitDamageMultiplier(){
        return 1f + 0.10f * level(Upgrade.DAMAGE);
    }

    public static float executeThreshold(){
        return 0.30f + 0.04f * level(Upgrade.EXECUTE);
    }

    /** 随机抽取 3 个不重复强化。 */
    public static Upgrade[] choices(){
        Upgrade[] all = Upgrade.values().clone();
        for(int i = all.length - 1; i > 0; i--){
            int j = Mathf.random(i);
            Upgrade tmp = all[i];
            all[i] = all[j];
            all[j] = tmp;
        }
        return new Upgrade[]{all[0], all[1], all[2]};
    }

    public static String name(Upgrade upgrade){
        return Core.bundle.get("monkey.upgrade." + upgrade.name().toLowerCase() + ".name", upgrade.name());
    }

    public static String description(Upgrade upgrade){
        return Core.bundle.get("monkey.upgrade." + upgrade.name().toLowerCase() + ".desc", "");
    }
}
