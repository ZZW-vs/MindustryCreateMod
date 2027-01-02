package zzw.util;

import arc.struct.ObjectSet;
import arc.struct.Seq;
import arc.util.Log;
import arc.util.Time;
import mindustry.Vars;
import mindustry.entities.bullet.BulletType;
import mindustry.gen.Building;
import mindustry.gen.Drawc;
import mindustry.gen.Entityc;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.entities.units.UnitController;
import mindustry.world.Block;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 通用湮灭/清理服务。
 *
 * <p>从终局炮台的三层击杀链抽取而来, 对任意单位/建筑一视同仁:
 * 停控制器与武器 → 清本地隐藏状态 → 廉价击杀 → 复活封印后重试 →
 * 反射清隐藏台账 → 实体组硬摘除。调用方只负责决定"清理谁"和
 * "清理后如何记账" (例如炮台的短期压制名单)。</p>
 *
 * <p>运行时约束: 多人模式下只有服务端执行真正清理; 每 tick 默认最多立即处理
 * {@link #maxPurgesPerTick} 个目标, 超出的进入队列, 避免齐射时集中反射造成卡顿。
 * 需要只读排查时用 {@link #inspect(Entityc)} / {@link #dryRun(Entityc)}。</p>
 */
public final class PurgeService{

    /** 清理完成后的回调, 用于把单位 id 写入调用方自己的短期压制/黑名单。 */
    public interface Suppression{
        void suppress(Unit unit);
    }

    /** 反射字段缓存: 类 → 字段名 → Field。 */
    private static final Map<Class<?>, Map<String, Field>> findFieldCache = new ConcurrentHashMap<>();

    /** 静态台账清理的调试/压测开关。 */
    public static boolean debugWipeStatics = Boolean.getBoolean("zzw.debugWipeStatics");
    /** 湮灭流程调试开关: -Dzzw.debugPurge=true 时打印目标、权限与入队/限流日志。 */
    public static boolean debugPurge = Boolean.getBoolean("zzw.debugPurge");
    /** 压测累计: 调用次数 / 总耗时 (ns) / 峰值耗时 (ns) / 命中次数。 */
    public static long wipeCalls, wipeTotalNanos, wipeMaxNanos;
    public static int wipeHits;

    /** 每 tick 最多立即执行的湮灭数; 超出的请求进入下一 tick 队列。 */
    public static int maxPurgesPerTick = Math.max(1, Integer.getInteger("zzw.purgePerTick", 64));
    private static final Seq<Request> queue = new Seq<>();
    private static final ObjectSet<Entityc> queuedTargets = new ObjectSet<>();
    private static int purgesThisTick;
    private static float budgetTick = -1f;
    private static boolean hooked;
    private static int sealCleanupTimer;

    public static void resetWipeStats(){
        wipeCalls = wipeTotalNanos = wipeMaxNanos = 0L;
        wipeHits = 0;
    }

    /** 注册每 tick 的批量清理队列。幂等; TestMod 启动时调用。 */
    public static void setup(){
        if(hooked) return;
        hooked = true;
        arc.Events.run(mindustry.game.EventType.Trigger.update, PurgeService::update);
        arc.Events.on(mindustry.game.EventType.ResetEvent.class, e -> clearQueue());
    }

    private static void clearQueue(){
        queue.clear();
        queuedTargets.clear();
        purgesThisTick = 0;
        budgetTick = -1f;
    }

    /** 每 tick 重置预算并处理队列。 */
    public static void update(){
        purgesThisTick = 0;
        budgetTick = Time.time;
        if(++sealCleanupTimer >= 120){
            sealCleanupTimer = 0;
            PurgeSeal.cleanupExpired();
        }
        if(!canMutate()){
            queue.clear();
            queuedTargets.clear();
            return;
        }
        if(queue.isEmpty()) return;

        int limit = Math.min(queue.size, maxPurgesPerTick);
        Seq<Request> rest = new Seq<>();
        for(int i = 0; i < queue.size; i++){
            Request request = queue.get(i);
            if(i < limit){
                queuedTargets.remove(request.target);
                // 延迟执行可能遇到实体已被移除或 id 被复用; 只处理仍是同一个对象的目标
                Entityc resolved = request.unit
                    ? Groups.unit.getByID(request.id)
                    : Groups.build.getByID(request.id);
                if(resolved != null && resolved == request.target && resolved.id() == request.id){
                    annihilateEntityNow(resolved, request.suppression);
                    purgesThisTick++;
                }
            }else{
                rest.add(request);
            }
        }
        queue.clear();
        queue.addAll(rest);
    }

    /**
     * 服务端权限门控: 多人模式下只有服务端真正修改实体组/血量。
     * 客户端只接收服务端同步结果, 避免本地先删导致幽灵单位或双份伤害。
     */
    public static boolean canMutate(){
        return !Vars.net.client();
    }

    /**
     * 只读报告: 不击杀、不改血量、不入队。
     *
     * <p>DryRun 用于管理员排查"为什么这个单位杀不死", 或新玩法在决定是否处决前
     * 先看目标状态。隐藏血量台账需要实际反射扫描才能确认, DryRun 不做这一步,
     * 只报告目标自身可观测状态与封印状态。</p>
     */
    public static Report inspect(Entityc target){
        Report r = new Report();
        r.target = target;
        r.mutationAllowed = canMutate();
        if(target == null){
            r.kind = "none";
            r.note = "target=null";
            return r;
        }

        r.id = target.id();
        if(target instanceof Unit u){
            r.kind = "unit";
            r.type = u.type == null ? "?" : u.type.name;
            r.team = u.team == null ? "?" : u.team.name;
            r.health = u.health();
            r.maxHealth = u.maxHealth();
            r.added = u.isAdded();
            r.dead = u.dead;
            r.sealed = PurgeSeal.peek(u);
            r.permanentSeal = PurgeSeal.isPermanent(u);
        }else if(target instanceof Building b){
            r.kind = "building";
            r.type = b.block == null ? "?" : b.block.name;
            r.team = b.team == null ? "?" : b.team.name;
            r.health = b.health;
            r.maxHealth = b.maxHealth();
            r.added = b.isValid();
            r.dead = b.health <= 0f;
        }else{
            r.kind = target.getClass().getSimpleName();
            r.note = "unsupported entity type";
            return r;
        }

        r.queued = queuedTargets.contains(target);
        r.note = !r.mutationAllowed ? "client read-only"
            : r.dead && !r.added ? "already removed"
            : r.queued ? "queued for purge"
            : r.sealed ? (r.permanentSeal ? "sealed (permanent)" : "sealed")
            : "would run purge chain";
        return r;
    }

    /** DryRun 别名。 */
    public static Report dryRun(Entityc target){
        Report report = inspect(target);
        if(debugPurge) Log.info("[PurgeService] dryRun @", report);
        return report;
    }

    /** 报告 + 可选执行: dryRun=true 时只返回报告。 */
    public static Report purge(Entityc target, boolean dryRun){
        Report report = inspect(target);
        if(!dryRun) annihilateEntity(target);
        return report;
    }

    public static class Report{
        public Entityc target;
        public String kind = "?";
        public int id = -1;
        public String type = "?";
        public String team = "?";
        public float health, maxHealth;
        public boolean added, dead, sealed, permanentSeal, mutationAllowed, queued;
        public String note = "";

        @Override
        public String toString(){
            return "PurgeReport{" + kind + " id=" + id + " type=" + type
                + " team=" + team + " health=" + health + "/" + maxHealth
                + " added=" + added + " dead=" + dead
                + " sealed=" + sealed + (permanentSeal ? "(permanent)" : "")
                + " canMutate=" + mutationAllowed + " queued=" + queued
                + " note=" + note + "}";
        }
    }

    private static class Request{
        Entityc target;
        Suppression suppression;
        int id;
        boolean unit;
    }

    private static void enqueue(Entityc target, Suppression suppression){
        if(target == null) return;
        if(!(target instanceof Unit) && !(target instanceof Building)) return;
        setup();
        if(!queuedTargets.add(target)) return;
        Request request = new Request();
        request.target = target;
        request.suppression = suppression;
        request.id = target.id();
        request.unit = target instanceof Unit;
        queue.add(request);
        if(debugPurge){
            Log.info("[PurgeService] queued id=@ type=@ queue=@", target.id(),
                target.getClass().getSimpleName(), queue.size);
        }
    }

    /** 判断并消耗本 tick 的立即执行预算。 */
    private static boolean consumeBudget(){
        if(Time.time != budgetTick){
            budgetTick = Time.time;
            purgesThisTick = 0;
        }
        if(purgesThisTick >= maxPurgesPerTick) return false;
        purgesThisTick++;
        return true;
    }

    public static void annihilateEntity(Entityc e){
        annihilateEntity(e, null);
    }

    public static void annihilateUnit(Unit u){
        annihilateUnit(u, null);
    }

    public static void annihilateStubbornUnit(Unit u){
        annihilateStubbornUnit(u, null);
    }

    private static void suppress(Suppression suppression, Unit u){
        if(suppression != null) suppression.suppress(u);
    }

    /** 幽灵巡检的通用清理: 停控制器/清状态/击杀/硬摘除, 并交给调用方记账。 */
    public static void cleanupGhost(Unit u, Suppression onSuppress){
        if(u == null || !canMutate()) return;
        stopUnit(u);
        wipeHiddenState(u);
        killDirect(u);
        hardRemove(u);
        suppress(onSuppress, u);
    }
    // ================= 湮灭 (秒杀机制核心) =================

    /**
     * 统一湮灭入口: 单位走 {@link #annihilateUnit}, 建筑走 {@link #annihilateBuilding}。
     *
     * <p>★ 性能: 该入口不再只给眼睛光束用, 而是每个齐射目标都会走一次, 因此
     * 必须保持"绝大多数目标在第一层就结束"的开销特性。</p>
     */
    public static void annihilateEntity(Entityc e, Suppression onSuppress){
        if(e == null || queuedTargets.contains(e)) return;
        if(!canMutate()){
            logBlocked(e);
            return;
        }
        if(!consumeBudget()){
            enqueue(e, onSuppress);
            return;
        }
        annihilateEntityNow(e, onSuppress);
    }

    /**
     * 强制立即执行, 不受每 tick 预算限制。
     * 只给反作弊抹除、Boss 处决这类"必须当场生效"的调用方使用。
     */
    public static void purgeNow(Entityc e, Suppression onSuppress){
        if(e == null || !canMutate()) return;
        annihilateEntityNow(e, onSuppress);
    }

    private static void annihilateEntityNow(Entityc e, Suppression onSuppress){
        if(e instanceof Unit unit){
            annihilateUnitNow(unit, onSuppress);
        }else if(e instanceof Building building){
            annihilateBuildingNow(building);
        }
    }

    private static void logBlocked(Entityc e){
        if(debugPurge){
            Log.info("[PurgeService] blocked on client id=@ type=@", e.id(), e.getClass().getSimpleName());
        }
    }

    private static void logLayer(Unit u, int layer){
        if(debugPurge){
            Log.info("[PurgeService] erased id=@ type=@ layer=@", u.id(),
                u.type == null ? "?" : u.type.name, layer);
        }
    }

    /**
     * 摧毁建筑: 标准 {@code kill()} → 仍存活则抹掉地块。
     *
     * <p>部分模组会重写建筑的 {@code kill()} 让建筑"打不死"; 地块抹除是最后兜底。</p>
     */
    public static void annihilateBuilding(Building b){
        if(b == null || queuedTargets.contains(b)) return;
        if(!canMutate()){
            logBlocked(b);
            return;
        }
        if(!consumeBudget()){
            enqueue(b, null);
            return;
        }
        annihilateBuildingNow(b);
    }

    private static void annihilateBuildingNow(Building b){
        try{
            b.kill();
        }catch(Throwable ignored){
        }

        if(b.isValid() && b.tile != null && b.tile.build == b){
            try{
                b.tile.remove();
            }catch(Throwable ignored){
            }
        }

        if(debugPurge){
            Log.info("[PurgeService] erased building id=@ type=@", b.id,
                b.block == null ? "?" : b.block.name);
        }
    }

    /**
     * ★ 湮灭单位 —— 分级升级链, 保证任何单位都能被真正消灭, 同时把开销压到最低。
     *
     * <p>层级顺序即优先级, 只有前一层完全失效才会进入下一层:</p>
     * <ol>
     *   <li><b>第零层 (通用状态清除)</b>: 先停掉控制器与全部武器状态, 再沿目标单位的
     *       类继承链把隐藏血量台账、映射表、数组、计数器等状态归零或清空。
     *       不依赖任何模组名或单位名;</li>
     *   <li><b>第一层 (极低成本)</b>: 血量归零 + 引擎 {@code kill → destroy → remove}。
     *       原版单位、绝大多数模组单位都在这一层就消失;</li>
     *   <li><b>第二层 (低成本)</b>: 打上复活封印 {@link zzw.util.PurgeSeal} 后再走一次
     *       击杀链 —— 覆盖"会检查血量台账复活"的单位;</li>
     *   <li><b>第三层 (高成本, 反射)</b>: 只在单位仍然存活/仍在实体组里时启用 ——
     *       再次停止控制器、清除继承链状态、清空防秒杀字段、注入过量伤害,
     *       最后从实体组硬摘除, 并把单位 id 挂进短期黑名单,
     *       防止外部逻辑再次把它加回实体组。</li>
     * </ol>
     *
     * <p>另外两条设计约束保持不变: 不写 NaN 坐标 (会扩散到特效/索敌/统计),
     * 不手工拆解实体 (kill/destroy/remove 自带幂等守卫, 队伍计数不会被重复扣减)。</p>
     *
     * @param u 要湮灭的单位
     */
    public static void annihilateUnit(Unit u, Suppression onSuppress){
        if(u == null || queuedTargets.contains(u)) return;
        if(!canMutate()){
            logBlocked(u);
            return;
        }
        if(!consumeBudget()){
            enqueue(u, onSuppress);
            return;
        }
        annihilateUnitNow(u, onSuppress);
    }

    private static void annihilateUnitNow(Unit u, Suppression onSuppress){
        // ★ 第零层: 先停控制器和武器, 再清隐藏状态。
        //   必须在任何伤害/击杀之前完成, 否则对方的 AI/开火逻辑仍会在死亡后继续跑。
        //   控制器对象可能自己就是血量台账的持有者, 换掉之前先留一份引用。
        UnitController originalController = null;
        try{
            originalController = u.controller();
        }catch(Throwable ignored){
        }
        stopUnit(u);
        wipeHiddenState(u);
        if(originalController != null){
            try{
                purgeHealthIn(originalController, u, 1, new java.util.IdentityHashMap<>());
            }catch(Throwable ignored){
            }
        }

        // ★ 第一层: 廉价击杀
        if(killDirect(u)){
            // 模组单位可能被外部逻辑重新加回实体组, 先挂进短期黑名单
            suppress(onSuppress, u);
            logLayer(u, 1);
            return;
        }

        // ★ 第二层: 复活封印后重试
        zzw.util.PurgeSeal.seal(u);
        if(killDirect(u)){
            suppress(onSuppress, u);
            logLayer(u, 2);
            return;
        }

        // ★ 第三层: 反射拆解 (只有打不死的单位才会走到这里)
        annihilateStubbornUnit(u, onSuppress);
    }

    // ================= 通用隐藏状态清除 =================

    /**
     * 沿目标单位的整条类继承链, 清除隐藏血量台账、映射表、数组与计数器。
     *
     * <p>只处理目标单位自身类链上的字段与它们直接持有的状态对象; 引擎侧
     * ({@code mindustry.*}) 的字段一律保留, 避免破坏实体组、坐标、队伍等运行状态。
     * 不包含任何模组名或单位名, 对任意单位一视同仁。</p>
     */
    public static void wipeHiddenState(Unit u){
        if(u == null) return;
        // 原版单位没有自定义字段, 直接跳过反射
        if(u.getClass().getName().startsWith("mindustry.")) return;
        try{
            java.util.IdentityHashMap<Object, Boolean> visited = new java.util.IdentityHashMap<>();
            wipeStateFields(u, u, 0, visited, true);
        }catch(Throwable ignored){
        }

        // 血量台账也可能挂在共享的 UnitType 对象上 (按单位 id 索引)。
        // 共享对象只清与本单位相关的容器条目与血量字段, 不做全量数值归零。
        try{
            if(u.type != null && !u.type.getClass().getName().startsWith("mindustry.")){
                purgeHealthIn(u.type, u, 1, new java.util.IdentityHashMap<>());
            }
        }catch(Throwable ignored){
        }
    }

    /**
     * 递归清除状态字段。
     *
     * @param holder 当前持有者 (单位本身或其状态对象)
     * @param u      目标单位
     * @param depth  递归深度 (最多 2 层)
     * @param root   是否为类链根节点; 根节点才处理静态台账
     */
    public static void wipeStateFields(Object holder, Unit u, int depth,
                                   java.util.IdentityHashMap<Object, Boolean> visited, boolean root){
        if(holder == null || depth > 2 || visited.size() > 96
            || visited.put(holder, Boolean.TRUE) != null) return;

        for(Field f : allFields(holder.getClass())){
            try{
                if(f.isSynthetic()) continue;

                Class<?> decl = f.getDeclaringClass();
                String declName = decl.getName();
                // 引擎/框架/JDK 状态不碰, 只处理模组自定义类
                if(declName.startsWith("mindustry.") || declName.startsWith("arc.")
                    || declName.startsWith("java.") || declName.startsWith("javax.")
                    || declName.startsWith("sun.") || declName.startsWith("jdk.")){
                    continue;
                }

                int mods = f.getModifiers();
                boolean isStatic = java.lang.reflect.Modifier.isStatic(mods);
                if(isStatic && !root) continue;

                Class<?> type = f.getType();
                String n = f.getName().toLowerCase(java.util.Locale.ROOT);
                boolean healthish = healthName.matcher(n).matches() && !n.contains("max");
                boolean stateish = healthish || stateName(n);

                // 布尔: 只清死亡拒绝/复活/保护类开关
                if(type == boolean.class){
                    if(stateish) f.setBoolean(holder, false);
                    continue;
                }

                // 自定义类里的数值字段: 计数器/隐藏血量/计时器一律归零
                // (max 系列保持原值, 避免 maxHealth = 0 造成除零/NaN)
                if(type.isPrimitive()){
                    if((!isStatic || healthish) && !n.contains("max")){
                        setPrimitive(f, holder, 0);
                    }
                    continue;
                }

                // 包装类型数值
                if(Number.class.isAssignableFrom(type)){
                    if((!isStatic || healthish) && !n.contains("max")){
                        f.set(holder, zeroNumber(type));
                    }
                    continue;
                }

                // 原子计数器
                Object atom = f.get(isStatic ? null : holder);
                if(atom instanceof java.util.concurrent.atomic.AtomicInteger){
                    ((java.util.concurrent.atomic.AtomicInteger)atom).set(0);
                    continue;
                }
                if(atom instanceof java.util.concurrent.atomic.AtomicLong){
                    ((java.util.concurrent.atomic.AtomicLong)atom).set(0L);
                    continue;
                }

                Object value = atom;
                if(value == null) continue;

                // 数组: 数值数组清零, 对象数组摘掉目标单位。
                // 静态数值数组可能是全模组共享的常量表, 不在这里清零。
                if(value.getClass().isArray()){
                    Class<?> ct = value.getClass().getComponentType();
                    if((!isStatic || !ct.isPrimitive()) && !n.contains("max")
                        && zeroArray(value, u, healthish)){
                        continue;
                    }
                }

                // 容器: 清零/摘除与目标单位相关的条目
                if(zeroUnitEntries(value, u, healthish && !isStatic)){
                    continue;
                }

                // 再深入一层: 自定义状态对象 (不按字段名猜, 只排除引擎/框架类型)
                String valueName = value.getClass().getName();
                if(depth < 2
                    && !(value instanceof Unit)
                    && !(value instanceof mindustry.type.UnitType)
                    && !(value instanceof Block)
                    && !(value instanceof BulletType)
                    && !(value instanceof arc.graphics.Color)
                    && !valueName.startsWith("mindustry.")
                    && !valueName.startsWith("arc.")
                    && !valueName.startsWith("java.")
                    && !valueName.startsWith("javax.")){
                    wipeStateFields(value, u, depth + 1, visited, false);
                }
            }catch(Throwable ignored){
            }
        }
    }

    /** 名字里带状态/复活/血量语义的字段 (通用英文词, 不含任何模组或单位标识)。 */
    public static boolean stateName(String n){
        return n.contains("health") || n.contains("hp") || n.contains("blood")
            || n.contains("life") || n.contains("vital") || n.contains("durab")
            || n.contains("hull") || n.contains("reviv") || n.contains("respawn")
            || n.contains("immortal") || n.contains("invinc") || n.contains("protect")
            || n.contains("erase") || n.contains("snap") || n.contains("watch")
            || n.contains("ledger") || n.contains("pool") || n.contains("counter")
            || n.contains("timer") || n.contains("frame") || n.contains("tick")
            || n.contains("data") || n.contains("state") || n.contains("attr")
            || n.contains("status") || n.contains("storage") || n.contains("holder")
            || n.contains("record") || n.contains("table") || n.contains("manager")
            || n.contains("body");
    }

    /** 把任意原始数值字段写成 0。 */
    public static void setPrimitive(Field f, Object holder, double value){
        try{
            Class<?> t = f.getType();
            if(t == float.class) f.setFloat(holder, (float)value);
            else if(t == double.class) f.setDouble(holder, value);
            else if(t == int.class) f.setInt(holder, (int)value);
            else if(t == long.class) f.setLong(holder, (long)value);
            else if(t == short.class) f.setShort(holder, (short)value);
            else if(t == byte.class) f.setByte(holder, (byte)value);
            else if(t == char.class) f.setChar(holder, (char)value);
        }catch(Throwable ignored){
        }
    }

    /** 包装数值类型的 0 值。 */
    public static Object zeroNumber(Class<?> type){
        if(type == Double.class) return 0d;
        if(type == Long.class) return 0L;
        if(type == Integer.class) return 0;
        if(type == Short.class) return (short)0;
        if(type == Byte.class) return (byte)0;
        if(type == Float.class) return 0f;
        return 0f;
    }

    /** 数值数组清零; 对象数组摘除目标单位及其持有者。 */
    public static boolean zeroArray(Object array, Unit u, boolean zeroAll){
        boolean changed = false;
        try{
            Class<?> ct = array.getClass().getComponentType();
            int len = java.lang.reflect.Array.getLength(array);
            if(ct.isPrimitive()){
                if(ct == boolean.class){
                    if(zeroAll){
                        for(int i = 0; i < len; i++) java.lang.reflect.Array.setBoolean(array, i, false);
                        changed = true;
                    }
                }else if(ct != char.class && ct != byte.class){
                    for(int i = 0; i < len; i++){
                        if(ct == float.class) java.lang.reflect.Array.setFloat(array, i, 0f);
                        else if(ct == double.class) java.lang.reflect.Array.setDouble(array, i, 0d);
                        else if(ct == int.class) java.lang.reflect.Array.setInt(array, i, 0);
                        else if(ct == long.class) java.lang.reflect.Array.setLong(array, i, 0L);
                        else if(ct == short.class) java.lang.reflect.Array.setShort(array, i, (short)0);
                    }
                    changed = len > 0;
                }
            }else{
                for(int i = len - 1; i >= 0; i--){
                    Object e = java.lang.reflect.Array.get(array, i);
                    if(e == u || holderUnit(e) == u){
                        java.lang.reflect.Array.set(array, i, null);
                        changed = true;
                    }
                }
            }
        }catch(Throwable ignored){
        }
        return changed;
    }


    /**
     * 廉价击杀: 血量归零 → {@code kill()} → {@code destroy()} → {@code remove()},
     * 每一步都用引擎自带的幂等守卫。
     *
     * @return true 表示单位已经不在实体组里 (击杀完成)
     */
    public static boolean killDirect(Unit u){
        try{
            if(u.health > 0f) u.health = 0f;
        }catch(Throwable ignored){
        }

        try{
            if(!u.dead) u.kill();
        }catch(Throwable ignored){
        }

        if(u.isAdded()){
            try{
                u.destroy();
            }catch(Throwable ignored){
            }
        }

        if(u.isAdded()){
            try{
                u.remove();
            }catch(Throwable ignored){
            }
        }

        return !u.isAdded();
    }

    /**
     * 第三层: 反射拆解"打不死的单位"。
     *
     * <p>开销大, 只在 {@link #annihilateUnit} 的前两层全部失效时才会执行。
     * 全程不使用任何模组名或单位名, 只按类继承链与字段类型做通用清理。</p>
     */
    public static void annihilateStubbornUnit(Unit u, Suppression onSuppress){
        if(u == null || !canMutate()) return;
        if(!u.isAdded() && u.dead) return;

        try{
            // 再次停控制器/武器, 并清除继承链上的隐藏状态
            // (第一层的击杀可能已被对方重新写回)
            stopUnit(u);
            wipeHiddenState(u);

            // 清除常见的防秒杀字段
            clearProtectionFields(u);

            // 注入过量伤害, 让仍然走伤害判定的单位直接越过血量
            applyOverkillDamage(u);

            // 血量归零 → 正常击杀链
            killDirect(u);

            // 穿透"把血量存在内部容器里"的实现, 再试一次击杀
            if(purgeExternalHealthPools(u)){
                killDirect(u);
            }

            // ★ 扫描全部模组类的静态台账 (血量表改名/搬到管理器类也能命中)
            if(wipeAllModStatics(u)){
                killDirect(u);
            }

            // 标记 dead 并直接从实体组摘除
            try{
                u.dead = true;
            }catch(Throwable ignored){
            }
            hardRemove(u);

            // 挂进短期黑名单: 外部逻辑若再次把它加回实体组,
            // 后续 tick 会重新清理并移除, 直到黑名单到期。
            suppress(onSuppress, u);
            logLayer(u, 3);
        }catch(Throwable ignored){
        }
    }

    // ================= 模组侧血量容器穿透 =================

    /** 类 → 全部字段 (含父类与静态字段, 已 setAccessible) 缓存。 */
    private static final Map<Class<?>, Seq<Field>> allFieldCache = new ConcurrentHashMap<>();

    /** 血量相关字段名 (排除 max / time / recent / suppress 等非血量字段)。 */
    private static final java.util.regex.Pattern healthName =
        java.util.regex.Pattern.compile("^(health|hp|blood|life|vital|durab|hull|curhp|curhealth|realhp|realhealth|truehp|truehealth|nowhp|nowhealth|remainhp|remainhealth|currenthealth|currentlife|entityhealth|unithealth)[a-z0-9_]*$");

    public static Seq<Field> allFields(Class<?> cls){
        return allFieldCache.computeIfAbsent(cls, c -> {
            Seq<Field> out = new Seq<>();
            for(Class<?> k = c; k != null && k != Object.class; k = k.getSuperclass()){
                for(Field f : k.getDeclaredFields()){
                    try{
                        f.setAccessible(true);
                    }catch(Throwable ignored){
                        continue;
                    }
                    out.add(f);
                }
            }
            return out;
        });
    }

    /**
     * ★ 穿透"模组内部哈希表血量": 扫描单位对象图, 把血量字段与血量容器清零。
     *
     * <p>只处理两类明确的血量来源, 避免误伤其它状态:</p>
     * <ol>
     *   <li>名字是血量语义的数值字段 (health/hp/blood/life/vital/durability…),
     *       不处理 max/time/recent 这类字段;</li>
     *   <li>以该单位 (或它的 id) 为键的容器 —— {@code Map / ObjectMap /
     *       ObjectFloatMap / IntMap / IntFloatMap}, 把对应数值清零或移除条目。</li>
     * </ol>
     *
     * <p>性能: 只在整条击杀链全部失效时才调用; 字段列表按类缓存,
     * 深度限制为 1 层、对象数量上限 64。</p>
     *
     * @return true 表示确实改写到了东西 (调用方应再试一次击杀)
     */
    public static boolean purgeExternalHealthPools(Unit u){
        if(u == null) return false;
        try{
            java.util.IdentityHashMap<Object, Boolean> visited = new java.util.IdentityHashMap<>();
            boolean changed = purgeHealthIn(u, u, 0, visited);
            // 共享的 UnitType 上也可能挂着按单位 id 索引的血量台账
            if(u.type != null){
                changed |= purgeHealthIn(u.type, u, 1, visited);
            }
            return changed;
        }catch(Throwable ignored){
            return false;
        }
    }

    public static boolean purgeHealthIn(Object holder, Unit u, int depth, java.util.IdentityHashMap<Object, Boolean> visited){
        if(holder == null || depth > 1 || visited.size() > 64 || visited.put(holder, Boolean.TRUE) != null) return false;

        boolean changed = false;
        for(Field f : allFields(holder.getClass())){
            try{
                // 单位类型是全局共享对象: 引擎声明的字段 (health 等) 绝不能清零,
                // 否则该类型之后生成的单位血量全部变成 0。
                String owner = f.getDeclaringClass().getName();
                if(holder instanceof mindustry.type.UnitType
                    && (owner.startsWith("mindustry.") || owner.startsWith("arc."))) continue;

                Class<?> type = f.getType();
                String n = f.getName().toLowerCase(java.util.Locale.ROOT);
                boolean healthish = healthName.matcher(n).matches() && !n.contains("max");

                if(type == boolean.class){
                    if(healthish && f.getBoolean(holder)){
                        f.setBoolean(holder, false);
                        changed = true;
                    }
                    continue;
                }

                if(type == float.class || type == double.class || type == int.class || type == long.class){
                    if(healthish){
                        if(type == float.class) f.setFloat(holder, 0f);
                        else if(type == double.class) f.setDouble(holder, 0d);
                        else if(type == int.class) f.setInt(holder, 0);
                        else f.setLong(holder, 0L);
                        changed = true;
                    }
                    continue;
                }

                if(Number.class.isAssignableFrom(type)){
                    if(healthish && f.get(holder) != null){
                        Object zero = type == Double.class ? (Object)0d
                            : type == Long.class ? (Object)0L
                            : type == Integer.class ? (Object)0
                            : (Object)0f;
                        f.set(holder, zero);
                        changed = true;
                    }
                    continue;
                }

                Object value = f.get(holder);
                if(value == null) continue;

                // 容器: 只清与目标单位相关的条目; 字段名本身就是血量语义时清空全部数值
                if(zeroUnitEntries(value, u, healthish)){
                    changed = true;
                    continue;
                }

                // 再深入一层: 只看血量/状态/数据/池/管理类字段, 限制开销
                if(depth < 1 && !(value instanceof Unit) && !(value instanceof mindustry.type.UnitType)
                    && !(value instanceof Block) && !(value instanceof BulletType)
                    && (healthish || n.contains("data") || n.contains("state") || n.contains("attr")
                        || n.contains("status") || n.contains("pool") || n.contains("manager")
                        || n.contains("storage") || n.contains("holder") || n.contains("body"))){
                    changed |= purgeHealthIn(value, u, depth + 1, visited);
                }
            }catch(Throwable ignored){
            }
        }
        return changed;
    }

    /** 把容器里与目标单位关联的数值清零 (支持常见容器类型)。 */
    public static boolean zeroUnitEntries(Object container, Unit u, boolean zeroAll){
        boolean changed = false;
        try{
            if(container instanceof java.util.Map){
                java.util.Map.Entry<?, ?>[] entries = ((java.util.Map<?, ?>)container).entrySet().toArray(new java.util.Map.Entry[0]);
                for(java.util.Map.Entry<?, ?> e : entries){
                    if(zeroAll || keyMatches(e.getKey(), u) || holderUnit(e.getKey()) == u){
                        if(e.getValue() instanceof Number){
                            // 数值台账写成 0, 不删条目 —— 删掉往往会被对方当成"满血"重建
                            try{
                                ((java.util.Map)container).put(e.getKey(), 0f);
                            }catch(Throwable ignored){
                            }
                        }else{
                            // 对象台账 (监视表 / 快照 / 复活队列) 直接摘除
                            ((java.util.Map)container).remove(e.getKey());
                        }
                        changed = true;
                    }
                }
            }else if(container instanceof arc.struct.ObjectMap){
                arc.struct.ObjectMap map = (arc.struct.ObjectMap)container;
                java.util.ArrayList<Object> removeKeys = new java.util.ArrayList<>();
                for(Object o : map){
                    arc.struct.ObjectMap.Entry entry = (arc.struct.ObjectMap.Entry)o;
                    if(zeroAll || keyMatches(entry.key, u) || holderUnit(entry.key) == u){
                        if(entry.value instanceof Number){
                            entry.value = 0f;
                        }else{
                            removeKeys.add(entry.key);
                        }
                        changed = true;
                    }
                }
                for(Object k : removeKeys){
                    map.remove(k);
                }
            }else if(container instanceof arc.struct.ObjectFloatMap){
                arc.struct.ObjectFloatMap map = (arc.struct.ObjectFloatMap)container;
                if(zeroAll){
                    for(Object k : map.keys()){
                        map.put(k, 0f);
                        changed = true;
                    }
                }else{
                    java.util.ArrayList<Object> keys = new java.util.ArrayList<>();
                    for(Object k : map.keys()) keys.add(k);
                    for(Object k : keys){
                        if(keyMatches(k, u) || holderUnit(k) == u){
                            map.put(k, 0f);
                            changed = true;
                        }
                    }
                }
            }else if(container instanceof arc.struct.IntMap){
                arc.struct.IntMap map = (arc.struct.IntMap)container;
                if(map.containsKey(u.id)){
                    Object v = map.get(u.id);
                    if(v instanceof Number){
                        map.put(u.id, 0f);
                    }else{
                        map.remove(u.id);
                    }
                    changed = true;
                }
            }else if(container instanceof arc.struct.IntFloatMap){
                arc.struct.IntFloatMap map = (arc.struct.IntFloatMap)container;
                if(map.containsKey(u.id)){
                    map.put(u.id, 0f);
                    changed = true;
                }
            }else if(container instanceof arc.struct.IntIntMap){
                arc.struct.IntIntMap map = (arc.struct.IntIntMap)container;
                if(map.containsKey(u.id)){
                    map.put(u.id, 0);
                    changed = true;
                }
            }else if(container instanceof arc.struct.LongMap){
                arc.struct.LongMap map = (arc.struct.LongMap)container;
                if(map.containsKey(u.id)){
                    Object v = map.get(u.id);
                    if(v instanceof Number){
                        map.put(u.id, 0f);
                    }else{
                        map.remove(u.id);
                    }
                    changed = true;
                }
            }else if(container instanceof arc.struct.IntSet){
                if(((arc.struct.IntSet)container).contains(u.id)){
                    ((arc.struct.IntSet)container).remove(u.id);
                    changed = true;
                }
            }else if(container instanceof arc.struct.IntSeq){
                if(((arc.struct.IntSeq)container).removeValue(u.id)){
                    changed = true;
                }
            }else if(container instanceof arc.struct.FloatSeq){
                if(zeroAll){
                    ((arc.struct.FloatSeq)container).clear();
                    changed = true;
                }
            }else if(container instanceof arc.struct.Seq){
                arc.struct.Seq seq = (arc.struct.Seq)container;
                for(int i = seq.size - 1; i >= 0; i--){
                    Object e = seq.get(i);
                    if(e == u || holderUnit(e) == u){
                        seq.remove(i);
                        changed = true;
                    }
                }
            }else if(container instanceof arc.struct.ObjectSet){
                java.util.ArrayList<Object> items = new java.util.ArrayList<>();
                for(Object e : (arc.struct.ObjectSet)container) items.add(e);
                for(Object e : items){
                    if(e == u || holderUnit(e) == u){
                        ((arc.struct.ObjectSet)container).remove(e);
                        changed = true;
                    }
                }
            }else if(container instanceof java.util.Collection){
                java.util.ArrayList<Object> items = new java.util.ArrayList<>((java.util.Collection)container);
                for(Object e : items){
                    if(e == u || holderUnit(e) == u){
                        ((java.util.Collection)container).remove(e);
                        changed = true;
                    }
                }
            }
        }catch(Throwable ignored){
        }
        return changed;
    }

    public static boolean keyMatches(Object key, Unit u){
        if(key == null) return false;
        if(key == u) return true;
        if(key instanceof Number){
            return ((Number)key).longValue() == u.id;
        }
        return String.valueOf(u.id).equals(String.valueOf(key));
    }

    // ================= 全模组静态台账 (最末兜底) =================

    /** 声明了静态非基本类型字段的模组类 (只构建一次)。 */
    private static volatile Seq<Class<?>> modLedgerCache;

    /**
     * ★ 最末兜底: 扫描全部模组类的台账 (静态字段 + 管理器实例字段)。
     *
     * <p>有些实现不把血量放在单位身上, 而是放在模组自己的管理器里:
     * 可以是静态表, 也可以直接挂在模组主类/单例的<b>实例字段</b>上
     * (例如"单位 id → 隐藏血量"的哈希表)。表名/类名可以任意改。</p>
     *
     * <p>这里做两件事, 都不涉及任何模组名、类名或字段名:</p>
     * <ol>
     *   <li>遍历每个模组主类实例, 逐层扫描它持有的模组对象, 找到以本单位
     *       (实例 / id / holder) 为键的容器条目并处理;</li>
     *   <li>枚举全部模组 jar 内的类, 读取它们<b>自身声明</b>的静态非基本类型字段,
     *       容器直接清, 指向模组对象的静态引用继续深入一层。</li>
     * </ol>
     *
     * <p>数值条目写成 0 而不是删除 —— 删掉常被对方当成"满血"重建。</p>
     *
     * <p>开销很大, 只在第三层 (前面的击杀链全部失效) 时调用。</p>
     *
     * @return true 表示确实改写到了东西 (调用方应再试一次击杀)
     */
    public static boolean wipeAllModStatics(Unit u){
        if(u == null) return false;

        long startNanos = debugWipeStatics ? System.nanoTime() : 0L;
        boolean firstScan = modLedgerCache == null;
        int modCount = 0;
        boolean changed = false;

        // 1) 模组主类实例 (大量管理器把台账挂在主类对象上, 不是静态字段)
        try{
            for(mindustry.mod.Mods.LoadedMod mod : Vars.mods.list()){
                if(mod == null || mod.main == null) continue;
                modCount++;
                changed |= wipeManagerState(mod.main, u, 0, new java.util.IdentityHashMap<>());
            }
        }catch(Throwable ignored){
        }

        // 2) 全部模组类自身声明的静态字段
        Seq<Class<?>> classes = modLedgerClasses();
        for(int i = 0; i < classes.size; i++){
            Class<?> c = classes.get(i);
            try{
                for(Field f : c.getDeclaredFields()){
                    if(f.isSynthetic()) continue;
                    if(!java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                    if(f.getType().isPrimitive() || f.getType().isArray()) continue;

                    Object value;
                    try{
                        f.setAccessible(true);
                        value = f.get(null);
                    }catch(Throwable ignored){
                        continue;
                    }
                    if(value == null || value.getClass().isArray()) continue;

                    if(zeroUnitEntries(value, u, false)){
                        changed = true;
                    }else{
                        changed |= wipeManagerState(value, u, 1, new java.util.IdentityHashMap<>());
                    }
                }
            }catch(Throwable ignored){
            }
        }

        if(debugWipeStatics){
            long elapsed = System.nanoTime() - startNanos;
            wipeCalls++;
            wipeTotalNanos += elapsed;
            wipeMaxNanos = Math.max(wipeMaxNanos, elapsed);
            if(changed) wipeHits++;

            float ms = elapsed / 1_000_000f;
            // 命中或单次超过 2ms 时逐条打印; 其余情况只在每 100 次时汇总, 避免刷屏
            if(changed || elapsed >= 2_000_000L){
                Log.info("[PurgeService] wipeAllModStatics id=@ hit=@ mods=@ classes=@ firstScan=@ cost=@ms",
                    u.id, changed, modCount, classes.size, firstScan, ms);
            }
            if(wipeCalls % 100 == 0){
                Log.info("[PurgeService] wipe 压测: calls=@ hits=@ avg=@ms max=@ms classes=@",
                    wipeCalls, wipeHits,
                    (wipeTotalNanos / 1_000_000f) / wipeCalls,
                    wipeMaxNanos / 1_000_000f, classes.size);
            }
        }
        return changed;
    }

    /**
     * 深入一个模组对象 (主类 / 管理器 / 单例), 清掉以目标单位为键的台账条目。
     *
     * <p>只处理模组自定义类, 不碰引擎/框架对象; 递归深度上限 2, 对象上限 64。
     * 数值条目写成 0, 对象条目 (监视表 / 快照 / 复活队列) 直接摘除。</p>
     */
    public static boolean wipeManagerState(Object holder, Unit u, int depth,
                                       java.util.IdentityHashMap<Object, Boolean> visited){
        if(holder == null || depth > 2 || visited.size() > 64
            || visited.put(holder, Boolean.TRUE) != null) return false;

        String cn = holder.getClass().getName();
        if(cn.startsWith("mindustry.") || cn.startsWith("arc.") || cn.startsWith("java.")
            || cn.startsWith("javax.") || cn.startsWith("sun.") || cn.startsWith("jdk.")) return false;

        boolean changed = false;
        for(Field f : allFields(holder.getClass())){
            try{
                if(f.isSynthetic()) continue;
                if(java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;

                Class<?> decl = f.getDeclaringClass();
                String declName = decl.getName();
                if(declName.startsWith("mindustry.") || declName.startsWith("arc.")
                    || declName.startsWith("java.") || declName.startsWith("javax.")
                    || declName.startsWith("sun.") || declName.startsWith("jdk.")) continue;

                Object value = f.get(holder);
                if(value == null) continue;

                String n = f.getName().toLowerCase(java.util.Locale.ROOT);
                boolean healthish = healthName.matcher(n).matches() && !n.contains("max");

                if(zeroUnitEntries(value, u, healthish)){
                    changed = true;
                    continue;
                }

                if(value.getClass().isArray()){
                    if(!value.getClass().getComponentType().isPrimitive()
                        && zeroArray(value, u, false)){
                        changed = true;
                    }
                    continue;
                }

                // 只是普通模组对象就继续深入 (引擎对象 / 单位本身不递归)
                if(depth < 2
                    && !(value instanceof Unit)
                    && !(value instanceof mindustry.type.UnitType)
                    && !(value instanceof Block)
                    && !(value instanceof BulletType)
                    && !(value instanceof arc.graphics.Color)){
                    changed |= wipeManagerState(value, u, depth + 1, visited);
                }
            }catch(Throwable ignored){
            }
        }
        return changed;
    }

    /** 构建 "自身声明了静态非基本类型字段" 的模组类列表 (只构建一次)。 */
    public static Seq<Class<?>> modLedgerClasses(){
        Seq<Class<?>> cache = modLedgerCache;
        if(cache != null) return cache;

        Seq<Class<?>> out = new Seq<>();
        try{
            for(mindustry.mod.Mods.LoadedMod mod : Vars.mods.list()){
                if(mod == null || mod.file == null) continue;
                try{
                    java.io.File file = mod.file.file();
                    if(file == null) continue;
                    if(file.isFile()){
                        try(java.util.zip.ZipFile zip = new java.util.zip.ZipFile(file)){
                            java.util.Enumeration<? extends java.util.zip.ZipEntry> entries = zip.entries();
                            while(entries.hasMoreElements() && out.size < 30000){
                                String path = entries.nextElement().getName();
                                if(!path.endsWith(".class") || path.startsWith("META-INF/")
                                    || path.endsWith("module-info.class")) continue;
                                addLedgerClass(out, path.substring(0, path.length() - 6).replace('/', '.'), mod.loader);
                            }
                        }
                    }else if(file.isDirectory()){
                        collectLedgerClasses(out, file, file, mod.loader);
                    }
                }catch(Throwable ignored){
                }
            }
        }catch(Throwable ignored){
        }

        cache = out;
        modLedgerCache = cache;
        return cache;
    }

    private static void collectLedgerClasses(Seq<Class<?>> out, java.io.File root, java.io.File dir, ClassLoader loader){
        if(out.size >= 30000) return;
        java.io.File[] files = dir.listFiles();
        if(files == null) return;
        for(java.io.File f : files){
            if(f.isDirectory()){
                collectLedgerClasses(out, root, f, loader);
            }else if(f.getName().endsWith(".class") && !f.getName().equals("module-info.class")){
                try{
                    String rel = root.toURI().relativize(f.toURI()).getPath();
                    addLedgerClass(out, rel.substring(0, rel.length() - 6).replace('/', '.'), loader);
                }catch(Throwable ignored){
                }
            }
        }
    }

    /** 加载类 (不初始化), 只保留自身声明了静态非基本类型字段的类。 */
    private static void addLedgerClass(Seq<Class<?>> out, String name, ClassLoader loader){
        try{
            if(name.startsWith("mindustry.") || name.startsWith("arc.")
                || name.startsWith("java.") || name.startsWith("javax.")) return;

            ClassLoader cl = loader == null ? PurgeService.class.getClassLoader() : loader;
            Class<?> c = Class.forName(name, false, cl);

            for(Field f : c.getDeclaredFields()){
                if(java.lang.reflect.Modifier.isStatic(f.getModifiers())
                    && !f.getType().isPrimitive() && !f.getType().isArray()){
                    out.add(c);
                    return;
                }
            }
        }catch(Throwable ignored){
        }
    }

    /** 注入过量伤害: maxHealth + 1000, 再分 5 段补写 maxHealth/5。 */
    public static void applyOverkillDamage(Unit u){
        try{
            float max = u.maxHealth();
            u.health -= max + 1000f;
            float chunk = max / 5f;
            for(int i = 0; i < 5; i++){
                u.health -= chunk;
            }
        }catch(Throwable ignored){
        }
    }

    /** 空控制器: 不移动、不开火、不参与 AI。 */
    private static final UnitController idleController = new UnitController(){
        @Override
        public void unit(Unit unit){
        }

        @Override
        public Unit unit(){
            return null;
        }
    };

    /**
     * 停掉单位的控制器与全部武器状态。
     *
     * <p>先把控制器换成空控制器, 再清空每个 WeaponMount 的装填、蓄力、热量、
     * 开火标记与当前弹体, 最后把速度归零。这样即使外部逻辑仍在 update 它,
     * 它也不会再瞄准、开火或移动。</p>
     */
    public static void stopUnit(Unit u){
        if(u == null) return;

        try{
            u.controller(idleController);
        }catch(Throwable ignored){
        }

        try{
            if(u.mounts != null){
                for(mindustry.entities.units.WeaponMount m : u.mounts){
                    if(m == null) continue;
                    m.reload = 0f;
                    m.heat = 0f;
                    m.charging = false;
                    m.charge = 0f;
                    m.warmup = 0f;
                    m.smoothReload = 0f;
                    m.shoot = false;
                    m.allowShootEffects = false;
                    m.target = null;
                    if(m.bullet != null){
                        try{
                            m.bullet.remove();
                        }catch(Throwable ignored){
                        }
                        m.bullet = null;
                    }
                }
            }
        }catch(Throwable ignored){
        }

        try{
            u.isShooting = false;
        }catch(Throwable ignored){
        }
        try{
            u.vel.setZero();
        }catch(Throwable ignored){
        }
    }

    /** 清除常见的防秒杀/死亡拒绝字段 (通用字段名, 不区分模组)。 */
    public static void clearProtectionFields(Unit u){
        Class<?> clazz = u.getClass();
        setUnitField(u, clazz, "lastHealth", 0f);
        setUnitField(u, clazz, "trueHealth", 0f);
        setUnitField(u, clazz, "immunity", 0f);
        setUnitField(u, clazz, "rogueDamageResist", 0f);
        setUnitField(u, clazz, "parryTime", 0f);
        setUnitField(u, clazz, "damageTaken", 0f);
        setUnitField(u, clazz, "invFrames", 0f);
        // trueMaxHealth 压到 1 而不是 0: 保持 health/maxHealth 比例可计算, 避免除零 NaN
        setUnitField(u, clazz, "trueMaxHealth", 1f);
    }

    /** 把单位身上指定名字的 float 字段设为给定值 (找不到/不可写时静默跳过)。 */
    public static void setUnitField(Unit u, Class<?> clazz, String name, float value){
        try{
            java.lang.reflect.Field f = findField(clazz, name);
            if(f != null && f.getType() == float.class) f.setFloat(u, value);
        }catch(Throwable ignored){
        }
    }

    /** 把单位身上指定名字的 boolean 字段设为给定值 (找不到/不可写时静默跳过)。 */
    public static void setUnitBoolField(Unit u, Class<?> clazz, String name, boolean value){
        try{
            java.lang.reflect.Field f = findField(clazz, name);
            if(f != null && f.getType() == boolean.class) f.setBoolean(u, value);
        }catch(Throwable ignored){
        }
    }

    /** 取出注册表元素所引用的单位 (元素本身就是单位, 或元素带有 unit 字段)。 */
    public static Object holderUnit(Object holder){
        if(holder == null) return null;
        if(holder instanceof Unit) return holder;
        try{
            java.lang.reflect.Field f = findField(holder.getClass(), "unit");
            return f == null ? null : f.get(holder);
        }catch(Throwable ignored){
            return null;
        }
    }

    /** 最终兜底: 直接从实体组里摘除单位。 */
    public static void hardRemove(Unit u){
        boolean wasAdded = false;
        try{
            wasAdded = u.isAdded();
        }catch(Throwable ignored){
        }

        try{
            setUnitBoolField(u, u.getClass(), "added", false);
            // 只有单位仍挂在世界里才需要扣队伍计数/通知控制器,
            // 已正常移除的单位再扣一次会让队伍人数变成负数。
            if(wasAdded){
                try{
                    u.team.data().updateCount(u.type, -1);
                }catch(Throwable ignored){
                }
                try{
                    UnitController c = u.controller();
                    if(c != null) c.removed(u);
                }catch(Throwable ignored){
                }
            }
        }catch(Throwable ignored){
        }

        try{
            Groups.unit.remove(u);
        }catch(Throwable ignored){
        }
        try{
            Groups.all.remove(u);
        }catch(Throwable ignored){
        }
        try{
            Groups.draw.remove((Drawc)u);
        }catch(Throwable ignored){
        }
    }

    /** 递归查找字段 (包括父类)。★ 结果按类缓存, 避免每次湮灭都做一遍类层级扫描。 */
    public static java.lang.reflect.Field findField(Class<?> clazz, String name){
        Map<String, Field> cache = findFieldCache.computeIfAbsent(clazz, c -> new HashMap<>());
        if(cache.containsKey(name)) return cache.get(name);

        Field found = null;
        Class<?> cur = clazz;
        while(cur != null){
            try{
                Field f = cur.getDeclaredField(name);
                f.setAccessible(true);
                found = f;
                break;
            }catch(NoSuchFieldException e){
                cur = cur.getSuperclass();
            }catch(Throwable ignored){
                break;
            }
        }
        cache.put(name, found);
        return found;
    }

}
