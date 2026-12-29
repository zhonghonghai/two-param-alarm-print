package com.leyutek.nibpmonitor.a.alarm;

/**
 * 分工 A 实时报警的监测类别（T1、T2、整体血压、脉率各自独立判定并各自维护异常周期）。
 * 持久化报警行不按此分类，而按 B 的 AlarmRecord 稳定类型分通道/分级。
 */
public enum AlarmCategory {
    TEMPERATURE_T1("T1 体温"),
    TEMPERATURE_T2("T2 体温"),
    BLOOD_PRESSURE("血压"),
    PULSE("脉搏");

    public final String displayName;

    AlarmCategory(String displayName) {
        this.displayName = displayName;
    }
}
