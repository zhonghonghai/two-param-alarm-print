package com.leyutek.nibpmonitor.a.model;

/**
 * 分工 A：一次 NIBP 测量结束后的完整结果（实时链路标准输入）。
 *
 * <p>字段与 r5 B 的 {@code Measurement} 对齐：String patientId（可空）、measuredAtMs、
 * SYS/DIA/设备 MAP、脉率 pulseRateBpm。pr 不再被忽略——C 的 AppConfig 已有脉搏上下限，
 * B 的 AlarmRecord 也有 pulse_high/pulse_low，实时判读与落库统计都必须使用同一份数据。</p>
 */
public final class NibpReading {

    public final String patientId;
    public final long measuredAtMs;
    public final int systolicMmHg;
    public final int diastolicMmHg;
    /** 设备结果包直接给出的 MAP；0 表示缺失，实时显示回退公式估算。 */
    public final int deviceMapMmHg;
    /** 脉率，次/分；<=0 表示无效。 */
    public final int pulseRateBpm;
    public final boolean complete;

    public NibpReading(String patientId, long measuredAtMs,
                       int systolicMmHg, int diastolicMmHg, int deviceMapMmHg,
                       int pulseRateBpm, boolean complete) {
        this.patientId = patientId;
        this.measuredAtMs = measuredAtMs;
        this.systolicMmHg = systolicMmHg;
        this.diastolicMmHg = diastolicMmHg;
        this.deviceMapMmHg = deviceMapMmHg;
        this.pulseRateBpm = pulseRateBpm;
        this.complete = complete;
    }

    @Override
    public String toString() {
        return "NibpReading{patientId='" + patientId + "', measuredAtMs=" + measuredAtMs
                + ", sys=" + systolicMmHg + ", dia=" + diastolicMmHg + ", deviceMap=" + deviceMapMmHg
                + ", pulse=" + pulseRateBpm + ", complete=" + complete + '}';
    }
}
