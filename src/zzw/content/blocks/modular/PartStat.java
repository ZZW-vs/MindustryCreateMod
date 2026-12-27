package zzw.content.blocks.modular;

import arc.func.Cons;

/**
 * 零件属性 (PU132 younggamExperimental.PartStat 移植)。
 *
 * <p>一条 {@link PartStatType} 对应的数值/字符串/布尔属性, 可附带一个修改器。</p>
 */
public class PartStat{
    public final PartStatType category;
    final Object value;
    final Cons mod;

    public PartStat(PartStatType category, Object value, Cons mod){
        this.category = category;
        this.value = value;
        this.mod = mod;
    }

    public PartStat(PartStatType category, Object value){
        this(category, value, null);
    }

    public String asString(){
        return (String)value;
    }

    /**
     * 取 float 值。
     *
     * <p>属性值可能是 Integer 也可能是 Float (例如轴转写成 25), 必须先按 {@link Number} 取;
     * 直接 {@code (float)value} 会被编译成对 {@code Float} 的强制转换, 传整数时崩在运行时。</p>
     */
    public float asFloat(){
        return ((Number)value).floatValue();
    }

    public int asInt(){
        return (int)value;
    }

    public boolean asBool(){
        return (boolean)value;
    }
}