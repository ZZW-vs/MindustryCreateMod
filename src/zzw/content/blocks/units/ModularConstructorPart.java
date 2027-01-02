package zzw.content.blocks.units;

// 适配: 合并 unity.world.modules 包到 zzw.content.blocks.units (同包, 无需 import)
import arc.*;
import arc.graphics.*;
import arc.graphics.g2d.*;
import arc.math.geom.*;
import arc.scene.ui.layout.Scl;
import arc.util.*;
import mindustry.*;
import mindustry.content.*;
import mindustry.gen.*;
import mindustry.graphics.*;
import mindustry.type.*;
import mindustry.ui.Styles;
import mindustry.world.*;
import mindustry.world.meta.Stat;
// 适配: 显式导入内部类 (同包但内部类不会自动导入)
import zzw.content.blocks.units.ModularConstructor.ModularConstructorBuild;
import zzw.content.blocks.units.ModularConstructorModule.ModularConstructorModuleInterface;
import zzw.content.units.anticheat.EndInfoPanel;
// 适配: 以下 unity.* import 已移除
// import unity.graphics.*;
// import unity.world.blocks.units.ModularConstructor.*;
// import unity.world.modules.*;
// import unity.world.modules.ModularConstructorModule.*;

/**
 * 模块化构造器部件 - 链式连接到主构造器或前一个部件
 *
 * 移植自 PU132 unity.world.blocks.units.ModularConstructorPart
 * 适配 v155.4:
 * - UnityPal.advance → Color.valueOf("ff9b75")
 * - consumes.power(120f) → consumePower(120f)
 * - 包名 unity.world.blocks.units → zzw.content.blocks.units
 * - 链式连接逻辑 (placed/updateBack/removePart) 完整保留
 */
public class ModularConstructorPart extends Block{
    // UnityPal.advance = "a3e3ff" (浅蓝色, PU132 原版特效颜色)
    public Color effectColor = Color.valueOf("a3e3ff");
    public TextureRegion topRegion, frontRegion, backRegion;

    public ModularConstructorPart(String name){
        super(name);
        rotate = true;
        solid = false;
        update = true;
        sync = true;
        hasPower = true;
        hasItems = true;

        // 适配 v155.4: consumes.power(120f) → consumePower(120f)
        consumePower(120f);
    }

    @Override
    public void load(){
        super.load();
        topRegion = Core.atlas.find(name + "-top");
        frontRegion = Core.atlas.find(name + "-front");
        backRegion = Core.atlas.find(name + "-back");
    }

    /**
     * 信息面板: 卡片式说明 (与高级构造器的生产计划面板同版式)。
     *
     * <p>模块自身没有生产计划, 面板只讲清楚"怎么接 / 接多少 / 得到什么";
     * 每级模块数与加速量从运行时对应的构造器读取, 数值变化时面板自动跟着变。</p>
     */
    @Override
    public void setStats(){
        super.setStats();
        stats.add(Stat.abilities, root -> {
            ModularConstructor cons = linkedConstructor(this);
            int perTier = cons != null ? Math.max(cons.moduleConnections, 1) : 8;
            float tierGain = cons != null ? cons.efficiencyPerTier : 60f;
            float floorTime = cons != null ? cons.maxEfficiency : 120f;

            root.row();
            root.table(Styles.black6, p -> {
                p.margin(12f).left().defaults().left();

                p.table(h -> {
                    h.left();
                    h.image().color(effectColor).size(5f, 30f).padRight(9f);
                    h.add(localizedName + " · 模块").color(effectColor).fontScale(1.15f).left();
                }).padBottom(4f).row();

                p.table(g -> {
                    g.defaults().growX().uniformX().pad(3f);
                    EndInfoPanel.tile(g, "占地", size + "×" + size, effectColor);
                    EndInfoPanel.tile(g, "升级需求", perTier + " 个/级", Pal.accent);
                    EndInfoPanel.tile(g, "单级加速", formatTime(tierGain), Pal.lightOrange);
                    EndInfoPanel.tile(g, "加速下限", formatTime(floorTime), Pal.heal);
                }).padTop(6f).row();

                EndInfoPanel.section(p, "连接规则");
                p.add("[lightgray]• 沿朝向首尾相接: 第 1 个模块贴住构造器侧面的模块位, 后续模块接在链尾\n"
                    + "• 每 " + perTier + " 个模块提升构造器 1 级, 解锁下一级生产计划\n"
                    + "• 每级让建造时间减少 " + formatTime(tierGain) + ", 最低 " + formatTime(floorTime) + "\n"
                    + "• 断开链中任意一节, 其后的模块不再计入等级").wrap().row();
            }).width(panelWidth()).pad(4f);
        });
    }

    /** 找到把本模块当作挂件的构造器 (内容未加载完成时返回 null)。 */
    static ModularConstructor linkedConstructor(Block module){
        if(Vars.content == null) return null;
        for(Block b : Vars.content.blocks()){
            if(b instanceof ModularConstructor c && c.moduleBlock == module) return c;
        }
        return null;
    }

    /** 面板宽度: 跟随窗口收窄, 避免窄屏下横向溢出。 */
    static float panelWidth(){
        if(Vars.headless) return 520f;
        return Math.min(520f, Core.graphics.getWidth() / Scl.scl() - 60f);
    }

    /** 面板时间文案 (秒 -> 分钟), 与高级构造器面板一致。 */
    static String formatTime(float seconds){
        if(seconds >= 60f) return (int)(seconds / 60f) + "分钟";
        return (int)seconds + "秒";
    }

    // drawPlace 使用 Mindustry 默认行为，不额外覆盖

    public class ModularConstructorPartBuild extends Building implements ModularConstructorModuleInterface{
        public ModularConstructorPartBuild back, front;
        public ModularConstructorModule module = new ModularConstructorModule();

        @Override
        public ModularConstructorModule consModule(){
            return module;
        }

        @Override
        public boolean consConnected(Building other){
            if(other.rotation != rotation || other.block != block) return false;
            Tmp.v1.trns(rotdeg() + 180f, size * Vars.tilesize).add(this);
            Tmp.r1.setCentered(Tmp.v1.x, Tmp.v1.y, size * Vars.tilesize);
            other.hitbox(Tmp.r2);
            Tmp.r2.grow(-2f);
            return Tmp.r1.contains(Tmp.r2);
        }

        @Override
        public void draw(){
            Draw.rect(block.region, x, y, 0);
            drawTeamTop();

            Draw.rect(frontRegion, this, rotdeg());
            if(back != null){
                Draw.rect(backRegion, this, rotdeg());
            }else{
                Tmp.v1.trns(rotdeg() + 180f, size * Vars.tilesize).add(this);
                Tmp.r1.setCentered(Tmp.v1.x, Tmp.v1.y, size * Vars.tilesize);
                Draw.color(Tmp.c1.set(effectColor).a(0.3f));
                Fill.crect(Tmp.r1.x, Tmp.r1.y, Tmp.r1.width, Tmp.r1.height);
                Draw.reset();
            }
            Draw.rect(topRegion, this, 0f);
        }

        @Override
        public boolean shouldConsume(){
            if(module.graph != null && module.graph.main != null) return module.graph.main.shouldConsume();
            return false;
        }

        @Override
        public boolean acceptItem(Building source, Item item){
            if(module.graph.main != null) return module.graph.main.acceptItem(source, item);
            return super.acceptItem(source, item);
        }

        @Override
        public void handleItem(Building source, Item item){
            if(module.graph.main != null){
                module.graph.main.handleItem(source, item);
                return;
            }
            super.handleItem(source, item);
        }

        @Override
        public void placed(){
            if(Vars.net.client()) return;
            super.placed();
            Building front = front();
            if(front instanceof ModularConstructorBuild mod && mod.consConnected(this)){
                module.graph = mod.consModule().graph;
                module.graph.all.add(this);
                Fx.healBlockFull.at(mod.x, mod.y, mod.block.size, effectColor, mod.block);
                Fx.healBlockFull.at(x, y, size, effectColor, block);
            }
            if(front instanceof ModularConstructorPartBuild mod && mod.module.graph != null && mod.consConnected(this)){
                module.graph = mod.module.graph;
                module.graph.all.add(this);
                mod.back = this;
                this.front = mod;
                Fx.healBlockFull.at(mod.x, mod.y, mod.block.size, effectColor, mod.block);
                Fx.healBlockFull.at(x, y, size, effectColor, block);
            }

            updateBack();
        }

        public void updateBack(){
            Building back = back();
            if(back instanceof ModularConstructorPartBuild mod && consConnected(mod)){
                mod.module.graph = module.graph;
                if(mod.module.graph != null) mod.module.graph.all.add(mod);
                mod.front = this;
                this.back = mod;
                mod.updateBack();
            }
        }

        public void removePart(){
            if(module.graph != null){
                module.graph.remove(this);
                if(back != null) back.removePart();
            }
        }

        @Override
        public void remove(){
            super.remove();
            if(front != null){
                front.back = null;
            }
        }
    }
}
