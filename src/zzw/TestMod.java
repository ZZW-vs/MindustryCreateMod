package zzw;

import arc.Events;
import arc.util.Time;
import mindustry.game.EventType;
import mindustry.mod.Mod;
import mindustry.ui.dialogs.BaseDialog;

import zzw.content.*;
import zzw.content.blocks.Z_Blocks;
import zzw.content.blocks.Z_Turrets;
import zzw.content.blocks.distribution.Z_Distribution;
import zzw.content.exp.Z_Exp;
import zzw.content.graphics.ShaderLib;
import zzw.content.mechanics.Z_Mechanics;
import zzw.content.mechanics.torque.Z_Torque;
import zzw.content.units.Z_Units;
import zzw.content.units.Z_KoruhUnits;
import zzw.content.units.Z_MonolithUnits;
import zzw.content.units.Z_SoulUnits;
import zzw.util.ZObjs;


/**
 * 模组主入口类 — 所有内容的加载起点
 *
 * 工作流程:
 * 1. 构造函数: 初始化静态数据 (ZObjs等), 注册一次性事件
 * 2. loadContent(): 按依赖顺序加载所有游戏内容 (物品→液体→方块→单位)
 *    ★ 加载顺序很重要! 后加载的可以引用先加载的, 反过来会报空指针
 *
 * 参考: Mindustry 模组开发指南 — https://github.com/Anuken/MindustryModding
 */
public class TestMod extends Mod{
    public static zzw.content.graphics.BlackHoleSFX blackHoleSFX;
    private static final float WELCOME_DIALOG_DELAY = 3f;


    public TestMod(){
        // 初始化 WavefrontObject 占位实例 (cube/wavefront 炮台引用)
        // 实际 .obj 文件加载在 FileTreeInitEvent 时触发
        ZObjs.init();

        // ★ 启动 End 阵营全局防作弊管理器 (PU132 Unity.antiCheat 移植):
        //   挂 Trigger.update / ResetEvent / BlockBuildBeginEvent, 幂等, 只生效一次
        zzw.util.AntiCheat.setup();

        // ★ 通用湮灭服务: 注册每 tick 的批量清理队列 (幂等)
        zzw.util.PurgeService.setup();

        // ★ 甲板单位地形隔离 (幂等): 用 Trigger.update / Trigger.afterGameUpdate 钩子把甲板上的
        //   陆军在逻辑期伪装成"飞行单位", 使其不再被平台下方主世界的特殊地面 (深水/焦油/熔渣/冰面/泥地)
        //   和实心块影响; 帧末 (渲染前) 落回地面, 外观与普通地面单位一致。
        zzw.content.units.entities.WorldUnitEntity.setupDeckIsolation();


        // ★ 五阶段进阶体系 (进阶指南 + 建造菜单分层)
        zzw.content.completion.Z_Progression.setup(this);

        Events.on(EventType.ClientLoadEvent.class, e -> {
            // ★ 阻断游戏联网拉取"在线模组列表" (国内网络会超时, 表现为"导入报错")
            disableOnlineModBrowser();

            Time.run(WELCOME_DIALOG_DELAY, this::showWelcomeDialog);
            // ★ 注册世界单位子世界鼠标交互 (悬停显示建筑状态 / 点击打开配置和物品界面)
            zzw.content.type.WorldUnitType.registerInteraction();
            // ★ 注册光学系统 (光照传播 + 光束渲染, PU132 LightProcess)
            zzw.content.optics.LightProcess.register();
        });
        
        // ★ 原版对标平衡层: 必须等全部内容 init() 完成后执行
        Events.on(EventType.ContentInitEvent.class, e -> zzw.content.Z_Balance.apply());

        blackHoleSFX = new zzw.content.graphics.BlackHoleSFX();
        Events.run(mindustry.game.EventType.Trigger.draw, () -> blackHoleSFX.render());
    }


    /**
     * 阻断游戏"在线列表"的网络请求 —— 解决导入模组 / 打开多人游戏时报网络错误的问题。
     * <p>
     * 现象: 打开"模组"界面的浏览页签时游戏会自动访问
     * Vars.modJsonURLs (raw.githubusercontent.com / cdn.jsdelivr.net) 拉取在线模组列表。
     * 国内网络访问不了这两个地址, 于是卡 10 秒后抛 SocketTimeout;
     * 若服务器返回空内容还会让列表解析成 null, 触发空指针, 看起来就像"导入报错"。
     * <p>
     * 原理: 拉取入口 ModBrowserDialog.getModList(callback) 开头会先判断
     * "if(modList != null){ 直接用缓存; return; }",
     * 所以这里提前把 modList 塞成一个空列表, 请求就完全不会发起,
     * 既不会超时也不会空指针。mod 本身的导入/加载不受任何影响。
     * <p>
     * ★ 版本差异: 158 的在线列表挂在 ModsDialog.modList 上;
     *   160 起拆成独立对话框 ModBrowserDialog (即 Vars.ui.mods.browser) 的 modList 字段,
     *   因此 160 分支改为补丁这个新位置。
     * <p>
     * 调用时机: ClientLoadEvent —— 此时 Vars.ui.init() 已经执行完,
     * ui.mods(ModsDialog) 与 browser 已创建, 且玩家还无法操作界面,
     * 保证在任何一次拉取之前完成打补丁。(mod 构造函数里 Vars.ui 还是 null, 不能放那里)
     * <p>
     * 代价: 游戏内"浏览"页签会显示空列表 (移动端本来也下载不了, 无影响)。
     * 注意: 依赖私有字段名 modList, 游戏大版本更新后可能失效;
     * 已做异常保护, 失效时只是退回原行为, 不会导致崩溃。
     */
    private static void disableOnlineModBrowser(){
        // --- 1. 在线模组列表: 预填 browser.modList 空列表, 让 getModList 直接走缓存返回 ---
        try{
            if(mindustry.Vars.ui == null || mindustry.Vars.ui.mods == null || mindustry.Vars.ui.mods.browser == null){
                arc.util.Log.err("[Create] 屏蔽在线模组列表失败: Vars.ui.mods.browser 尚未初始化");
            }else{
                java.lang.reflect.Field field = mindustry.ui.dialogs.ModBrowserDialog.class.getDeclaredField("modList");
                field.setAccessible(true);
                field.set(mindustry.Vars.ui.mods.browser, new arc.struct.Seq<mindustry.mod.ModListing>());
                arc.util.Log.info("[Create] 已屏蔽在线模组列表请求 (避免网络超时报错)");
            }
        }catch(Throwable t){
            arc.util.Log.err("[Create] 屏蔽在线模组列表失败, 游戏可能仍会尝试联网", t);
        }

        // --- 2. 社区服务器列表: 关掉联网拉取 (JoinDialog 里同款网络请求, 会 Connection reset) ---
        //     这是游戏自带的设置项("communityservers"), 玩家之后可在多人游戏界面的设置里勾选回来
        try{
            if(arc.Core.settings.getBool("communityservers", true)){
                arc.Core.settings.put("communityservers", false);
                arc.util.Log.info("[Create] 已关闭社区服务器在线列表拉取");
            }
        }catch(Throwable t){
            arc.util.Log.err("[Create] 关闭社区服务器列表失败", t);
        }
    }


    @Override
    public void loadContent(){
        // ★ 初始化派系系统 (PU132 Faction 移植): 先读本地化名 (依赖 bundle),
        //   内容全部加载完后再由 FactionMeta.init(this) 登记归属
        Faction.init();

        // ★ 加载顺序 = 物品栏/数据库显示顺序 (block id 递增)
        //   排列原则: 自创内容(板材/南瓜/展示)在前 → PU 移植内容按类别集中在各类别末尾,
        //   同类别内 PU 移植方块自成一个组, 与 PU 原版物品栏的分组观感一致

        // ★ 加载自定义音效 (必须在单位之前, 单位武器会引用)
        Z_Sounds.load();

        // 加载自定义物品（基础资源; PU 物品在同文件内排在自创物品之后）
        Z_Items.load();

        // 加载自定义液体（坩埚配方会引用 Z_Liquids.lava, 必须排在其之前）
        Z_Liquids.load();

        // 加载坩埚熔化/合金配方 (引用 Z_Items 自定义物品与 Z_Liquids, 必须在两者之后)
        zzw.content.mechanics.torque.meta.CrucibleRecipes.load();

        // 加载自定义状态效果 (blueBurn 等, 炮台子弹引用; 必须在炮台之前)
        Z_StatusEffects.load();

        // 加载矿物（需要物品）
        Z_Mine.load();

        // ===== 自创方块 (各类别前部) =====

        // 加载自定义工厂（需要物品; PU132 工厂在 Z_Factory 内部已排在自创工厂之后）
        Z_Factory.load();

        // 加载机械系统（需要物品和工厂）
        Z_Mechanics.load();

        // 加载自定义单位 (需要在方块之前, ModularConstructor/TerraCore 引用单位类型)
        Z_Units.load();

        // ★ 猴子王彩蛋单位
        zzw.content.units.Z_MonkeyUnits.load();

        // PU132 灵魂系统单位与实体 (注册 Soul* 实体 + monolithSoul 单位 + monolithWorld 地块索引;
        //   必须在 Z_MonolithUnits 之前调用, 保证灵魂承载实体的 classId 已分配)
        Z_SoulUnits.load();

        // PU_V8 koruh 阵营单位 (Z_Blocks 的 MechPad 引用其单位类型, 必须在方块前;
        //   单位不占物品栏方块位, 放这里不影响方块排序)
        Z_KoruhUnits.load();

        // PU132 Monolith 阵营单位 (14 个, stele/pedestal/pylon/bastion 等;
        //   同样不占物品栏方块位, 与 Koruh 单位并列)
        Z_MonolithUnits.load();

        // PU132 Scar 阵营单位 (9 个, hovos/ryzer/zena/sundown/rex/excelsus/whirlwind/jetstream/vortex;
        //   腿部单位和飞行单位, 不占物品栏方块位)
        zzw.content.units.Z_ScarUnits.load();

        // PU132 End 最终单位 (2 个, apocalypse 天启 + thalassophobia 深海恐惧;
        //   End 阵营最后两个 BOSS, 收尾后 end 阵营 10 个单位全部移植完毕)
        zzw.content.units.Z_EndUnits.load();

        // 加载自定义方块（可能需要物品和工厂; 含 ModConstructor/TerraCore/强化器/灵魂工厂）
        Z_Blocks.load();

        // PU_V8 模块化坦克系统 (单位 + 部件 + 装配器/装配臂; 贴图在 ClientLoadEvent 中加载)
        zzw.content.units.modular.Z_ModularUnits.load();

        // ===== PU 移植内容 (各类别末尾, 依次成组) =====

        // PU_V8 扭矩/热量/磁力系统 (power/crafting/production 类别末尾)
        Z_Torque.load();

        // PU_V8 原版此前未移植的方块 (扭矩/热量设备与环境块)
        zzw.content.completion.Z_Completion.load();

        // PU_V8 物品运输方块 (传送器 + 3 种传送带)
        Z_Distribution.load();

        // ===== PU 移植炮台 (turret 类别, 完全按 PU132 UnityBlocks 派系顺序成组排列) =====
        // ★ 物品栏顺序 = 方块注册顺序, 各派系内部顺序与 PU132 原版一致

        // dark 派系 (7): apparition, ghost, banshee, fallout, catastrophe, calamity, extinction
        Z_Turrets.loadDark();

        // light 派系 (12): photon, graviton, electron, proton, neutron, gluon,
        //                  w-boson, z-boson, higgs-boson, singularity, muon, ephemeron
        Z_Turrets.loadLight();

        // imber 派系 (7): orb, shockwire, current, plasma, electrobomb, shielder, orb-turret
        Z_Turrets.loadImber();

        // koruh 派系经验炮台 (8): laser-turret ~ inferno (PU132 顺序)
        // ★ 经验炮台的射程由 ExpTurret.rangeField 按等级驱动, 不参与
        //   TurretRangeUtil 的固定射程校准; 激光长度由 ExpLaserBulletType.lengthInc 随等级增长。
        Z_Exp.loadTurrets();

        // monolith 派系 (14, PU132 交错顺序):
        // ricochet, diviner → life-stealer, recluse, absorber-aura → mage, blackout, shellshock
        // → heat-ray, oracle → purge → incandescence, prism, supernova
        zzw.content.blocks.Z_SoulTurrets.loadPart1();
        zzw.content.blocks.Z_AdvTurrets.loadPart1();
        zzw.content.blocks.Z_SoulTurrets.loadPart2();
        zzw.content.blocks.Z_AdvTurrets.loadPart2();
        zzw.content.blocks.Z_SoulTurrets.loadPart3();
        zzw.content.blocks.Z_AdvTurrets.loadPart3();

        // advance 派系 (8): celsius, kelvin, arc-caster, arc-storm, blue-eclipse, xeno-corruptor,
        //                    the-cube, wavefront
        Z_Turrets.loadAdvance();
        zzw.content.blocks.Z_AdvTurrets.load3D();

        // end 派系 (2): tenmeikiri, endgame
        zzw.content.blocks.Z_AdvTurrets.loadEnd();

        // ★ imber 吸收器 (power 类别; 之前 loadPower 未被调用导致 absorber 未注册, 已修复)
        Z_Turrets.loadPower();

        // 模块化炮台 (turret 类别; 蓝图拼装, 分类/属性面板接线)
        Z_Turrets.loadModular();

        // ★ 炮台射程统一校准: 必须放在所有炮台注册之后 (显示圈 = 索敌 = 实际可达)
        zzw.content.blocks.Z_SoulTurrets.applyRanges();
        zzw.content.blocks.Z_AdvTurrets.applyRanges();
        Z_Turrets.applyRanges();

        // 经验系统 (effect 类别末尾)
        Z_Exp.load();

        // 光学系统 (光照传播, 需要物品和工厂)
        zzw.content.optics.Z_Optics.load();

        // ★ 原版方块覆盖 (必须在所有单位加载后): 向原版工厂/重构器注入
        //   直升机(schistocerca)/EMP(discharge)/巨石(stele) 系列的生产与升级配方
        zzw.content.Z_Overwriter.load();

        // ★ 原版炮台弹药扩展: 向原版 ItemTurret 注入模组物品弹药 (必须在原版
        //   init() 之前, 使 limitRange 与统计面板自动纳入新弹药)
        zzw.content.Z_VanillaAmmo.load();

        // ★ 原版体验调优: 存储/传送带/卸载器数值微调 (只改字段, 不改行为)
        zzw.content.Z_VanillaQoL.load();

        // ★ 原版方块联动: 熔岩接入原版液体炮台 + 模组可燃物接入原版发电机燃料体系
        zzw.content.Z_VanillaLink.load();

        // 原版炮台经验系统已移除 (用户要求): 原版炮台升级效果不明显, 恢复原版 buildType。
        //   VanillaExp 类保留但不再调用, 13 个原版 ItemTurret 回归原版行为。

        // ===== PU132 天气 / 科技树 =====
        // ★ 行星系统已移除 (用户要求): PU 内容改为在原版普罗塞 (Serpulo) 世界显示/可用,
        //   科技树节点全部挂在原版树上; Z_Planets/Z_SectorPresets 保留代码不再调用

        // 天气 (timeStorm/debrisStorm)
        Z_Weathers.load();

        // ★ 统一加载模组着色器 (黑洞 / 碎裂 / 汽化 / 切割模板等, 见 ShaderLib)
        //   必须在任何特效绘制之前完成; headless 下 ShaderLib 内部自动跳过
        ShaderLib.load();

        // ★ 加载黑洞后处理系统 (必须在所有内容加载之后, 确保纹理已加载)
        if(!mindustry.Vars.headless) blackHoleSFX.load();

        // ★ 雷光系炮台升级线 (smite/rift/rift_pro/fracture)
        //   必须在 Z_TechTree.load() 之前: 科技树会引用这些字段挂树,
        //   若在挂树之后才创建, 字段还是 null → 加载期 NPE 崩溃
        Z_Other.load();
        // 雷光系同样需要把 ShrapnelBulletType 的实际激光长度同步到显示射程
        Z_Other.applyRanges();

        // ★ 科技树 (必须最后: 把全部 PU 内容挂到原版科技树, 引用所有内容类)
        // 研究制 (2026-10): 挂树内容需研究解锁; 扭矩/坩埚/经验系等未挂树内容兜底直接解锁
        Z_TechTree.load();

        // ★ 派系登记 (PU132 FactionMeta 移植): 必须最后 —— 遍历已注册的方块/单位,
        //   按内容名匹配派系, 并把 "派系: ◆xxx" 追加到内容说明末尾 (未匹配的自创内容不标记)
        FactionMeta.init(this);

        // ★ 剧情系统已停用 (2026-10): 框架代码保留在 zzw/map 与 Z_Story, 未删除;
        //   当前没有任何地图带 create-nodes 声明、JSON 目标也无演出执行器, 暂不加载。
        //   需要恢复时取消下面一行注释即可。
        // zzw.content.Z_Story.load();
    }
    
    /**
     * 显示欢迎对话框
     */
    private void showWelcomeDialog() {
        BaseDialog dialog = new BaseDialog("欢迎来玩我的模组！");
        dialog.cont.add("我是b站up“郑zip”，感谢您游玩我的模组").row();
        dialog.addCloseButton();
        dialog.show();
    }
}
