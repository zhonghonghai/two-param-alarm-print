package com.leyutek.nibpmonitor.a.model;

/**
 * 分工 A：一次新的体温读数（实时链路标准输入）。
 *
 * <p>patientId 与 B 的 {@code Measurement.patientId} 一致为可空 String（当前单机 UI 留空，
 * 模拟数据为 "SIM-DEMO"）；不再使用 A 自定义的固定 long 1L。T1/T2 两路都会进入实时分级；
 * 落库契约由 {@code ModuleAAlarmRecorder.evaluate(Measurement, AppConfig)} 负责。</p>
 */
public final class TemperatureReading {

    public final String patientId;
    public final long measuredAtMs;
    public final double t1Celsius;
    public final double t2Celsius;
    public final boolean t1LeadConnected;
    public final boolean t2LeadConnected;

    public TemperatureReading(String patientId, long measuredAtMs,
                              double t1Celsius, double t2Celsius,
                              boolean t1LeadConnected, boolean t2LeadConnected) {
        this.patientId = patientId;
        this.measuredAtMs = measuredAtMs;
        this.t1Celsius = t1Celsius;
        this.t2Celsius = t2Celsius;
        this.t1LeadConnected = t1LeadConnected;
        this.t2LeadConnected = t2LeadConnected;
    }

    @Override
    public String toString() {
        return "TemperatureReading{patientId='" + patientId + "', measuredAtMs=" + measuredAtMs
                + ", t1=" + t1Celsius + ", t2=" + t2Celsius
                + ", t1Lead=" + t1LeadConnected + ", t2Lead=" + t2LeadConnected + '}';
    }
}
