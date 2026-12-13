package zzw.content.units.weapons;

import arc.math.Angles;
import mindustry.entities.units.WeaponMount;
import mindustry.gen.Unit;

/**
 * 前向持续激光武器 (无贴图, 只准朝机头方向开火)。
 *
 * <p>★ 原版 {@code Weapon.update} 对 {@code continuous = true} 的武器有一处副作用:
 * 只要 {@code mount.bullet} 还存活 (寿命可达十几秒), 每帧都会把光束重新粘到
 * 目标身上 —— 即使目标已经绕到机体背后, 整根激光会跟着目标转一圈, 看起来
 * 是"全向射击"。{@code shootCone} 只能限制<b>初始</b>开火角度, 拦不住这个过程。</p>
 *
 * <p>本类在每帧更新后检查光束当前指向: 偏离 {@code baseRotation} (机头)
 * 超过 {@link #frontCone} 时立即销毁光束。效果是只有机体前方能维持激光,
 * 目标一离开前向扇区光束就消失, 需要重新进扇区并重新装填。</p>
 *
 * @author zzw
 */
public class FrontalContinuousWeapon extends BlankWeapon{
    /** 光束允许偏离机头的最大角度 (度)。 */
    public float frontCone = 45f;

    public FrontalContinuousWeapon(){
        super();
    }

    @Override
    public void update(Unit unit, WeaponMount mount){
        super.update(unit, mount);

        if(mount.bullet != null
            && !Angles.within(unit.rotation + baseRotation, unit.angleTo(mount.bullet.aimX, mount.bullet.aimY), frontCone)){
            mount.bullet.remove();
            mount.bullet = null;
        }
    }
}
