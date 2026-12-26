package zzw.util;

import arc.Events;
import arc.math.Mathf;
import arc.struct.IntMap;
import arc.struct.IntSet;
import arc.struct.ObjectSet;
import arc.struct.Seq;
import arc.util.Interval;
import arc.util.Log;
import arc.util.Time;
import arc.util.Tmp;
import mindustry.Vars;
import mindustry.game.EventType;
import mindustry.gen.Building;
import mindustry.gen.Entityc;
import mindustry.gen.Groups;
import mindustry.gen.Healthc;
import mindustry.gen.Unit;
import zzw.content.units.effects.ParticleFx;

import java.lang.reflect.Field;

/**
 * 全局防作弊管理器 —— PU132 {@code unity.mod.AntiCheat} 的纯 Java 移植版。
 *
 * <p>PU132 用一个全局 {@code Unity.antiCheat} 实例统管 End 阵营单位的防作弊。
 * 本模组是纯 Java mod (不能用 mixin / @EntityComponent), 因此把该管理器整体
 * 改写成一个静态工具类, 机制、节奏与判定顺序与 PU132 保持完全一致。</p>
 *
 * <p>包含四套子系统 (对照 PU132 内部类):</p>
 * <ul>
 *   <li><b>UnitQueue</b> —— 受保护单位登记表。被外部强行从实体组剔除的单位,
 *       每 15 帧校验一次并 {@code add()} 写回世界; 同时周期性地强制 {@code update()},
 *       防止被"时间停止"类作弊卡住。</li>
 *   <li><b>BuildingQueue</b> —— 受保护建筑登记表 (与 {@link AntiCheatBuildings} 合并,
 *       后者现已委托到本类)。每 15 帧检查一次地块, 建筑被抹掉/被覆盖/被拆除时写回。</li>
 *   <li><b>EntitySampler</b> —— 血量采样。被采样实体若在一段时间内血量不降反升
 *       (且未被"已验证"排除), 累计 5 次后走 {@link #purgeEntity} 抹除,
 *       用于反"锁血/回血"作弊。</li>
 *   <li><b>DisableRegenStatus</b> —— 流血 (禁回血) 状态。被标记的单位在持续时间内
 *       血量一旦上涨就被立刻扣回, 并播放 endRegenDisable 粒子。</li>
 * </ul>
 *
 * <p>另外提供静态 {@link #annihilateEntity(Entityc, boolean)}: 把一个单位/建筑
 * 从全部实体组里剥离 (但对象本身不销毁, 供切割特效继续绘制)。</p>
 *
 * <p>★ 与 PU132 的差异 (仅适配层面, 不改机制):</p>
 * <ul>
 *   <li>{@code Unity.antiCheat} 单例 → 本类静态方法;</li>
 *   <li>{@code Triggers.listen(Trigger.update)} → {@link EventType.Trigger#update};</li>
 *   <li>对象池 {@code Pools.obtain/free} → 直接 new (数量极少, 无性能收益, 避免池 API 差异);</li>
 *   <li>PU132 的 WormDefaultUnit 段单位清理分支 → 本模组段单位体系不同, 未移植;</li>
 *   <li>v160 无 {@code Unit.clearCommand()}, 已去除该调用。</li>
 * </ul>
 */
public class AntiCheat{
    /** 15 帧校验节拍。 */
    private static final Interval timer = new Interval();
    /** 受保护单位登记表。 */
    private static final Seq<UnitQueue> unitSeq = new Seq<>();
    /** 受保护建筑登记表。 */
    private static final Seq<BuildingQueue> buildingSeq = new Seq<>();
    /** 血量采样表 (与 samplerMap 同步维护)。 */
    private static final Seq<EntitySampler> sampler = new Seq<>();
    private static final IntMap<EntitySampler> samplerMap = new IntMap<>(409);
    /** 每轮校验复用的实体集合 (避免 O(单位数 × 保护数) 的双重遍历)。 */
    private static final ObjectSet<Unit> presentUnits = new ObjectSet<>(256);
    /** 豁免 id 集合 (受保护单位/建筑不参与采样与流血)。 */
    private static final IntSet exclude = new IntSet(204);

    /** 血量采样调试开关: -Dzzw.debugSampler=true 时打印惩罚/豁免/抹除日志。 */
    public static boolean debugSampler = Boolean.getBoolean("zzw.debugSampler");
    /** 连续异常采样达到该次数后抹除 (与文档中的"累计 5 次"保持一致)。 */
    private static final int maxSamplerPenalties = 5;
    /** 一次"已验证伤害"后的豁免窗口 (帧), 期间不累计惩罚 (与 PU132 一致: 2 秒)。 */
    private static final float verifyExemptFrames = 2f * 60f;

    /** 流血状态表 (与 statusMap 同步维护)。 */
    private static final Seq<DisableRegenStatus> status = new Seq<>();
    private static final IntMap<DisableRegenStatus> statusMap = new IntMap<>(204);

    private static float lastTime = 0f;
    private static boolean hooked = false;

    /** 反射缓存的 {@code UnitEntity.added} 字段 (v160 为 protected)。 */
    private static Field addedField;
    /** Building.added 反射缓存 (v160 为 protected)。 */
    private static Field buildingAddedField;

    /** 挂载事件回调并清空登记表 (幂等, 多次调用只生效一次)。 */
    public static void setup(){
        if(hooked) return;
        hooked = true;

        Events.run(EventType.Trigger.update, AntiCheat::update);

        Events.on(EventType.ResetEvent.class, event -> {
            exclude.clear();
            unitSeq.clear();
            buildingSeq.clear();
            sampler.clear();
            samplerMap.clear();
            status.clear();
            statusMap.clear();
            presentUnits.clear();
            // ★ 跨局清理: 哈希血量台账 / 复活封印按实体 id 索引, 不清理会残留到下一局,
            //   遇到 id 复用会读到上一局的旧血量 (错误复活/错误秒杀)。
            zzw.content.units.anticheat.EndHealthLedger.clear();
            PurgeSeal.clearAll();
            lastTime = 0f;
        });
    }

    // ==================================================================
    // annihilateEntity —— 把实体从所有实体组中剥离
    // ==================================================================

    public static void annihilateEntity(Entityc entity, boolean override){
        annihilateEntity(entity, override, false);
    }

    /**
     * 把实体从全部实体组里移除, 但不销毁对象本身。
     *
     * @param entity   目标实体
     * @param override true 时同时从防作弊登记表注销
     * @param setNaN   true 时把坐标/朝向置为 NaN (彻底破坏作弊状态)
     */
    public static void annihilateEntity(Entityc entity, boolean override, boolean setNaN){
        Groups.all.remove(entity);

        if(entity instanceof mindustry.gen.Drawc draw) Groups.draw.remove(draw);
        if(entity instanceof mindustry.gen.Syncc sync) Groups.sync.remove(sync);

        if(entity instanceof Unit unit){
            if(override) removeUnit(unit);
            // ★ 台账按实体 id 索引, 湮灭后必须注销, 否则 id 复用会读到残留血量
            zzw.content.units.anticheat.EndHealthLedger.remove(unit);

            // v160 added 为 protected, 只能反射置回 false
            setAddedFalse(unit);

            if(setNaN){
                unit.x = unit.y = unit.rotation = Float.NaN;
                for(mindustry.entities.units.WeaponMount mount : unit.mounts){
                    mount.reload = Float.NaN;
                }
            }

            unit.team.data().updateCount(unit.type, -1);
            unit.controller().removed(unit);

            Groups.unit.remove(unit);
            if(Vars.net.client()){
                Vars.netClient.addRemovedEntity(unit.id);
            }

            for(mindustry.entities.units.WeaponMount mount : unit.mounts){
                if(mount.bullet != null){
                    mount.bullet.time = mount.bullet.lifetime;
                    mount.bullet = null;
                }
                if(mount.sound != null){
                    mount.sound.stop();
                }
            }
        }

        if(entity instanceof Building building){
            Groups.build.remove(building);
            building.tile.remove();
            if(override) removeBuilding(building);
            if(setNaN){
                building.x = building.y = Float.NaN;
            }
            // v160 的 Building 没有 sound 循环音效字段, 无需停止;
            // v160 added 为 protected, 只能反射置回 false (与 unit 分支一致)
            setAddedFalse(building);
        }
    }

    /**
     * 反作弊抹除入口: 走 {@link PurgeService} 的完整击杀链, 再注销采样/保护登记。
     *
     * <p>与 {@link #annihilateEntity(Entityc, boolean)} 的区别: 本方法会真正
     * 击杀/销毁目标; 后者只把实体从实体组剥离, 供切割特效继续绘制。</p>
     */
    public static void purgeEntity(Entityc entity){
        if(entity == null) return;
        if(!PurgeService.canMutate()) return;

        PurgeService.purgeNow(entity, null);

        if(entity instanceof Unit unit){
            removeUnit(unit);
            // 台账按实体 id 索引, 湮灭后必须注销, 否则 id 复用会读到残留血量
            zzw.content.units.anticheat.EndHealthLedger.remove(unit);
            setAddedFalse(unit);

            try{
                for(mindustry.entities.units.WeaponMount mount : unit.mounts){
                    if(mount.bullet != null) mount.bullet = null;
                    if(mount.sound != null) mount.sound.stop();
                }
            }catch(Throwable ignored){
            }

            try{
                Groups.all.remove(unit);
                Groups.draw.remove(unit);
                Groups.sync.remove(unit);
                Groups.unit.remove(unit);
            }catch(Throwable ignored){
            }

            if(Vars.net.client()){
                Vars.netClient.addRemovedEntity(unit.id);
            }
        }else if(entity instanceof Building building){
            removeBuilding(building);
            try{
                Groups.build.remove(building);
                if(building.tile != null && building.tile.build == building){
                    building.tile.remove();
                }
            }catch(Throwable ignored){
            }
            setAddedFalse(building);
        }
    }

    /** 反射把 {@code Building.added} 置为 false (v160 为 protected)。 */
    private static void setAddedFalse(Building building){
        try{
            if(buildingAddedField == null){
                buildingAddedField = mindustry.gen.Building.class.getDeclaredField("added");
                buildingAddedField.setAccessible(true);
            }
            buildingAddedField.setBoolean(building, false);
        }catch(Exception ignored){
            // 反射失败也不影响主体流程
        }
    }

    /** 反射把 {@code UnitEntity.added} 置为 false。 */
    private static void setAddedFalse(Unit unit){
        try{
            if(addedField == null){
                addedField = mindustry.gen.UnitEntity.class.getDeclaredField("added");
                addedField.setAccessible(true);
            }
            addedField.setBoolean(unit, false);
        }catch(Exception ignored){
            // 反射失败也不影响主体流程
        }
    }

    // ==================================================================
    // 主循环
    // ==================================================================

    private static void update(){
        if(Vars.state.isPaused()) return;

        // ---- 每 15 帧: 校验登记表 + 采样衰减 ----
        if(timer.get(15f)){
            if(!unitSeq.isEmpty() || !buildingSeq.isEmpty()){
                // 单位: 先把 Groups.all 里的单位收进集合, 再逐个保护单位 O(1) 判存。
                // 旧实现是"遍历 Groups.all × 遍历 unitSeq"的 O(n×m), 保护单位多时开销爆炸。
                presentUnits.clear();
                for(Entityc e : Groups.all){
                    if(e instanceof Unit u) presentUnits.add(u);
                }

                // 不在实体组里的单位 → 重新 add() 写回世界
                for(UnitQueue u : unitSeq){
                    u.allAdded = presentUnits.contains(u.unit);
                    u.inWorld = u.allAdded;
                    if(!u.allAdded && !u.removed) u.unit.add();
                    u.counter++;
                }

                // ★ 建筑: v160.1 的 {@code Building.add()} 只把建筑登记到 Groups.build,
                //   建筑<b>不再出现在 Groups.all 里</b> (已用 v160.1 字节码确认)。
                //   旧实现沿用 Groups.all 判定 → 每 15 帧都认定"建筑已被抹掉", 于是对
                //   同一座建筑反复调用 tile.setBlock(); 该调用会走 init():
                //   {@code power.init = false; new PowerGraph().add(build);} —— 建筑被摘到
                //   一个全新的电力图里, 电力节点那一侧的图不再包含它 (节点与建筑就此
                //   断连, 需要手动重连), 同时整座建筑的运行状态被重置。
                //   这就是"炮台一直在刷新自身状态 → 电力节点连上后很快自动断开、
                //   交互失效"的根因。改为直接看地块: 只有地块上已经不是本建筑
                //   (被拆除 / 被抹掉 / 被别的方块覆盖) 时才写回。
                for(BuildingQueue b : buildingSeq){
                    if(b.removed) continue;
                    Building build = b.build;
                    if(build.tile != null && build.tile.build != build){
                        build.tile.setBlock(build.block, build.team, build.rotation, () -> build);
                    }
                    b.counter++;
                }

                // 清理已注销项
                unitSeq.removeAll(u -> u.removed);
                buildingSeq.removeAll(b -> b.removed);
            }

            // ★ 采样衰减 / 到期回收必须独立于保护登记表执行。
            //   旧实现放在 (!unitSeq.isEmpty() || !buildingSeq.isEmpty()) 内部,
            //   当没有受保护单位/建筑时采样窗口永不衰减, 豁免与惩罚都会卡死。
            for(int i = sampler.size - 1; i >= 0; i--){
                EntitySampler es = sampler.get(i);
                es.excludeDuration -= 15f;
                es.duration -= 15f;
                if(es.duration <= 0f && es.excludeDuration <= 0f){
                    sampler.remove(i);
                    samplerMap.remove(es.entity.id());
                }
            }
        }

        // ---- 每帧 (Time.time 去重): 强制 update 受保护单位 + 推进流血状态 ----
        if(Time.time > lastTime){
            // ★ 只对单位做强制 update: v160 的建筑由 Logic 通过 Groups.build 正常
            //   每帧更新, 这里再补一次会让 updateTile 一帧跑两遍 (眼睛装填计时、
            //   内部 Interval 全部翻倍), 属于纯粹的性能与逻辑浪费。
            for(UnitQueue u : unitSeq){
                // ★ 只补更新"上一轮校验时不在实体组里"的单位。
                //   旧实现 u.counter > 10 会让所有保护单位在出生 150 帧后每帧被 update 两次
                //   (引擎一次 + 这里一次), 移速/射速直接翻倍, 属于严重的副作用。
                if(!u.removed && !u.inWorld) u.unit.update();
            }
            for(int i = status.size - 1; i >= 0; i--){
                DisableRegenStatus s = status.get(i);
                s.update();
                if(s.duration <= 0f || !s.unit.isValid()){
                    status.remove(i);
                    statusMap.remove(s.unit.id);
                }
            }
            lastTime = Time.time;
        }
    }

    // ==================================================================
    // 流血 (禁回血) 状态
    // ==================================================================

    /** 子弹造成伤害后回报血量差 (delta < 0 时累加到流血状态台账)。 */
    public static void notifyDamage(int unitId, float delta){
        if(delta > 0) return;
        DisableRegenStatus s = statusMap.get(unitId);
        if(s != null){
            s.lastHealth += delta;
        }
    }

    /** 给单位施加/刷新流血状态 (持续期间血量不许上涨)。 */
    public static void applyStatus(Unit unit, float duration){
        if(exclude.contains(unit.id)) return;
        DisableRegenStatus s = statusMap.get(unit.id);

        if(s != null){
            s.duration = Math.max(s.duration, duration);
        }else{
            DisableRegenStatus ns = new DisableRegenStatus();
            ns.unit = unit;
            ns.lastHealth = unit.health;
            ns.duration = duration;
            status.add(ns);
            statusMap.put(unit.id, ns);
        }
    }

    // ==================================================================
    // 血量采样 (反锁血/回血)
    // ==================================================================

    public static void samplerAdd(Healthc entity){
        samplerAdd(entity, false);
    }

    /**
     * 采样一个实体。
     *
     * @param verified true = 本次伤害"确实生效"(血量下降), 把实体加入豁免期
     *                 并清空累计惩罚, 避免误判; false = 走作弊判定,
     *                 若血量不降反升累计 penalty。
     */
    public static void samplerAdd(Healthc entity, boolean verified){
        float healthNow = entity.health();
        if(!verified){
            if(exclude.contains(entity.id())) return;
            EntitySampler ent = samplerMap.get(entity.id());
            if(ent != null){
                if(healthNow >= ent.lastHealth && ent.excludeDuration <= 0f){
                    ent.duration = Math.max(30f, ent.duration);
                    ent.penalty++;
                    if(debugSampler){
                        Log.info("[AntiCheat] 采样异常 id=@ health=@ last=@ penalty=@/@",
                            entity.id(), healthNow, ent.lastHealth, ent.penalty, maxSamplerPenalties);
                    }
                    if(ent.penalty >= maxSamplerPenalties){
                        Log.warn("[AntiCheat] 采样判定作弊, 抹除 id=@ health=@ last=@",
                            entity.id(), healthNow, ent.lastHealth);
                        // ★ 走 PurgeService 完整击杀链, 并清理豁免 id / 保护登记,
                        //   否则旧 id 会一直留在 exclude 里, 后续复用该 id 的新单位会被误当成"已豁免"。
                        purgeEntity(entity);
                        samplerMap.remove(entity.id());
                        sampler.remove(ent);
                        return;
                    }
                }
                // ★ 刷新采样基准: 旧实现从不更新 lastHealth, 永远拿"首次登记血量"比较,
                //   一旦目标受过一次伤就再也检测不到回血/锁血。
                ent.lastHealth = healthNow;
                return;
            }
            EntitySampler s = new EntitySampler();
            s.entity = entity;
            s.duration = 2f * 60f;
            s.lastHealth = healthNow;
            sampler.add(s);
            samplerMap.put(entity.id(), s);
        }else{
            EntitySampler ent = samplerMap.get(entity.id());
            if(ent != null){
                // ★ 豁免窗口: 已验证伤害后 3 秒内不再累计惩罚, 同时清空历史惩罚,
                //   避免"真实受伤 → 短窗口 → 再次采样"被误判为锁血。
                ent.excludeDuration = Math.max(ent.excludeDuration, verifyExemptFrames);
                ent.penalty = 0;
                ent.lastHealth = healthNow;
                if(debugSampler){
                    Log.info("[AntiCheat] 采样豁免 id=@ health=@ frames=@",
                        entity.id(), healthNow, verifyExemptFrames);
                }
            }else{
                EntitySampler s = new EntitySampler();
                s.entity = entity;
                s.excludeDuration = verifyExemptFrames;
                s.duration = 0f;
                s.lastHealth = healthNow;
                sampler.add(s);
                samplerMap.put(entity.id(), s);
            }
        }
    }

    // ==================================================================
    // 单位 / 建筑登记
    // ==================================================================

    public static void removeBuilding(Building building){
        exclude.remove(building.id);
        for(BuildingQueue bq : buildingSeq){
            if(bq.build == building) bq.removed = true;
        }
    }

    public static void removeUnit(Unit unit){
        exclude.remove(unit.id);
        for(UnitQueue uq : unitSeq){
            if(uq.unit == unit) uq.removed = true;
        }
    }

    public static void addBuilding(Building build){
        if(exclude.add(build.id)){
            buildingSeq.add(new BuildingQueue(build));
        }
    }

    public static void addUnit(Unit unit){
        if(exclude.add(unit.id)){
            unitSeq.add(new UnitQueue(unit));
        }
    }

    // ==================================================================
    // 内部数据结构
    // ==================================================================

    static class EntitySampler{
        Healthc entity;
        float duration, excludeDuration = 0f, lastHealth;
        int penalty = 0;
    }

    static class UnitQueue{
        Unit unit;
        boolean allAdded = true;
        /** 上一轮 15 帧校验时是否仍在 Groups.all 中 (用于只对失联单位补 update)。 */
        boolean inWorld = true;
        int counter = 0;
        boolean removed = false;

        UnitQueue(Unit unit){
            this.unit = unit;
        }
    }

    static class BuildingQueue{
        Building build;
        int counter = 0;
        boolean removed = false;

        BuildingQueue(Building build){
            this.build = build;
        }
    }

    static class DisableRegenStatus{
        Unit unit;
        float lastHealth;
        float duration;

        void update(){
            if(unit.health == Float.POSITIVE_INFINITY || Float.isNaN(unit.health)){
                unit.health = unit.maxHealth == Float.POSITIVE_INFINITY || Float.isNaN(unit.maxHealth) ? 800000f : unit.maxHealth;
            }
            float delta = unit.health - lastHealth;
            if(delta > 0){
                unit.health -= delta;
            }
            if(unit.health <= 0f) unit.damage(0f);

            if(Mathf.chanceDelta(0.19f)){
                Tmp.v1.rnd(Mathf.range(unit.type.hitSize / 2f));
                ParticleFx.endRegenDisable.at(unit.x + Tmp.v1.x, unit.y + Tmp.v1.y);
            }

            lastHealth = unit.health;
            duration -= Time.delta;
        }
    }
}