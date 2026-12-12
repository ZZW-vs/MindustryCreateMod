package zzw.content.units.modular;

import arc.func.*;
import arc.graphics.*;
import arc.graphics.g2d.*;
import arc.math.*;
import arc.math.geom.*;
import arc.scene.ui.*;
import arc.scene.ui.layout.*;
import arc.struct.*;
import arc.util.*;
import mindustry.core.*;
import mindustry.type.*;
import mindustry.ui.Styles;
import mindustry.world.meta.*;

import java.io.*;
import java.util.zip.*;

/** PU_V8 模块化坦克系统的通用工具与数据容器 (1:1 移植). */
public final class ModularUtil{
    private ModularUtil(){
        throw new AssertionError();
    }

    public static void add(ValueMap o, String key, float f){
        if(!o.has(key)){
            o.put(key, f);
            return;
        }
        o.put(key, o.getFloat(key) + f);
    }

    public static float getFloat(ValueMap o, String key, float defaultVal){
        if(!o.has(key)){
            return defaultVal;
        }
        return o.getFloat(key);
    }

    public static byte[] compress(byte[] in){
        try{
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            DeflaterOutputStream defl = new DeflaterOutputStream(out);
            defl.write(in);
            defl.flush();
            defl.close();

            byte[] o = out.toByteArray();
            out.close();
            return o;
        }catch(Exception e){
            e.printStackTrace();
            return null;
        }
    }

    public static byte[] decompress(byte[] in){
        try{
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            InflaterOutputStream infl = new InflaterOutputStream(out);
            infl.write(in);
            infl.flush();
            infl.close();
            byte[] o = out.toByteArray();
            out.close();
            return o;
        }catch(Exception e){
            e.printStackTrace();
            return null;
        }
    }

    /** 从图集中切出 w*h 个 tilesize 大小的区域. */
    public static TextureRegion[] getRegions(TextureRegion region, int w, int h, int tilesize){
        int size = w * h;
        TextureRegion[] regions = new TextureRegion[size];

        float tileW = (region.u2 - region.u) / w;
        float tileH = (region.v2 - region.v) / h;

        for(int i = 0; i < size; i++){
            float tileX = ((float)(i % w)) / w;
            float tileY = ((float)(i / w)) / h;
            TextureRegion reg = new TextureRegion(region);

            reg.u = Mathf.map(tileX, 0f, 1f, reg.u, reg.u2) + tileW * 0.01f;
            reg.v = Mathf.map(tileY, 0f, 1f, reg.v, reg.v2) + tileH * 0.01f;
            reg.u2 = reg.u + tileW * 0.98f;
            reg.v2 = reg.v + tileH * 0.98f;

            reg.width = reg.height = tilesize;

            regions[i] = reg;
        }
        return regions;
    }

    public static TextureRegion[] getRegions(TextureRegion region, int w, int h){
        return getRegions(region, w, h, 32);
    }

    static float getypos(float d, float r, float h){
        float c1 = Mathf.pi * r;
        if(d < c1){
            return r * (1f - Mathf.sinDeg(180f * d / c1));
        }else if(d > c1 + h - r * 2){
            return (h - r) + r * (Mathf.sinDeg(180 * (d - (c1 + h - r * 2)) / c1));
        }else{
            return d - c1 + r;
        }
    }

    private static final TextureRegion nRegion = new TextureRegion();

    public static void drawTread(TextureRegion region, float x, float y, float w, float h, float r, float rot, float d1, float d2){
        float c1 = Mathf.pi * r;
        float cut1 = c1 * 0.5f;
        float cut2 = c1 * 1.5f + h - r * 2;
        if(d1 < cut1 && d2 < cut1){
            return;
        }
        if(d1 > cut2 && d2 > cut2){
            return;
        }

        float y1 = getypos(d1, r, h) - h * 0.5f;
        float y2 = getypos(d2, r, h) - h * 0.5f;
        TextureRegion reg = region;
        if(d1 < cut1){
            y1 = -h * 0.5f;
            nRegion.set(region);
            nRegion.v2 = Mathf.map(cut1, d1, d2, nRegion.v2, nRegion.v);
            reg = nRegion;
        }

        if(d2 > cut2){
            y2 = h * 0.5f;
            nRegion.set(region);
            nRegion.v = Mathf.map(cut2, d1, d2, nRegion.v2, nRegion.v);
            reg = nRegion;
        }

        Draw.rect(reg, x, y + (y1 + y2) * 0.5f, w, y2 - y1, w * 0.5f, -y1, rot);
    }
}

/** 极简的嵌套数据容器, 移植自 PU_V8 unity.util.ValueMap. */
class ValueMap{
    float floatval;
    int intval;
    Object val;
    ObjectMap<String, ValueMap> map = new ObjectMap<>();

    public ValueMap(){}

    public ValueMap(float floatval){
        this.floatval = floatval;
    }

    public ValueMap(int intval){
        this.intval = intval;
    }

    public ValueMap(Object val){
        this.val = val;
    }

    public ValueMap put(String s, float t){
        map.put(s, new ValueMap(t));
        return this;
    }

    public float getFloat(String s){
        return map.get(s).floatval;
    }

    public void put(String s, int t){
        map.put(s, new ValueMap(t));
    }

    public int getInt(String s){
        return map.get(s).intval;
    }

    public void put(String s, Object t){
        map.put(s, new ValueMap(t));
    }

    @SuppressWarnings("unchecked")
    public <T> T get(String s){
        return (T)map.get(s).val;
    }

    public ValueList getList(String s){
        return (ValueList)map.get(s);
    }

    public void put(String s, ValueMap t){
        map.put(s, t);
    }

    public ValueMap getValueMap(String s){
        return map.get(s);
    }

    public boolean has(String name){
        return map.containsKey(name);
    }
}

class ValueList extends ValueMap implements Iterable<ValueMap>{
    Seq<ValueMap> list = new Seq<>();

    public ValueMap getMap(int index){
        return list.get(index);
    }

    public void add(ValueMap f){
        list.add(f);
    }

    public void addFloat(float f){
        list.add(new ValueMap(f));
    }

    public float getFloat(int t){
        return list.get(t).floatval;
    }

    public void addInt(int f){
        list.add(new ValueMap(f));
    }

    public float getInt(int t){
        return list.get(t).intval;
    }

    public void add(Object f){
        list.add(new ValueMap(f));
    }

    @SuppressWarnings("unchecked")
    public <T> T get(int t){
        return (T)list.get(t).val;
    }

    public void set(int index, ValueMap f){
        list.set(index, f);
    }

    @Override
    public java.util.Iterator<ValueMap> iterator(){
        return list.iterator();
    }

    public int length(){
        return list.size;
    }
}

class DrawTransform{
    static Vec2 temp = new Vec2();
    Vec2 n1 = new Vec2(), n2 = new Vec2(), transl = new Vec2();
    float rot = 0, scl = 1;
    /** 贴图尺寸的额外缩放: 拼装台按内区反算每格像素后用它把零件贴图拉到格子上, 单位绘制保持 1。 */
    float texScale = 1f;

    public DrawTransform(Vec2 transl, float rot){
        this.transl.set(transl);
        this.rot = rot;
        recalc();
    }

    public DrawTransform(){
        recalc();
    }

    public void setTranslate(Vec2 transl){
        this.transl.set(transl);
    }

    public void setTranslate(float x, float y){
        this.transl.set(x, y);
    }

    public float getRotation(){
        return rot;
    }

    public void setRotation(float rot){
        this.rot = rot;
        recalc();
    }

    public void setScale(float scl){
        this.scl = scl;
        recalc();
    }

    private void recalc(){
        n1.set(Mathf.cosDeg(90 - rot) * scl, -Mathf.sinDeg(90 - rot) * scl);
        n2.set(Mathf.sinDeg(90 - rot) * scl, Mathf.cosDeg(90 - rot) * scl);
    }

    public void transform(Vec2 in){
        in.set(in.x * n1.x + in.y * n2.x, in.x * n1.y + in.y * n2.y).add(transl);
    }

    public void drawRect(TextureRegion t, float x, float y){
        transform(temp.set(x, y));
        Draw.rect(t, temp.x, temp.y, t.width * texScale * Draw.scl, t.height * texScale * Draw.scl, rot - 90);
    }

    public void drawRect(TextureRegion t, float x, float y, float w, float h){
        transform(temp.set(x, y));
        Draw.rect(t, temp.x, temp.y, w * texScale * Draw.scl, h * texScale * Draw.scl, rot - 90);
    }

    public void drawRectScl(TextureRegion t, float x, float y, float w, float h){
        transform(temp.set(x, y));
        Draw.rect(t, temp.x, temp.y, t.width * w * Draw.scl * texScale, t.height * h * Draw.scl * texScale, rot - 90);
    }

    public void drawRect(TextureRegion t, float x, float y, float rotation){
        transform(temp.set(x, y));
        Draw.rect(t, temp.x, temp.y, rot - 90 + rotation);
    }
}

class TilingUtils{
    static int[][] tilechkdirs = {
    {-1, 1}, {0, 1}, {1, 1},
    {-1, 0}, /*{X}*/ {1, 0},
    {-1, -1}, {0, -1}, {1, -1},
    };

    static int[] tileMap = {
    39, 39, 27, 27, 39, 39, 27, 27, 38, 38, 17, 26, 38, 38, 17, 26, 36,
    36, 16, 16, 36, 36, 24, 24, 37, 37, 41, 21, 37, 37, 43, 25, 39,
    39, 27, 27, 39, 39, 27, 27, 38, 38, 17, 26, 38, 38, 17, 26, 36,
    36, 16, 16, 36, 36, 24, 24, 37, 37, 41, 21, 37, 37, 43, 25, 3,
    3, 15, 15, 3, 3, 15, 15, 5, 5, 29, 31, 5, 5, 29, 31, 4,
    4, 40, 40, 4, 4, 20, 20, 28, 28, 10, 11, 28, 28, 23, 32, 3,
    3, 15, 15, 3, 3, 15, 15, 2, 2, 9, 14, 2, 2, 9, 14, 4,
    4, 40, 40, 4, 4, 20, 20, 30, 30, 47, 44, 30, 30, 22, 6, 39,
    39, 27, 27, 39, 39, 27, 27, 38, 38, 17, 26, 38, 38, 17, 26, 36,
    36, 16, 16, 36, 36, 24, 24, 37, 37, 41, 21, 37, 37, 43, 25, 39,
    39, 27, 27, 39, 39, 27, 27, 38, 38, 17, 26, 38, 38, 17, 26, 36,
    36, 16, 16, 36, 36, 24, 24, 37, 37, 41, 21, 37, 37, 43, 25, 3,
    3, 15, 15, 3, 3, 15, 15, 5, 5, 29, 31, 5, 5, 29, 31, 0,
    0, 42, 42, 0, 0, 12, 12, 8, 8, 35, 34, 8, 8, 33, 7, 3,
    3, 15, 15, 3, 3, 15, 15, 2, 2, 9, 14, 2, 2, 9, 14, 0,
    0, 42, 42, 0, 0, 12, 12, 1, 1, 45, 18, 1, 1, 19, 13
    };

    public static <T> int getMaskIndex(T[][] map, int x, int y, Boolf<T> canConnect){
        int index = 0, ax = 0, ay = 0;
        T t = null;
        for(int i = 0; i < tilechkdirs.length; i++){
            ax = tilechkdirs[i][0] + x;
            ay = tilechkdirs[i][1] + y;
            t = null;
            if(ax >= 0 && ay >= 0 && ax < map.length && ay < map[0].length){
                t = map[ax][ay];
            }
            index += canConnect.get(t) ? (1 << i) : 0;
        }
        return index;
    }

    public static <T> int getTilingIndex(T[][] map, int x, int y, Boolf<T> canConnect){
        return tileMap[getMaskIndex(map, x, y, canConnect)];
    }
}

/** 带数量的物品图标 (移植自 unity.v8.ItemImage). */
class ItemImage extends Stack{
    public ItemImage(TextureRegion region, int amount){
        add(new Table(o -> {
            o.left();
            o.add(new Image(region)).size(32f).scaling(Scaling.fit);
        }));

        if(amount != 0){
            add(new Table(t -> {
                t.left().bottom();
                t.add(amount >= 1000 ? UI.formatAmount(amount) : amount + "").style(Styles.outlineLabel);
                t.pack();
            }));
        }
    }

    public ItemImage(ItemStack stack){
        this(stack.item.uiIcon, stack.amount);
    }

    public ItemImage(PayloadStack stack){
        this(stack.item.uiIcon, stack.amount);
    }
}

/** 带数量文本的物品显示 (移植自 unity.v8.ItemDisplay). */
class ItemDisplay extends Table{
    public final Item item;
    public final int amount;

    public ItemDisplay(Item item){
        this(item, 0);
    }

    public ItemDisplay(Item item, int amount, boolean showName){
        add(new ItemImage(new ItemStack(item, amount)));
        if(showName) add(item.localizedName).padLeft(4 + amount > 99 ? 4 : 0);

        this.item = item;
        this.amount = amount;
    }

    public ItemDisplay(Item item, int amount){
        this(item, amount, true);
    }

    public ItemDisplay(Item item, int amount, float timePeriod, boolean showName){
        add(new ItemImage(item.uiIcon, amount));
        add((showName ? item.localizedName + "\n" : "") + "[lightgray]" + Strings.autoFixed(amount / (timePeriod / 60f), 2) + StatUnit.perSecond.localized()).padLeft(2).padRight(5).style(Styles.outlineLabel);

        this.item = item;
        this.amount = amount;
    }
}

/** 机械臂折线 (移植自 unity.util.GraphicUtils.ZipperArm). */
class ZipperArm{
    public float maxlen;
    public int joints;
    public Vec2 start = new Vec2();
    public Vec2 end = new Vec2();
    public Vec2[] jointPositions;
    Vec2 prevnorm = new Vec2();

    public ZipperArm(float sx, float sy, float tx, float ty, float maxlen, int joints){
        this.maxlen = maxlen;
        this.joints = joints;
        start.set(sx, sy);
        end.set(tx, ty);
        jointPositions = new Vec2[joints];
        for(int i = 0; i < joints; i++){
            jointPositions[i] = new Vec2();
        }
    }

    public void update(){
        Tmp.v1.set(end).sub(start);
        float d = Tmp.v1.len();
        Tmp.v1.scl(1f / d);
        float armseg = 0.5f * maxlen / joints;
        float dseg = 0.5f * d / joints;
        float offset = Mathf.sqrt(Math.max(0, armseg * armseg - dseg * dseg));
        float flipnor = prevnorm.dot(Tmp.v1.y, -Tmp.v1.x) > 0 ? 1 : -1;
        prevnorm.set(Tmp.v1.y * flipnor, -Tmp.v1.x * flipnor);
        for(int i = 0; i < joints; i++){
            int flip = i % 2 == 0 ? 1 : -1;
            jointPositions[i].set(
            start.x + Tmp.v1.x * dseg * (2 * i + 1) + prevnorm.x * offset * flip,
            start.y + Tmp.v1.y * dseg * (2 * i + 1) + prevnorm.y * offset * flip
            );
        }
    }

    public void draw(Cons3<Vec2, Vec2, Integer> con){
        int index = 0;
        for(int i = 0; i < joints; i++){
            if(i == 0){
                Tmp.v1.set(start.x, start.y);
                Tmp.v2.set(jointPositions[0].x, jointPositions[0].y);
                con.get(Tmp.v1, Tmp.v2, index++);
            }
            if(i == joints - 1){
                Tmp.v1.set(jointPositions[i].x, jointPositions[i].y);
                Tmp.v2.set(end.x, end.y);
                con.get(Tmp.v1, Tmp.v2, index++);
            }else{
                Tmp.v1.set(jointPositions[i].x, jointPositions[i].y);
                Tmp.v2.set(jointPositions[i + 1].x, jointPositions[i + 1].y);
                con.get(Tmp.v1, Tmp.v2, index++);
            }
        }
    }
}
