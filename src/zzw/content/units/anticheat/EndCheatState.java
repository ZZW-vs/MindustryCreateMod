package zzw.content.units.anticheat;

import arc.math.Interp;
import arc.math.Mathf;
import arc.util.Time;
import arc.util.Tmp;
import mindustry.Vars;
import mindustry.entities.units.WeaponMount;
import mindustry.game.Team;
import mindustry.gen.Unit;

/**
 * End 阵营单位防作弊运行态 (PU132 {@code EndComp} 的纯 Java 组合版)。
 *
 * <p>PU132 用 {@code @EntityComponent EndComp} 把运行态和逻辑混入每个 End 单位;
 * 本模组的实体必须分别 {@code extends LegsUnit / UnitEntity / DecorationUnitEntity},
 * 无法共用基类, 因此把运行态 + 扣血管线收敛到本类, 各实体<b>组合持有</b>一个实例,
 * 只负责把 {@code add/update/damage/kill/destroy/impulse/heal} 转发进来。</p>
 *
 * <p>★ 血量模型 (PU132 同步模型):</p>
 * <ul>
 *   <li>台账 {@code trueHealth} 是唯一权威血量, 每帧与 {@link EndHealthLedger} 互为备份,
 *       外部把字段清零/写 NaN 时会按台账补回;</li>
 *   <li>显示血量 {@code Unit.health} <b>始终跟随台账</b> (高于台账就砍到台账,
 *       被清零就按台账补回), 不存在"显示血先归零"的第二条血轨;</li>
 *   <li>台账 ≤ 0 的瞬间触发复活判定 (不依赖显示血归零)。</li>
 * </ul>
 *
 * <p>★ 扣血管线 (复刻 PU132 EndComp.damage 的结构, 只对超量部分做曲线):</p>
 * <ol>
 *   <li>无敌帧门控: 当前槽位未冷却 → 完全免伤;</li>
 *   <li>单次上限: {@code applied = min(amount, maxDamageTaken)};</li>
 *   <li>抗性累积: 超过 {@code resistStart} 的部分累加进 {@code resist};</li>
 *   <li>曲线衰减: <b>只对超出单次上限的超量部分</b>按 {@code curveType} 衰减
 *       (不再把整次伤害归零);</li>
 *   <li>抗性缩放: {@code applied /= resist * resistScl + 1};</li>
 *   <li>护甲/护盾/减伤后<b>只扣台账</b>, 显示血量随后同步台账;</li>
 *   <li>占用一个无敌帧槽位 (轮询), 台账 ≤ 0 → 复活或真死。</li>
 * </ol>
 *
 * <p>★ 复活 (用户加强): {@code reviveLimit} 次以内, 台账回充到
 * {@code trueMaxHealth * 25%}, 播放红色蓄力特效, 清空速度与全部武器装填状态,
 * 并给所有无敌帧槽位填满 {@code REVIVE_INVULNERABLE_TIME}; 额度用尽或被
 * {@link zzw.util.PurgeSeal} 封印 → 真死。</p>
 */
public class EndCheatState{
    /** 无事件 (伤害已正常结算 / 无需额外处理)。 */
    public static final int NONE = 0;
    /** 已复活 (调用方不要再走原版死亡链)。 */
    public static final int REVIVED = 1;
    /** 复活额度用尽或已被封印 (调用方必须走原版死亡链)。 */
    public static final int FATAL = 2;

    private static final Interp defaultCurve = new Interp.Pow(2);

    /** 单位配置的防作弊参数 (UnitType.antiCheatType); null = 用默认比例。 */
    private EndCheatVars ac;

    /** 内部血量台账 (权威值)。 */
    private float trueHealth, trueMaxHealth;
    /** 所属阵营 (PU132 trueTeam): 被作弊改队后, 台账充足时强制恢复原阵营。 */
    private Team trueTeam;

    /** 怒气: 加速武器装填 + 加速移动 (PU132 aggression)。 */
    private float aggression = 0f, aggressionTime = 0f;
    /** 多槽位无敌帧 (PU132 invFrames / invIndex / invTimer)。 */
    private float[] invFrames = new float[0];
    private int invIndex = 0;
    private float invTimer = 0f;
    /** 抗性累积 (PU132 resist / resistMax / resistTime)。 */
    private float resist = 0f, resistMax = 0f, resistTime = 0f;

    /** 已使用的复活次数。 */
    private int revivesUsed = 0;
    /** "受伤过快"统计: 窗口起点与窗口内累计原始伤害 (用户加强)。 */
    private float fastDamageStart = 0f, fastDamage = 0f;
    /** 是否已完成首次初始化 (区分首次出生与"被移出后重新 add")。 */
    private boolean initialized = false;

    // ==================================================================
    // 生命周期
    // ==================================================================

    /** 首次出生 / 重新加入世界时调用 (对应 PU132 EndComp.add)。 */
    public void add(Unit unit){
        EndCheatVars cfg = null;
        if(unit.type instanceof zzw.content.type.UnityUnitType ut && ut.antiCheatType != null){
            cfg = ut.antiCheatType;
        }
        ac = cfg;
        int slots = Math.max(1, cfg != null ? cfg.invincibilityArray : 4);

        if(!initialized){
            // 首次出生: 用实体当前血量作为台账初值 (读档时保留存档血量, 不会回满)
            float seedHealth = unit.health > 0f ? unit.health : unit.type.health;
            float seedMax = unit.maxHealth > 0f ? unit.maxHealth : unit.type.health;
            trueHealth = Math.min(seedHealth, seedMax);
            trueMaxHealth = seedMax;
            trueTeam = unit.team;
            invFrames = new float[slots];
            revivesUsed = 0;
            fastDamageStart = 0f;
            fastDamage = 0f;
            initialized = true;
        }else{
            // ★ 重新加入世界: 从台账恢复, 绝不回满血 / 重置复活次数
            //   (否则"移出再添加"就是无限回血作弊)。
            trueHealth = EndHealthLedger.get(unit, trueHealth);
            if(trueTeam == null) trueTeam = unit.team;
            if(invFrames.length == 0) invFrames = new float[slots];
        }
        if(Float.isNaN(trueMaxHealth) || trueMaxHealth <= 0f) trueMaxHealth = unit.maxHealth;
        EndHealthLedger.put(unit, trueHealth);
    }

    /** 真实死亡 / 销毁时调用: 注销台账与全局保护登记。 */
    public void release(Unit unit){
        EndHealthLedger.remove(unit);
        zzw.util.AntiCheat.removeUnit(unit);
    }

    // ==================================================================
    // 每帧
    // ==================================================================

    /**
     * 每帧防作弊更新 (对应 PU132 EndComp.update + 用户的复活触发点)。
     *
     * @return {@link #NONE} / {@link #REVIVED} / {@link #FATAL}
     */
    public int update(Unit unit){
        if(!unit.isAdded()) return NONE;

        // 阵营恢复 (PU132): 被作弊改队后, 只要台账仍充足就强制恢复原阵营
        if(trueTeam != null && unit.team != trueTeam && trueHealth >= Math.max(trueMaxHealth / 100f, 150f)){
            unit.team = trueTeam;
        }

        // 台账回填: 外部把本地字段清零/写 NaN 时按哈希台账恢复
        float ledger = EndHealthLedger.get(unit, trueHealth);
        if(Float.isNaN(ledger) || Float.isInfinite(ledger)) ledger = trueHealth;
        if(Float.isNaN(ledger) || Float.isInfinite(ledger)) ledger = unit.type.health;
        trueHealth = ledger;

        if(Float.isNaN(unit.maxHealth) || unit.maxHealth < trueMaxHealth) unit.maxHealth = trueMaxHealth;
        trueMaxHealth = unit.maxHealth;
        if(trueHealth > trueMaxHealth) trueHealth = trueMaxHealth;

        // ★ 显示血量始终跟随台账: 高于台账砍到台账, 被清零/NaN 时按台账补回
        if(Float.isNaN(unit.health) || Float.isInfinite(unit.health)) unit.health = trueHealth;
        if(unit.health > trueHealth) unit.health = trueHealth;
        if(unit.health <= 0f && trueHealth > 0f) unit.health = trueHealth;

        // 抗性衰减 (按单位配置 resistDuration, 无配置回退 6 秒)
        float resistDuration = ac != null ? ac.resistDuration : 6f * 60f;
        if(resistTime <= 0f){
            resist -= resistMax / resistDuration;
            resist = Math.max(resist, 0f);
        }else{
            resistTime -= Time.delta;
        }
        if(resist <= 0f) resistMax = 0f;

        // 无敌帧倒计时
        for(int i = 0; i < invFrames.length; i++){
            invFrames[i] = Math.max(invFrames[i] - Time.delta, 0f);
        }
        if(invTimer > 0) invTimer -= Time.delta;

        // 怒气: 加速全部武器装填 (PU132 EndComp.update)
        if(aggression > 0f){
            for(WeaponMount mount : unit.mounts){
                mount.reload = Math.max(0f, mount.reload - (aggression * Time.delta));
            }
            if(aggressionTime > 0f){
                aggressionTime -= Time.delta;
            }else{
                aggression = Mathf.lerpDelta(aggression, 0f, 0.1f);
            }
        }

        if(trueHealth > 0f){
            unit.dead = false;
            return NONE;
        }
        // 台账 ≤ 0 的瞬间触发复活 / 真死判定
        return reviveOrDie(unit);
    }

    // ==================================================================
    // 伤害
    // ==================================================================

    /**
     * 防作弊扣血 (对应 PU132 EndComp.damage)。
     *
     * @return {@link #NONE} / {@link #REVIVED} / {@link #FATAL}
     */
    public int damage(Unit unit, float amount){
        if(Float.isNaN(amount) || Float.isInfinite(amount) || amount <= 0f) return NONE;

        // 1) 无敌帧门控 (PU132: 当前槽位未冷却 → 完全免伤)
        if(invFrames.length > 0 && invFrames[invIndex] > 0f) return NONE;

        trueHealth = EndHealthLedger.get(unit, trueHealth);

        float damageThreshold = ac != null ? ac.damageThreshold : trueMaxHealth / 20f;
        float maxDamageThreshold = ac != null ? ac.maxDamageThreshold : trueMaxHealth / 1.25f;
        float maxDamageTaken = ac != null ? ac.maxDamageTaken : trueMaxHealth / 4f;
        float resistStart = ac != null ? ac.resistStart : trueMaxHealth / 25f;
        float resistScl = ac != null ? ac.resistScl : 0.2f;
        float invincibilityDuration = ac != null ? ac.invincibilityDuration : 15f;
        float resistTimeMax = ac != null ? ac.resistTime : 3f * 60f;
        Interp curve = ac != null ? ac.curveType : defaultCurve;

        // 2) 单次上限
        float applied = Math.min(amount, maxDamageTaken);

        // 3) 抗性累积 (PU132: 超过 resistStart 的部分累加进 resist, 同时积累怒气)
        if(amount > resistStart){
            float a = amount - resistStart;
            resist += a;
            if(Float.isInfinite(resist)) resist = Float.MAX_VALUE;
            resistMax = Math.max(resistMax, resist);
            resistTime = resistTimeMax;
            aggression += Math.min(a / Math.max(trueMaxHealth / 5f, 1f), 1.5f);
            aggression = Math.min(aggression, 4f);
            aggressionTime = 5f * 60f;
        }

        // 4) 曲线衰减: 只作用在"超出单次上限"的超量部分 (作弊/秒杀级),
        //    上限内的正常伤害全额保留 (旧实现会在阈值处把整次伤害归零)
        if(amount > maxDamageTaken){
            float excess = amount - maxDamageTaken;
            float span = maxDamageThreshold - maxDamageTaken;
            float keep = span > 0f
                ? 1f - curve.apply(Mathf.clamp(excess / span))
                : 1f - curve.apply(1f);
            applied += excess * Math.max(keep, 0f);
        }

        // 5) 抗性缩放
        applied /= (resist * resistScl + 1f);

        // 6) 占用无敌帧槽位 (轮询, 3 tick 后换下一个槽位)
        if(invFrames.length > 0){
            invFrames[invIndex] = invincibilityDuration;
            if(invTimer <= 0f){
                invIndex = (invIndex + 1) % invFrames.length;
                invTimer = 3f;
            }
        }

        // 7) 受伤过快: 1 秒窗口内累计原始伤害超过最大生命 15% 的部分,
        //    按 50% 额外压入台账, 让爆发/持续高 DPS 更快耗尽隐藏血量 (用户加强)
        if(Time.time - fastDamageStart > EndCheatVars.FAST_DAMAGE_WINDOW){
            fastDamageStart = Time.time;
            fastDamage = 0f;
        }
        fastDamage += amount;
        float fastThreshold = trueMaxHealth * EndCheatVars.FAST_DAMAGE_RATIO;
        if(fastDamage > fastThreshold){
            float fastExtra = Math.min(amount, fastDamage - fastThreshold) * EndCheatVars.FAST_DAMAGE_LEDGER_PENALTY;
            if(fastExtra > 0f) trueHealth -= fastExtra;
        }

        // 8) 护甲 / 护盾 / 减伤 → 只扣台账 (PU132: damage() 完全替换原版)
        float tmpAmount = Math.max(applied - unit.armor, Vars.minArmorDamage * applied) / Math.max(unit.healthMultiplier, 0.0001f);
        if(tmpAmount > 0f){
            float shieldDamage = Math.min(Math.max(unit.shield, 0f), tmpAmount);
            tmpAmount -= shieldDamage;
            if(tmpAmount > 0f) trueHealth -= tmpAmount;
        }
        if(Float.isNaN(trueHealth) || trueHealth < 0f) trueHealth = 0f;

        EndHealthLedger.put(unit, trueHealth);
        unit.hitTime = 1f;
        // 9) 显示血量跟随台账
        unit.health = Mathf.clamp(trueHealth, 0f, unit.maxHealth);

        if(trueHealth > 0f) return NONE;
        return reviveOrDie(unit);
    }

    /**
     * 台账 ≤ 0 时的复活/真死判定, 供使用自定义伤害公式的单位 (天启/虫王) 调用。
     *
     * @return {@link #NONE} (台账仍 > 0) / {@link #REVIVED} / {@link #FATAL}
     */
    public int settle(Unit unit){
        trueHealth = EndHealthLedger.get(unit, trueHealth);
        if(unit.health > trueHealth) unit.health = Mathf.clamp(trueHealth, 0f, unit.maxHealth);
        if(trueHealth > 0f){
            unit.dead = false;
            return NONE;
        }
        return reviveOrDie(unit);
    }

    /**
     * 死亡拒绝 (对应 PU132 EndComp.kill/destroy): 台账耗尽且有复活额度 → 复活。
     *
     * @return true = 已复活, 调用方必须放弃本次死亡
     */
    public boolean denyDeath(Unit unit){
        trueHealth = EndHealthLedger.get(unit, trueHealth);
        if(!canRevive(unit)) return false;
        revive(unit);
        return true;
    }

    /** 治疗 (PU132 EndComp.heal): 显示血量上涨后同步抬高台账。 */
    public void heal(Unit unit){
        if(Float.isNaN(trueHealth) || Float.isInfinite(trueHealth)) trueHealth = unit.health;
        trueHealth = Math.max(trueHealth, Math.min(unit.health, unit.maxHealth));
        if(trueHealth > trueMaxHealth) trueHealth = trueMaxHealth;
        EndHealthLedger.put(unit, trueHealth);
    }

    /**
     * 击退 (对应 PU132 EndComp.impulse, 已按原版恢复击退效果):
     * 先用抗性压制击退强度, 再对"超过 mass*3"的力度做平方衰减,
     * 最后按原版 {@code vel += impulse / mass} 施加 (限幅 mass*8);
     * 超过 mass*8 视为作弊级击退 → 累积抗性 + 红色蓄力特效。
     */
    public void impulse(Unit unit, float ix, float iy){
        float mass = unit.mass();
        if(mass <= 0f) return;

        float len = Tmp.v1.set(ix, iy).len();
        float resistScl = ac != null ? ac.resistScl : 0.2f;
        float resistTimeMax = ac != null ? ac.resistTime : 3f * 60f;

        float scl = 1f / ((resist * resistScl) + 1f);
        if(len > mass * 3f){
            float l = (len - (mass * 3f)) + 1f;
            scl *= 1f / (l * l);
        }
        Tmp.v1.set(ix, iy).scl(scl).limit(mass * 8f);

        float nx = Tmp.v1.x, ny = Tmp.v1.y;
        if(Float.isNaN(nx) || Float.isNaN(ny)){
            nx = 0f;
            ny = 0f;
        }
        // 等价于原版 PhysicsComp.impulse: vel += impulse / mass
        unit.vel.add(nx / mass, ny / mass);

        if(len > mass * 8f){
            float l = (len - (mass * 8f)) / (mass / 2f);
            resist += l;
            resistMax = Math.max(resistMax, resist);
            resistTime = Math.max(resistTime, resistTimeMax / 2f);
            zzw.content.units.effects.SpecialFx.endDeny.at(unit.x, unit.y, unit.rotation,
                Tmp.c1.a(Mathf.clamp(l / (mass * 15f))), unit);
        }
    }

    // ==================================================================
    // 复活
    // ==================================================================

    private int reviveOrDie(Unit unit){
        if(!canRevive(unit)) return FATAL;
        revive(unit);
        return REVIVED;
    }

    private boolean canRevive(Unit unit){
        if(zzw.util.PurgeSeal.isSealed(unit)) return false;
        return revivesUsed < reviveLimit(unit);
    }

    /** 复活额度 (单位类型配置, 再受全局硬上限限制)。 */
    public int reviveLimit(Unit unit){
        if(unit.type instanceof zzw.content.type.UnityUnitType u){
            return Math.min(u.reviveLimit, EndCheatVars.MAX_REVIVES);
        }
        return 0;
    }

    /** 复活: 台账回充到 trueMaxHealth*25% + 狂暴 + 清空运动/开火状态 + 无敌帧。 */
    private void revive(Unit unit){
        revivesUsed++;

        // 狂暴: 4 倍速 + 持续 10 秒 (PU132 aggression=4, aggressionTime=10*60)
        aggression = 4f;
        aggressionTime = 10f * 60f;

        trueHealth = trueMaxHealth * EndCheatVars.REVIVE_HEAL_RATIO;
        EndHealthLedger.put(unit, trueHealth);
        unit.health = Mathf.clamp(trueHealth, 0f, unit.maxHealth);
        unit.dead = false;
        if(trueTeam != null) unit.team = trueTeam;
        unit.hitTime = 1f;

        // 复活保护: 清空受伤过快统计与抗性, 所有无敌帧槽位填满
        fastDamage = 0f;
        fastDamageStart = 0f;
        resist = 0f;
        resistMax = 0f;
        resistTime = 0f;
        for(int i = 0; i < invFrames.length; i++){
            invFrames[i] = EndCheatVars.REVIVE_INVULNERABLE_TIME;
        }
        invIndex = 0;
        invTimer = 0f;

        // 清掉死亡瞬间遗留的速度与武器状态, 避免复活后原地抽搐/疯狂开火
        unit.vel.setZero();
        for(WeaponMount mount : unit.mounts){
            if(mount == null) continue;
            mount.reload = mount.weapon != null ? mount.weapon.reload : 0f;
            mount.heat = 0f;
            mount.warmup = 0f;
            mount.charge = 0f;
            mount.recoil = 0f;
            mount.side = false;
            mount.shoot = false;
            mount.charging = false;
            mount.bullet = null;
        }

        // 红色粒子蓄力特效 (PU132 SpecialFx.endDeny)
        zzw.content.units.effects.SpecialFx.endDeny.at(unit.x, unit.y, unit.rotation, unit);
    }

    // ==================================================================
    // 只读/外部访问
    // ==================================================================

    /** 当前怒气倍率 (移动速度 = 基础速度 × (aggression + 1))。 */
    public float aggression(){
        return aggression;
    }

    /** 当前台账血量。 */
    public float trueHealth(){
        return trueHealth;
    }

    /** 当前台账上限。 */
    public float trueMaxHealth(){
        return trueMaxHealth;
    }

    /** 已用复活次数。 */
    /** 当前抗性带来的减伤比例 (0~1), 供信息面板显示。 */
    public float resistReduction(){
        float scl = ac != null ? ac.resistScl : 0.2f;
        return 1f - 1f / (resist * scl + 1f);
    }

    public int revivesUsed(){
        return revivesUsed;
    }

    /** 外部直接扣台账 (供 ApocalypseUnit/AntiCheatBulletModule 的优先级无敌帧使用)。 */
    public void subtract(Unit unit, float amount){
        trueHealth -= amount;
        if(Float.isNaN(trueHealth) || trueHealth < 0f) trueHealth = 0f;
        EndHealthLedger.put(unit, trueHealth);
        if(unit.health > trueHealth) unit.health = trueHealth;
    }

    /** 强制同步显示血量为台账值。 */
    public void syncHealth(Unit unit){
        unit.health = Mathf.clamp(trueHealth, 0f, unit.maxHealth);
    }
}
