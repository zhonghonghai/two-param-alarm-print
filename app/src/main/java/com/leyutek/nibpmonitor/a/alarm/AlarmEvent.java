package com.leyutek.nibpmonitor.a.alarm;

/**
 * 分工 A：报警规则引擎产生的一条报警 / 复测提醒事件。
 *
 * <p>这是 A 交给界面通知与 B 的报警记录保存接口的最小数据对象：
 * 时间、类型、触发原因、实测值与阈值依据都在 eventTimeMs / type / title / message 中；
 * patientId 为预留字段，本期使用统一的单病人占位值。</p>
 */
public final class AlarmEvent {

    /** 预留病人 ID。 */
    public final long patientId;

    /** 事件发生时间（主报警触发时刻 / 复测提醒到期时刻）。 */
    public final long eventTimeMs;

    public final AlarmType type;

    /** 通知标题，如“体温报警 · 偏高”“复测提醒 · 体温”。 */
    public final String title;

    /** 触发原因与摘要（含实测值、阈值依据、连续次数），可直接入库为触发原因。 */
    public final String message;

    /** 触发/提醒时的连续异常次数。 */
    public final int consecutiveCount;

    public AlarmEvent(long patientId,
                      long eventTimeMs,
                      AlarmType type,
                      String title,
                      String message,
                      int consecutiveCount) {
        this.patientId = patientId;
        this.eventTimeMs = eventTimeMs;
        this.type = type;
        this.title = title;
        this.message = message;
        this.consecutiveCount = consecutiveCount;
    }

    public boolean isReminder() {
        return type.reminder;
    }

    @Override
    public String toString() {
        return "AlarmEvent{" + type + ", t=" + eventTimeMs + ", patientId=" + patientId
                + ", count=" + consecutiveCount + ", title='" + title + "', message='" + message + "'}";
    }
}
