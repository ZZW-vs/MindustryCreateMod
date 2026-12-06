package zzw.content.blocks.defense;

import arc.Core;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.Lines;
import arc.graphics.g2d.TextureRegion;
import arc.math.Mathf;
import arc.util.Time;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.graphics.Drawf;
import mindustry.graphics.Layer;
import mindustry.graphics.Pal;
import mindustry.ui.Bar;
import mindustry.world.Block;
import mindustry.world.meta.Stat;
import mindustry.world.meta.StatUnit;
import zzw.util.PurgeSeal;
import zzw.util.PurgeService;

import static mindustry.Vars.tilesize;

/**
 * 禁复活场: 持续对范围内的敌方单位施加 {@link PurgeSeal}, 使其在圈内死亡后无法复活。
 *
 * <p>只做封印, 不直接造成伤害。封印按脉冲刷新, 离开范围后会短暂残留再自然过期,
 * 因此不会无限期锁死路过的单位。</p>
 */
public class NullField extends Block{
    /** 作用半径 (像素) */
    public float range = 10f * tilesize;
    /** 每次脉冲施加的封印时长 (tick) */
    public float sealDuration = 90f;
    /** 脉冲间隔 (tick) */
    public float pulseTime = 5f;
    /** 单次脉冲最多处理多少单位 (性能上限) */
    public int maxPerPulse = 48;
    /** 力场颜色 */
    public Color auraColor = new Color(0.62f, 0.28f, 1f, 1f);

    public TextureRegion topRegion;

    public NullField(String name){
        super(name);
        solid = true;
        update = true;
        sync = true;
        hasPower = true;
        consumesPower = true;
        consumePower(5f);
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
        addBar("power", (NullFieldBuild b) -> new Bar(
            () -> Core.bundle.get("bar.power", "电力"),
            () -> Pal.power,
            () -> b.power == null ? 0f : Mathf.clamp(b.power.status)
        ));
    }

    @Override
    public void drawPlace(int x, int y, int rotation, boolean valid){
        super.drawPlace(x, y, rotation, valid);
        Drawf.dashCircle(x * tilesize + offset, y * tilesize + offset, range, Pal.placing);
    }

    public class NullFieldBuild extends Building{
        protected float pulse;

        @Override
        public void updateTile(){
            // 封印是服务端权威状态, 客户端只负责绘制力场
            if(!PurgeService.canMutate()) return;
            if(power == null || power.status <= 0.01f) return;

            pulse += delta();
            if(pulse < pulseTime) return;
            pulse %= pulseTime;

            final float px = x, py = y;
            final float r = range, r2 = r * r;
            final int[] count = {0};

            Groups.unit.intersect(px - r, py - r, r * 2f, r * 2f, u -> {
                if(count[0] >= maxPerPulse) return;
                if(u.team == team || !u.isAdded()) return;

                float dx = u.x - px, dy = u.y - py;
                if(dx * dx + dy * dy > r2) return;

                PurgeSeal.seal(u, sealDuration, "null-field");
                count[0]++;
            });
        }

        @Override
        public void drawSelect(){
            Drawf.dashCircle(x, y, range, team.color);
        }

        @Override
        public void draw(){
            Draw.rect(region, x, y);
            if(topRegion != null && topRegion.found()){
                Draw.rect(topRegion, x, y, Time.time * 0.5f);
            }
            drawField();
        }

        protected void drawField(){
            float eff = power == null ? 0f : Mathf.clamp(power.status);
            if(eff <= 0.01f) return;

            float r = range * (0.35f + 0.65f * eff);
            float z = Draw.z();

            Draw.z(Layer.shields);
            Draw.color(auraColor);
            Draw.alpha(0.08f + 0.04f * Mathf.absin(7f, 1f));
            Fill.circle(x, y, r);

            Draw.alpha(0.55f);
            Lines.stroke(1.5f);
            Lines.circle(x, y, r);

            // 反向旋转的双弧, 表现力场在持续扫描
            Lines.stroke(2.2f);
            for(int i = 0; i < 2; i++){
                Lines.arc(x, y, r, 0.22f, -Time.time * 0.6f + i * 180f);
            }

            Draw.z(z);
            Draw.reset();
        }
    }
}
