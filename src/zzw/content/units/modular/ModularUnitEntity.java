package zzw.content.units.modular;

import arc.Events;
import arc.math.*;
import arc.math.geom.*;
import arc.struct.*;
import arc.util.*;
import arc.util.io.*;
import mindustry.*;
import mindustry.io.TypeIO;
import mindustry.entities.abilities.*;
import mindustry.entities.units.*;
import mindustry.game.EventType.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.*;
import mindustry.world.blocks.environment.*;

import zzw.content.units.ZEntityRegister;
import zzw.content.units.modular.PanelDoodadType.PanelDoodad;

import java.util.*;

import static mindustry.Vars.*;

/** PU_V8 ModularUnitComp + 生成实体类的等价实现. */
public class ModularUnitEntity extends UnitEntity implements ModularUnitc{
    public transient ModularConstruct construct;
    public transient boolean constructLoaded = false;
    public transient Seq<PanelDoodad> doodadlist = new Seq<>();
    public byte[] constructdata;

    public transient float driveDist = 0;
    public transient float clipsize = 0;
    public transient float[] partTransientProp;

    public transient float enginepower = 0;
    public transient float speed = 0;
    public transient float rotateSpeed = 0;
    public transient float massStat = 0;
    public transient float weaponrange = 0;
    public transient int itemcap = 0;
    public transient boolean differentialSteer = true;

    public transient float statHp = 0;
    protected transient float lastHealth = 0;
    protected transient float lastHealthChanged;
    protected transient float lastShield = 0;

    protected transient WindowedMean healthBalanceMean = new WindowedMean(120);

    public transient float rotateVel = 0;
    public transient float steerAngle = 0;
    transient float savedHp = -1;

    public static ModularUnitEntity create(){
        return new ModularUnitEntity();
    }

    @Override
    public int classId(){
        return ZEntityRegister.classId(ModularUnitEntity.class);
    }

    @Override
    public void remove(){
        super.remove();
        //不然每个阵亡/被清掉的单位都会在 cache 里留一条引用, 越攒越多
        ModularConstruct.cache.remove(this);
    }

    //==== ModularUnitc accessors ====

    @Override
    public ModularConstruct construct(){
        return construct;
    }

    @Override
    public void construct(ModularConstruct construct){
        this.construct = construct;
    }

    @Override
    public Seq<PanelDoodad> doodadlist(){
        return doodadlist;
    }

    @Override
    public byte[] constructdata(){
        return constructdata;
    }

    @Override
    public void constructdata(byte[] data){
        constructdata = data;
    }

    @Override
    public float[] partTransientProp(){
        return partTransientProp;
    }

    @Override
    public float rotateVel(){
        return rotateVel;
    }

    @Override
    public float steerAngle(){
        return steerAngle;
    }

    @Override
    public boolean differentialSteer(){
        return differentialSteer;
    }

    //==== keep MDTX-like health tracking (事件不存在时行为等同于原版) ====

    public void healthChanged(){
        lastHealthChanged = health;
    }

    @Override
    public void clampHealth(){
        healthChanged();
        super.clampHealth();
    }

    public float healthBalance(){
        return healthBalanceMean.mean();
    }

    //==== add ====

    @Override
    public void add(){
        super.add();
        if(ModularConstruct.cache.containsKey(this)){
            construct = ModularConstruct.cache.get(this);
            partTransientProp = new float[construct.partlist.size];
        }else{
            if(constructdata != null){
                construct = ModularConstruct.get(constructdata);
                partTransientProp = new float[construct.partlist.size];
            }else{
                String templatestr = Z_ModularUnits.modularUnitSmall.templates.random();
                constructdata = Base64.getDecoder().decode(templatestr.trim().replaceAll("[\\t\\n\\r]+", ""));
                construct = ModularConstruct.get(constructdata);
                partTransientProp = new float[construct.partlist.size];
            }
        }
        byte[] compdata = construct.getCompressedData();
        constructdata = Arrays.copyOf(compdata, compdata.length);

        ModularUnitStatMap statmap = construct.getStatMap(ModularUnitStatMap.class);
        applyStatMap(statmap);
        if(construct != ModularConstruct.placeholder){
            constructLoaded = true;
            if(!headless){
                UnitDoodadGenerator.initDoodads(construct.parts.length, doodadlist, construct);
            }
            int w = construct.parts.length;
            int h = construct.parts[0].length;
            int maxx = 0, minx = 256;
            int maxy = 0, miny = 256;

            for(int j = 0; j < h; j++){
                for(int i = 0; i < w; i++){
                    if(construct.parts[i][j] != null){
                        maxx = Math.max(i, maxx);
                        minx = Math.min(i, minx);
                        maxy = Math.max(j, maxy);
                        miny = Math.min(j, miny);
                    }
                }
            }
            clipsize = Mathf.dst((maxy - miny), (maxx - minx)) * ModularPartType.partSize * 6;
            hitSize(((maxy - miny) + (maxx - minx)) * 0.5f * ModularPartType.partSize);
            updateLastPosition();
        }
    }

    public void applyStatMap(ModularUnitStatMap statmap){
        if(construct.parts.length == 0){
            Log.info("construct has no parts!");
            return;
        }
        float power = statmap.power;
        float poweruse = statmap.powerUsage;
        float eff = Mathf.clamp(power / poweruse, 0, 1.25f);

        float hratio = Mathf.clamp(this.health / this.maxHealth);
        this.maxHealth = statmap.health;
        statHp = maxHealth;
        if(savedHp <= 0){
            this.health = hratio * this.maxHealth;
        }else{
            this.health = savedHp;
            savedHp = -1;
        }
        ValueList weapons = statmap.stats.getList("weapons");
        mounts = new WeaponMount[weapons.length()];
        weaponrange = 0;

        int weaponslots = statmap.weaponSlots;
        int weaponslotsused = statmap.weaponslotuse;

        for(int i = 0; i < weapons.length(); i++){
            Weapon weapon = getWeaponFromStat(weapons.getMap(i));
            weapon.reload *= 1f / eff;
            if(weaponslotsused > weaponslots){
                weapon.reload *= 4f * (weaponslotsused - weaponslots);
            }
            if(!headless){
                weapon.load();
            }
            mounts[i] = weapon.mountType.get(weapon);
            ModularPart mpart = weapons.getMap(i).get("part");
            weaponrange = Math.max(weaponrange, weapon.bullet.range + Mathf.dst(mpart.cx, mpart.cy) * ModularPartType.partSize);
        }

        int abilityslots = statmap.abilityslots;
        int abilityslotsused = statmap.abilityslotuse;

        if(abilityslotsused <= abilityslots){
            ValueList abilitiesStats = statmap.stats.getList("abilities");
            Ability[] resultAbilities = new Ability[abilitiesStats.length()];
            for(int i = 0; i < abilitiesStats.length(); i++){
                ValueMap abilityStat = abilitiesStats.getMap(i);
                Ability ability = abilityStat.get("ability");

                resultAbilities[i] = ability.copy();
            }
            abilities(resultAbilities);
        }

        this.massStat = statmap.mass * 8f;

        speed = eff * Mathf.pow(Mathf.clamp(statmap.weightCapacity * 8f / this.massStat, 0, 1), 3) * statmap.speed;
        rotateSpeed = Mathf.clamp(statmap.turningspeed / (float)Math.max(construct.parts.length, construct.parts[0].length), 0, 5);

        armor = statmap.armour;
        itemcap = (int)statmap.itemcapacity;

        differentialSteer = statmap.differentialSteering;
    }

    @Override
    public void setType(UnitType type){
        this.type = type;
        if(controller == null) controller(type.createController(this));
        if(type != Z_ModularUnits.modularUnitSmall){
            this.maxHealth = type.health;
            drag(type.drag);
            this.armor = type.armor;
            hitSize(type.hitSize);
            if(mounts().length != type.weapons.size) setupWeapons(type);
            if(abilities().length != type.abilities.size){
                abilities(type.abilities.map(Ability::copy).toArray(Ability.class));
            }
        }
    }

    @Override
    public void setupWeapons(UnitType def){
        if(def != Z_ModularUnits.modularUnitSmall){
            mounts = new WeaponMount[def.weapons.size];
            for(int i = 0; i < mounts.length; i++){
                mounts[i] = def.weapons.get(i).mountType.get(def.weapons.get(i));
            }
        }
    }

    public void initWeapon(Weapon w){
        if(w.recoilTime < 0) w.recoilTime = w.reload;
    }

    public Weapon getWeaponFromStat(ValueMap weaponstat){
        Weapon weapon = weaponstat.get("weapon");
        initWeapon(weapon);
        return weapon;
    }

    //==== replaces ====

    @Override
    public void update(){
        super.update();
        healthBalanceMean.add((this.health - this.lastHealth + (this.shield - this.lastShield)) / Time.delta);
        this.lastHealth = this.health;
        this.lastShield = this.shield;
        if(construct != null && constructdata == null){
            Log.info("uh constructdata died");
            byte[] compdata = construct.getCompressedData();
            constructdata = Arrays.copyOf(compdata, compdata.length);
        }
        if(partTransientProp == null){
            Log.info("partTransientProp was null fsr");
            partTransientProp = new float[construct.partlist.size];
        }
        if(construct != null){
            construct.hasCustomUpdate.each(part -> {
                part.type.update(this, part);
            });
        }
        //停稳后让前轮回正; 行进中的转向角由 rotateMove 的 lerp 控制, 这里再乘一次 0.98 会和它打架, 永远转不到位
        if(construct != null && elevation < 0.01f && vel.len2() < 0.001f){
            steerAngle = Mathf.lerpDelta(steerAngle, 0f, 0.12f);
        }
        if(!mindustry.Vars.headless && constructLoaded && vel.len2() > 0.04f && elevation < 0.5f){
            float back = rotation + 180f, r = hitSize * 0.55f, w = hitSize * 0.35f;
            if(arc.math.Mathf.chanceDelta(0.45f)){
                int side = arc.math.Mathf.chance(0.5f) ? 1 : -1;
                float px = x + arc.math.Angles.trnsx(back, r) + arc.math.Angles.trnsx(rotation + 90f, w * side);
                float py = y + arc.math.Angles.trnsy(back, r) + arc.math.Angles.trnsy(rotation + 90f, w * side);
                mindustry.gen.Building under = mindustry.Vars.world.buildWorld(px, py);
                if(under == null) zzw.content.blocks.modular.ModularTurretFx.trackDust.at(px, py, back, floorOn() == null ? arc.graphics.Color.gray : floorOn().mapColor);
            }
            if(arc.math.Mathf.chanceDelta(0.25f)){
                zzw.content.blocks.modular.ModularTurretFx.exhaust.at(x + arc.math.Angles.trnsx(back, r), y + arc.math.Angles.trnsy(back, r), back);
            }
        }
        if(maxHealth != statHp){
            maxHealth = statHp;
        }
    }

    @Override
    public int itemCapacity(){
        return itemcap;
    }

    @Override
    public boolean hasWeapons(){
        return mounts.length > 0;
    }

    @Override
    public float range(){
        return weaponrange;
    }

    @Override
    public float clipSize(){
        if(isBuilding()){
            return state.rules.infiniteResources ? Float.MAX_VALUE : Math.max(clipsize, type.region.width) + buildingRange + tilesize * 4.0F;
        }
        if(mining()){
            return clipsize + type.mineRange;
        }
        return clipsize;
    }

    @Override
    public float speed(){
        float strafePenalty = isGrounded() || !isPlayer() ? 1.0F : Mathf.lerp(1.0F, type.strafePenalty, Angles.angleDist(vel().angle(), rotation) / 180.0F);
        float boost = Mathf.lerp(1.0F, type.canBoost ? type.boostMultiplier : 1.0F, elevation);
        return speed * strafePenalty * boost * floorSpeedMultiplier();
    }

    @Override
    public float mass(){
        return massStat == 0 ? type.hitSize * type.hitSize : massStat;
    }

    private float steerAngle(float from, float to){
        from = Mathf.mod(from, 360.0F);
        to = Mathf.mod(to, 360.0F);
        float b = Angles.backwardDistance(from, to);
        float f = Angles.forwardDistance(from, to);
        if(from > to == b > f){
            return -b;
        }else{
            return f;
        }
    }

    @Override
    public void rotateMove(Vec2 vec){
        float vecangle = vec.angle();
        boolean isZero = vec.isZero();
        //角度差很大时改用差速原地转向
        boolean pivot = differentialSteer && !isZero
            && Math.abs(Angles.angleDist(rotation, vecangle)) > rotateSpeed * 16f;

        if(pivot){
            //原地转向时主动制动, 否则旧速度会让履带车在没转正前继续横着滑
            vel.approachDelta(Tmp.v2.setZero(), Math.max(speed, 0.5f) * 0.15f);
        }else{
            moveAt(Tmp.v2.trns(rotation, vec.len()));
        }

        if(!isZero){
            float rate = pivot
                ? 20f * speed * Math.max(Time.delta, 1f) / hitSize()
                : 4f * rotateSpeed * Math.max(Time.delta, 1f) * (vec.len() + 0.1f);
            rotateVel = Angles.moveToward(rotation, vecangle, rate) - rotation;
            rotation += rotateVel;
            steerAngle = Mathf.lerpDelta(steerAngle, steerAngle(rotation, vecangle), 0.25f);
        }else{
            rotateVel *= 0.8f;
        }

        //履带/轮式车辆只能沿车头方向滚动: 前进、倒车、原地转向三种情况都要清掉横向分量,
        //否则差速转向时残余的旧速度会以侧滑形式拖着车体平移
        float dx = Angles.trnsx(rotation, 1f), dy = Angles.trnsy(rotation, 1f);
        float along = vel.x * dx + vel.y * dy;
        vel.set(dx * along, dy * along);
    }

    @Override
    public void lookAt(float angle){
        rotation = Angles.moveToward(rotation, angle, rotateSpeed * Time.delta * speedMultiplier());
    }

    @Override
    public void updateDrowning(){
        Floor floor = drownFloor();
        if(floor != null && floor.isLiquid && floor.drownTime > 0){
            lastDrownFloor = floor;
            drownTime += Time.delta / floor.drownTime / type.drownTimeMultiplier / (hitSize() / 8f);
            if(Mathf.chanceDelta(0.05F)){
                floor.drownUpdateEffect.at(x(), y(), hitSize(), floor.mapColor);
            }
            if(drownTime >= 0.999F && !net.client()){
                kill();
                Events.fire(new UnitDrownEvent(this));
            }
        }else{
            drownTime -= Time.delta / 50.0F;
        }
        drownTime = Mathf.clamp(drownTime);
    }

    //==== persistence ====

    @Override
    public void write(Writes write){
        super.write(write);
        TypeIO.writeBytes(write, constructdata);
    }

    @Override
    public void read(Reads read){
        super.read(read);
        constructdata = TypeIO.readBytes(read);
        savedHp = health;
    }

    @Override
    public void writeSync(Writes write){
        super.writeSync(write);
        TypeIO.writeBytes(write, constructdata);
    }

    @Override
    public void readSync(Reads read){
        super.readSync(read);
        constructdata = TypeIO.readBytes(read);
    }
}
