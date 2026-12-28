package com.leyutek.nibpmonitor.a.alarm;

/**
 * 分工 A：仅用于实时观察页的应用内弹窗/状态栏通知的瞬时提醒（不是落库契约）。
 *
 * <p>正式落库/报告使用 B 的 {@code AlarmRecord}，由 {@link ModuleAAlarmRecorder} 产生并经
 * {@code MeasurementRecorder → HealthRepository.insertSession} 关联 measurementId 后写入 SQLite。
 * 本类的提醒（尤其连续 N 次后的复测提醒）是运行期 UI 提示，不写 alarm 表。</p>
 */
public final class RealtimeAlert {

    public final AlarmCategory category;
    public final boolean reminder;
    /** 稳定类型码，主要报警沿用 B 的 AlarmRecord.TYPE_*；复测提醒为 "temp1_retest_reminder" 等 UI 码。 */
    public final String alarmType;
    public final int grade;
    public final long eventTimeMs;
    public final String title;
    public final String message;
    public final int consecutiveCount;

    public RealtimeAlert(AlarmCategory category, boolean reminder, String alarmType, int grade,
                         long eventTimeMs, String title, String message, int consecutiveCount) {
        this.category = category;
        this.reminder = reminder;
        this.alarmType = alarmType;
        this.grade = grade;
        this.eventTimeMs = eventTimeMs;
        this.title = title;
        this.message = message;
        this.consecutiveCount = consecutiveCount;
    }

    @Override
    public String toString() {
        return "RealtimeAlert{" + alarmType + ", category=" + category + ", reminder=" + reminder
                + ", t=" + eventTimeMs + ", count=" + consecutiveCount + ", title='" + title
                + "', message='" + message + "'}";
    }
}
