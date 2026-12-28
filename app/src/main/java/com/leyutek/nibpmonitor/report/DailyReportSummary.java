package com.leyutek.nibpmonitor.report;

import com.leyutek.nibpmonitor.util.DateRanges;

import java.util.Calendar;

/** One calendar day's record/alarm counts inside a multi-day report period. */
public final class DailyReportSummary {
    private static final String[] WEEKDAYS = {"周日", "周一", "周二", "周三", "周四", "周五", "周六"};

    private final long dayStartMillis;
    private final int recordCount;
    private final int alarmCount;

    public DailyReportSummary(long dayStartMillis, int recordCount, int alarmCount) {
        if (recordCount < 0) throw new IllegalArgumentException("recordCount < 0");
        if (alarmCount < 0) throw new IllegalArgumentException("alarmCount < 0");
        this.dayStartMillis = dayStartMillis;
        this.recordCount = recordCount;
        this.alarmCount = alarmCount;
    }

    public long getDayStartMillis() { return dayStartMillis; }
    public int getRecordCount() { return recordCount; }
    public int getAlarmCount() { return alarmCount; }
    public String getDateLabel() { return DateRanges.formatDay(dayStartMillis); }
    public String getShortDateLabel() { return DateRanges.formatMonthDay(dayStartMillis); }

    public String getWeekdayLabel() {
        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(dayStartMillis);
        return WEEKDAYS[calendar.get(Calendar.DAY_OF_WEEK) - 1];
    }

    /** Group heading used by the multi-day PDF detail table and reports. */
    public String getGroupLabel() {
        return getDateLabel() + "  " + getWeekdayLabel()
                + "  ·  当日 " + recordCount + " 条  ·  报警 " + alarmCount + " 次";
    }
}
