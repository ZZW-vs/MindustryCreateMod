package zzw.content.mechanics.torque;

import arc.*;
import arc.graphics.g2d.*;
import arc.math.*;
import arc.math.geom.*;

/**
 * PU_V8 UnityDrawf 简化版 (仅移植扭矩系统所需的方法)
 *
 * 移植方法:
 * - drawRectOrtho: 顶视伪 3D 平面片 (压机掀盖用)
 * - drawRotRect: 绘制可旋转的矩形 (用于驱动轴/齿轮等旋转视觉)
 * - arc: 绘制带厚度的圆弧 (传动带皮带绕过皮带轮用)
 *
 * 参考: PU_V8 main/src/unity/graphics/UnityDrawf.java
 */
public class UnityDrawf{
    private static final TextureRegion nRegion = new TextureRegion();

    public static void drawRotRect(TextureRegion region, float x, float y, float w, float h, float th, float rot, float ang1, float ang2){
        if(region == null || !Core.settings.getBool("effects")) return;
        float amod1 = Mathf.mod(ang1, 360f);
        float amod2 = Mathf.mod(ang2, 360f);
        if(amod1 >= 180f && amod2 >= 180f) return;

        nRegion.set(region);
        float uy1 = nRegion.v;
        float uy2 = nRegion.v2;
        float uCenter = (uy1 + uy2) / 2f;
        float uSize = (uy2 - uy1) * h / th * 0.5f;
        uy1 = uCenter - uSize;
        uy2 = uCenter + uSize;
        nRegion.v = uy1;
        nRegion.v2 = uy2;

        float s1 = -Mathf.cos(ang1 * Mathf.degreesToRadians);
        float s2 = -Mathf.cos(ang2 * Mathf.degreesToRadians);
        if(amod1 > 180f){
            nRegion.v2 = Mathf.map(0f, amod1 - 360f, amod2, uy2, uy1);
            s1 = -1f;
        }else if(amod2 > 180f){
            nRegion.v = Mathf.map(180f, amod1, amod2, uy2, uy1);
            s2 = 1f;
        }
        s1 = Mathf.map(s1, -1f, 1f, y - h / 2f, y + h / 2f);
        s2 = Mathf.map(s2, -1f, 1f, y - h / 2f, y + h / 2f);
        Draw.rect(nRegion, x, (s1 + s2) * 0.5f, w, s2 - s1, w * 0.5f, y - s1, rot);
    }

    /**
     * 绘制带厚度的圆弧 (PU_V8 unity.graphics.UnityDrawf.arc 移植)。
     * <p>以当前 {@link Lines#getStroke()} 为厚度, 沿半径 r 的圆周从 fromRadian 扫到 toRadian,
     * 每个分段用 {@link Fill#quad} 拼出一个四边形, 从而得到任意线宽的平滑圆弧。
     * 传动带绕过皮带轮的部分用它绘制。</p>
     *
     * @param x          圆心 x
     * @param y          圆心 y
     * @param r          圆弧半径
     * @param fromRadian 起始角 (弧度)
     * @param toRadian   结束角 (弧度, 可与起始角大小相反表示逆时针)
     */
    public static void arc(float x, float y, float r, float fromRadian, float toRadian){
        // 分段数按圆弧长度折算, 保证不同半径下的平滑度一致
        int seg = (int)Math.max(1, Lines.circleVertices(r) * Math.abs(toRadian - fromRadian) / (2 * Mathf.pi));
        Vec2 ptop = new Vec2(), pbottom = new Vec2();
        float c = Mathf.cos(fromRadian);
        float s = Mathf.sin(fromRadian);
        float thick = Lines.getStroke() * 0.5f;
        ptop.set(c * (r + thick) + x, s * (r + thick) + y);
        pbottom.set(c * (r - thick) + x, s * (r - thick) + y);
        for(int i = 0; i < seg; i++){
            float t = Mathf.lerp(fromRadian, toRadian, (i + 1f) / seg);
            c = Mathf.cos(t);
            s = Mathf.sin(t);
            float ctx = c * (r + thick) + x, cty = s * (r + thick) + y;
            float cbx = c * (r - thick) + x, cby = s * (r - thick) + y;
            // 上一条弧段的下/上边与当前弧段拼接成一个四边形
            Fill.quad(Core.atlas.white(), ptop.x, ptop.y, ctx, cty, cbx, cby, pbottom.x, pbottom.y);
            ptop.set(ctx, cty);
            pbottom.set(cbx, cby);
        }
    }

    // ===== drawRectOrtho: PU_V8 UnityDrawf.drawRectOrtho 移植 =====
    // PU 用 arc.math.geom.Mat3D + Vec3 做"绕任意轴旋转后正交投影",
    // 本项目 arc 没有 Mat3D (只有 Vec3), 故改为显式计算:
    //   顶点 = R_axis(-rotY) * (R_Z(sprrotZ) * 角点 + R_Z(-rotZ) * 偏移) + (x,y)
    //   R_Z 仍走 arc 的 Vec3.rotate (与 PU 调用完全一致, 屏幕坐标系顺/逆时针约定不变);
    //   R_axis 自己实现为右手定则正方向, 即 PU 里 Mat3D.rotate 的约定
    //   (已用闭合态自校验: 盖板 18×18 落在 x±9、侧厚条落在自由边 x+9)。
    private static final Vec3[] orthoVerts = {new Vec3(), new Vec3(), new Vec3(), new Vec3()};
    private static final Vec3 orthoAxis = new Vec3(), orthoOffset = new Vec3();

    public static void drawRectOrtho(TextureRegion region, float x, float y, float z, float w, float h, float rotY, float rotZ){
        drawRectOrtho(region, x, y, 0f, 0f, z, w, h, rotY, rotZ);
    }

    public static void drawRectOrtho(TextureRegion region, float x, float y, float ox, float oy, float z, float w, float h, float rotY, float rotZ){
        drawRectOrtho(region, x, y, ox, oy, z, w, h, rotY, rotZ, w != h ? rotZ : 0f);
    }

    /**
     * @param ox,oy   平面片中心相对 (x,y) 的屏幕偏移
     * @param z       平面片离地高度 (rotY 倾斜后会投影成横向位移, 顶视 2.5D 的关键)
     * @param w,h     平面片的世界尺寸
     * @param rotY    绕"合页轴"的掀起角 (度)
     * @param rotZ    合页轴自身的屏幕旋转 (度)
     * @param sprrotZ 贴图在平面内再自转 (度)
     */
    public static void drawRectOrtho(TextureRegion region, float x, float y, float ox, float oy, float z, float w, float h, float rotY, float rotZ, float sprrotZ){
        // 顺序与 PU 一致: Fill.quad 依次要 左上/左下/右下/右上
        orthoVerts[0].set(-w * 0.5f, +h * 0.5f, 0f);
        orthoVerts[1].set(-w * 0.5f, -h * 0.5f, 0f);
        orthoVerts[2].set(+w * 0.5f, -h * 0.5f, 0f);
        orthoVerts[3].set(+w * 0.5f, +h * 0.5f, 0f);

        orthoOffset.set(ox, oy, z);
        orthoAxis.set(Vec3.Y).rotate(Vec3.Z, -rotZ);
        orthoOffset.rotate(Vec3.Z, -rotZ);
        for(int i = 0; i < 4; i++){
            orthoVerts[i].rotate(Vec3.Z, sprrotZ).add(orthoOffset);
            rotateAxis(orthoVerts[i], orthoAxis, -rotY);
        }

        Fill.quad(region,
            orthoVerts[0].x + x, orthoVerts[0].y + y,
            orthoVerts[1].x + x, orthoVerts[1].y + y,
            orthoVerts[2].x + x, orthoVerts[2].y + y,
            orthoVerts[3].x + x, orthoVerts[3].y + y);
    }

    /** 绕单位轴 axis 右手定则旋转 degrees 度 (等价 PU 的 Mat3D.rotate)。 */
    private static void rotateAxis(Vec3 v, Vec3 axis, float degrees){
        if(degrees == 0f) return;
        float rad = degrees * Mathf.degreesToRadians;
        float cos = Mathf.cos(rad), sin = Mathf.sin(rad);
        // k × v
        float cx = axis.y * v.z - axis.z * v.y;
        float cy = axis.z * v.x - axis.x * v.z;
        float cz = axis.x * v.y - axis.y * v.x;
        float dot = (axis.x * v.x + axis.y * v.y + axis.z * v.z) * (1f - cos);
        float px = v.x * cos + cx * sin + axis.x * dot;
        float py = v.y * cos + cy * sin + axis.y * dot;
        float pz = v.z * cos + cz * sin + axis.z * dot;
        v.set(px, py, pz);
    }
}
