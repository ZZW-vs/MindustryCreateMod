package zzw.content.units.flame.unit.weapons;

import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.graphics.g2d.TextureRegion;
import arc.math.Angles;
import arc.math.Mathf;
import arc.math.Rand;
import arc.math.geom.Vec2;
import arc.struct.Seq;
import arc.util.Time;
import arc.util.Tmp;
import mindustry.content.Fx;
import mindustry.entities.bullet.BulletType;
import mindustry.entities.units.WeaponMount;
import mindustry.gen.Unit;
import mindustry.graphics.Drawf;
import mindustry.graphics.Layer;
import mindustry.type.Weapon;
import zzw.content.units.flame.FlameBatches;
import zzw.content.units.flame.FlameOutSFX;
import zzw.content.units.flame.FlamePal;
import zzw.content.units.flame.FlameUtils;
import zzw.content.units.flame.effects.FlameFX;
import zzw.content.units.flame.effects.SpecialDeathEffects;
import zzw.content.units.flame.entities.DesShockWaveEntity;
import zzw.content.units.flame.entities.DesSpearEntity;
import zzw.content.units.flame.graphics.FragmentationBatch;
import zzw.content.units.flame.unit.DespondencyAI;
import zzw.content.units.flame.unit.empathy.EmpathyDamage;
import zzw.content.units.flame.unit.empathy.EmpathySpawner;

/**
 * 消沉主武器 (移植自 flame.unit.weapons.EndDespondencyWeapon)。
 *
 * <p>三阶段处决:</p>
 * <ol>
 *   <li>清杂: 释放 {@link DesShockWaveEntity} 冲击波，处决范围内脆弱目标;</li>
 *   <li>处决强敌: 对除主目标外的强力单位各投掷一支 {@link DesSpearEntity};</li>
 *   <li>最终处决: 连续投矛钉住主目标，6 秒后由 FragmentationBatch 拆成
 *       手控碎片 ({@link FragmentHands})，双手抓住碎片并将其掷向目标。</li>
 * </ol>
 */
public class EndDespondencyWeapon extends Weapon{
    Seq<DespondencyArm> arms = new Seq<>();
    TextureRegion[][] armRegions;

    public EndDespondencyWeapon(String name){
        super(name);
        mirror = false;
        x = y = 0f;
        mountType = DespondencyMount::new;
        noAttack = true;
        controllable = aiControllable = false;
        top = false;

        // ★ v160: UnitType.init() 会对 useAttackRange 的武器调用 weapon.range()，
        //   而 Weapon.range() 直接解引用 bullet。FO 原版依赖旧版空判，这里保留占位弹。
        bullet = new BulletType(0f, 0f);

        // ★ FO 用全局 Utils.rand，这里改为构造期局部随机源。
        Rand rand = new Rand(531125), rand2 = new Rand(53311);

        for(int i = 0; i < 5; i++){
            int fi = i;
            arms.add(new DespondencyArm("spear"){{
                x = 78f;
                y = -15f;
                rotation = -50f;

                tx = 20f - 5f * fi;
                ty = 12f - 12f * fi;
                trot = -125f + 21f * fi;
                armrot = 25f - 0.5f * fi;
                handrot = 15f - 0.2f * fi;
                weaponScl = 2f;
                weaponOffset = 8f;
                scl = 1.2f;
                tscl = fi * 0.1f;

                delay = 20f + 12f * fi;
                speed = 0.012f;

                length1 *= 1.7f;
                length2 *= 1.7f;
                insize *= 2.7f;
            }});
        }

        for(int i = 0; i < 15; i++){
            arms.add(new DespondencyArm("sword-" + rand2.random(4)){{
                x = 60f;
                y = -40f;
                rotation = -60f;

                tx = 38f + rand.range(10f);
                ty = -8f + rand.range(10f);

                float arange = rand.range(60f);
                trot = -45f + arange;
                armrot = rand.random(30f);
                handrot = rand.random(-12f, 8f);
                weaponScl = 1.9f;
                weaponOffset = 35f;
                scl = rand.random(0.8f, 1.2f);
                tscl = 0f;

                delay = 10f + (arange / 120f + 0.5f) * 140f + rand.random(15f);
                speed = 0.015f;

                length1 *= 1.7f;
                length2 *= 1.7f;
                insize *= 2.7f;
            }});
        }

        arms.addAll(
                new DespondencyArm("spear"){{
                    x = 60f;
                    y = -4f;

                    tx = 38f;
                    ty = 12f;
                    trot = -25f;
                    armrot = 25f;
                    handrot = 17f;
                    weaponScl = 2f;
                    weaponOffset = 8f;
                    scl = 1.2f;
                    tscl = 0f;

                    delay = 90f;
                }},

                new DespondencyArm("spear"){{
                    x = 60f;
                    y = -4f;

                    tx = 48f;
                    ty = -2f;
                    trot = -35f;
                    armrot = 12f;
                    handrot = 17f;
                    weaponScl = 2f;
                    weaponOffset = 8f;
                    scl = 1.2f;
                    tscl = 0.5f;

                    delay = 60f;
                }},

                new DespondencyArm("halberd"){{
                    x = 60f;
                    y = -4f;

                    tx = 35f;
                    ty = -30f;
                    trot = -65f;
                    armrot = 20f;
                    handrot = 15f;
                    weaponScl = 1.6f;
                    weaponOffset = 15f;
                    scl = 1.2f;
                    tscl = 0.6f;

                    delay = 30f;
                }},

                new DespondencyArm("claymore"){{
                    x = 60f;
                    y = -4f;

                    tx = 20f;
                    ty = -45f;
                    trot = -95f;
                    armrot = 12f;
                    handrot = 12f;
                    weaponScl = 1.75f;
                    weaponOffset = 42f;
                    scl = 1.2f;
                    tscl = 0.1f;
                }}
        );
    }

    @Override
    public void load(){
        super.load();
        armRegions = new TextureRegion[2][4];

        for(int i = 0; i < 2; i++){
            String outline = i == 0 ? "-outline" : "";
            armRegions[i][0] = findRegion("despondency-h-arm" + outline);
            armRegions[i][1] = findRegion("despondency-f-arm" + outline);
            armRegions[i][2] = findRegion("despondency-hand" + outline);
            armRegions[i][3] = findRegion("despondency-hand2" + outline);
        }

        for(DespondencyArm arm : arms){
            arm.weapon = findRegion("despondency-" + arm.name);
        }
    }

    /**
     * 查找贴图并在缺失时给出明确日志。
     *
     * <p>★ 修复"大招武器贴图错误": 本模组贴图在 atlas 中是
     * {@code create-despondency-xxx}, 之前用裸名查找会静默拿到 error 图。
     * 现统一走 {@link FlameUtils#atlasRegion(String)} 兼容 mod 前缀。</p>
     */
    private static TextureRegion findRegion(String name){
        TextureRegion region = FlameUtils.atlasRegion(name);
        if(region == null || !region.found()){
            arc.util.Log.warn("[despondency] 缺少贴图 @, 已回退到 despondency-halberd", name);
            return FlameUtils.atlasRegion("despondency-halberd");
        }
        return region;
    }

    @Override
    public void update(Unit unit, WeaponMount mount){
        DespondencyMount m = (DespondencyMount)mount;

        boolean shoot = (mount.shoot || m.active) && unit.controller() instanceof DespondencyAI && (mount.target instanceof Unit uu && uu.isValid() || m.targetDestroyed);
        if(shoot){
            m.time += Time.delta;
            for(DespondencyArm arm : arms){
                if(m.time >= arm.delay){
                    m.times[arm.id] = Mathf.lerpDelta(m.times[arm.id], 1f, arm.speed);
                }
            }
            m.magicIn = Mathf.clamp(m.magicIn + Time.delta / 180f);
            m.magicOut = Mathf.clamp(m.magicOut - Time.delta / 30f);

            if((mount.target != null && Angles.within(unit.rotation, unit.angleTo(mount.target), 15f) && m.activeTime > 120f) || m.stage > 0 || m.activeTime > 5f * 60f){
                m.stageTime -= Time.delta;
                if(!m.active) m.active = true;
                if(m.stageTime <= 0f){
                    switch(m.stage){
                        case 0 -> {
                            destroyStrays(unit, m);
                            m.stageTime = 1.5f * 60f;
                        }
                        case 1 -> {
                            destroyStrong(unit, m);
                            m.stageTime = 2f * 60f;
                        }
                        case 2 -> {
                            destroyMain(unit, m);
                            m.stageTime = 25f * 60f;
                            m.finalActive = true;
                        }
                        case 3 -> {
                            m.stage = 0;
                            m.stageTime = 0f;
                            m.active = false;

                            endFinal(m);

                            if(unit.controller() instanceof DespondencyAI ai) ai.endDeath();
                            mount.target = null;
                            return;
                        }
                    }
                    m.stage++;
                }
            }
            if(m.finalActive) updateFinal(unit, m);
        }else{
            if(m.stage > 2){
                endFinal(m);
                if(unit.controller() instanceof DespondencyAI ai) ai.endDeathFailed();
            }
            m.time = 0f;
            for(int i = 0; i < m.times.length; i++){
                m.times[i] = Mathf.lerpDelta(m.times[i], 0f, 0.07f);
            }
            m.activeTime = Math.max(Math.min(m.activeTime - (m.activeTime / 76f) * Time.delta, m.activeTime - Time.delta), 0f);
            m.stage = 0;
            m.stageTime = 0f;
            m.active = false;

            if(m.magicIn > 0){
                m.magicOut = Mathf.clamp(m.magicOut + Time.delta / 60f);
                if(m.magicOut >= 1f){
                    m.magicIn = 0f;
                    m.magicOut = 0f;
                }
            }
        }
        if(!m.spears.isEmpty()){
            m.spears.removeAll(s -> {
                if(s.spear != m.lastSpear && m.lastSpear != null && m.lastSpear.collided && m.lastSpear.isAdded()){
                    s.spear.cx = m.lastSpear.cx;
                    s.spear.cy = m.lastSpear.cy;
                    s.spear.cr = m.lastSpear.cr;
                }
                if(m.finalActive && s.spear.collided){
                    m.spearCollided = true;
                }
                s.fade = Mathf.approachDelta(s.fade, (s.spear.fading() || !s.spear.isAdded() || !m.finalActive) ? -0.001f : 1f, 1f / 12f);
                return s.fade < 0f;
            });
        }
    }

    void destroyStrays(Unit unit, DespondencyMount mount){
        DesShockWaveEntity.create(unit.team, mount.target, unit.x, unit.y);
    }

    void destroyStrong(Unit unit, DespondencyMount mount){
        for(Unit u : mindustry.gen.Groups.unit){
            if(u.team != unit.team && !isStray(u) && u != mount.target){
                float ang = unit.angleTo(u);
                Vec2 v = Tmp.v1.trns(ang, 240f).add(unit.x, unit.y);
                DesSpearEntity.create(u, v.x, v.y, ang + Mathf.range(45f), true);
            }
        }
    }

    void destroyMain(Unit unit, DespondencyMount mount){
    }

    void updateFinal(Unit unit, DespondencyMount m){
        if(!(m.target instanceof Unit u)) return;

        m.finalTime += Time.delta;
        m.spearTime -= Time.delta;
        if(m.spearTime <= 0f && !m.spearFinal){
            int sc = m.spears.size / 2;
            int sside = m.spears.size % 2 == 0 ? 1 : -1;

            float offset = ((unit.hitSize / 2f) / (1f + Mathf.pow(sc, 2f))) * sside;

            Vec2 v = Tmp.v1.set(0f, offset).rotate(unit.rotation), v2 = Tmp.v2.rnd(Mathf.random(u.hitSize / 2.1f)), v3 = Tmp.v3.trns(unit.rotation, (unit.hitSize / 2f) * 1.6f);
            float val = 1f / (1f + m.spears.size / 2f);

            DesSpearEntity spear = DesSpearEntity.create(u, v.x + unit.x + v3.x, v.y + unit.y + v3.y, Angles.angle(unit.x + v.x + v3.x, unit.y + v.y + v3.y, u.x + v2.x, u.y + v2.y), false);
            spear.forceScl = val;
            spear.damageScl = val / 4f;
            spear.tx = v2.x;
            spear.ty = v2.y;
            spear.size *= 1f + sc / 8f;
            spear.crySound = m.spears.isEmpty();

            if(m.lastSpear != null){
                spear.last = m.lastSpear;
            }

            v.rotate(-unit.rotation);

            SpearHolder sh = new SpearHolder(spear, v.x, v.y, (v.dst(u) - u.hitSize / 2f) * 0.6f);
            sh.flipped = v.y < 0;
            m.spears.add(sh);
            m.lastSpear = spear;

            m.spearTime = Mathf.random(7f, 15f);
        }

        if(m.spears.size >= 6 && !m.spearFinal){
            m.spearFinal = true;
        }
        if(m.spearFinal && m.spearCollided && m.lastSpear != null){
            m.spearCollidedTime = Mathf.clamp(m.spearCollidedTime + Time.delta / 120f);

            DesSpearEntity spr = m.lastSpear;
            Vec2 v = Tmp.v1.trns(unit.rotation, 480f).add(unit.x, unit.y);
            float dx = -(spr.cx - v.x) * 0.05f * m.spearCollidedTime, dy = -(spr.cy - v.y) * 0.05f * m.spearCollidedTime;
            spr.cx += dx;
            spr.cy += dy;
        }

        if(m.finalTime >= 6f * 60f && m.stageTime > 4f * 60f + 90f){
            SpecialDeathEffects eff = SpecialDeathEffects.get(u.type);
            Runnable run = eff.solid ? () -> {
                u.elevation = 0f;

                FragmentationBatch batch = FlameBatches.fragBatch;
                batch.baseElevation = 0f;
                batch.trailEffect = Fx.none;
                batch.explosionEffect = eff.explosionEffect != Fx.none ? eff.explosionEffect : null;
                batch.altFunc = (hx, hy, tex) -> {};
                batch.fragColor = Color.white;
                batch.useAlt = false;
                batch.resScale = 0.5f;
                batch.islandScl = 0.075f;
                // ★ 还原"拍碎 + 血液": 通用目标也强制生成血肉碎块 (FO 原版仅在
                //   OrganicDeath 上开 gore, 这里对所有被处决单位都出血液)
                batch.genGore = true;
                batch.goreColor = eff.hasInternal ? eff.internalColor : FlamePal.blood;
                batch.sound = eff.deathSound;
                batch.onDeathFunc = eff.fragDeath;
                // ★ 用户要求: 不再出现"手撕单位"演出 —— 碎片不再被隐形的手抓住/投掷,
                //   而是按普通碎裂向四周抛散。
                int[] fragCount = {0};
                batch.fragFunc = e -> {
                    fragCount[0]++;

                    e.z = Mathf.random(0f, 0.4f);
                    e.lifetime = 3f * 60f + Mathf.random(45f);
                    e.impact = false;
                    float ang = Mathf.random(360f), spd = Mathf.random(2f, 6f);
                    e.vx = Mathf.cosDeg(ang) * spd;
                    e.vy = Mathf.sinDeg(ang) * spd;
                    e.vz = Mathf.random(1.5f, 4f);
                    e.vr = Mathf.range(5f);
                };

                // ★ 截获绘制前先把 Draw 颜色复位为白色: FragmentationBatch 只在
                //   纯白 (colorPacked > 0.9) 时才会生成碎片, 否则"生不出手"。
                Draw.color(Color.white);
                batch.switchBatch(u::draw);

                // ★ 兜底: 若这次截获没生成任何碎片 (目标已不可绘制等), 直接走
                //   常规死亡演出 + 重击特效, 保证"拍碎 + 血"一定能看到。
                if(fragCount[0] == 0){
                    eff.deathUnit(u, u.x, u.y, unit.angleTo(u));
                    FlameFX.desCreepHeavyHit.at(u.x, u.y, unit.angleTo(u), 1.2f);
                }
            } : () -> eff.cutAlt(u);
            EmpathyDamage.damageUnit(u, u.maxHealth + 1000f, true, run);
            m.stageTime = eff.solid ? 4f * 60f + 90f : 120f;
            m.targetDestroyed = true;
        }
    }

    void endFinal(DespondencyMount m){
        m.spears.clear();
        m.finalTime = 0f;
        m.spearTime = 0f;
        m.lastSpear = null;
        m.spearFinal = false;

        m.spearCollided = false;
        m.spearCollidedTime = 0f;

        m.finalActive = false;
        m.targetDestroyed = false;
        m.finalTime = 0f;
    }

    public static boolean isStray(Unit unit){
        float v = (FlameOutSFX.inst.getUnitDps(unit.type) + unit.maxHealth * unit.healthMultiplier);
        return v < 140000 && !EmpathyDamage.isNaNInfinite(v);
    }

    @Override
    public void draw(Unit unit, WeaponMount mount){
        DespondencyMount m = (DespondencyMount)mount;
        float z = Draw.z();

        Draw.z(Layer.bullet);

        if(m.magicIn > 0) drawMagic(unit, m);

        Draw.z(z);
    }

    @Override
    public void drawOutline(Unit unit, WeaponMount mount){
        drawMain(unit, mount);
    }

    void drawMagic(Unit unit, DespondencyMount m){
        Draw.color(FlamePal.redLight);
        float fout = 1f - m.magicOut;
        float fin = m.magicIn;

        float rad1 = 150f + fin * 150f;
        Lines.stroke(3f * fout);
        EmpathySpawner.progressiveCircle(unit.x, unit.y, rad1, 90f, fin);
        EmpathySpawner.progressiveCircle(unit.x, unit.y, rad1 / 3f, 180f, fin);
        EmpathySpawner.progressiveStar(unit.x, unit.y, rad1 / 3f, Time.time * 0.15f, 7, 2, fin);
        Lines.stroke(fout);
        EmpathySpawner.progressiveCircle(unit.x, unit.y, rad1 - 5f, -90f, fin);
        EmpathySpawner.progressiveCircle(unit.x, unit.y, rad1 / 2f, -90f, fin);
        EmpathySpawner.progressiveStar(unit.x, unit.y, rad1 / 2f, Time.time * 0.15f, 9, 2, fin);
        EmpathySpawner.progressiveStar(unit.x, unit.y, rad1 / 2f, Time.time * -0.15f, 4, 1, fin);
        Lines.stroke(3f * fout);
        EmpathySpawner.progressiveStar(unit.x, unit.y, rad1, Time.time * 0.1f, 4, 1, fin);
        EmpathySpawner.progressiveStar(unit.x, unit.y, rad1, -Time.time * 0.1f * 1.1f, 4, 1, fin);

        EmpathySpawner.progressiveStar(unit.x, unit.y, rad1, -90f, 3, 1, fin);
        for(int i = 0; i < 4; i++){
            float ang = i * 90f + Time.time * 0.2f;
            Vec2 v = Tmp.v1.trns(ang, rad1).add(unit.x, unit.y);
            Lines.stroke(3f * fout);
            EmpathySpawner.progressiveCircle(v.x, v.y, 90f, ang, fin);
            EmpathySpawner.progressiveStar(v.x, v.y, 90f, -90f, 5, 2, fin);
            Lines.stroke(fout);
            EmpathySpawner.progressiveCircle(v.x, v.y, 82f, ang, fin);
            EmpathySpawner.progressiveStar(v.x, v.y, 82f, 0f, 4, 1, fin);
            Lines.stroke(fout * 0.75f);
            EmpathySpawner.progressiveStar(v.x, v.y, 90f, 90f, 3, 1, fin);

            v.trns(ang, rad1 + 110f).add(unit.x, unit.y);
            Drawf.tri(v.x, v.y, 30f * fin * fout, 120f, ang);
            Drawf.tri(v.x, v.y, 30f * fin * fout, 20f, ang + 180f);
        }

        Draw.reset();
    }

    void drawMain(Unit unit, WeaponMount mount){
        DespondencyMount m = (DespondencyMount)mount;

        // ★ v160: drawOutline 阶段会先 applyOutlineColor, 部分情况下会把 Draw.color
        //   留成深色, 导致手臂/武器整片变黑 ("贴图错误" 观感)。这里强制恢复白色。
        Draw.color(Color.white);
        unit.type.applyColor(unit);
        Draw.color(Color.white);

        // ★ 用户要求: 不再渲染手臂 (上臂/前臂/爪), 但保留大招"展示武器"演出 ——
        //   悬浮武器扇面 + 施法光环, 投出的长矛同样在此绘制。
        if(!m.spears.isEmpty()){
            float z = Draw.z();
            for(SpearHolder spear : m.spears){
                Draw.z(Math.min(spear.spear.getZ(), z));
                spear.spear.drawRaw();
            }
            Draw.z(z);
        }

        // ★ 只画武器本体, 不画四肢与爪 (左右两侧对称, 构成环绕的武器阵列)。
        for(DespondencyArm arm : arms){
            if(m.times[arm.id] <= 0.001f) continue;
            arm.drawWeapon(unit, m.times[arm.id], false);
            arm.drawWeapon(unit, m.times[arm.id], true);
        }
        Draw.reset();
    }

    @Override
    public void init(){
        super.init();

        for(int i = 0; i < arms.size; i++){
            DespondencyArm arm = arms.get(i);
            arm.id = i;
        }
    }

    public static class DespondencyMount extends WeaponMount{
        float time;
        float[] times;

        public float activeTime;
        public int stage;
        public float stageTime;
        boolean active;

        boolean finalActive;
        float finalTime;
        Seq<SpearHolder> spears = new Seq<>();
        DesSpearEntity lastSpear;
        float spearTime;
        boolean spearFinal = false;

        boolean spearCollided = false;
        float spearCollidedTime;

        boolean targetDestroyed = false;

        float magicIn, magicOut;

        DespondencyMount(Weapon w){
            super(w);

            times = new float[((EndDespondencyWeapon)w).arms.size];
        }
    }

    /** 把一张手臂贴图沿两点拉伸绘制 (替代受 useLegacyLine 影响的 Lines.line)。 */
    static void drawLimb(TextureRegion reg, float x1, float y1, float x2, float y2, float thickness){
        if(reg == null) return;
        float len = Mathf.dst(x1, y1, x2, y2);
        if(len <= 0.01f || thickness <= 0.01f) return;
        // ★ 防止手臂被画成"方块/团块": 厚度不得超过该段长度的 0.85 倍,
        //   否则整张手臂贴图会被压成看不出形状的一块。
        thickness = Math.min(thickness, len * 0.85f);
        float ang = Angles.angle(x1, y1, x2, y2);
        Draw.rect(reg, (x1 + x2) / 2f, (y1 + y2) / 2f, len, thickness, ang);
    }

    static class SpearHolder{
        DesSpearEntity spear;
        float x, y;
        float fade;
        float dst;
        boolean flipped;

        SpearHolder(DesSpearEntity spear, float x, float y, float dst){
            this.spear = spear;
            this.x = x;
            this.y = y;
            this.dst = dst;
        }
    }

    class DespondencyArm{
        float x, y, rotation = -30f;
        float tx, ty, trot;
        float length1 = 64f - 5f, length2 = 68f - 5f;
        float insize = 5f;
        float scl = 1f;
        float tscl = 0f;

        float armrot, handrot = 4f;
        float delay;
        float speed = 0.02f;

        String name;
        TextureRegion weapon;
        float weaponOffset = 10f;
        float weaponScl = 1f;

        int id;

        DespondencyArm(String name){
            this.name = name;
        }

        /**
         * 只绘制握持的武器本体, 不绘制上臂/前臂/爪。
         *
         * <p>★ 用户要求"去掉手臂但保留大招展示武器的动画": 这里复用原手臂的
         * 关节解算得到手掌位置与朝向, 只把武器贴图画出来, 从而形成环绕单位的
         * 悬浮武器阵列 (左侧 flip=false, 右侧 flip=true)。</p>
         */
        void drawWeapon(Unit unit, float progress, boolean flip){
            if(weapon == null) return;

            int s = flip ? -1 : 1;
            Vec2 v = Tmp.v1.trns(unit.rotation - 90f, (x + tx * progress) * s, y + ty * progress).add(unit.x, unit.y);
            float rx = v.x, ry = v.y;
            float rprog = progress * 0.75f + 0.25f;
            float fscl = scl + tscl * progress;
            float len1 = length1 * fscl * rprog, len2 = length2 * fscl * rprog;

            float rot = unit.rotation + (rotation + trot * progress) * s;
            float rot2 = rot + (180f - (180f - armrot) * progress) * s;
            float rot3 = rot2 + handrot * progress * s;

            Tmp.v1.trns(rot, len1).add(rx, ry);
            float j1x = Tmp.v1.x, j1y = Tmp.v1.y;
            Tmp.v1.trns(rot2, len2).add(j1x, j1y);
            float j2x = Tmp.v1.x, j2y = Tmp.v1.y;
            Tmp.v1.trns(rot3, 12f * fscl).add(j2x, j2y);
            float hx = Tmp.v1.x, hy = Tmp.v1.y;

            float cprog = Mathf.curve(progress, 0f, 0.85f);

            TextureRegion reg = Tmp.tr1;
            reg.set(weapon);

            float mid = Mathf.lerp(reg.u, reg.u2, Mathf.clamp(0.5f - (weaponOffset / (weapon.width * Draw.scl))));
            reg.setU(Mathf.lerp(mid, weapon.u, cprog));
            reg.setU2(Mathf.lerp(mid, weapon.u2, cprog));

            float width = reg.width * fscl * Draw.scl * weaponScl;
            float height = reg.height * fscl * Draw.scl * weaponScl * s;

            Vec2 v2 = Tmp.v1.trns(rot3, weaponOffset * (width / (weapon.width * Draw.scl)));

            Draw.rect(reg, hx + v2.x, hy + v2.y, width, height, rot3);
        }

        void draw(Unit unit, float progress, boolean flip){
            int s = flip ? -1 : 1;
            Vec2 v = Tmp.v1.trns(unit.rotation - 90f, (x + tx * progress) * s, y + ty * progress).add(unit.x, unit.y);
            float rx = v.x, ry = v.y;
            float rprog = progress * 0.75f + 0.25f;
            float fscl = scl + tscl * progress;
            float len1 = length1 * fscl * rprog, len2 = length2 * fscl * rprog;

            float rot = unit.rotation + (rotation + trot * progress) * s;
            float rot2 = rot + (180f - (180f - armrot) * progress) * s;
            float rot3 = rot2 + handrot * progress * s;

            Tmp.v1.trns(rot, len1).add(rx, ry);
            float j1x = Tmp.v1.x, j1y = Tmp.v1.y;
            Tmp.v1.trns(rot2, len2).add(j1x, j1y);
            float j2x = Tmp.v1.x, j2y = Tmp.v1.y;
            Tmp.v1.trns(rot3, 12f * fscl).add(j2x, j2y);
            float hx = Tmp.v1.x, hy = Tmp.v1.y;

            Tmp.v1.set(j1x, j1y).sub(rx, ry).nor();
            float n1x = Tmp.v1.x, n1y = Tmp.v1.y;
            Tmp.v1.set(j2x, j2y).sub(j1x, j1y).nor();
            float n2x = Tmp.v1.x, n2y = Tmp.v1.y;

            for(int i = 0; i < 2; i++){
                TextureRegion root = armRegions[i][0], end = armRegions[i][1], hand = armRegions[i][2];

                // 爪/手
                Draw.rect(hand, hx, hy, hand.width * Draw.scl * fscl, hand.height * Draw.scl * fscl * s, rot3);
                // 前臂
                drawLimb(end, j1x - n2x * fscl * 5f, j1y - n2y * fscl * 5f,
                        j2x + n2x * fscl * 5f, j2y + n2y * fscl * 5f, end.height * Draw.scl * fscl);
                // 上臂
                drawLimb(root, rx - n1x * fscl * 5f, ry - n1y * fscl * 5f,
                        j1x + n1x * fscl * insize, j1y + n1y * fscl * insize, root.height * Draw.scl * fscl);

                if(i == 0){
                    float cprog = Mathf.curve(progress, 0f, 0.85f);

                    TextureRegion reg = Tmp.tr1;
                    reg.set(weapon);

                    float mid = Mathf.lerp(reg.u, reg.u2, Mathf.clamp(0.5f - (weaponOffset / (weapon.width * Draw.scl))));
                    reg.setU(Mathf.lerp(mid, weapon.u, cprog));
                    reg.setU2(Mathf.lerp(mid, weapon.u2, cprog));

                    float width = reg.width * fscl * Draw.scl * weaponScl;
                    float height = reg.height * fscl * Draw.scl * weaponScl * s;

                    Vec2 v2 = Tmp.v1.trns(rot3, weaponOffset * (width / (weapon.width * Draw.scl)));

                    Draw.rect(reg, hx + v2.x, hy + v2.y, width, height, rot3);
                }
            }
        }

        /**
         * 沿两点绘制一节手臂。
         *
         * <p>★ 不再使用 {@code Lines.line(region, ...)}: 该 API 的行为受全局
         * {@code Lines.useLegacyLine} 影响 (四套 Batch 收尾会把它置为 false),
         * 非 legacy 分支只取贴图边缘作为截面, 手臂会退化成一条细线 —— 这正是
         * "看不懂手臂是什么" 的原因。这里显式按 长度×贴图高度 拉伸整张贴图。</p>
         */
        void drawLimb(TextureRegion reg, float x1, float y1, float x2, float y2, float thickness){
            EndDespondencyWeapon.drawLimb(reg, x1, y1, x2, y2, thickness);
        }
    }
}
