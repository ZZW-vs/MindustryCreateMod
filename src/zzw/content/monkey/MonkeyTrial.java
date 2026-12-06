package zzw.content.monkey;

import arc.math.Mathf;
import arc.struct.Seq;
import arc.util.Log;
import arc.util.Time;
import mindustry.Vars;
import mindustry.content.UnitTypes;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Unit;
import mindustry.type.UnitType;
import mindustry.ui.dialogs.BaseDialog;
import zzw.content.monkey.MonkeyUpgrades.Upgrade;

import static mindustry.Vars.tilesize;

/**
 * 猴子试炼: 雕像启动后按波次刷怪, 清空一波后弹出三选一强化。
 *
 * <p>当前实现以单机/主机体验为主; 多人或无头环境会自动选择第一个强化,
 * 避免 UI 阻塞服务端逻辑。所有关键节点都有 {@code [MonkeyTrial]} 日志。</p>
 */
public final class MonkeyTrial{
    public static final int maxWaves = 20;
    public static boolean debug = Boolean.parseBoolean(System.getProperty("zzw.debugMonkey", "true"));

    private static final Seq<Unit> waveUnits = new Seq<>();
    private static boolean setup;
    private static boolean active;
    private static boolean waitingChoice;
    private static Building anchor;
    private static Team enemyTeam;
    private static int wave;
    private static float cooldown;

    private MonkeyTrial(){
    }

    public static void setup(){
        if(setup) return;
        setup = true;
        arc.Events.run(mindustry.game.EventType.Trigger.update, MonkeyTrial::update);
        arc.Events.on(mindustry.game.EventType.ResetEvent.class, event -> reset());
        MonkeyEconomy.setup();
        log("试炼系统已注册");
    }

    public static boolean active(){
        return active;
    }

    public static boolean start(Building building){
        if(active){
            log("已有试炼在进行中, 忽略 @" , building == null ? "null" : building.block.name);
            return false;
        }
        if(building == null || !building.isValid()) return false;

        anchor = building;
        active = true;
        waitingChoice = false;
        wave = 0;
        cooldown = 60f;
        waveUnits.clear();
        MonkeyUpgrades.refresh();

        Team waveTeam = Vars.state == null ? null : Vars.state.rules.waveTeam;
        if(waveTeam == null) waveTeam = Team.crux;
        if(waveTeam == building.team){
            waveTeam = building.team == Team.sharded ? Team.crux : Team.sharded;
        }
        enemyTeam = waveTeam;

        log("试炼开始: 锚点 @ (@,@), 敌方阵营 @, 最多 @ 波",
            building.block.name, (int)building.x, (int)building.y, enemyTeam.name, maxWaves);
        return true;
    }

    public static void stop(String reason){
        if(!active) return;
        log("试炼结束: @ (到达第 @ 波)", reason, wave);
        active = false;
        waitingChoice = false;
        cooldown = 0f;
        waveUnits.clear();
        anchor = null;
        enemyTeam = null;
    }

    public static void reset(){
        active = false;
        waitingChoice = false;
        cooldown = 0f;
        wave = 0;
        waveUnits.clear();
        anchor = null;
        enemyTeam = null;
        MonkeyUpgrades.reset();
        log("世界重置, 试炼与强化已清空");
    }

    private static void update(){
        if(!active || !zzw.util.PurgeService.canMutate()) return;
        if(anchor == null || !anchor.isValid()){
            stop("锚点已失效");
            return;
        }
        if(waitingChoice) return;

        if(cooldown > 0f){
            cooldown -= Time.delta;
            if(cooldown <= 0f) spawnWave();
            return;
        }

        for(int i = waveUnits.size - 1; i >= 0; i--){
            Unit unit = waveUnits.get(i);
            if(unit == null || !unit.isAdded() || unit.dead){
                waveUnits.remove(i);
            }
        }

        if(waveUnits.isEmpty()) onWaveClear();
    }

    private static void spawnWave(){
        wave++;
        float x = anchor.x, y = anchor.y;
        int count = Math.min(14, 2 + wave);
        if(wave % 5 == 0) count += 2;

        UnitType[] pool = {UnitTypes.dagger, UnitTypes.mace, UnitTypes.flare, UnitTypes.horizon};
        for(int i = 0; i < count; i++){
            // 前两波只出 T1, 避免开局直接刷飞行 T3
            UnitType type = wave <= 2
                ? (i % 2 == 0 ? UnitTypes.dagger : UnitTypes.mace)
                : pool[(wave + i) % pool.length];
            float angle = Mathf.random(360f);
            float dist = Mathf.random(8f * tilesize, 12f * tilesize);
            Unit unit = type.spawn(enemyTeam, x + Mathf.cosDeg(angle) * dist, y + Mathf.sinDeg(angle) * dist, angle);
            if(unit != null) waveUnits.add(unit);
        }

        if(wave % 5 == 0){
            float angle = Mathf.random(360f);
            float dist = 10f * tilesize;
            Unit boss = UnitTypes.arkyid.spawn(enemyTeam, x + Mathf.cosDeg(angle) * dist, y + Mathf.sinDeg(angle) * dist, angle);
            if(boss != null) waveUnits.add(boss);
            log("第 @ 波: 精英单位 @ 加入", wave, UnitTypes.arkyid.name);
        }

        log("第 @ 波开始: 生成 @ 个敌人, 存活 @", wave, count, waveUnits.size);
    }

    private static void onWaveClear(){
        if(wave >= maxWaves){
            MonkeyEconomy.addBananas(anchor, 100);
            stop("通关");
            return;
        }

        int reward = 10 + wave * 3;
        MonkeyEconomy.addBananas(anchor, reward);
        waitingChoice = true;
        log("第 @ 波清空, 奖励 @ 香蕉, 等待三选一", wave, reward);
        showChoice();
    }

    private static void showChoice(){
        Upgrade[] choices = MonkeyUpgrades.choices();

        // 无头/多人下服务端没有可靠 UI, 自动选择第一个, 保证流程继续
        if(Vars.headless || Vars.net.active()){
            log("无头/多人环境: 自动选择 @", choices[0]);
            applyChoice(choices[0]);
            return;
        }

        BaseDialog dialog = new BaseDialog("猴子试炼 · 三选一");
        dialog.cont.pane(table -> {
            for(Upgrade upgrade : choices){
                table.button(MonkeyUpgrades.name(upgrade) + "\n[gray]" + MonkeyUpgrades.description(upgrade), () -> {
                    applyChoice(upgrade);
                    dialog.hide();
                }).size(300f, 86f).pad(8f).row();
            }
        }).width(340f);
        dialog.buttons.button("随机选择", () -> {
            applyChoice(choices[Mathf.random(2)]);
            dialog.hide();
        }).size(180f, 50f);
        // ESC/外部关闭时兜底随机, 避免试炼卡在 waitingChoice
        dialog.hidden(() -> {
            if(waitingChoice) applyChoice(choices[Mathf.random(2)]);
        });
        dialog.show();
        log("弹出三选一: @ / @ / @", choices[0], choices[1], choices[2]);
    }

    private static void applyChoice(Upgrade upgrade){
        MonkeyUpgrades.apply(upgrade);
        waitingChoice = false;
        cooldown = 180f;
        log("强化 @ 已生效, 3 秒后开始第 @ 波", upgrade, wave + 1);
    }

    public static String status(){
        return "active=" + active + " wave=" + wave + " alive=" + waveUnits.size
            + " waitingChoice=" + waitingChoice + " cooldown=" + (int)cooldown;
    }

    public static void log(String message, Object... args){
        if(debug) Log.info("[MonkeyTrial] " + message, args);
    }
}
