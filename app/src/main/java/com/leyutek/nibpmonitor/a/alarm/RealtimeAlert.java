package com.leyutek.nibpmonitor.a.alarm;

/**
 * 分工 A：仅用于实时观察页的应用内弹窗/状态栏通知的瞬时报警（不是落库契约）。
 *
 * <p>正式落库/报告使用 B 的 {@code AlarmRecord}，由 {@link ModuleAAlarmRecorder} 产生并经
 * {@code MeasurementRecorder → HealthRepository.insertSession} 关联 measurementId 后写入 SQLite。
 * 本类表示某个类别的异常周期首次异常触发的一次实时提示，不写入 alarm 表，也不包含连续计数或复测计时。</p>
 */
public final class RealtimeAlert {

    public final AlarmCategory category;
    /** 稳定类型码，沿用 B 的 AlarmRecord.TYPE_*。 */
    public final String alarmType;
    public final int grade;
    public final long eventTimeMs;
    public final String title;
    public final String message;

    public RealtimeAlert(AlarmCategory category, String alarmType, int grade,
                         long eventTimeMs, String title, String message) {
        this.category = category;
        this.alarmType = alarmType;
        this.grade = grade;
        this.eventTimeMs = eventTimeMs;
        this.title = title;
        this.message = message;
    }

    @Override
    public String toString() {
        return "RealtimeAlert{" + alarmType + ", category=" + category
                + ", t=" + eventTimeMs + ", title='" + title
                + "', message='" + message + "'}";
    }
}
