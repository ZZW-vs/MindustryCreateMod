package zzw.content.graphics;

import mindustry.Vars;

/** 特效粒子分级: 手机端与远景下减少随机散布粒子的数量 (不改变特效结构与范围)。 */
public final class FxQuality{
    private FxQuality(){}

    public static int count(int base){
        float scale = Vars.mobile ? 0.55f : 0.8f;
        if(Vars.renderer != null && Vars.renderer.getDisplayScale() < 1.5f) scale *= 0.6f;
        return Math.max(8, (int)(base * scale));
    }
}
