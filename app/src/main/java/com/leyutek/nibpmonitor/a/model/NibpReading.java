package com.leyutek.nibpmonitor.a.model;

/**
 * 分工 A：一次无创血压（NIBP）测量结束后的成套结果。
 *
 * <p>字段语义来自 06.NIBPMonitor / ProParaBoardData：SYS（收缩压/高压）、DIA（舒张压/低压）、
 * MAP（平均动脉压）单位 mmHg。示例的 mNIBPMapPres 是设备结果包直接给出的值；
 * 设备没有给出有效 MAP 时 deviceMapMmHg 传 0，由辅助计算回退到公式估算。</p>
 *
 * <p>只有测量结束标志有效并形成完整结果时才构造 complete=true 的对象；
 * 未结束的中间缓存值不参与分级或报警。</p>
 */
public final class NibpReading {

    public final long patientId;

    /** 测量结束、成套结果形成的时间（毫秒时间戳）。 */
    public final long measuredAtMs;

    /** 收缩压 SYS（高压），mmHg。 */
    public final int systolicMmHg;

    /** 舒张压 DIA（低压），mmHg。 */
    public final int diastolicMmHg;

    /** 设备结果包直接给出的 MAP，mmHg；无有效设备值时传 0。 */
    public final int deviceMapMmHg;

    /** 是否为完整测量结果。 */
    public final boolean complete;

    public NibpReading(long patientId,
                       long measuredAtMs,
                       int systolicMmHg,
                       int diastolicMmHg,
                       int deviceMapMmHg,
                       boolean complete) {
        this.patientId = patientId;
        this.measuredAtMs = measuredAtMs;
        this.systolicMmHg = systolicMmHg;
        this.diastolicMmHg = diastolicMmHg;
        this.deviceMapMmHg = deviceMapMmHg;
        this.complete = complete;
    }

    @Override
    public String toString() {
        return "NibpReading{"
                + "patientId=" + patientId
                + ", measuredAtMs=" + measuredAtMs
                + ", sys=" + systolicMmHg
                + ", dia=" + diastolicMmHg
                + ", deviceMap=" + deviceMapMmHg
                + ", complete=" + complete
                + '}';
    }
}
