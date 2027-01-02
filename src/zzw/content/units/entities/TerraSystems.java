package zzw.content.units.entities;

import arc.graphics.Blending;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.Lines;
import arc.graphics.g2d.TextureRegion;
import arc.math.Angles;
import arc.math.Mathf;
import arc.util.Time;
import arc.util.Tmp;
import mindustry.Vars;
import mindustry.ai.types.CommandAI;
import mindustry.content.Blocks;
import mindustry.content.Fx;
import mindustry.entities.Effect;
import mindustry.entities.Fires;
import mindustry.entities.Units;
import mindustry.gen.Building;
import mindustry.gen.Teamc;
import mindustry.graphics.Drawf;
import mindustry.graphics.Pal;
import mindustry.type.Item;
import mindustry.world.Tile;
import mindustry.world.blocks.defense.turrets.ItemTurret;
import mindustry.world.blocks.defense.turrets.Turret.TurretBuild;
import mindustry.world.blocks.environment.Prop;

/**
 * 大地 (terra) 与单位、炮台、环境的交互, 以及外观特效。
 * 数值刻意保守: 护航修复 15/秒, 下洗气流 12 伤害/秒, 补弹走队伍核心库存 (不凭空产弹)。
 */
public final class TerraSystems{
    private static final float slowTick = 30f, fxTick = 7f, escortRange = 220f;

    private TerraSystems(){}

    /** 集火: 下达攻击指令后, 甲板炮台优先打指定目标 (需在子世界建筑更新前调用)。 */
    static void focusFire(WorldUnitEntity w){
        if(w.isPlayer() || !(w.controller() instanceof CommandAI ai)) return;
        Teamc target = ai.attackTarget;
        if(target == null) return;
        for(TurretBuild t : w.turrets){
            if(t.block instanceof mindustry.world.blocks.defense.turrets.Turret turret
                && w.dst(target) <= turret.range){
                t.logicControlTime = 5f;
                t.logicShooting = true;
                t.targetPos.set(target.getX(), target.getY());
            }
        }
    }

    /** 主世界上下文中执行。 */
    static void update(WorldUnitEntity w){
        if((w.slowTimer += Time.delta) >= slowTick){
            w.slowTimer = 0f;
            if(!Vars.net.client()){
                resupply(w);
                escort(w);
                terrain(w);
            }
        }
        if(!Vars.headless && (w.fxTimer += Time.delta) >= fxTick){
            w.fxTimer = 0f;
            wake(w);
        }
    }

    private static void resupply(WorldUnitEntity w){
        Building core = w.team.core();
        if(core == null || core.items == null) return;
        for(TurretBuild t : w.turrets){
            if(!(t instanceof ItemTurret.ItemTurretBuild) || !(t.block instanceof ItemTurret block)) continue;
            if(t.totalAmmo >= block.maxAmmo / 2) continue;
            Item pick = null;
            if(t.ammo.size > 0 && t.ammo.peek() instanceof ItemTurret.ItemEntry entry){
                pick = entry.item;
            }else{
                for(Item item : block.ammoTypes.keys()){
                    if(core.items.get(item) > 0){
                        pick = item;
                        break;
                    }
                }
            }
            if(pick != null && core.items.get(pick) > 0 && t.acceptItem(t, pick)){
                core.items.remove(pick, 1);
                t.handleItem(t, pick);
            }
        }
    }

    /** 护航: 周围友军缓慢修复; 舰体下方敌方陆军受下洗气流推开并轻微受伤。 */
    private static void escort(WorldUnitEntity w){
        float seconds = slowTick / 60f;
        Units.nearby(w.team, w.x, w.y, escortRange, u -> {
            if(u == w || !u.damaged() || w.subUnits.contains(u)) return;
            u.heal(15f * seconds);
            Fx.heal.at(u.x, u.y);
        });
        Units.nearbyEnemies(w.team, w.x, w.y, w.hitSize * 0.75f, u -> {
            if(!u.isGrounded()) return;
            u.damage(12f * seconds);
            Tmp.v3.set(u).sub(w).setLength(1.2f * u.mass());
            u.impulse(Tmp.v3);
        });
    }

    /** 扫过地面: 灭火, 碾碎装饰碎石。 */
    private static void terrain(WorldUnitEntity w){
        float rot = w.rotation - 90f;
        for(float ox = -w.platW() / 2f; ox <= w.platW() / 2f; ox += 16f){
            for(float oy = -w.platH() / 2f; oy <= w.platH() / 2f; oy += 16f){
                Tile tile = Vars.world.tileWorld(w.x + Angles.trnsx(rot, ox, oy), w.y + Angles.trnsy(rot, ox, oy));
                if(tile == null) continue;
                Fires.extinguish(tile, 100f);
                if(tile.block() instanceof Prop){
                    Fx.breakProp.at(tile.worldx(), tile.worldy(), 1f, tile.block().mapColor);
                    tile.setNet(Blocks.air);
                }
            }
        }
    }

    /** 推进器尾迹: 水面起涟漪与水花, 陆地扬起与地表同色的尘土。 */
    private static void wake(WorldUnitEntity w){
        boolean moving = w.vel.len2() > 0.01f;
        float rot = w.rotation - 90f, hw = w.platW() / 2f + 19f, hh = w.platH() / 2f - 14f;
        for(int i = 0; i < 4; i++){
            if(!moving && !Mathf.chance(0.2f)) continue;
            float sx = i % 2 == 0 ? -1 : 1, sy = i < 2 ? -1 : 1;
            float px = w.x + Angles.trnsx(rot, sx * hw, sy * hh) + Mathf.range(8f);
            float py = w.y + Angles.trnsy(rot, sx * hw, sy * hh) + Mathf.range(8f);
            Tile tile = Vars.world.tileWorld(px, py);
            if(tile == null) continue;
            if(tile.floor().isLiquid){
                Fx.ripple.at(px, py, 6f, tile.floor().mapColor);
                if(moving) Fx.bubble.at(px, py, tile.floor().mapColor);
            }else{
                Effect.floorDust(px, py, moving ? 9f : 4f);
            }
        }
    }

    /** 舰体发光槽、悬浮推进器与夜航探照灯。 */
    public static void draw(WorldUnitEntity w, TextureRegion glow, float speed){
        float rot = w.rotation - 90f, hw = w.platW() / 2f + 19f, hh = w.platH() / 2f - 14f;
        float power = 0.7f + Mathf.clamp(w.vel.len() / Math.max(speed, 0.01f)) * 0.6f;
        float hurt = 1f - Mathf.clamp(w.healthf());

        if(glow != null && glow.found()){
            // 受损越重, 发光槽越偏红、闪烁越快
            Draw.blend(Blending.additive);
            Tmp.c1.set(w.team.color).lerp(Color.scarlet, hurt);
            Draw.color(Tmp.c1, 0.22f + Mathf.absin(Time.time, 14f - hurt * 10f, 0.28f));
            Draw.rect(glow, w.x, w.y, rot);
            Draw.blend();
        }

        for(int i = 0; i < 4; i++){
            float sx = i % 2 == 0 ? -1 : 1, sy = i < 2 ? -1 : 1;
            float px = w.x + Angles.trnsx(rot, sx * hw, sy * hh);
            float py = w.y + Angles.trnsy(rot, sx * hw, sy * hh);
            float pulse = power * (1f + Mathf.absin(Time.time + sy * 20f, 5f, 0.14f));
            // 装甲短舱
            Draw.color(Pal.darkestGray);
            Fill.poly(px, py, 6, 13f, rot);
            Draw.color(Pal.gray);
            Fill.poly(px, py, 6, 10f, rot);
            Draw.color(Pal.darkestGray);
            Fill.circle(px, py, 7.5f);
            // 离子喷口
            Draw.blend(Blending.additive);
            Draw.color(w.team.color, 0.45f);
            Fill.circle(px, py, 7f * pulse);
            Draw.color(Color.white, 0.75f);
            Fill.circle(px, py, 2.4f * pulse);
            Draw.blend();
            Lines.stroke(1.4f, w.team.color);
            for(int k = 0; k < 3; k++){
                Lines.arc(px, py, 7.6f, 0.12f, Time.time * 3f * sx + k * 120f);
            }
            Drawf.light(px, py, 44f * pulse, w.team.color, 0.6f);
        }

        // 舰首两盏探照灯 (仅黑暗环境可见)
        if(Vars.state.rules.lighting){
            for(int s = -1; s <= 1; s += 2){
                float lx = w.x + Angles.trnsx(rot, s * 24f, w.platH() / 2f);
                float ly = w.y + Angles.trnsy(rot, s * 24f, w.platH() / 2f);
                for(int k = 1; k <= 4; k++){
                    Drawf.light(lx + Angles.trnsx(w.rotation, k * 34f), ly + Angles.trnsy(w.rotation, k * 34f),
                        18f + k * 14f, Pal.lightishOrange, 0.75f - k * 0.1f);
                }
            }
        }
        Draw.reset();
    }
}
