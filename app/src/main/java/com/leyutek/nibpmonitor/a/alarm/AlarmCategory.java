package com.leyutek.nibpmonitor.a.alarm;

/**
 * 分工 A：报警监测类别。连续异常计数与复测提醒均按类别独立维护。
 */
public enum AlarmCategory {
    TEMPERATURE("体温"),
    BLOOD_PRESSURE("血压");

    public final String displayName;

    AlarmCategory(String displayName) {
        this.displayName = displayName;
    }
}
