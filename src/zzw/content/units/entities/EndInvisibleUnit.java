package zzw.content.units.entities;

import zzw.content.units.anticheat.AntiCheatBase;

import arc.math.Mathf;
import arc.util.Time;
import mindustry.gen.Groups;
import mindustry.gen.UnitEntity;

/**
 * 隐形单位基类 (移植自 PU132 EndInvisibleUnit, 简化版)
 * - 血量高于 50% 时隐身 (透明)
 * - 受到攻击时短暂现身
 * - 简化: 隐身仅做 alpha 渐变, 不移除 Groups.unit (v158 物理引擎会出问题)
 */
public class EndInvisibleUnit extends UnitEntity implements zzw.content.Factionc {


    private final AntiCheatBase antiCheat = new AntiCheatBase();
    /** PU132 InvisibleComp.disabledTime 初值 120f: 出生后 2 秒内保持现身 */
    private float disabledTime = 120f;
    private float invFrame = 0f;
    private float alphaLerp = 0f;
    private float scanInterval = 0f;
    /** 敌方子弹扫描计时 (PU132: 隐身时每 5t 检测一次) */
    private float bulletScan = 0f;

    public boolean isInvisible = false;

    /** 攻击结束后保持现身的时间 (tick)。计时结束后才开始渐隐 (用户要求, 默认 3 秒) */
    public float fadeDelay = 3f * 60f;
    /** 现身保持计时器 */
    protected float revealTimer = 0f;

    /** 怒气系统 (PU132 EndComp): 死亡拒绝后 4 倍速 + 加速武器装填 */
    protected float aggression = 0f;
    protected float aggressionTime = 0f;

    /** 所属阵营 (PU132 trueTeam): 被作弊改队后, 台账充足时强制恢复原阵营 */
    private mindustry.game.Team trueTeam = null;
    /** 单位配置的防作弊参数集 (add() 时从 UnitType.antiCheatType 读取) */
    private zzw.content.units.anticheat.EndCheatVars ac;

    /** 防作弊数据是否已完成首次初始化 (用于区分"首次出生"与"被移出后重新 add")。 */
    private boolean cheatInitialized;

    /** 已使用的复活次数 (达到 reviveLimit 后走正常死亡)。 */
    private int revivesUsed;
    /** "受伤过快"统计: 窗口起点与窗口内累计原始伤害。 */
    private float fastDamageStart, fastDamage;

    /** 复活次数上限: 读取单位配置, 再受全局硬上限 5 限制。 */
    private int reviveLimit() {
        if (type instanceof zzw.content.type.UnityUnitType u) {
            return Math.min(u.reviveLimit, zzw.content.units.anticheat.EndCheatVars.MAX_REVIVES);
        }
        return 0;
    }

    /** 派系 (FactionMeta 按单位类型登记, End 单位统一为 end 派系)。 */
    @Override
    public zzw.content.Faction faction(){
        return zzw.content.FactionMeta.map(type);
    }

    @Override
    public void setType(mindustry.type.UnitType type) {
        super.setType(type);
        // ★ 只在首次初始化时登记台账; 已出生单位被外部重新 setType 不应回满隐藏血量
        if (!cheatInitialized) {
            antiCheat.lastHealth = type.health;
            zzw.content.units.anticheat.EndHealthLedger.put(this, type.health);
        }
    }

    @Override
    public void add() {
        if (added) return;
        super.add();
        // ★ 重新加入世界时从台账恢复, 不在 add() 里回满血 (防"移除再添加"无限回血)
        antiCheat.lastHealth = cheatInitialized
            ? zzw.content.units.anticheat.EndHealthLedger.get(this, antiCheat.lastHealth)
            : health;
        zzw.content.units.anticheat.EndHealthLedger.put(this, antiCheat.lastHealth);
        // 读取单位配置的防作弊参数 (无配置时走 AntiCheatBase 的保底上限)
        if (type instanceof zzw.content.type.UnityUnitType u && u.antiCheatType != null) {
            ac = u.antiCheatType;
        }
        // 所属阵营 (PU132 trueTeam): 被作弊改队后, 台账充足时强制恢复
        if (!cheatInitialized) {
            trueTeam = team;
            revivesUsed = 0;
            fastDamageStart = 0f;
            fastDamage = 0f;
            cheatInitialized = true;
        } else if (trueTeam == null) {
            trueTeam = team;
        }
        // 登记进全局防作弊管理器 (PU132 Unity.antiCheat.addUnit)
        zzw.util.AntiCheat.addUnit(this);
    }

    @Override
    public void update() {
        // ★ 血量双轨 (修正): 台账(antiCheat.lastHealth)按防作弊上限独立扣减,
        //   不回充 health — 回充会抵消原始伤害使血量永远到不了 0, 死亡拒绝无法触发

        // ★ 阵营恢复 (PU132): 被作弊改队后, 只要台账仍充足就强制恢复原阵营
        if (trueTeam != null && team() != trueTeam && antiCheat.lastHealth >= Math.max(type.health / 100f, 150f)) {
            team = trueTeam;
        }

        super.update();

        // ★ 台账 > 0 时不允许停留在死亡/零血状态 (秒杀回溯; 只在异常时触发, 非每帧回溯)
        if (antiCheat.lastHealth > 0f && revivesUsed < reviveLimit() && !zzw.util.ReviveSeal.isSealed(this)) {
            if (health > antiCheat.lastHealth) health = Math.min(maxHealth, antiCheat.lastHealth);
            if (health <= 0f) {
                // 被异常清零时的回溯同样计入复活次数
                revivesUsed++;
                health = Math.min(maxHealth, antiCheat.lastHealth);
            }
            dead = false;
        }

        invFrame += Time.delta;
        disabledTime = Math.max(disabledTime - Time.delta, 0f);
        antiCheat.updateAntiCheat();

        // PU132: 隐身状态下每 5t 检测一次擦过本体的敌方子弹, 被瞄准时提前现身
        bulletScan += Time.delta;
        if (alphaLerp > 0.5f && bulletScan >= 5f) {
            bulletScan = 0f;
            float hs = hitSize();
            Groups.bullet.intersect(x - hs / 2f, y - hs / 2f, hs, hs, b -> {
                if (b.team() != team()) disabledTime = 1.2f * 60f;
            });
        }

        // 扫描附近敌人/敌方建筑, 距离过近则现身 (PU132 InvisibleComp)
        scanInterval += Time.delta;
        if (scanInterval >= 30f) {
            scanInterval = 0f;
            float size = hitSize() * 3f;
            final boolean[] near = {false};
            Groups.unit.intersect(x - size, y - size, size * 2f, size * 2f, u -> {
                if (u.team() != team() && Mathf.within(x, y, u.x, u.y, hitSize() * 3f)) {
                    near[0] = true;
                }
            });
            if (!near[0]) {
                // ★ Groups.build 在 v160 中是 spatial=false 的实体组 (构造参数 false, false),
                //   内部 QuadTree(tree) 为 null, 调用 intersect() 会直接抛 NullPointerException
                //   (手机版崩溃根因: EntityGroup.intersect → tree.intersect on null)。
                //   这里改为按矩形范围手动遍历建筑 (等价于 PU132 Utils.hasBuilding)。
                //   建筑半宽 = block.size * tilesize / 2 = block.size * 4f。
                for (mindustry.gen.Building b : Groups.build) {
                    if (b == null || b.block == null || b.team == team()) continue;
                    float pad = b.block.size * 4f;
                    if (Math.abs(b.x - x) <= size + pad && Math.abs(b.y - y) <= size + pad) {
                        near[0] = true;
                        break;
                    }
                }
            }
            if (near[0]) {
                disabledTime = 1.2f * 60f;
            }
        }

        // 隐身: 血量高 + 不在攻击 + 没有 disabled
        // ★ 攻击后延迟变透明 (用户要求): 停火后保持现身 fadeDelay tick 再开始渐隐
        //   (isShooting 由 AI/玩家输入驱动, 停火即 false — mount.bullet 残留不作为现身依据)
        boolean attacking = isShooting();
        if (attacking) {
            revealTimer = fadeDelay;
        } else {
            revealTimer = Math.max(revealTimer - Time.delta, 0f);
        }

        if (!attacking && health > maxHealth / 2f && disabledTime <= 0f && revealTimer <= 0f) {
            alphaLerp = Mathf.lerpDelta(alphaLerp, 1f, 0.1f);
        } else {
            alphaLerp = Mathf.lerpDelta(alphaLerp, 0f, 0.1f);
        }
        isInvisible = alphaLerp > 0.5f;

        // ★ 怒气系统 (PU132 EndComp.update): 死亡拒绝后加速全部武器装填
        if (aggression > 0f) {
            for (mindustry.entities.units.WeaponMount mount : mounts) {
                mount.reload = Math.max(0f, mount.reload - (aggression * Time.delta));
            }
            if (aggressionTime > 0f) {
                aggressionTime -= Time.delta;
            } else {
                aggression = Mathf.lerpDelta(aggression, 0f, 0.1f);
            }
        }
    }

    @Override
    public void damage(float amount) {
        if (Float.isNaN(amount) || Float.isInfinite(amount) || amount <= 0f) return;
        float incoming = amount;

        if (invFrame < 15f) return;

        // ★ 受伤过快判定 (记忆/台账介入): 1 秒窗口内累计"实际命中"的原始伤害超过
        //   最大生命 15% 的部分, 按 50% 额外压入真实血量台账, 让爆发/持续高 DPS
        //   更快耗尽"隐藏血量", 避免被无脑硬复活拖住; 慢速磨血不受影响。
        if (Time.time - fastDamageStart > zzw.content.units.anticheat.EndCheatVars.FAST_DAMAGE_WINDOW) {
            fastDamageStart = Time.time;
            fastDamage = 0f;
        }
        fastDamage += incoming;
        float fastThreshold = maxHealth * zzw.content.units.anticheat.EndCheatVars.FAST_DAMAGE_RATIO;
        if (fastDamage > fastThreshold) {
            float fastExtra = Math.min(incoming, fastDamage - fastThreshold)
                    * zzw.content.units.anticheat.EndCheatVars.FAST_DAMAGE_LEDGER_PENALTY;
            if (fastExtra > 0f) {
                antiCheat.lastHealth = Math.max(antiCheat.lastHealth - fastExtra, 0f);
                zzw.content.units.anticheat.EndHealthLedger.put(this, antiCheat.lastHealth);
            }
        }


        // ★ 单次伤害上限: 优先用 UnitType 上配置的 antiCheatType。
        //   旧实现固定走 AntiCheatBase 的 max(220, 满血/700), 对 60000 血的
        //   opticaecus 只有 220 点, 扣掉 5000 护甲后单次实际仅 ~11 点, 完全打不动;
        //   单位上声明的 EndCheatVars 也因此形同虚设。
        float maxDamageTaken = ac != null ? ac.maxDamageTaken : Math.max(2000f, maxHealth / 4f);
        float resistScl = ac != null ? ac.resistScl : 0.2f;

        float trueDamage = Math.min(amount, maxDamageTaken);

        // ★ 只有超过单次上限的超量伤害才累积免疫并衰减, 正常命中全额进入台账
        if (amount > maxDamageTaken) {
            float excess = amount - maxDamageTaken;
            float immunityAdd = (float)Math.pow(excess / maxDamageTaken, 2f) * 2f;
            antiCheat.immunity = Mathf.clamp(antiCheat.immunity + Math.min(immunityAdd, 10f), 1f, 100f);
            trueDamage = maxDamageTaken / Math.max(antiCheat.immunity * resistScl + 1f, 1f);
        }

        if (trueDamage <= 0f) return;
        // 台账按上限内伤害扣减; 显示血量按原始伤害走原版路径 (含护甲/护盾/死亡触发)
        antiCheat.lastHealth -= trueDamage;
        zzw.content.units.anticheat.EndHealthLedger.put(this, antiCheat.lastHealth);
        disabledTime = Math.max(1.4f * 60f, trueDamage / 25f);
        invFrame = 0f;
        // ★ 传入原始 amount: health 比台账先归零 → kill() → 台账 > 0 → 拒绝死亡+复活
        super.damage(amount);
    }

    /**
     * 死亡拒绝+复活 (PU132 EndComp.destroy/remove 完整移植):
     * 台账 (antiCheat.lastHealth) 未耗尽时, 播放红色蓄力特效并复活。
     */
    private boolean denyDeath() {
        // ★ 终局炮台封印: 被湮灭时不走任何复活逻辑
        if (zzw.util.ReviveSeal.isSealed(this)) return false;
        // ★ 以哈希台账为准: 即使实体字段被秒杀/作弊清零, 内部还有血就回溯
        antiCheat.lastHealth = zzw.content.units.anticheat.EndHealthLedger.get(this, antiCheat.lastHealth);
        if (antiCheat.lastHealth > 0f) {
            // ★ 复活次数上限: 用尽后不再复活 (最多 MAX_REVIVES 次)
            if (revivesUsed >= reviveLimit()) return false;
            revivesUsed++;
            // 狂暴: 4 倍速 + 持续 10 秒 (PU132 aggression=4, aggressionTime=10*60)
            aggression = 4f;
            aggressionTime = 10f * 60f;
            // ★ 复活同时削减台账 (与 EndGroundUnit/EndLegsUnit 一致):
            //   旧实现台账不扣, 每次复活都凭空回满 40%, 复活次数用完前几乎打不死。
            float reviveHp = Math.min(antiCheat.lastHealth, maxHealth)
                    * zzw.content.units.anticheat.EndCheatVars.REVIVE_HEAL_RATIO;
            antiCheat.lastHealth = reviveHp;
            zzw.content.units.anticheat.EndHealthLedger.put(this, antiCheat.lastHealth);
            health = reviveHp;
            dead = false;
            if (trueTeam != null) team = trueTeam;
            hitTime = 1f;
            // ★ 复活保护: 清空受伤过快统计, 并给无敌帧一段保护时间
            fastDamage = 0f;
            fastDamageStart = 0f;
            invFrame = zzw.content.units.anticheat.EndCheatVars.REVIVE_INVULNERABLE_TIME;
            antiCheat.immunity = 1f;
            // 红色粒子蓄力特效 (PU132 SpecialFx.endDeny)
            zzw.content.units.effects.SpecialFx.endDeny.at(x, y, rotation, this);
            return true;
        }
        return false;
    }

    @Override
    public void heal(float amount) {
        super.heal(amount);
        // 治疗同步回台账
        antiCheat.lastHealth = Math.max(antiCheat.lastHealth, health);
        zzw.content.units.anticheat.EndHealthLedger.put(this, antiCheat.lastHealth);
    }

    @Override
    public void destroy() {
        if (denyDeath()) return;
        super.destroy();
    }

    @Override
    public void kill() {
        if (denyDeath()) return;
        super.kill();
    }

    @Override
    public void remove() {
        // ★ 复活只允许发生在 destroy()/kill() 的 denyDeath 分支。
        //   remove() 时实体已被引擎移出 Groups, 在这里 return 会留下幽灵单位;
        //   与 EndGroundUnit/EndLegsUnit 的修复口径保持一致。
        antiCheat.lastHealth = zzw.content.units.anticheat.EndHealthLedger.get(this, antiCheat.lastHealth);
        zzw.content.units.anticheat.EndHealthLedger.remove(this);
        zzw.util.AntiCheat.removeUnit(this);
        super.remove();
    }

    public float getAlphaLerp() {
        return alphaLerp;
    }

    // ===== 供子类 (ApocalypseUnit) 使用的受保护访问器 =====

    /** @return 无敌帧计时 (PU132 InvisibleComp.invFrame) */
    protected float getInvFrame() {
        return invFrame;
    }

    /** 重置无敌帧 (PU132: invFrame = 0f) */
    protected void resetInvFrame() {
        invFrame = 0f;
    }

    /**
     * 台账+显示血量同时扣减 (PU132 AntiCheatBase.overrideAntiCheatDamage):
     * lastHealth -= v; if(health > lastHealth) health = lastHealth。
     * 用于优先级无敌帧扣血 (绕过常规伤害路径)。
     *
     * @param v 要扣除的血量
     */
    protected void subtractHealthRaw(float v) {
        antiCheat.lastHealth -= v;
        zzw.content.units.anticheat.EndHealthLedger.put(this, antiCheat.lastHealth);
        if (health > antiCheat.lastHealth) health = antiCheat.lastHealth;
    }

    /**
     * 仅扣减台账 (PU132 ApocalypseUnit.damage: lastHealth -= trueAmount),
     * 显示血量由 {@link #damageMindustry(float)} 走 Mindustry 原版路径扣除。
     *
     * @param v 要从台账中扣除的值
     */
    protected void subtractLastHealth(float v) {
        antiCheat.lastHealth -= v;
        zzw.content.units.anticheat.EndHealthLedger.put(this, antiCheat.lastHealth);
    }

    /**
     * 绕过子类防作弊覆写, 直接调用 Mindustry 原版扣血
     * (原版路径: 护甲/护盾修正 + health 扣减 + 血量≤0 触发 kill)。
     *
     * @param amount 原始伤害
     */
    protected void damageMindustry(float amount) {
        super.damage(amount);
    }
}
