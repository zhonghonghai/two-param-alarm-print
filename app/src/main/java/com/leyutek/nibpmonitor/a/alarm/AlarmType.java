package com.leyutek.nibpmonitor.a.alarm;

/**
 * 分工 A：报警事件类型，同时可作为 B 的报警记录表 type 字段。
 * 只包含 AppConfig 阈值能够产生的类型：体温偏低/偏高，血压达到 1/2 级（HIGH）或 3 级（CRITICAL）。
 */
public enum AlarmType {
    TEMPERATURE_LOW(AlarmCategory.TEMPERATURE, false),
    TEMPERATURE_HIGH(AlarmCategory.TEMPERATURE, false),
    BLOOD_PRESSURE_HIGH(AlarmCategory.BLOOD_PRESSURE, false),
    BLOOD_PRESSURE_CRITICAL(AlarmCategory.BLOOD_PRESSURE, false),
    TEMPERATURE_RETEST_REMINDER(AlarmCategory.TEMPERATURE, true),
    BLOOD_PRESSURE_RETEST_REMINDER(AlarmCategory.BLOOD_PRESSURE, true);

    public final AlarmCategory category;
    public final boolean reminder;

    AlarmType(AlarmCategory category, boolean reminder) {
        this.category = category;
        this.reminder = reminder;
    }
}
