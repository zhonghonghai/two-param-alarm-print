package com.leyutek.nibpmonitor.a.calc;

/**
 * 实时观察 / 报警共用的等级语义，不绑定具体颜色或控件。
 *
 * <p>NORMAL=正常；LOW=偏低；HIGH=偏高；CRITICAL=危重（当前由血压 3 级规则产生）。
 * 等级集合完全由 C 的 AppConfig 阈值可推导出的范围决定，A 不复制或自造额外阈值。</p>
 */
public enum GradeLevel {
    NORMAL,
    LOW,
    HIGH,
    CRITICAL;

    /** 是否属于需要进入报警规则的异常等级。 */
    public boolean isAlarmLevel() {
        return this == LOW || this == HIGH || this == CRITICAL;
    }
}
