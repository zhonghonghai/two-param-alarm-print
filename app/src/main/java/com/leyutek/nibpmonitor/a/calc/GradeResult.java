package com.leyutek.nibpmonitor.a.calc;

/**
 * 分工 A：自动分级判读结果——等级语义 + 稳定结果编码 + 可直接展示的中文结论。
 */
public final class GradeResult {

    public final GradeLevel level;
    /** 稳定的机器可读编码，如 BP_GRADE_2、TEMP_HIGH。 */
    public final String code;
    /** 直接展示的结论，如“高血压2级”“体温正常”。 */
    public final String label;

    public GradeResult(GradeLevel level, String code, String label) {
        this.level = level;
        this.code = code;
        this.label = label;
    }

    @Override
    public String toString() {
        return "GradeResult{" + code + ", level=" + level + ", label='" + label + "'}";
    }
}
