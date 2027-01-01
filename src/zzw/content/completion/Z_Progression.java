package zzw.content.completion;

import arc.Core;
import arc.Events;
import arc.scene.ui.layout.Table;
import arc.struct.Seq;
import arc.util.Log;
import arc.util.Time;
import mindustry.Vars;
import mindustry.content.Items;
import mindustry.game.EventType;
import mindustry.game.Rules;
import mindustry.gen.Call;
import mindustry.gen.Icon;
import mindustry.graphics.Pal;
import mindustry.mod.Mod;
import mindustry.type.Item;
import mindustry.type.ItemStack;
import mindustry.ui.Styles;
import mindustry.ui.dialogs.BaseDialog;
import mindustry.world.Block;
import zzw.content.Faction;
import zzw.content.FactionMeta;
import zzw.content.Z_Items;

/**
 * 五阶段进阶体系: 把庞杂的 PU 内容按 "启程 → 动力 → 光雷 → 灵魂 → 终焉" 分层,
 * 建造菜单只显示当前阶段及以下的本模组方块。
 *
 * <p>实现方式是往 {@code state.rules.bannedBlocks} 里追加, 并在 rules.tags 里记下
 * 追加过哪些, 换阶段/关闭时只撤销自己加的, 不影响地图原有的禁用列表。</p>
 */
public class Z_Progression{
    public static final int STAGES = 5;
    /** 设置值: 0 关闭, 1 自动成长, 2~6 固定为阶段 1~5 */
    public static final String SETTING = "create-progression";
    static final String TAG_STAGE = "create-stage", TAG_BANS = "create-bans";

    static final String[] names = {"一 · 启程锻造", "二 · 机械动力", "三 · 光与雷", "四 · 灵魂巨构", "五 · 终焉"};
    static final String[] intro = {
        "铜铅起步: 压板、镍、基础炮台与传动轴。",
        "用扭矩驱动工厂与钻机, 建模块化炮台, 经验炮台登场。",
        "光子、雷电与暗影派系的进阶火力。",
        "灵魂系统、巨石与伤痕派系的重型单位和炮台。",
        "End 派系: 最终的炮台与首领级内容。"
    };

    private static Mod owner;
    private static float timer;

    public static void setup(Mod mod){
        owner = mod;
        Events.on(EventType.WorldLoadEvent.class, e -> Time.runTask(1f, Z_Progression::apply));
        Events.run(EventType.Trigger.update, () -> {
            timer += Time.delta;
            if(timer < 120f) return;
            timer = 0f;
            if(mode() == 1 && active() && computeStage() > stored()) apply();
        });
        if(!Vars.headless) Events.on(EventType.ClientLoadEvent.class, e -> {
            Vars.ui.menufrag.addButton(text("title", "进阶指南"), Icon.book, Z_Progression::showGuide);
            Vars.ui.paused.shown(() -> {
                Vars.ui.paused.cont.row();
                Vars.ui.paused.cont.button(text("title", "进阶指南"), Icon.book, Z_Progression::showGuide).size(220f, 50f).colspan(2);
            });
        });
    }

    static String text(String key, String def){
        return Core.bundle == null ? def : Core.bundle.get("create.progression." + key, def);
    }

    static String stageName(int stage){
        return text("stage" + stage, names[stage - 1]);
    }

    static int mode(){
        return Core.settings.getInt(SETTING, 1);
    }

    /** 战役(有自己的科技树)、编辑器、沙盒/无限资源、联机客户端 都不做限制 */
    static boolean active(){
        return Vars.state.isGame() && !Vars.net.client() && !Vars.state.isCampaign() && !Vars.state.isEditor()
            && !Vars.state.rules.infiniteResources && !Vars.state.rules.editor && !Vars.state.rules.blockWhitelist;
    }

    static int stored(){
        return arc.util.Strings.parseInt(Vars.state.rules.tags.get(TAG_STAGE, "1"), 1);
    }

    private static boolean has(Item item, int amount){
        mindustry.world.blocks.storage.CoreBlock.CoreBuild core = Vars.state.rules.defaultTeam.core();
        return core != null && core.items.get(item) >= amount;
    }

    /** 自动成长的里程碑: 只升不降 */
    public static int computeStage(){
        int s = stored();
        if(s == 1 && has(Items.titanium, 100) && has(Items.silicon, 100)) s = 2;
        if(s == 2 && has(Items.thorium, 200) && has(Items.silicon, 300)) s = 3;
        if(s == 3 && has(Items.surgeAlloy, 100) && has(Items.plastanium, 100)) s = 4;
        if(s == 4 && has(Items.surgeAlloy, 600) && has(Items.phaseFabric, 400)) s = 5;
        return s;
    }

    static String goal(int stage){
        return switch(stage){
            case 2 -> text("goal2", "核心中同时拥有 100 钛 + 100 硅");
            case 3 -> text("goal3", "核心中同时拥有 200 钍 + 300 硅");
            case 4 -> text("goal4", "核心中同时拥有 100 巨浪合金 + 100 塑钢");
            case 5 -> text("goal5", "核心中同时拥有 600 巨浪合金 + 400 相织布");
            default -> text("goal1", "开局即可使用");
        };
    }

    private static boolean isMine(Block b){
        return b.minfo != null && b.minfo.mod != null && b.minfo.mod.main == owner;
    }

    /** 材料决定的最低阶段 */
    static int costStage(Block b){
        int s = 1;
        if(b.requirements == null) return s;
        for(ItemStack st : b.requirements){
            Item i = st.item;
            int v = 1;
            if(i == Items.titanium || i == Items.silicon || i == Items.metaglass || i == Z_Items.steel || i == Z_Items.cupronickel) v = 2;
            if(i == Items.thorium || i == Items.plastanium || i == Z_Items.luminum || i == Z_Items.imberium || i == Z_Items.umbrium
                || i == Z_Items.sparkAlloy || i == Z_Items.denseAlloy || i == Z_Items.uranium || i == Z_Items.dirium || i == Z_Items.lightAlloy
                || i == Z_Items.darkAlloy || i == Z_Items.xenium || i == Z_Items.advanceAlloy) v = 3;
            if(i == Items.surgeAlloy || i == Items.phaseFabric || i == Z_Items.monolite || i == Z_Items.monolithAlloy || i == Z_Items.archDebris
                || i == Z_Items.superAlloy || i == Z_Items.irradiantSurge || i == Z_Items.plagueAlloy || i == Z_Items.contagium) v = 4;
            if(i == Z_Items.terminum || i == Z_Items.terminaAlloy || i == Z_Items.terminationFragment) v = 5;
            s = Math.max(s, v);
        }
        return s;
    }

    public static int stageOf(Block b){
        int cost = costStage(b);
        Faction f = FactionMeta.map(b);
        if(f == null) return cost;
        if(f == Faction.end) return 5;
        if(f == Faction.monolith || f == Faction.scar) return Math.max(cost, 4);
        if(f == Faction.light || f == Faction.imber || f == Faction.dark || f == Faction.advance || f == Faction.plague) return Math.max(cost, 3);
        if(f == Faction.koruh) return Math.max(cost, 2);
        return cost;
    }

    /** 当前应开放到第几阶段 */
    public static int currentStage(){
        int m = mode();
        if(m == 0) return STAGES;
        if(m >= 2) return Math.min(STAGES, m - 1);
        return computeStage();
    }

    public static void apply(){
        if(owner == null || !active()) return;
        Rules rules = Vars.state.rules;
        // 撤销上次追加的
        for(String name : rules.tags.get(TAG_BANS, "").split(",")){
            if(name.isEmpty()) continue;
            Block b = Vars.content.block(name);
            if(b != null) rules.bannedBlocks.remove(b);
        }
        int before = stored(), stage = currentStage();
        if(mode() == 1) rules.tags.put(TAG_STAGE, String.valueOf(stage));
        StringBuilder added = new StringBuilder();
        if(stage < STAGES){
            for(Block b : Vars.content.blocks()){
                if(!isMine(b) || !b.isVisible() && !rules.bannedBlocks.contains(b) || stageOf(b) <= stage) continue;
                if(rules.bannedBlocks.add(b)) added.append(b.name).append(',');
            }
            rules.hideBannedBlocks = true;
        }
        rules.tags.put(TAG_BANS, added.toString());
        if(Vars.net.server()) Call.setRules(rules);
        if(!Vars.headless){
            Vars.ui.hudfrag.blockfrag.rebuild();
            if(mode() == 1 && stage > before) Vars.ui.showInfoToast("[accent]" + text("unlock", "进阶!") + " " + stageName(stage), 5f);
        }
        Log.info("[Create] progression stage @ (mode @)", stage, mode());
    }

    static void showGuide(){
        BaseDialog d = new BaseDialog(text("title", "进阶指南"));
        d.addCloseButton();
        Runnable[] rebuild = {null};
        Table body = new Table();
        rebuild[0] = () -> {
            body.clear();
            body.top().defaults().left().pad(4f);
            body.table(t -> {
                t.add("[accent]" + text("mode", "模式")).padRight(10f);
                String[] labels = {text("off", "全部开放"), text("auto", "自动成长"), "I", "II", "III", "IV", "V"};
                for(int i = 0; i < labels.length; i++){
                    int v = i;
                    t.button(labels[i], Styles.flatTogglet, () -> {
                        Core.settings.put(SETTING, v);
                        apply();
                        rebuild[0].run();
                    }).checked(x -> mode() == v).size(i < 2 ? 130f : 56f, 42f);
                }
            }).row();
            int cols = Math.max(6, Math.min(18, (int)(Core.graphics.getWidth() / arc.scene.ui.layout.Scl.scl(44f)) - 2));
            for(int s = 1; s <= STAGES; s++){
                int stage = s;
                Seq<Block> blocks = Vars.content.blocks().select(b -> isMine(b) && b.isVisible() && stageOf(b) == stage);
                body.add("[#" + Pal.accent + "]" + stageName(s) + "[]  [lightgray](" + blocks.size + ")").padTop(12f).row();
                body.add(text("intro" + s, intro[s - 1])).wrap().growX().row();
                body.add("[gray]" + goal(s)).row();
                body.table(t -> {
                    int n = 0;
                    for(Block b : blocks){
                        t.image(b.uiIcon).size(32f).pad(3f).tooltip(b.localizedName);
                        if(++n % cols == 0) t.row();
                    }
                }).row();
            }
        };
        rebuild[0].run();
        d.cont.pane(body).grow().width(Math.min(900f, Core.graphics.getWidth() / arc.scene.ui.layout.Scl.scl(1f) - 40f));
        d.show();
    }
}
