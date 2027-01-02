package zzw.content.ui;

import arc.scene.ui.layout.Table;
import mindustry.gen.Unit;
import mindustry.type.UnitType;

/** 带主题信息面板的普通单位类型 (UV 系列使用)。 */
public class PanelUnitType extends UnitType{
    @Override
    public void setStats(){
        super.setStats();
        PowerPanel.unitStats(this);
    }

    public PanelUnitType(String name){
        super(name);
    }

    @Override
    public void display(Unit unit, Table table){
        super.display(unit, table);
        PowerPanel.display(unit, table);
    }
}
