package zzw.content.blocks.units;

import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.math.Mathf;
import arc.scene.ui.layout.Table;
import arc.struct.Seq;
import arc.util.Nullable;
import arc.util.Time;
import arc.util.io.Reads;
import arc.util.io.Writes;
import mindustry.Vars;
import mindustry.content.Fx;
import mindustry.content.UnitTypes;
import mindustry.ctype.ContentType;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;
import mindustry.type.Category;
import mindustry.type.UnitType;
import mindustry.world.Block;
import mindustry.world.meta.BuildVisibility;

import static mindustry.Vars.net;
import static mindustry.Vars.tilesize;
import static mindustry.Vars.world;

/**
 * 单位生成器 (Unitspawner 参考模组的 Java 重写 + 加强版)。
 *
 * <p>参考模组 {@code 参考/unitspawner-mod/scripts/unitspawner.js} 是一个 JS 沙盒测试方块:
 * 单位图标网格 + 队伍色块 + X/Y 坐标, 点击即可在指定坐标生成一个单位。</p>
 *
 * <p>本实现保持同样的使用方式 (沙盒逻辑类目、可配置、点击方块打开配置),
 * 但把状态与操作全部改为<b>服务端权威</b>: 所有修改都通过
 * {@link Building#configure(Object)} 发一个打包成 {@code Integer} 的配置包,
 * 由 {@link UnitSpawnerBuild#configured(Unit, Object)} 统一落盘与执行生成, 客户端只负责显示,
 * 不会出现"客户端改了状态但联机时不同步"的问题。</p>
 *
 * <p>加强项:
 * <ul>
 *   <li>批量生成 (1..64) 与按格间距的方阵排布 (间距 0..512 格), 一次生成一队单位;</li>
 *   <li>UI 侧单位类型筛选 (全部/地面/空中/海军) 与属性预览, 方块内还能直接点图标换单位;</li>
 *   <li>生成坐标支持按格步进、回到方块中心、精确输入、地图上直接点选;</li>
 *   <li>生成前校验内部单位/隐藏单位/被禁用单位, 避免刷出引擎实体或崩溃;</li>
 *   <li>方块本身不 tick (update = false, 仅靠 destructible 保证 Building 存在), 单位列表惰性缓存, 不做逐帧全量扫描。</li>
 * </ul></p>
 */
public class UnitSpawner extends Block{
    /** 一次最多生成的数量 */
    public static final int MAX_BATCH = 64;
    /** 阵型间距上限 (格) */
    public static final int MAX_SPREAD = 512;

    /** 配置种类 (打包进 Integer 的高 4 位) */
    public static final int KIND_UNIT = 0,
        KIND_TEAM = 1,
        KIND_X = 2,
        KIND_Y = 3,
        KIND_BATCH = 4,
        KIND_SPREAD = 5,
        KIND_SPAWN = 6;

    private static final int VALUE_MASK = 0x0FFFFFFF;

    /** 可生成单位缓存 (只在内容数量变化时重建, 不做逐帧扫描) */
    private static Seq<UnitType> spawnable;
    private static int spawnableSize = -1;

    public UnitSpawner(String name){
        super(name);

        // 参考模组: 1x1 非实体方块, 沙盒逻辑类目, 可配置
        // 注意: hasBuilding() = destructible || update, 必须保留 destructible,
        // 否则不会创建 Building, 点击没有配置界面, Tile.breakable() 也全为假 (拆不掉)。
        update = false;
        destructible = true;
        solid = false;
        hasItems = false;
        configurable = true;
        buildVisibility = BuildVisibility.sandboxOnly;
        category = Category.logic;
    }

    /** 把 (种类, 数值) 打包成网络可传输的配置对象。 */
    public static Integer config(int kind, int value){
        return (kind << 28) | (value & VALUE_MASK);
    }

    /**
     * 可生成单位列表: 去掉引擎内部单位、隐藏单位与被规则禁用的单位。
     *
     * <p>返回的 Seq 是共享缓存, <b>调用方不要修改</b>。</p>
     */
    public static Seq<UnitType> spawnableUnits(){
        Seq<UnitType> units = Vars.content.units();
        if(spawnable == null || spawnableSize != units.size){
            spawnableSize = units.size;
            spawnable = new Seq<>(units.size);
            for(UnitType unit : units){
                if(unit != null && !unit.internal && !unit.hidden && !unit.isBanned()){
                    spawnable.add(unit);
                }
            }
        }
        return spawnable;
    }

    public class UnitSpawnerBuild extends Building{
        /** 目标单位内容 id */
        public int unitId = -1;
        /** 目标队伍 id (0..255) */
        public int teamId = -1;
        /** 生成坐标 (世界坐标, 像素) */
        public float unitX, unitY;
        /** 批量生成数量 */
        public int batch = 1;
        /** 阵型间距 (格), 上限 {@link #MAX_SPREAD} 超过单字节, 存档用 short */
        public int spread = 2;
        /** 客户端 UI 页签 (0 单位 / 1 队伍 / 2 位置 / 3 批量), 不参与存档 */
        public int uiMode;

        @Override
        public void created(){
            // 放置与读档前都会走到这里: 先给默认值, 读档时再由 read() 覆盖
            unitId = UnitTypes.dagger.id;
            teamId = team.id;
            unitX = x;
            unitY = y;
        }

        /** 当前选中的单位 (内容 id 失效时回退到尖刀) */
        public UnitType unit(){
            UnitType type = Vars.content.getByID(ContentType.unit, unitId);
            if(type == null || type.internal || type.hidden) return UnitTypes.dagger;
            return type;
        }

        /** 当前选中的队伍 (id 永远在 0..255, Team.get 自带掩码) */
        public Team spawnTeam(){
            Team result = Team.get(teamId);
            return result == null ? team : result;
        }

        /** UI 请求生成 (真正执行在服务端) */
        public void requestSpawn(){
            configure(UnitSpawner.config(KIND_SPAWN, 0));
        }

        @Override
        public void configured(@Nullable Unit builder, @Nullable Object value){
            if(!(value instanceof Integer packed)) return;

            int kind = (packed >>> 28) & 0xF;
            int raw = packed & VALUE_MASK;
            // 还原符号 (坐标理论上非负, 这里仍做保护)
            int amount = (raw & 0x08000000) != 0 ? raw | 0xF0000000 : raw;

            switch(kind){
                case KIND_UNIT -> {
                    UnitType type = Vars.content.getByID(ContentType.unit, amount);
                    if(type != null && !type.internal && !type.hidden && !type.isBanned()){
                        unitId = type.id;
                    }
                }
                case KIND_TEAM -> teamId = Mathf.clamp(amount, 0, 255);
                case KIND_X -> unitX = Mathf.clamp((float)amount, 0f, world.unitWidth());
                case KIND_Y -> unitY = Mathf.clamp((float)amount, 0f, world.unitHeight());
                case KIND_BATCH -> batch = Mathf.clamp(amount, 1, MAX_BATCH);
                case KIND_SPREAD -> spread = Mathf.clamp(amount, 0, MAX_SPREAD);
                case KIND_SPAWN -> {
                    // 联机时客户端也会收到自己的配置回放, 只有服务端能真正刷单位
                    if(!net.client()){
                        spawnBatch();
                    }
                }
            }
        }

        /** 按当前配置批量生成 (只能在服务端调用) */
        public void spawnBatch(){
            UnitType type = unit();
            if(type == null || type.internal || type.hidden || type.isBanned()) return;

            int count = Mathf.clamp(batch, 1, MAX_BATCH);
            float gap = spread * tilesize;
            int cols = Math.max(1, (int)Math.ceil(Math.sqrt(count)));
            int rows = (count + cols - 1) / cols;

            // 以目标点为中心排成方阵
            float startX = unitX - (cols - 1) * gap / 2f;
            float startY = unitY - (rows - 1) * gap / 2f;

            Team spawnTeam = spawnTeam();
            for(int i = 0; i < count; i++){
                float px = Mathf.clamp(startX + (i % cols) * gap, 0f, world.unitWidth());
                float py = Mathf.clamp(startY + (i / cols) * gap, 0f, world.unitHeight());
                type.spawn(spawnTeam, px, py);
            }

            Fx.spawn.at(unitX, unitY);
        }

        @Override
        public void draw(){
            super.draw();

            UnitType type = unit();
            if(type == null) return;

            // 目标位置的单位虚影 (参考模组同款: 0.35 透明度 + 队伍色)
            // 保存/还原 z, 避免把 overlayUI 的绘制层级泄漏给后续方块
            float prevZ = Draw.z();
            Draw.z(Layer.overlayUI);
            Draw.alpha(0.35f);
            Draw.mixcol(spawnTeam().color, 1f);
            Draw.rect(type.fullIcon, unitX, unitY);
            Draw.z(prevZ);
            Draw.reset();
        }

        @Override
        public void drawSelect(){
            Team selected = spawnTeam();
            float radius = 6f + Mathf.absin(Time.time, 4f, 2f);

            Draw.color(selected.color, 0.85f);
            Lines.stroke(1.2f);
            Lines.circle(unitX, unitY, radius);
            Draw.reset();
        }

        @Override
        public void buildConfiguration(Table table){
            UnitSpawnerUI.buildConfig(this, table);
        }

        @Override
        public void write(Writes write){
            super.write(write);
            write.s(unitId);
            write.s(teamId);
            write.f(unitX);
            write.f(unitY);
            write.b(batch);
            // 间距上限 512 > 255, 必须用 short
            write.s(spread);
        }

        @Override
        public void read(Reads read, byte revision){
            super.read(read, revision);
            unitId = read.s();
            teamId = read.s();
            unitX = read.f();
            unitY = read.f();
            batch = read.b() & 0xff;
            spread = read.s();

            // 旧存档 / 异常数据兜底, 避免绘制与生成时越界
            if(unitId < 0) unitId = UnitTypes.dagger.id;
            if(Float.isNaN(unitX)) unitX = x;
            if(Float.isNaN(unitY)) unitY = y;
            batch = Mathf.clamp(batch, 1, MAX_BATCH);
            spread = Mathf.clamp(spread, 0, MAX_SPREAD);
        }
    }
}
