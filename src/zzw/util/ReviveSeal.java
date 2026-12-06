package zzw.util;

import mindustry.gen.Unit;

/**
 * @deprecated 已统一到 {@link PurgeSeal}; 保留本类仅为兼容旧调用。
 */
@Deprecated
public final class ReviveSeal {

    /** 默认封印时长 (tick)。 */
    public static final float DURATION = PurgeSeal.DURATION;

    private ReviveSeal(){
    }

    public static void seal(Unit u){
        PurgeSeal.seal(u);
    }

    public static boolean isSealed(Unit u){
        return PurgeSeal.isSealed(u);
    }

    public static void clear(Unit u){
        PurgeSeal.clear(u);
    }

    public static void clearAll(){
        PurgeSeal.clearAll();
    }
}
