package zzw.content.mechanics.torque.blocks.power;

import arc.graphics.g2d.*;
import arc.math.Mathf;
import arc.scene.ui.Slider;
import arc.scene.ui.layout.*;
import arc.util.*;
import arc.util.io.*;
import mindustry.content.*;
import mindustry.gen.Tex;
import mindustry.type.*;
import mindustry.ui.Styles;
import mindustry.world.consumers.*;
import mindustry.world.meta.*;
import zzw.content.graphics.UnityDrawf;
import zzw.content.mechanics.torque.blocks.*;
import zzw.content.mechanics.torque.modules.*;
import zzw.content.util.StatUtils;

import static arc.Core.atlas;

/**
 * 制冷机器 (原 small-radiator 改造, 2027-01-02)
 * <p>
 * 热量网络的主动制冷端。由热网供电 + 冷却液驱动, 把所在热网稳定在玩家设定的目标温度:
 * <ul>
 *   <li><b>通电 + 水</b>: 目标温度最低 -10℃, 冷却率 0.8 W/K。</li>
 *   <li><b>通电 + 冷冻液</b>: 目标温度最低 -150℃, 冷却率 1.6 W/K。</li>
 *   <li><b>断电 / 没有冷却液</b>: 退化为"大型散热器", 只向 20℃ 环境被动散热 (0.25 W/K),
 *       不消耗冷却液、不做任何主动制冷。</li>
 * </ul>
 * 目标温度可在 0℃ 与"当前条件可达最低温度"之间调节, 默认即最低温度 (见 {@link #autoTarget})。
 * <p>
 * 温度变化比改造前更平缓: 热容量 4 → 6, 冷却率下调 (原水 ×4 / 冷冻液 ×10 → 0.8 / 1.6 W/K),
 * 且实际冷却率按约 1 秒的时间常数平滑逼近, 不会出现温度忽上忽下。
 * <p>
 * 实现方式沿用热网既有机制: 主动制冷时把本模块的热辐射"环境温度"改成目标温度
 * (见 {@code GraphHeatModule.ambientTemp / radiativityMul}), 由 HeatGraph 的缓冲钳制保证不越过目标温度。
 */
public class Chiller extends GraphBlock{
    private static final float zeroC = 273.15f;
    private static final float ambientK = 293.15f;

    /** 目标温度配置值: 自动跟随"当前可达最低温度" (玩家未手动指定时的默认值) */
    public static final int autoTarget = 9999;

    /** 制冷条件说明的独立面板条目 */
    public static final Stat chillerStat = new Stat("create-chiller-info", StatCat.function);

    /** 朝向变体贴图 (最多 2 种) */
    final TextureRegion[] rotateregions = new TextureRegion[2];

    // ===== 数值参数 (可在 Z_Torque 中按需覆盖) =====
    /** 通入水时可达的最低温度 (℃) */
    public float waterMinC = -10f;
    /** 通入冷冻液时可达的最低温度 (℃) */
    public float cryoMinC = -150f;
    /** 断电或无冷却液时的被动散热率 (W/K): 等同于大型散热器 */
    public float passiveRadiativity = 0.25f;
    /** 通水主动制冷的冷却率 (W/K) */
    public float waterRadiativity = 0.8f;
    /** 通冷冻液主动制冷的冷却率 (W/K) */
    public float cryoRadiativity = 1.6f;
    /** 主动制冷时的耗电 (25/秒, 内部按 tick 记账); 只在有制冷需求时才取电 */
    public float powerUse = 25f / 60f;

    /** 冷却液消耗器 (水或冷冻液, 取存量较多的一种); 8 单位/秒 */
    public ConsumeLiquidFilter coolant;

    public Chiller(String name){
        super(name);

        rotate = true;
        solid = true;

        hasLiquids = true;
        liquidCapacity = 30f;
        coolant = consume(new ConsumeLiquidFilter(l -> l == Liquids.water || l == Liquids.cryofluid, 8f / 60f));

        // 只有真正需要降温时才向电网取电 (避免待机空耗)
        consumePowerCond(powerUse, (ChillerBuild b) -> b.wantsCooling());

        configurable = saveConfig = copyConfig = true;
        config(Integer.class, (ChillerBuild b, Integer v) -> b.setTargetTemp(v));
    }

    @Override
    public void load(){
        super.load();

        for(int i = 0; i < 2; i++){
            String variant = name + (i + 1);
            rotateregions[i] = atlas.has(variant) ? atlas.find(variant) : region;
        }
    }

    @Override
    public void setStatsExt(Stats stats){
        StatUtils.addInfoBox(stats, chillerStat, "制冷条件",
            "电力: 主动制冷 " + fmt(powerUse * 60f) + "/秒 (只在需要降温时才取电)",
            "水: 最低 " + fmt(waterMinC) + "℃, 散热 " + fmt(waterRadiativity * 1000f) + " W/K",
            "冷冻液: 最低 " + fmt(cryoMinC) + "℃, 散热 " + fmt(cryoRadiativity * 1000f) + " W/K",
            "断电或无冷却液: 等同大型散热器, 只向 20℃ 环境散热 (" + fmt(passiveRadiativity * 1000f) + " W/K)");
    }

    static String fmt(float c){
        return c == (int)c ? Integer.toString((int)c) : String.format(java.util.Locale.ROOT, "%.1f", c);
    }

    public class ChillerBuild extends GraphBuild{
        /** 配置的目标温度 (℃); {@link #autoTarget} = 自动取当前可达最低温度 */
        public int targetC = autoTarget;
        /** 上一帧实际使用的冷却率 (W/K), 用于平滑逼近目标冷却率 */
        float appliedRate;

        /** 当前通入的冷却液 (水 / 冷冻液 / null) */
        Liquid coolantType(){
            return coolant == null ? null : coolant.getConsumed(this);
        }

        /** 电力满足率 (0~1); 未接电网或没通电时为 0 */
        float powerSat(){
            if(!hasPower || power == null || power.graph == null) return 0f;
            return power.graph.getSatisfaction();
        }

        /** 当前条件下能达到的最低温度 (℃): 由接入的冷却液决定, 没有冷却液时为 0 (无法主动制冷) */
        float minAchievableC(){
            Liquid liq = coolantType();
            if(liq == null) return 0f;
            return liq == Liquids.cryofluid ? cryoMinC : waterMinC;
        }

        /** 生效的目标温度 (℃) */
        float effectiveTargetC(){
            float min = minAchievableC();
            return targetC == autoTarget ? min : Mathf.clamp((float)targetC, min, 0f);
        }

        void setTargetTemp(int v){
            targetC = v == autoTarget ? autoTarget : (int)Mathf.clamp(v, -zeroC, 0f);
        }

        /** 是否有制冷需求 (供电网判断是否取电) */
        boolean wantsCooling(){
            GraphHeatModule h = heat();
            if(h == null || coolantType() == null) return false;
            return h.getTemp() > effectiveTargetC() + zeroC + 0.01f;
        }

        @Override
        public void updatePost(){
            GraphHeatModule h = heat();
            if(h == null) return;

            float sat = powerSat();
            Liquid liq = coolantType();
            float base = Math.max(0.0001f, h.graph.baseHeatRadiativity);

            float rate;
            if(liq == null || sat <= 0.01f){
                // 断电 / 无冷却液: 大型散热器, 只向环境 20℃ 被动散热
                h.ambientTemp = ambientK;
                rate = passiveRadiativity;
            }else{
                // 通电 + 冷却液: 把热网温度稳定在目标温度 (缺电时制冷强度按满足率折减)
                // 环境温度不高于当前温度: 只降温, 不会反向加热
                h.ambientTemp = Math.min(effectiveTargetC() + zeroC, h.getTemp());
                rate = Mathf.lerp(passiveRadiativity,
                    liq == Liquids.cryofluid ? cryoRadiativity : waterRadiativity,
                    Mathf.clamp(sat, 0f, 1f));
            }

            // 平滑: 冷却率以约 1 秒的时间常数逼近目标值, 避免温度忽上忽下
            appliedRate += (rate - appliedRate) * Math.min(1f, Time.delta / 60f);
            h.radiativityMul = appliedRate / base;

            // 只有真正在主动制冷时才消耗冷却液与电力
            if(liq != null && sat > 0.01f && canConsume()) consume();

            // 温度越高, 冒蒸汽越频繁 (273K→0, 2073K→1%)
            float likely = Mathf.map(h.getTemp(), 273.15f, 2073.15f, 0f, 0.01f);
            if(Mathf.random() < likely){
                Fx.steam.at(x + Mathf.range(8), y + Mathf.range(8));
            }
        }

        @Override
        public void displayExt(Table table){
            Liquid liq = coolantType();
            boolean powered = powerSat() > 0.01f;

            String state;
            if(!powered){
                state = "[lightgray]未通电 (等同大型散热器)";
            }else if(liq == null){
                state = "[lightgray]待机 (无冷却液)";
            }else{
                state = liq == Liquids.cryofluid ? "[sky]制冷中 · 冷冻液" : "[sky]制冷中 · 水";
            }

            table.row();
            table.left();
            table.add("[lightgray]状态:[]" + state);
            table.row();
            table.left();
            table.add("[lightgray]目标温度:[]" + (targetC == autoTarget ? "自动 " : "") + fmt(effectiveTargetC()) + " ℃");
            table.row();
            table.left();
            table.add("[lightgray]可达最低:[]" + fmt(minAchievableC()) + " ℃");
            table.row();
            table.left();
            table.add("[lightgray]水[] " + fmt(waterMinC) + "℃ / [lightgray]冷冻液[] " + fmt(cryoMinC) + "℃");
        }

        @Override
        public Integer config(){
            return targetC;
        }

        @Override
        public void buildConfiguration(Table table){
            table.table(Tex.pane, t -> {
                t.margin(10f);
                t.add("[accent]目标温度").left();
                t.label(() -> "[white]" + fmt(effectiveTargetC()) + " ℃").right().growX().row();

                float min = minAchievableC();
                if(min < -0.01f){
                    Slider slider = new Slider(min, 0f, 5f, false);
                    slider.setValue(effectiveTargetC());
                    slider.moved(v -> configure(Math.round(v)));
                    t.add(slider).colspan(2).width(360f).padTop(6f).row();
                }

                t.table(p -> {
                    p.button("最低", Styles.flatt, () -> configure(autoTarget)).size(88f, 32f).pad(2f)
                        .disabled(b -> minAchievableC() >= -0.01f);
                    p.button("0℃", Styles.flatt, () -> configure(0)).size(88f, 32f).pad(2f);
                }).colspan(2).padTop(6f).row();

                t.add("[lightgray]下限 = 当前条件可达最低温度: 水 " + fmt(waterMinC) + "℃ / 冷冻液 " + fmt(cryoMinC) + "℃"
                    + "\n[lightgray]没通电或没有冷却液时无法主动制冷, 只能被动散热").colspan(2).padTop(6f).left();
            });
        }

        @Override
        public void draw(){
            Draw.rect(rotateregions[rotation % 2], x, y);
            if(heatRegion != null){
                // 对齐原版: 热色叠加随方块朝向旋转
                UnityDrawf.drawHeat(heatRegion, x, y, rotdeg(), heat().getTemp());
            }

            drawTeamTop();
        }

        @Override
        public byte version(){
            return 1;
        }

        @Override
        public void write(Writes write){
            super.write(write);
            write.i(targetC);
        }

        @Override
        public void read(Reads read, byte revision){
            super.read(read, revision);
            if(revision >= 1) setTargetTemp(read.i());
        }
    }
}
