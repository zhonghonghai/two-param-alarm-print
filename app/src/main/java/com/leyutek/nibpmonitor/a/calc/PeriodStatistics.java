package com.leyutek.nibpmonitor.a.calc;

/**
 * 分工 A：指定时间段的“基础周期统计”结果。
 *
 * <p>只提供基础统计（均值、极值、超阈值次数）；不含复杂异常持续时长、
 * 多病人分组/多维交叉批量统计等已裁剪高级能力。</p>
 */
public final class PeriodStatistics {

    /** 落在统计时间窗内的记录总数（含无效/缺失项记录）。 */
    public final int recordCount;

    public final BasicStats temperature;          // 体温（T1 主口径）
    public final BasicStats systolic;             // 收缩压 SYS
    public final BasicStats diastolic;            // 舒张压 DIA
    public final BasicStats meanArterialPressure; // MAP（选定的显示值；缺失则用估算值）
    public final BasicStats pulsePressure;        // 脉压 PP（衍生）

    /** 体温低于低限或高于高限的有效记录次数（按记录计数）。 */
    public final int temperatureOverThresholdCount;

    /** SYS 达到 AppConfig 高血压1级起算值的有效记录次数。 */
    public final int systolicOverThresholdCount;

    /** DIA 达到 AppConfig 高血压1级起算值的有效记录次数。 */
    public final int diastolicOverThresholdCount;

    /** 体温或血压任一级别为异常（与报警同口径）的测量记录次数；同一条记录只计一次。 */
    public final int abnormalMeasurementCount;

    public PeriodStatistics(int recordCount,
                            BasicStats temperature,
                            BasicStats systolic,
                            BasicStats diastolic,
                            BasicStats meanArterialPressure,
                            BasicStats pulsePressure,
                            int temperatureOverThresholdCount,
                            int systolicOverThresholdCount,
                            int diastolicOverThresholdCount,
                            int abnormalMeasurementCount) {
        this.recordCount = recordCount;
        this.temperature = temperature;
        this.systolic = systolic;
        this.diastolic = diastolic;
        this.meanArterialPressure = meanArterialPressure;
        this.pulsePressure = pulsePressure;
        this.temperatureOverThresholdCount = temperatureOverThresholdCount;
        this.systolicOverThresholdCount = systolicOverThresholdCount;
        this.diastolicOverThresholdCount = diastolicOverThresholdCount;
        this.abnormalMeasurementCount = abnormalMeasurementCount;
    }
}
