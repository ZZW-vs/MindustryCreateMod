package zzw.content.units.modular;

import arc.*;
import arc.graphics.g2d.*;
import arc.math.*;
import arc.scene.ui.layout.*;
import arc.struct.*;
import arc.util.*;
import mindustry.entities.abilities.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.meta.*;

import static mindustry.Vars.tilesize;
import static zzw.content.units.modular.ModularPartStat.MergePriorities.*;

/** 所有部件统计的合集 (1:1 移植自 PU_V8 unity.parts.stat.*). */
class AdditiveStat extends ModularPartStat{
    float value = 0;

    public AdditiveStat(String name, float value){
        super(name);
        this.value = value;
    }

    public void display(Table table){
        String valuestr = ": [accent]" + value;
        if(value % 1 <= 0.001f){
            valuestr = ": [accent]" + (int)value;
        }
        table.row();
        table.add("[lightgray]" + Core.bundle.get("ui.parts.stattype." + name) + valuestr).left().top();
    }

    @Override
    public void merge(ModularPartStatMap id, ModularPart part){
        if(id instanceof ModularUnitStatMap map){
            switch(name){
                case "mass":
                    map.mass += value;
                    break;
                case "weaponSlots":
                    map.weaponSlots = Math.round(map.weaponSlots + value);
                    break;
                case "weaponslotuse":
                    map.weaponslotuse = Math.round(map.weaponslotuse + value);
                    break;
                case "abilityslots":
                    map.abilityslots = Math.round(map.abilityslots + value);
                    break;
                case "abilityslotuse":
                    map.abilityslotuse = Math.round(map.abilityslotuse + value);
                    break;
                case "itemcapacity":
                    map.itemcapacity = Math.round(map.itemcapacity + value);
                    break;
                case "armourPoints":
                    map.armourPoints += value;
                    break;
                default:
                    ModularUtil.add(id.getOrCreate(name), "value", value);
                    break;
            }
        }else{
            ModularUtil.add(id.getOrCreate(name), "value", value);
        }
    }

    @Override
    public void mergePost(ModularPartStatMap id, ModularPart part){
    }

    public static class MassStat extends AdditiveStat{
        public MassStat(float power){
            super("mass", power);
        }
    }

    public static class WeaponSlotStat extends AdditiveStat{
        public WeaponSlotStat(float slot){
            super("weaponSlots", slot);
        }
    }

    public static class WeaponSlotUseStat extends AdditiveStat{
        public WeaponSlotUseStat(float slot){
            super("weaponslotuse", slot);
        }
    }

    public static class AbilitySlotStat extends AdditiveStat{
        public AbilitySlotStat(float slot){
            super("abilityslots", slot);
        }
    }

    public static class AbilitySlotUseStat extends AdditiveStat{
        public AbilitySlotUseStat(float slot){
            super("abilityslotuse", slot);
        }
    }

    public static class ItemCapacityStat extends AdditiveStat{
        public ItemCapacityStat(float slot){
            super("itemcapacity", slot);
        }
    }
}

class ArmourStat extends AdditiveStat{
    public ArmourStat(float value){
        super("armourPoints", value);
    }

    @Override
    public void mergePost(ModularPartStatMap id, ModularPart part){
        if(id instanceof ModularUnitStatMap unit){
            //armourPoints 为 0 时 log2(0) = -Infinity, 护甲会变成负无穷(受击伤害被放大到失控); 钳到 0 等于无装甲
            unit.armour = Math.max(0f, Mathf.log(2, Math.max(unit.armourPoints, 1f)));
        }
    }
}

class HealthStat extends ModularPartStat{
    public float hpboost = 0;
    public boolean percentage = false;

    public HealthStat(float flat){
        super("health");
        hpboost = flat;
    }

    public HealthStat(float flat, boolean boost){
        super("health");
        percentage = boost;
        hpboost = flat;
    }

    @Override
    public void merge(ModularPartStatMap id, ModularPart part){
        if(id instanceof ModularUnitStatMap u){
            if(!percentage){
                u.health += hpboost;
            }
        }
    }

    @Override
    public void mergePost(ModularPartStatMap id, ModularPart part){
        if(percentage && id.has(name)){
            ValueMap jo = id.getOrCreate(name);
            jo.put("value", jo.getFloat("value") * hpboost);
        }
    }

    @Override
    public void display(Table table){
        table.row();
        table.add("[lightgray]" + Core.bundle.get("ui.parts.stattype." + name) + ": [accent]" + hpboost + (percentage ? "%" : "")).left().top();
    }
}

class EngineStat extends ModularPartStat{
    float speed, power;

    public EngineStat(float power, float speed){
        super("power");
        mergePriority = UNIT_ENGINE;
        mergePostPriority = UNIT_ENGINE_POST;
        this.speed = speed;
        this.power = power;
    }

    @Override
    public void merge(ModularPartStatMap id, ModularPart part){
        float speedMul = 1;
        float powerActual = power / speedMul;
        float speedActual = speed * speedMul;
        if(id instanceof ModularUnitStatMap map){
            map.powerRpsMul += powerActual * speedActual;
            map.power += powerActual;
        }
    }

    @Override
    public void mergePost(ModularPartStatMap id, ModularPart part){
        if(id instanceof ModularUnitStatMap map){
            //没有引擎时 power 为 0, 0/0 得到 NaN, 会顺着 powerUsage/eff 一路污染速度与转向
            map.rps = map.power > 0f ? map.powerRpsMul / map.power : 0f;
        }
    }

    @Override
    public void display(Table table){
        String powerStr = ": [accent]" + Strings.fixed(power, 1);
        String speedStr = "[accent]" + Strings.fixed(speed, 1);
        table.row();
        table.add("[lightgray]" + Core.bundle.get("ui.parts.stattype.power") + powerStr).left().top();
        table.row();
        table.add("[lightgray]" + Core.bundle.format("ui.parts.stattype.enginespeed", speedStr)).left().top();
    }
}

class PowerConsumerStat extends ModularPartStat{
    float powerPerRps, maxRps;

    public PowerConsumerStat(float powerPerRps, float maxRps){
        super("power");
        this.powerPerRps = powerPerRps;
        this.maxRps = maxRps;
        mergePriority = UNIT_POWER_CONS;
    }

    @Override
    public void merge(ModularPartStatMap id, ModularPart part){
        if(id instanceof ModularUnitStatMap map){
            map.powerUsage += Math.min(map.rps, maxRps) * powerPerRps;
        }
    }

    @Override
    public void display(Table table){
        String powerStr = ": [accent]" + Strings.fixed(powerPerRps, 1);
        String speedStr = "[accent]" + Strings.fixed(maxRps, 1);
        table.row();
        table.add("[lightgray]" + Core.bundle.format("ui.parts.stattype.powercons", powerStr)).left().top();
        table.row();
        table.add("[lightgray]" + Core.bundle.format("ui.parts.stattype.powerconsspeed", speedStr)).left().top();
    }
}

class WeaponMountStat extends ModularPartStat{
    Weapon baseweapon;

    public WeaponMountStat(Weapon w){
        super("weapon");
        baseweapon = w.copy();
    }

    @Override
    public void merge(ModularPartStatMap id, ModularPart part){
        if(id.has("weapons")){
            ValueList weaponsarr = id.stats.getList("weapons");
            ValueMap weapon = new ValueMap();
            weapon.put("part", part);
            Weapon copy = baseweapon.copy();
            copy.x = part.getCx() * ModularPartType.partSize;
            copy.y = part.getCy() * ModularPartType.partSize;
            weapon.put("weapon", copy);
            weaponsarr.add(weapon);
        }
    }

    @Override
    public void mergePost(ModularPartStatMap id, ModularPart part){
    }

    @Override
    public void display(Table e){
        e.row();
        e.table(t -> weapons(baseweapon).display(t));
    }

    public static StatValue weapons(Weapon weapon){
        if(weapon.region == null){
            weapon.load(); // o-o
        }
        return table -> {
            TextureRegion region = !weapon.name.equals("") && weapon.outlineRegion.found() ? weapon.outlineRegion : weapon.region;

            table.image(region).size(60).scaling(Scaling.bounded).right().top();

            table.table(Tex.underline, w -> {
                w.left().defaults().padRight(3).left();

                addStats(weapon, w);
            }).padTop(-9).left();
            table.row();
        };
    }

    public static void addStats(Weapon u, Table t){
        if(u.inaccuracy > 0){
            t.row();
            t.add("[lightgray]" + Stat.inaccuracy.localized() + ": [white]" + (int)u.inaccuracy + " " + StatUnit.degrees.localized());
        }
        t.row();
        t.add("[lightgray]" + Stat.reload.localized() + ": " + (u.mirror ? "2x " : "") + "[white]" + Strings.autoFixed(60f / u.reload * u.shoot.shots, 2) + " " + StatUnit.perSecond.localized());

        StatValues.ammo(ObjectMap.of(Z_ModularUnits.modularUnitSmall, u.bullet)).display(t);
    }
}

class WheelStat extends ModularPartStat{
    float speedPerRps;
    float traction;
    float nominalWeight;
    float steeringAngle;

    public WheelStat(float speedPerRps, float traction, float nominalWeight, float steeringAngle){
        super("wheel");
        this.speedPerRps = speedPerRps;
        this.traction = traction;
        this.nominalWeight = nominalWeight;
        this.steeringAngle = steeringAngle;
    }

    @Override
    public void merge(ModularPartStatMap id, ModularPart part){
        if(id instanceof ModularUnitStatMap map){
            map.weightCapacity += nominalWeight;
            float pow = traction * map.rps * speedPerRps;
            map.speedPower += pow;
            map.turningPower += pow * steeringAngle;
            map.tractionTotal += traction;
        }
    }

    @Override
    public void mergePost(ModularPartStatMap id, ModularPart part){
        if(id instanceof ModularUnitStatMap map){
            //没有轮子时 tractionTotal/speedPower 都是 0, 直接相除会得到 NaN, 让 speed 与 rotateSpeed 全变 NaN
            map.speed = map.tractionTotal > 0f ? map.speedPower / map.tractionTotal : 0f;
            map.turningspeed = map.speedPower > 0f ? map.turningPower / map.speedPower : 0f;
        }
    }

    @Override
    public void display(Table table){
        table.row();
        table.add("[lightgray]" + Core.bundle.get("ui.parts.stattype.weightcap") + ": [accent]" + nominalWeight).left().top();
        table.row();
        table.add("[lightgray]" + Core.bundle.get("ui.parts.stattype.wheelspeed") + ": [accent]" + Core.bundle.format("ui.parts.stat.speedRatio", Strings.fixed(speedPerRps * 60f / tilesize, 1))).left().top();
    }
}

class DifferentialSteerStat extends ModularPartStat{
    public DifferentialSteerStat(){
        super("differentialSteer");
        mergePostPriority = MergePriorities.DEFAULT_POST + 1;
    }

    @Override
    public void merge(ModularPartStatMap id, ModularPart part){
        if(id instanceof ModularUnitStatMap map){
            map.differentialSteering = true;
        }
    }

    @Override
    public void mergePost(ModularPartStatMap id, ModularPart part){
        if(id instanceof ModularUnitStatMap map){
            //差速转向换来了原地转向能力, 速度惩罚从 0.5 放宽到 0.85
            map.speed *= 0.85;
        }
    }
}

class AbilityStat extends ModularPartStat{
    public Ability ability;

    public AbilityStat(Ability ability){
        super("abilities");
        this.ability = ability;
    }

    @Override
    public void merge(ModularPartStatMap id, ModularPart part){
        if(id.has("abilities")){
            ValueList weaponsarr = id.stats.getList("abilities");
            ValueMap abilityMap = new ValueMap();
            abilityMap.put("part", part);
            Ability copy = ability.copy();
            abilityMap.put("ability", copy);
            weaponsarr.add(abilityMap);
        }
    }
}
