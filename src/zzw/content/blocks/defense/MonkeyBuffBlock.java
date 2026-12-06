package zzw.content.blocks.defense;

import arc.Core;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.Lines;
import arc.graphics.g2d.TextureRegion;
import arc.math.Mathf;
import arc.util.Log;
import arc.util.Time;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.graphics.Drawf;
import mindustry.graphics.Layer;
import mindustry.graphics.Pal;
import mindustry.type.StatusEffect;
import mindustry.ui.Bar;
import mindustry.world.Block;
import mindustry.world.meta.Stat;
import mindustry.world.meta.StatUnit;
import zzw.content.Z_Items;
import zzw.content.monkey.MonkeyEconomy;
import zzw.content.monkey.MonkeyTrial;
import zzw.util.PurgeService;

import static mindustry.Vars.tilesize;

/**
 * 猴子村/猴王雕像: 消耗香蕉, 持续给范围内友军施加猴子祝福。
 *
 * <p>雕像额外作为试炼锚点: 库存达到 {@link #trialCost} 后自动开启试炼。
 * 击杀点附近的猴子建筑会通过 {@link MonkeyEconomy} 获得香蕉。</p>
 */
public class MonkeyBuffBlock extends Block{
    public float range = 10f * tilesize;
    public float pulseTime = 30f;
    public int bananaCost = 1;
    public float buffDuration = 120f;
    public StatusEffect buff;
    public boolean trialAnchor;
    public int trialCost = 20;
    public float trialDelay = 60f;
    public Color auraColor = Color.valueOf("ffd84d");
    /** 测试开关: -Dzzw.monkeyTest=true 时雕像自动补满启动香蕉。 */
    public static boolean debugPrefill = Boolean.getBoolean("zzw.monkeyTest");

    public TextureRegion topRegion;

    public MonkeyBuffBlock(String name){
        super(name);
        solid = true;
        update = true;
        hasItems = true;
        itemCapacity = 100;
    }

    @Override
    public void load(){
        super.load();
        topRegion = Core.atlas.find(name + "-top");
    }

    @Override
    public void setStats(){
        super.setStats();
        stats.add(Stat.range, range / tilesize, StatUnit.blocks);
        stats.add(Stat.reload, pulseTime / 60f, StatUnit.seconds);
    }

    @Override
    public void setBars(){
        super.setBars();
        addBar("banana", (MonkeyBuffBuild b) -> new Bar(
            () -> Core.bundle.get("bar.banana", "香蕉"),
            () -> Pal.accent,
            () -> b.items == null ? 0f : b.items.get(Z_Items.banana) / (float)itemCapacity
        ));
    }

    @Override
    public void drawPlace(int x, int y, int rotation, boolean valid){
        super.drawPlace(x, y, rotation, valid);
        Drawf.dashCircle(x * tilesize + offset, y * tilesize + offset, range, Pal.placing);
    }

    public class MonkeyBuffBuild extends Building implements MonkeyEconomy.BananaSink{
        protected float pulse;
        protected float trialTimer;
        protected float logTimer;

        @Override
        public void updateTile(){
            // 祝福与试炼都是服务端权威状态
            if(!PurgeService.canMutate()) return;

            pulse += delta();
            if(pulse >= pulseTime){
                pulse %= pulseTime;
                // 雕像在试炼开始前保留 20 根香蕉作为启动资金, 不用光环吃掉
                boolean canConsume = !trialAnchor || MonkeyTrial.active()
                    || (items != null && items.get(Z_Items.banana) > trialCost);
                if(canConsume && items != null && items.has(Z_Items.banana, bananaCost)){
                    items.remove(Z_Items.banana, bananaCost);
                    applyBuff();
                }
            }

            logTimer += delta();
            if(logTimer >= 120f){
                logTimer = 0f;
                if(MonkeyTrial.debug){
                    Log.info("[Monkey] @ 库存 @ 香蕉, 试炼 @", block.name,
                        items == null ? 0 : items.get(Z_Items.banana), MonkeyTrial.status());
                }
            }

            if(trialAnchor){
                if(debugPrefill && !MonkeyTrial.active() && items != null && items.get(Z_Items.banana) < trialCost){
                    items.add(Z_Items.banana, trialCost - items.get(Z_Items.banana));
                }
                trialTimer += delta();
                if(trialTimer >= trialDelay){
                    trialTimer = 0f;
                    if(!MonkeyTrial.active()){
                        if(items != null && items.get(Z_Items.banana) >= trialCost){
                            items.remove(Z_Items.banana, trialCost);
                            if(!MonkeyTrial.start(this)){
                                items.add(Z_Items.banana, trialCost);
                            }
                        }else if(MonkeyTrial.debug){
                            Log.info("[Monkey] @ 香蕉不足, 需要 @ 才能开启试炼", block.name, trialCost);
                        }
                    }
                }
            }
        }

        protected void applyBuff(){
            if(buff == null) return;

            final float px = x, py = y, r = range, r2 = r * r;
            final int[] count = {0};
            Groups.unit.intersect(px - r, py - r, r * 2f, r * 2f, unit -> {
                if(unit.team != team || !unit.isAdded()) return;
                float dx = unit.x - px, dy = unit.y - py;
                if(dx * dx + dy * dy > r2) return;

                unit.apply(buff, buffDuration);
                count[0]++;
            });

            if(MonkeyTrial.debug){
                Log.info("[Monkey] @ 光环: @ 个友军获得 @", block.name, count[0], buff.name);
            }
        }

        @Override
        public void addBananas(int amount){
            if(items == null || amount <= 0) return;
            int add = Math.min(amount, itemCapacity - items.get(Z_Items.banana));
            if(add > 0){
                items.add(Z_Items.banana, add);
            }
        }

        @Override
        public void drawSelect(){
            Drawf.dashCircle(x, y, range, team.color);
        }

        @Override
        public void draw(){
            Draw.rect(region, x, y);
            if(topRegion != null && topRegion.found()){
                Draw.rect(topRegion, x, y, Time.time * 0.4f);
            }
            drawAura();
        }

        protected void drawAura(){
            float z = Draw.z();
            Draw.z(Layer.shields);
            Draw.color(auraColor);
            Draw.alpha(0.04f + 0.03f * Mathf.absin(6f, 1f));
            Fill.circle(x, y, range * 0.92f);

            Draw.alpha(0.5f);
            Lines.stroke(1.4f);
            Lines.circle(x, y, range);

            Draw.z(z);
            Draw.reset();
        }
    }
}
