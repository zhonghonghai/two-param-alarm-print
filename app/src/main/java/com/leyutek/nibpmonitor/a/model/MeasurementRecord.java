package com.leyutek.nibpmonitor.a.model;

/**
 * 分工 A：基础周期统计使用的一条测量记录（只读视图）。
 *
 * <p>实时链路通常一次只有体温或一次只有血压；B 的测量表/历史数据适配层可以把一条数据库记录
 * 映射成本对象。引用类型为 null 表示该项缺失或无效，统计时按指标分别跳过，不会用 0 冒充。</p>
 */
public final class MeasurementRecord {

    public final long patientId;
    public final long measuredAtMs;

    /** 体温（℃）；缺失时为 null。周期统计以 T1 主口径为主。 */
    public final Double temperatureCelsius;

    /** 收缩压 SYS；没有有效血压结果时为 null。 */
    public final Integer systolicMmHg;

    /** 舒张压 DIA；没有有效血压结果时为 null。 */
    public final Integer diastolicMmHg;

    /** 平均动脉压 MAP（显示/入库时选定的值）；为 null 或 <=0 时统计回退到公式估算。 */
    public final Integer meanArterialPressureMmHg;

    public MeasurementRecord(long patientId,
                             long measuredAtMs,
                             Double temperatureCelsius,
                             Integer systolicMmHg,
                             Integer diastolicMmHg,
                             Integer meanArterialPressureMmHg) {
        this.patientId = patientId;
        this.measuredAtMs = measuredAtMs;
        this.temperatureCelsius = temperatureCelsius;
        this.systolicMmHg = systolicMmHg;
        this.diastolicMmHg = diastolicMmHg;
        this.meanArterialPressureMmHg = meanArterialPressureMmHg;
    }

    /** 仅含一项体温的记录（T1 主口径）。 */
    public static MeasurementRecord ofTemperature(long patientId, long measuredAtMs, double temperatureCelsius) {
        return new MeasurementRecord(patientId, measuredAtMs, temperatureCelsius, null, null, null);
    }

    /** 仅含一次血压结果的记录；mapMmHg 传显示/入库选定的 MAP。 */
    public static MeasurementRecord ofBloodPressure(long patientId, long measuredAtMs,
                                                    int systolicMmHg, int diastolicMmHg, int mapMmHg) {
        return new MeasurementRecord(patientId, measuredAtMs, null,
                systolicMmHg, diastolicMmHg, mapMmHg);
    }
}
