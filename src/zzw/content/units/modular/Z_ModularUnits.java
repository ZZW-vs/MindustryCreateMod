package zzw.content.units.modular;

import arc.Events;
import mindustry.content.Items;
import mindustry.game.EventType.ClientLoadEvent;
import mindustry.net.Net;
import mindustry.type.Category;
import mindustry.type.Weapon;
import mindustry.world.meta.BuildVisibility;
import mindustry.world.meta.Env;
import zzw.content.Z_Items;
import zzw.content.mechanics.torque.graphs.GraphTorqueConsume;
import zzw.content.units.ZEntityRegister;

import static mindustry.type.ItemStack.with;

/** 模块化坦克系统的内容入口. */
public class Z_ModularUnits{
    public static ModularUnitType modularUnitSmall;
    public static UnitAssemblerArm unitAssemblyArm;
    public static ModularUnitAssembler sandboxAssembler, monomialHangar, monomialHangarLarge, monomialHangarHuge, monomialHangarColossal;

    private static boolean clientLoaded = false;
    private static boolean packetRegistered = false;
    private static PartsEditorDialog editor;

    public static PartsEditorDialog partsEditor(){
        if(editor == null){
            editor = new PartsEditorDialog();
        }
        return editor;
    }

    public static void load(){
        if(!packetRegistered){
            Net.registerPacket(TankModuleBuiltCallPacket::new);
            packetRegistered = true;
        }

        ZEntityRegister.register(ModularUnitEntity.class, ModularUnitEntity::create);
        ModularParts.load();

        modularUnitSmall = new ModularUnitType("modularUnit"){{
            faceTarget = false;
            omniMovement = false;
            weapons.add(new Weapon("gun"));
            templates.addAll("eJxjZmZg52PmY+dh52NgZAIiRgYGBkYwAgMACR4AXg==", "eJxjZmHg5OPhYxbn4WPnY2BkYmBkAJFAgoERyIQDABF0AIw=");
        }};

        sandboxAssembler = new ModularUnitAssembler("sandbox-assembler"){{
            requirements(Category.units, BuildVisibility.sandboxOnly, with());
            size = 3;
            health = 69420;
            sandbox = true;
        }};
        unitAssemblyArm = new UnitAssemblerArm("unit-assembly-arm"){{
            requirements(Category.units, with(Z_Items.nickel, 30, Items.graphite, 30, Z_Items.cupronickel, 30));
            size = 3;
            rotate = true;
            solid = true;
            itemCapacity = 30;
            health = 2600;
            constructSpeed = 0.14f;
            addGraph(new GraphTorqueConsume(100f, 40f, 0.7f, 0.2f, 0.2f).setAccept(0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 1, 0));
            envEnabled |= Env.scorching;
        }};
        monomialHangar = new ModularUnitAssembler("monomial-hangar"){{
            requirements(Category.units, with(Items.copper, 100, Items.graphite, 20, Items.metaglass, 20));
            size = 3;
            health = 2600;
            unitModuleWidth = 5;
            unitModuleHeight = 6;
            rotate = true;
            envEnabled |= Env.scorching;
        }};
        // 更大的两级机库: 占地与蓝图网格同步放大, 用来装配装不进 3x3 机库的大单位。
        monomialHangarLarge = new ModularUnitAssembler("monomial-hangar-large"){{
            requirements(Category.units, with(Items.copper, 400, Items.graphite, 100, Items.metaglass, 100, Items.silicon, 150, Items.titanium, 200, Z_Items.cupronickel, 50));
            size = 6;
            health = 5200;
            unitModuleWidth = 7;
            unitModuleHeight = 8;
            rotate = true;
            envEnabled |= Env.scorching;
        }};
        monomialHangarHuge = new ModularUnitAssembler("monomial-hangar-huge"){{
            requirements(Category.units, with(Items.copper, 800, Items.graphite, 200, Items.metaglass, 200, Items.silicon, 300, Items.titanium, 400, Z_Items.cupronickel, 150));
            size = 9;
            health = 9000;
            unitModuleWidth = 11;
            unitModuleHeight = 12;
            rotate = true;
            envEnabled |= Env.scorching;
        }};

        monomialHangarColossal = new ModularUnitAssembler("monomial-hangar-colossal"){{
            requirements(Category.units, with(Items.copper, 1600, Items.graphite, 400, Items.metaglass, 400, Items.silicon, 600, Items.titanium, 800, Z_Items.cupronickel, 300));
            size = 12;
            health = 16000;
            unitModuleWidth = 13;
            unitModuleHeight = 14;
            rotate = true;
            envEnabled |= Env.scorching;
        }};

        if(!clientLoaded){
            Events.on(ClientLoadEvent.class, e -> loadClient());
            clientLoaded = true;
        }
    }

    public static void loadClient(){
        ModularPartType.loadStatic();
        ModularParts.loadSprites();
        ModularParts.loadDoodads();
        // 模块化单位没有固定的整图贴图, 图标用模板蓝图里的零件现场拼出来
        modularUnitSmall.generateIcon();
    }
}
