package zzw.content.completion;

import arc.Core;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.graphics.g2d.TextureRegion;
import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.util.Time;
import mindustry.content.Fx;
import mindustry.content.Items;
import mindustry.content.Liquids;
import mindustry.content.StatusEffects;
import mindustry.gen.Groups;
import mindustry.graphics.Layer;
import mindustry.graphics.Pal;
import mindustry.type.Category;
import mindustry.type.Item;
import mindustry.type.ItemStack;
import mindustry.world.Block;
import mindustry.world.blocks.defense.Wall;
import mindustry.world.blocks.environment.Floor;
import mindustry.world.blocks.environment.StaticWall;
import mindustry.world.blocks.power.PowerNode;
import mindustry.world.meta.Attribute;
import mindustry.world.meta.BuildVisibility;
import zzw.content.Z_Items;
import zzw.content.mechanics.torque.blocks.GraphBlock;
import zzw.content.mechanics.torque.graphs.GraphHeat;
import zzw.content.mechanics.torque.graphs.GraphTorque;
import zzw.content.mechanics.torque.graphs.GraphTorqueConsume;
import zzw.content.mechanics.torque.modules.GraphTorqueModule;

/** PU_V8 原版中此前尚未移植的方块。 */
public class Z_Completion{
    public static Item sulfur;
    public static Block torqueMeter, heatPlate, rotaryWaterExtractor, wallDrill, graphiteBatchPress, pyratiteBatchMixer,
        reinforcedPowerNode, sulfurBlock, greySand, greySandWall, nickelGeode, concreteWall;

    public static void load(){
        sulfur = new Item("sulfur", Color.valueOf("f5e56b")){{
            flammability = 0.9f;
            explosiveness = 0.2f;
        }};

        greySand = new Floor("grey-sand"){{
            variants = 3;
            itemDrop = Items.sand;
            playerUnmineable = true;
        }};
        greySandWall = new StaticWall("grey-sand-wall"){{
            variants = 3;
        }};
        nickelGeode = new StaticWall("nickel-geode"){{
            variants = 2;
            itemDrop = Z_Items.nickel;
        }};
        concreteWall = new StaticWall("concrete-wall"){{
            variants = 0;
        }};

        torqueMeter = new GraphBlock("torque-meter"){
            {
                requirements(Category.power, ItemStack.with(Z_Items.nickel, 20, Items.lead, 30));
                health = 250;
                rotate = solid = true;
                addGraph(new GraphTorque(0.01f, 5f).setAccept(1, 0, 1, 0));
                buildType = () -> new GraphBuild(){
                    @Override
                    public void draw(){
                        Draw.rect(region, x, y);
                        GraphTorqueModule<?> t = torque();
                        float rps = t.getNetwork() == null ? 0f : Math.abs(t.getNetwork().lastVelocity) / 6f;
                        float angle = 210f - Mathf.clamp(rps / 20f) * 240f;
                        Draw.color(rps > 0.05f ? Pal.accent : Color.darkGray);
                        Lines.stroke(0.8f);
                        Lines.lineAngle(x, y, angle, 2.8f);
                        Draw.color();
                        drawTeamTop();
                    }
                };
            }
        };

        heatPlate = new GraphBlock("heat-plate"){
            TextureRegion hot;

            {
                requirements(Category.effect, ItemStack.with(Z_Items.nickel, 15, Items.copper, 20));
                health = 200;
                solid = false;
                underBullets = true;
                addGraph(new GraphHeat(3f, 0.4f, 0.01f).setAccept(1, 1, 1, 1));
                buildType = () -> new GraphBuild(){
                    float pulse;

                    @Override
                    public void updateTile(){
                        super.updateTile();
                        pulse += Time.delta;
                        if(pulse < 20f) return;
                        pulse = 0f;
                        float temp = heat().getTemp();
                        if(temp < 373f) return;
                        // 站在热板上的敌方地面单位受到与温度成正比的灼烧, 热量随之消耗
                        Groups.unit.intersect(x - 4f, y - 4f, 8f, 8f, u -> {
                            if(u.team == team || !u.isGrounded()) return;
                            u.damageContinuousPierce((temp - 373f) / 400f * 20f);
                            u.apply(StatusEffects.burning, 60f);
                            heat().heatBuffer -= 30f;
                            Fx.fire.at(u.x, u.y);
                        });
                    }

                    @Override
                    public void draw(){
                        Draw.z(Layer.blockUnder + 1f);
                        Draw.rect(region, x, y);
                        float a = Mathf.clamp((heat().getTemp() - 373f) / 600f);
                        if(a > 0f && hot.found()){
                            Draw.color(Pal.lightFlame, a);
                            Draw.rect(hot, x, y);
                            Draw.color();
                        }
                    }
                };
            }

            @Override
            public void load(){
                super.load();
                hot = Core.atlas.find(name + "-heat");
            }
        };

        rotaryWaterExtractor = new RotaryWaterExtractor("rotary-water-extractor"){{
            requirements(Category.production, ItemStack.with(Items.titanium, 50, Z_Items.nickel, 80, Items.metaglass, 30));
            hasPower = false;
            size = 3;
            health = 2600;
            result = Liquids.water;
            attribute = Attribute.water;
            pumpAmount = 0.35f;
            liquidCapacity = 60f;
            addGraph(new GraphTorqueConsume(30f, 12f, 1f, 0.08f, 0.4f).setAccept(0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 1, 0));
        }};

        wallDrill = new TorqueWallDrill("wall-drill"){{
            requirements(Category.production, ItemStack.with(Items.graphite, 40, Z_Items.nickel, 40, Items.titanium, 20));
            health = 1100;
            size = 2;
            tier = 3;
            range = 2;
            drillTime = 40f * 4f;
            addGraph(new GraphTorqueConsume(20f, 8f, 0.7f, 0.05f, 0.25f).setAccept(0, 0, 0, 0, 1, 1, 0, 0));
        }};

        graphiteBatchPress = new TorqueCrafter("graphite-batch-press"){{
            requirements(Category.crafting, ItemStack.with(Z_Items.nickel, 30, Items.copper, 130, Items.lead, 100));
            size = 3;
            health = 2600;
            itemCapacity = 20;
            craftTime = 100f;
            consumeItem(Items.coal, 9);
            outputItem = new ItemStack(Items.graphite, 8);
            craftEffect = Fx.none;
            spinSpeed = 1.5f;
            press = true;
            // PU 原版 9 个物料槽位 (中心 + 四边中点 + 四角), 绘制时按此摆放待压的煤
            itemPlace = new Vec2[]{
                new Vec2(-4f, -4f), new Vec2(0f, -4f), new Vec2(4f, -4f),
                new Vec2(-4f, 0f), new Vec2(4f, 0f),
                new Vec2(-4f, 4f), new Vec2(0f, 4f), new Vec2(4f, 4f),
                new Vec2(0f, 0f)
            };
            addGraph(new GraphTorqueConsume(60f, 8f, 0.7f, 0.05f, 0.3f).setAccept(0, 1, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0));
        }};

        pyratiteBatchMixer = new TorqueCrafter("pyratite-batch-mixer"){{
            requirements(Category.crafting, ItemStack.with(Z_Items.nickel, 60, Items.metaglass, 40, Items.graphite, 30));
            size = 3;
            health = 2600;
            itemCapacity = 20;
            craftTime = 30f;
            consumeItems(ItemStack.with(Items.coal, 1, Items.lead, 1, Items.sand, 1));
            outputItem = new ItemStack(Items.pyratite, 2);
            craftEffect = Fx.none;
            spinSpeed = 5f;
            mixer = true;
            addGraph(new GraphTorqueConsume(100f, 10f, 0.7f, 0.08f, 0.4f).setAccept(0, 1, 0, 0, 1, 0, 0, 1, 0, 0, 1, 0));
        }};

        reinforcedPowerNode = new PowerNode("reinforced-power-node"){{
            requirements(Category.power, ItemStack.with(Z_Items.nickel, 70, Items.titanium, 20, Items.silicon, 20));
            size = 2;
            maxNodes = 5;
            laserRange = 9.5f;
            health = 900;
        }};

        sulfurBlock = new Wall("sulfur-block"){{
            requirements(Category.defense, BuildVisibility.sandboxOnly, ItemStack.with(sulfur, 4));
            size = 1;
            health = 40;
        }};
    }
}
