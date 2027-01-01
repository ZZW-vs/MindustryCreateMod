package zzw.content.blocks.modular;

import arc.math.Mathf;
import arc.struct.IntSeq;
import arc.struct.Seq;

/**
 * 模块化炮台的蓝图分析器 (纯数值)。编辑界面的实时预览与炮台实体共用同一份计算。
 *
 * <ol>
 *   <li>只有与火炮底座(根零件)连通的零件生效;</li>
 *   <li>每个炮闩是一根独立炮管, 有自己的弹种与射速;</li>
 *   <li>炮管正前方(同列)有任何零件则被遮挡, 无法开火;</li>
 *   <li>辅助件(供弹/燃烧/追踪)只强化相邻的炮闩;</li>
 *   <li>总重超过底座承载时, 射速与转速按比例下降。</li>
 * </ol>
 */
public class TurretDesign{
    public static final int GUN = 0, GRENADE = 1, CANNON = 2, CHAIN = 3;

    public static class Barrel{
        public int kind, x, y, w, h;
        public boolean blocked, incendiary, homing;
        public int feeders;
        /** 开火间隔 (tick), 已计入相邻供弹件 */
        public float interval;
    }

    public static class Placed{
        public PartInfo part;
        public int x, y;
        public boolean connected;
    }

    public final Seq<Placed> placed = new Seq<>();
    public final Seq<Barrel> barrels = new Seq<>();
    public float weight, capacity, loadPenalty = 1f, baseReload = 1f, cooling = 1f, accuracy = 1f, shaftSpd;
    public int hpinc, rangeInc, disconnected, blockedCount;
    public boolean hasRoot;

    public static float damageOf(int kind){
        return kind == GUN ? 20f : kind == GRENADE ? 58f : kind == CANNON ? 52f : 12f;
    }

    public static float intervalOf(int kind){
        return kind == GUN ? 24f : kind == GRENADE ? 72f : kind == CANNON ? 50f : 18f;
    }

    public static int shotsOf(int kind){
        return kind == CHAIN ? 2 : 1;
    }

    private static int kindOf(String icon){
        return switch(icon){
            case "gbreach" -> GUN;
            case "grbreach" -> GRENADE;
            case "cbreach" -> CANNON;
            case "clbreach" -> CHAIN;
            default -> -1;
        };
    }

    private static float supportOf(String icon){
        return switch(icon){
            case "gbase" -> 40f;
            case "rgbase" -> 80f;
            case "small-adapter" -> 45f;
            default -> 0f;
        };
    }

    private static float weightOf(PartInfo p){
        int cells = p.tw * p.th;
        if(p.category == PartType.base) return 0f;
        if(p.category == PartType.breach) return cells * 10f;
        return cells * 5f;
    }

    public static TurretDesign analyze(IntSeq bluePrint, Seq<PartInfo> parts, int gridW, int gridH){
        TurretDesign d = new TurretDesign();
        Placed[] occ = new Placed[gridW * gridH];
        Placed root = null;
        for(int idx = 0; idx < bluePrint.size && idx < gridW * gridH; idx++){
            int v = bluePrint.get(idx);
            if(v <= 0 || v > parts.size) continue;
            Placed p = new Placed();
            p.part = parts.get(v - 1);
            p.x = idx / gridH;
            p.y = idx % gridH;
            if(p.x + p.part.tw > gridW || p.y + p.part.th > gridH) continue;
            d.placed.add(p);
            for(int i = 0; i < p.part.tw; i++){
                for(int j = 0; j < p.part.th; j++) occ[(p.x + i) * gridH + p.y + j] = p;
            }
            if(p.part.isRoot) root = p;
        }
        d.hasRoot = root != null;
        if(root == null) return d;

        // 连通性: 从根零件洪泛
        Seq<Placed> queue = Seq.with(root);
        root.connected = true;
        while(queue.any()){
            Placed p = queue.pop();
            for(Placed n : neighbours(p, occ, gridW, gridH)){
                if(!n.connected){
                    n.connected = true;
                    queue.add(n);
                }
            }
        }

        int rads = 0, finders = 0;
        for(Placed p : d.placed){
            if(!p.connected){
                d.disconnected++;
                continue;
            }
            String icon = p.part.icon;
            d.weight += weightOf(p.part);
            d.capacity += supportOf(icon);
            PartStat hp = p.part.stats.get(PartStatType.hp);
            if(hp != null) d.hpinc += hp.asInt();
            PartStat spd = p.part.stats.get(PartStatType.shaftSpd);
            if(spd != null) d.shaftSpd += spd.asFloat();
            PartStat rel = p.part.stats.get(PartStatType.reload);
            if(rel != null) d.baseReload = Math.max(d.baseReload, rel.asFloat());
            if(icon.equals("rad")) rads++;
            if(icon.equals("rfinder")) finders++;

            int kind = kindOf(icon);
            if(kind < 0) continue;
            Barrel b = new Barrel();
            b.kind = kind;
            b.x = p.x;
            b.y = p.y;
            b.w = p.part.tw;
            b.h = p.part.th;
            // 炮口遮挡: 同列更靠前的位置不能有任何零件
            for(int i = b.x; i < b.x + b.w; i++){
                for(int j = b.y + b.h; j < gridH; j++){
                    if(occ[i * gridH + j] != null) b.blocked = true;
                }
            }
            for(Placed n : neighbours(p, occ, gridW, gridH)){
                switch(n.part.icon){
                    case "apacker" -> b.feeders++;
                    case "firemod" -> b.incendiary = true;
                    case "homingmod" -> b.homing = true;
                    default -> {}
                }
            }
            b.interval = intervalOf(kind) / (1f + 0.25f * Math.min(b.feeders, 2));
            if(b.blocked) d.blockedCount++;
            d.barrels.add(b);
        }
        d.cooling = 1f + 0.12f * Math.min(rads, 3);
        d.rangeInc = 12 * Math.min(finders, 4);
        d.accuracy = Mathf.pow(0.7f, Math.min(finders, 3));
        if(d.weight > d.capacity && d.weight > 0f) d.loadPenalty = Math.max(0.3f, d.capacity / d.weight);
        return d;
    }

    private static Seq<Placed> neighbours(Placed p, Placed[] occ, int w, int h){
        Seq<Placed> out = new Seq<>(4);
        for(int i = 0; i < p.part.tw; i++){
            for(int j = 0; j < p.part.th; j++){
                for(int k = 0; k < 4; k++){
                    int nx = p.x + i + (k == 0 ? 1 : k == 2 ? -1 : 0), ny = p.y + j + (k == 1 ? 1 : k == 3 ? -1 : 0);
                    if(nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                    Placed n = occ[nx * h + ny];
                    if(n != null && n != p) out.addUnique(n);
                }
            }
        }
        return out;
    }

    public boolean valid(){
        return hasRoot && barrels.contains(b -> !b.blocked);
    }

    /** 总射速倍率 (底座 × 散热 × 承重) */
    public float rateMultiplier(){
        return baseReload * cooling * loadPenalty;
    }

    /** 理论秒伤 (铜弹/黄硫弹基准, 不计转速加成) */
    public float dps(){
        float sum = 0f;
        for(Barrel b : barrels){
            if(!b.blocked) sum += damageOf(b.kind) * shotsOf(b.kind) * 60f / b.interval;
        }
        return sum * rateMultiplier();
    }
}
