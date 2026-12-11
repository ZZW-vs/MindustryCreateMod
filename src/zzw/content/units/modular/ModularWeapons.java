package zzw.content.units.modular;

import arc.*;
import arc.func.*;
import arc.graphics.*;
import arc.graphics.g2d.*;
import arc.math.*;
import arc.math.geom.*;
import arc.scene.ui.layout.*;
import arc.util.*;
import mindustry.Vars;
import mindustry.content.*;
import mindustry.entities.*;
import mindustry.entities.abilities.*;
import mindustry.entities.bullet.*;
import mindustry.entities.units.*;
import mindustry.game.*;
import mindustry.game.Teams.*;
import mindustry.gen.*;
import mindustry.graphics.*;
import mindustry.type.*;
import mindustry.world.*;

import static mindustry.Vars.*;

/** 模块化坦克使用的特殊武器/子弹/能力. */
class MultiBarrelWeapon extends Weapon{
    public int barrels = 2;
    public float barrelSpacing = 6f;
    public float barrelOffset = 0f;
    public float barrelRecoil = 0f;
    public boolean mirrorBarrels = false;
    public TextureRegion barrelRegion, barrelOutlineRegion;
    private final static Vec2 tv = new Vec2();

    public MultiBarrelWeapon(String name){
        super(name);
        mountType = MultiBarrelMount::new;
    }

    @Override
    public void load(){
        super.load();
        barrelRegion = Core.atlas.find(name + "-barrel");
        barrelOutlineRegion = Core.atlas.find(name + "-barrel-outline");
    }

    @Override
    public void update(Unit unit, WeaponMount mount){
        super.update(unit, mount);
        MultiBarrelMount mMount = ((MultiBarrelMount)mount);
        for(int i = 0; i < mMount.recoils.length; i++){
            mMount.recoils[i] = Math.max(0f, mMount.recoils[i] - (((barrelRecoil / reload) / barrels) * Time.delta));
        }
    }

    @Override
    public void drawOutline(Unit unit, WeaponMount mount){
        if(barrelOutlineRegion.found()){
            MultiBarrelMount mMount = ((MultiBarrelMount)mount);
            float
            rotation = unit.rotation - 90,
            weaponRotation = rotation + (rotate ? mount.rotation : 0),
            recoil = -((mount.reload) / reload * this.recoil),
            wx = unit.x + Angles.trnsx(rotation, x, y) + Angles.trnsx(weaponRotation, 0, recoil),
            wy = unit.y + Angles.trnsy(rotation, x, y) + Angles.trnsy(weaponRotation, 0, recoil);

            int barrels = mMount.recoils.length;

            Intc drawBarrel = i -> {
                float offset = i * barrelSpacing - (barrels - 1) * barrelSpacing / 2f;
                int s = Mathf.sign((!mirrorBarrels || offset < 0) != flipSprite);
                tv.trns(weaponRotation - 90f, barrelOffset + -mMount.recoils[i], offset).add(wx, wy);
                Draw.rect(barrelOutlineRegion,
                tv.x, tv.y,
                barrelOutlineRegion.width * Draw.scl * -Mathf.sign(flipSprite) * s,
                barrelOutlineRegion.height * Draw.scl,
                weaponRotation);
            };

            if(!flipSprite){
                for(int i = 0; i < barrels; i++){
                    drawBarrel.get(i);
                }
            }else{
                for(int i = barrels - 1; i >= 0; i--){
                    drawBarrel.get(i);
                }
            }
        }

        super.drawOutline(unit, mount);
    }

    @Override
    public void draw(Unit unit, WeaponMount mount){
        MultiBarrelMount mMount = ((MultiBarrelMount)mount);

        float
        rotation = unit.rotation - 90,
        weaponRotation = rotation + (rotate ? mount.rotation : 0),
        recoil = -((mount.reload) / reload * this.recoil),
        wx = unit.x + Angles.trnsx(rotation, x, y) + Angles.trnsx(weaponRotation, 0, recoil),
        wy = unit.y + Angles.trnsy(rotation, x, y) + Angles.trnsy(weaponRotation, 0, recoil);

        int barrels = mMount.recoils.length;

        if(shadow > 0){
            Drawf.shadow(wx, wy, shadow);
        }

        if(outlineRegion.found() && top){
            Draw.rect(outlineRegion,
            wx, wy,
            outlineRegion.width * Draw.scl * -Mathf.sign(flipSprite),
            outlineRegion.height * Draw.scl,
            weaponRotation);
        }

        Intc drawBarrel = i -> {
            float offset = i * barrelSpacing - (barrels - 1) * barrelSpacing / 2f;
            int s = Mathf.sign((!mirrorBarrels || offset < 0) != flipSprite);
            tv.trns(weaponRotation + 90f, barrelOffset + -mMount.recoils[i], offset).add(wx, wy);
            if(top && barrelOutlineRegion.found()){
                Draw.rect(barrelOutlineRegion,
                tv.x, tv.y,
                barrelOutlineRegion.width * Draw.scl * -Mathf.sign(flipSprite) * s,
                barrelOutlineRegion.height * Draw.scl,
                weaponRotation);
            }
            Draw.rect(barrelRegion,
            tv.x, tv.y,
            barrelRegion.width * Draw.scl * -Mathf.sign(flipSprite) * s,
            barrelRegion.height * Draw.scl,
            weaponRotation);
        };

        if(!flipSprite){
            for(int i = 0; i < barrels; i++){
                drawBarrel.get(i);
            }
        }else{
            for(int i = barrels - 1; i >= 0; i--){
                drawBarrel.get(i);
            }
        }

        Draw.rect(region,
        wx, wy,
        region.width * Draw.scl * -Mathf.sign(flipSprite),
        region.height * Draw.scl,
        weaponRotation);
    }

    @Override
    protected void shoot(Unit unit, WeaponMount mount, float shootX, float shootY, float rotation){
        MultiBarrelMount mMount = ((MultiBarrelMount)mount);
        float offset = Mathf.mod(mMount.inUse, mMount.recoils.length) * barrelSpacing - (mMount.recoils.length - 1) * barrelSpacing / 2f;
        tv.trns(rotation, 0f, offset);
        shootX += tv.x;
        shootY += tv.y;

        super.shoot(unit, mount, shootX, shootY, rotation);

        mMount.recoils[Mathf.mod(mMount.inUse, mMount.recoils.length)] = barrelRecoil;
        mMount.inUse += Mathf.sign(flipSprite);
        mMount.inUse %= mMount.recoils.length;
    }

    public static class MultiBarrelMount extends WeaponMount{
        int inUse = 0;
        float[] recoils;

        public MultiBarrelMount(Weapon weapon){
            super(weapon);
            recoils = new float[((MultiBarrelWeapon)weapon).barrels];
            if(weapon.flipSprite) inUse = recoils.length - 1;
        }
    }
}

class PointDefenseWeapon extends Weapon{
    public Color color = Color.white;
    public Effect beamEffect = Fx.pointBeam;

    public PointDefenseWeapon(String name){
        super(name);
    }

    public PointDefenseWeapon(){
    }

    {
        predictTarget = false;
        autoTarget = true;
        controllable = false;
        rotate = true;
        useAttackRange = false;
        targetInterval = 10f;
    }

    @Override
    public void addStats(UnitType u, Table t){
        t.add(Core.bundle.format("weapon.pointdefense"));
        super.addStats(u, t);
    }

    @Override
    protected Teamc findTarget(Unit unit, float x, float y, float range, boolean air, boolean ground){
        return findEnemyBullet(unit.team, x, y, range);
    }

    public static Bullet findEnemyBullet(Team team, float x, float y, float range){
        Bullet[] min = {null};
        float[] minV = {Float.MAX_VALUE};
        Groups.bullet.intersect(x - range, y - range, range * 2, range * 2, b -> {
            if(b.team != team && b.type().hittable){
                float v = b.dst2(x, y);
                if(v < minV[0]){
                    min[0] = b;
                    minV[0] = v;
                }
            }
        });
        return min[0];
    }

    @Override
    protected boolean checkTarget(Unit unit, Teamc target, float x, float y, float range){
        if(!(target.within(unit, range) && target.team() != unit.team && target instanceof Bullet)){
            return true;
        }
        Bullet bullet = (Bullet)target;
        return bullet.type == null || !bullet.type.hittable;
    }

    @Override
    protected void shoot(Unit unit, WeaponMount mount, float shootX, float shootY, float rotation){
        if(!(mount.target instanceof Bullet)){
            return;
        }
        Bullet target = (Bullet)mount.target;

        float bulletDamage = bullet.damage * unit.damageMultiplier() * state.rules.unitDamage(unit.team);
        if(target.damage() > bulletDamage){
            target.damage(target.damage() - bulletDamage);
        }else{
            target.remove();
        }

        beamEffect.at(shootX, shootY, rotation, color, new Vec2().set(target));
        bullet.shootEffect.at(shootX, shootY, rotation, color);
        bullet.hitEffect.at(target.x, target.y, color);
        shootSound.at(shootX, shootY, Mathf.random(0.9f, 1.1f));
        mount.recoil = 1f;
        mount.heat = 1f;
    }
}

class GrenadeBulletType extends BulletType{
    public float width, height;
    public Color frontColor = Color.gray, backColor = Pal.bulletYellowBack, mixColorFrom = new Color(1.0f, 1.0f, 1.0f, 0.0f), mixColorTo = new Color(1.0f, 1.0f, 1.0f, 0.0f);
    public TextureRegion frontRegion, backRegion;

    @Override
    public void load(){
        super.load();
        this.trailEffect = Fx.artilleryTrail;
        this.width = 6;
        this.height = 4;
        this.hitEffect = Fx.blastExplosion;
        this.frontRegion = Core.atlas.find("bullet");
        this.backRegion = Core.atlas.find("bullet-back");
    }

    public boolean justBounced(Bullet b){
        float x = b.fin();
        float px = (b.time - Time.delta * 2f) / b.lifetime;
        return Math.floor(5 * x) != Math.floor(5 * px);
    }

    @Override
    public void update(Bullet b){
        super.update(b);

        if(this.justBounced(b)){
            b.vel.x *= 0.8;
            b.vel.y *= 0.8;
        }

        float zh = this.getZ(b);
        Tile tile = Vars.world.tileWorld(b.x, b.y);
        if(tile == null || tile.build == null || zh > 0.2 || b.fin() < 0.05) return;

        if(tile.solid()){
            b.trns(-b.vel.x, -b.vel.y);
            float penX = Math.abs(tile.build.x - b.x);
            float penY = Math.abs(tile.build.y - b.y);
            if(penX > penY){
                b.vel.x *= -0.5;
            }else{
                b.vel.y *= -0.5;
            }
        }
    }

    @Override
    public float calculateRange(){
        float t = this.speed * 0.8f;
        float acc = 0;
        for(int i = 0; i < 5; i++){
            t *= 0.8;
            acc += this.lifetime * 0.2f * t;
        }
        return Math.max(acc, this.maxRange);
    }

    public float getZ(Bullet b){
        float x = b.fin();
        return Math.abs(Mathf.sin(5 * x * Mathf.pi)) / (Mathf.floor(x * 5) * Mathf.floor(x * 5) + 1);
    }

    @Override
    public boolean testCollision(Bullet bullet, Building tile){
        return super.testCollision(bullet, tile) && this.getZ(bullet) < 0.2;
    }

    @Override
    public void draw(Bullet b){
        if(b.fin() < 0.15 && b.timer.get(0, (3 + b.fslope() * 2))){
            this.trailEffect.at(b.x, b.y, b.fslope() * 4.0f * Mathf.clamp(b.fout()), this.backColor);
        }

        float scl = this.getZ(b) + 1;
        float offset = Time.time * 3.0f;
        float height = this.height * scl;
        float width = this.width * scl;
        boolean flash = Mathf.pow(2, 5 * b.fin() - 1) % 1.0 > 0.5;

        Color mix = Tmp.c1.set(this.mixColorFrom).lerp(this.mixColorTo, b.fin());

        Draw.mixcol(mix, mix.a);

        Draw.color(this.backColor);
        Draw.rect(this.backRegion, b.x, b.y, width, height, b.rotation() - 90 + offset);
        Draw.color(this.frontColor.cpy().lerp(Color.white, flash ? 1 : 0));
        Draw.rect(this.frontRegion, b.x, b.y, width, height, b.rotation() - 90 + offset);

        Draw.reset();
    }
}

class SuicideExplosionAbility extends Ability{
    public float radius = 8;
    public float damage = 1;
    public int fragments = 0;
    public BulletType frag = Bullets.placeholder;
    public float fragVelocityMin = 0;
    public float fragVelocityMax = 1;
    public float fragLifeMin = 1;
    public float fragLifeMax = 1;

    public SuicideExplosionAbility(){
    }

    @Override
    public void death(Unit unit){
        super.death(unit);
        Fx.dynamicExplosion.at(unit.x, unit.y, radius / 16f);
        Damage.damage(unit.team, unit.x, unit.y, damage, radius);
        if(fragments > 0){
            for(int i = 0; i < fragments; i++){
                float len = Mathf.random(1f, 7f);
                float a = Mathf.range(180);
                frag.create(unit, unit.team, unit.x + Angles.trnsx(a, len), unit.y + Angles.trnsy(a, len), a, Mathf.random(fragVelocityMin, fragVelocityMax), Mathf.random(fragLifeMin, fragLifeMax));
            }
        }
    }
}

class SuspiciousAbility extends Ability{
    @Override
    public void update(Unit unit){
        super.update(unit);
        if(Mathf.random() < 0.001){
            Team t = unit.team();
            for(TeamData team : Vars.state.teams.active){
                if(team.team != t){
                    unit.team(team.team);
                    return;
                }
            }
        }
    }
}
