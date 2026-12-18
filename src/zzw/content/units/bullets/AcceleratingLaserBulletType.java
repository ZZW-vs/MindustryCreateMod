package zzw.content.units.bullets;

import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.Lines;
import arc.math.Mathf;
import arc.math.geom.Intersector;
import arc.util.Tmp;
import arc.util.Time;
import mindustry.Vars;
import mindustry.entities.bullet.BulletType;
import mindustry.gen.Bullet;
import mindustry.graphics.Drawf;

/**
 * 加速激光 (PU_V8 AcceleratingLaserBulletType 移植版)
 * - 长度从 0 逐渐增长到 maxLength, 到达上限后维持
 * - 自定义绘制: 多色叠加 + 三角形箭镞收口
 * - 命中: 每 5 tick 对线段覆盖的敌方建筑/单位结算一次, 命中特效只在最远命中点播放
 * 简化: 用 v158 Units.nearbyEnemies + indexer.eachBlock 替代 Utils.collideLineRawEnemyRatio
 *       不做穿透计分/阻挡截断 (absorbLasers 除外)
 * 参考: PU_V8 main/src/unity/entities/bullet/laser/AcceleratingLaserBulletType.java
 */
public class AcceleratingLaserBulletType extends BulletType {
    /** 唯一长度口径: 光束实际长度、面板射程、索敌距离都用它 */
    public float maxLength = 1000f;
    public float laserSpeed = 15f;
    public float accel = 25f;
    public float width = 12f, collisionWidth = 8f;
    public float fadeTime = 60f;
    public float fadeInTime = 8f;
    /** 结束前是否随 fadeTime 把光束长度收束回炮口 (false 时只淡出宽度) */
    public boolean retractFade = false;
    public float oscOffset = 1.4f, oscScl = 1.1f;
    public Color[] colors = {Color.valueOf("ec745855"), Color.valueOf("ec7458aa"), Color.valueOf("ff9c5a"), Color.valueOf("ffd8a8")};

    /** 碰撞结算用的最远命中点 (单线程顺序结算, 复用字段避免每 5 tick 分配临时对象) */
    private float hitDst, hitX, hitY;
    private boolean hitAny;

    public AcceleratingLaserBulletType(float damage) {
        super(0f, damage);
        despawnEffect = mindustry.content.Fx.none;
        // 默认不产生命中特效: 只有显式配置了 hitEffect 的弹体 (aphelion/mantle) 才播放
        hitEffect = mindustry.content.Fx.none;
        collides = false;
        pierce = true;
        impact = true;
        keepVelocity = false;
        hittable = false;
        absorbable = false;
    }

    @Override
    public float estimateDPS() {
        return damage * (lifetime / 2f) / 5f * 3f;
    }

    @Override
    public float continuousDamage() {
        return damage / 5f * 60f;
    }

    @Override
    public void init() {
        super.init();
        // ★ 射程一致性: 光束实际打满 maxLength, 面板/索敌也统一使用 maxLength
        //   (原 PU 的 maxLength / 1.5f 会让面板距离只有真实攻击距离的 2/3)
        range = maxLength;
        drawSize = maxLength * 2f;
        despawnHit = false;
    }

    @Override
    public void draw(Bullet b) {
        float fadeIn = fadeInTime <= 0f ? 1f : Mathf.clamp(b.time / fadeInTime);
        float fade = Mathf.clamp(b.time > b.lifetime - fadeTime ? 1f - (b.time - (lifetime - fadeTime)) / fadeTime : 1f) * fadeIn;
        float tipHeight = width / 2f;

        // ★ 收束: 生命末期把可见长度平滑缩回炮口 (伤害/实际长度不变, 仅视觉)
        float len = b.fdata;
        if (retractFade) {
            float end = Math.max(b.lifetime - fadeTime, 0f);
            float retract = Mathf.clamp((b.time - end) / fadeTime);
            len *= 1f - retract;
        }
        // ★ 箭镞基点回撤 width: 前伸仍为 2·width, 箭尖只比伤害终点多出 width (原为 1.5·width)
        float tip = Math.max(len - width, 0f);

        Lines.lineAngle(b.x, b.y, b.rotation(), len);
        for (int i = 0; i < colors.length; i++) {
            float f = ((float)(colors.length - i) / colors.length);
            float w = f * (width + Mathf.absin(Time.time + (i * oscOffset), oscScl, width / 4)) * fade;

            Tmp.v2.trns(b.rotation(), tip).add(b);
            Tmp.v1.trns(b.rotation(), width * 2f).add(Tmp.v2);
            Draw.color(colors[i]);
            Fill.circle(b.x, b.y, w / 2f);
            Lines.stroke(w);
            Lines.line(b.x, b.y, Tmp.v2.x, Tmp.v2.y, false);
            for (int s : Mathf.signs) {
                Tmp.v3.trns(b.rotation(), w * -0.7f, w * s);
                Fill.tri(Tmp.v2.x, Tmp.v2.y, Tmp.v1.x, Tmp.v1.y, Tmp.v2.x + Tmp.v3.x, Tmp.v2.y + Tmp.v3.y);
            }
        }
        Tmp.v2.trns(b.rotation(), len + tipHeight).add(b);
        Drawf.light(b.x, b.y, Tmp.v2.x, Tmp.v2.y, width * 2f, colors[0], 0.5f);
        Draw.reset();
    }

    @Override
    public void drawLight(Bullet b) {
        // 不绘制光源 (在 draw 中处理)
    }

    @Override
    public void init(Bullet b) {
        super.init(b);
        b.fdata = 0f;
    }

    @Override
    public void update(Bullet b) {
        boolean timer = b.timer(0, 5f);

        // ★ 速度闭式解: 第 n tick 的伸展速度 = n(n-1)/(2·accel), 封顶 laserSpeed
        //   与逐帧累加 velocityTime/accel 等价, 但不需要为每发子弹 new LaserData (减少 GC 噪声)
        if (accel > 0.01f) {
            float n = b.time + 1f;
            float velocity = Math.min(laserSpeed, n * (n - 1f) / (2f * accel));
            b.fdata = Mathf.clamp(b.fdata + (velocity * Time.delta), 0f, maxLength);
        } else if (timer) {
            b.fdata = maxLength;
        }

        // 每 5 tick 进行一次碰撞检测
        if (timer) {
            Tmp.v1.trns(b.rotation(), b.fdata).add(b);
            checkLaserCollision(b, b.x, b.y, Tmp.v1.x, Tmp.v1.y);
        }
    }

    /** 简化版激光碰撞检测: 只对"贴着激光线段"的目标造成伤害 */
    private void checkLaserCollision(Bullet b, float x1, float y1, float x2, float y2) {
        float dmg = damage;

        // ★ 最远命中点: 命中特效只在光束末端 (最远命中目标) 播放一次, 避免穿透时沿线刷满火花
        hitDst = -1f;
        hitAny = false;

        // 检测建筑: 用"点到线段距离"过滤, 只打激光横扫过的建筑
        // (原来直接用 indexer 的圆形范围, 会把光束半径内的所有建筑全部误伤, 与视觉完全不符)
        mindustry.Vars.indexer.eachBlock(null, x1, y1, b.fdata + 50f,
                build -> build.team != b.team,
                build -> {
                    float br = build.block.size * Vars.tilesize / 2f;
                    if (Intersector.distanceSegmentPoint(x1, y1, x2, y2, build.x, build.y) > collisionWidth + br) return;

                    if (build.block.absorbLasers) {
                        // 撞到吸收激光的建筑, 截断激光长度
                        b.fdata = Math.min(b.fdata, b.dst(build) - br);
                    }
                    build.damage(dmg * buildingDamageMultiplier);

                    trackHit(b, build.x, build.y);
                });

        // 检测单位
        mindustry.entities.Units.nearbyEnemies(b.team, x1, y1, b.fdata + 50f, unit -> {
            if (!unit.hittable()) return;
            if (Intersector.distanceSegmentPoint(x1, y1, x2, y2, unit.x, unit.y) > collisionWidth + unit.hitSize / 2f)
                return;
            unit.damage(dmg);
            Tmp.v3.set(unit).sub(b).nor().scl(knockback * 80f);
            if (impact) Tmp.v3.setAngle(b.rotation() + (knockback < 0 ? 180f : 0f));
            unit.impulse(Tmp.v3);
            unit.apply(status, statusDuration);

            trackHit(b, unit.x, unit.y);
        });

        if (hitAny && hitEffect != null && hitEffect != mindustry.content.Fx.none) {
            hitEffect.at(hitX, hitY, b.rotation(), hitColor);
        }
    }

    /** 记录离炮口最远的命中点 (命中特效只在这个位置播放)。 */
    private void trackHit(Bullet b, float x, float y) {
        float dst = b.dst(x, y);
        if (!hitAny || dst > hitDst) {
            hitDst = dst;
            hitX = x;
            hitY = y;
            hitAny = true;
        }
    }
}
