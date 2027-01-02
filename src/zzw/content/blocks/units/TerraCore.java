package zzw.content.blocks.units;

import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.math.geom.Vec2;
import arc.scene.ui.layout.Table;
import arc.struct.Seq;
import arc.util.Tmp;
import arc.util.io.Reads;
import arc.util.io.Writes;
import mindustry.Vars;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Icon;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;
import mindustry.type.Item;
import mindustry.ui.Styles;
import mindustry.world.Block;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;
import mindustry.world.modules.ItemModule;
import mindustry.world.meta.Stat;
import mindustry.world.meta.StatUnit;
import zzw.content.type.WorldUnitType;
import zzw.content.units.entities.WorldUnitEntity;

import static mindustry.Vars.ui;

/**
 * 大地核心方块 (PU132 unity.world.blocks.units.TerraCore 简化移植)
 * <p>
 * 功能: 点击按钮召唤一个携带建筑物的世界单位 (terra)
 * - configurable=true, 点击按钮创建 terra 单位并调用 setup() 初始化子世界
 * - 创建后自动接收单位身上的物品
 * <p>
 * 适配 v155.4:
 * - Worldc 接口 → WorldUnitEntity 直接类型转换
 * - 其余 API 兼容, 无需修改
 */
public class TerraCore extends Block {
    /** 召唤的单位类型 (由 Z_Blocks.load() 设置) */
    public WorldUnitType type;

    /** 单位化后向子世界电网输出的电力 (每秒) */
    public float unitPower = 5000f;

    @Override
    public void setStats() {
        super.setStats();
        stats.add(Stat.basePowerGeneration, unitPower, StatUnit.powerSecond);
    }

    public TerraCore(String name) {
        super(name);
        update = true;
        configurable = true;
        hasItems = true;
        itemCapacity = 150;
        separateItemCapacity = true;
        hasPower = true;
        outputsPower = true;
        consumesPower = false;
    }

    public class TerraCoreBuild extends Building {
        /** 当前绑定的世界单位 (null = 尚未召唤) */
        WorldUnitEntity unit;
        /** 读档时待绑定的单位 id (建筑先于单位加载, 延迟到 updateTile 中解析) */
        int pendingUnitId = -1;

        /** 非 null = 当前与队伍核心共享物品库 */
        private CoreBuild linkedCore;

        /** 是否已单位化 (本建筑位于某个大地单位的子世界里) */
        public boolean unitized() {
            return unit != null && unit.isAdded() && unit.ownsBuilding(this);
        }

        @Override
        public float getPowerProduction() {
            return unitized() ? unitPower / 60f : 0f;
        }

        /** 单位化时与玩家核心共用同一个物品模块; 还原时换回独立库存 */
        private void syncCoreItems() {
            CoreBuild core = unitized() ? team.core() : null;
            if (core == linkedCore && (core == null || items == core.items)) return;
            if (core != null) {
                if (linkedCore == null) {
                    // 首次链接: 自身库存并入核心
                    items.each((item, amount) -> core.items.add(item, amount));
                }
                items = core.items;
            } else {
                items = new ItemModule();
            }
            linkedCore = core;
        }

        /** 收起前调用: 断开共享库存 */
        public void unlink() {
            if (linkedCore != null) items = new ItemModule();
            linkedCore = null;
            unit = null;
            pendingUnitId = -1;
        }

        @Override
        public int getMaximumAccepted(Item item) {
            return linkedCore != null ? linkedCore.storageCapacity : super.getMaximumAccepted(item);
        }

        /** 数据版本 1: 存档额外写入绑定的单位 id (旧存档 revision=0 不会多读字节) */
        @Override
        public byte version() {
            return 1;
        }

        @Override
        public void write(Writes write) {
            super.write(write);
            // ★ 保存绑定的单位 id, 重进地图后恢复核心与 Terra 的绑定
            write.i(unit != null && unit.isAdded() ? unit.id : -1);
        }

        @Override
        public void read(Reads read, byte revision) {
            super.read(read, revision);
            if (revision >= 1) {
                pendingUnitId = read.i();
            }
        }

        @Override
        public void buildConfiguration(Table table) {
            table.button(Icon.units, Styles.cleari, () -> {
                if (type == null) return;

                // ★ 已有绑定单位 (本核心已实体化进子世界后被点击) → 不重复召唤
                if (unit != null && unit.isAdded()) return;

                // ★ 子世界唯一性检查: 吸收范围内存在其他大地核心 → 拒绝实体化并高亮
                //   (否则 absorb 会把第二个 TerraCore 吸进子世界, 破坏唯一性)
                if (checkOtherTerraCores()) return;

                Unit u = type.create(team);
                if (u instanceof WorldUnitEntity) {
                    u.x = x;
                    u.y = y;
                    u.rotation = 90f;
                    unit = (WorldUnitEntity) u;
                    pendingUnitId = -1;
                    u.add();
                    // ★ 初始化子世界 + 迁移附近建筑物
                    ((WorldUnitEntity) u).setup();
                }
            }).size(50f);
        }

        /**
         * 检查吸收范围内是否存在其他大地核心.
         * <p>存在 → 提示"无法实体化"并高亮罪魁方块 (WorldUnitType.highlightBlock,
         * 闪烁选中框 3 秒), 返回 true 拒绝本次召唤。</p>
         */
        private boolean checkOtherTerraCores() {
            if (!(type instanceof WorldUnitType)) return false;
            WorldUnitType wt = (WorldUnitType) type;

            Seq<Building> nearby = new Seq<>();
            if (team.data().buildingTree != null) {
                Tmp.r1.setCentered(x, y, wt.worldWidth * Vars.tilesize, wt.worldHeight * Vars.tilesize);
                team.data().buildingTree.intersect(Tmp.r1, nearby);
            }
            for (Building b : nearby) {
                if (b != this && b.block instanceof TerraCore) {
                    ui.showInfoFade("附近有其他大地核心，无法实体化");
                    WorldUnitType.highlightBlock(b);
                    return true;
                }
            }
            return false;
        }

        @Override
        public void draw() {
            if (unit == null) {
                // 未召唤时显示半透明单位预览
                float z = Draw.z();
                Draw.z(Layer.debris);
                Draw.color(Color.white, 0.2f);

                if (type != null) Draw.rect(type.fullIcon, x, y, 0f);

                Draw.z(z);
                Draw.reset();
            }
            super.draw();
        }

        @Override
        public void updateTile() {
            // ★ 读档后延迟绑定: 建筑先于单位加载 (map 区块在 entities 之前),
            // 等 unitId 对应的世界单位出现在 Groups.unit 后再恢复绑定
            if (unit == null && pendingUnitId != -1) {
                for (Unit u : Groups.unit) {
                    if (u.id == pendingUnitId && u instanceof WorldUnitEntity) {
                        unit = (WorldUnitEntity) u;
                        pendingUnitId = -1;
                        break;
                    }
                }
            }
            syncCoreItems();
            if (unit != null) {
                // 接收单位身上的物品到方块中
                Item item = unit.item();
                if (item != null && items.get(item) < itemCapacity) {
                    int amount = acceptStack(unit.item(), unit.stack().amount, unit);
                    if (amount > 0) {
                        handleStack(item, amount, unit);
                        unit.stack().amount -= amount;
                    }
                }
            }
        }
    }
}
