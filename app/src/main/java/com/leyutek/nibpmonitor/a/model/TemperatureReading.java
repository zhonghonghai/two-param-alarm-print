package com.leyutek.nibpmonitor.a.model;

/**
 * 分工 A：一次新的体温读数（标准化数据入口）。
 *
 * <p>字段语义来自 05.TempMonitor / ProParaBoardData：T1、T2 两路体温（℃）及各自导联状态。
 * true 表示导联连接有效，false 表示脱落。该对象只是不可变值对象，不依赖 Android UI。</p>
 */
public final class TemperatureReading {

    /** 预留病人 ID；单病人演示使用统一占位值。 */
    public final long patientId;

    /** 新读数被接受的时间（毫秒时间戳）。 */
    public final long measuredAtMs;

    /** T1 体温，单位 ℃。 */
    public final double t1Celsius;

    /** T2 体温，单位 ℃。 */
    public final double t2Celsius;

    /** T1 导联是否连接有效（true = 有导联，false = 脱落）。 */
    public final boolean t1LeadConnected;

    /** T2 导联是否连接有效。 */
    public final boolean t2LeadConnected;

    public TemperatureReading(long patientId,
                              long measuredAtMs,
                              double t1Celsius,
                              double t2Celsius,
                              boolean t1LeadConnected,
                              boolean t2LeadConnected) {
        this.patientId = patientId;
        this.measuredAtMs = measuredAtMs;
        this.t1Celsius = t1Celsius;
        this.t2Celsius = t2Celsius;
        this.t1LeadConnected = t1LeadConnected;
        this.t2LeadConnected = t2LeadConnected;
    }

    @Override
    public String toString() {
        return "TemperatureReading{"
                + "patientId=" + patientId
                + ", measuredAtMs=" + measuredAtMs
                + ", t1=" + t1Celsius
                + ", t2=" + t2Celsius
                + ", t1Lead=" + t1LeadConnected
                + ", t2Lead=" + t2LeadConnected
                + '}';
    }
}
