package com.leyutek.nibpmonitor.util;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/**
 * Local-time calendar helpers. The project supports API 24, so date handling
 * deliberately uses Calendar/SimpleDateFormat rather than java.time.
 */
public final class DateRanges {
    private DateRanges() {
    }

    /** Returns local midnight for the day containing {@code millis}. */
    public static long startOfDay(long millis) {
        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(millis);
        calendar.set(Calendar.HOUR_OF_DAY, 0);
        calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);
        return calendar.getTimeInMillis();
    }

    /** Returns the exclusive upper bound of the local day containing {@code millis}. */
    public static long endExclusive(long millis) {
        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(startOfDay(millis));
        calendar.add(Calendar.DATE, 1);
        return calendar.getTimeInMillis();
    }

    /** Adds a number of local calendar days, keeping the local midnight boundary. */
    public static long addDays(long dayMillis, int days) {
        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(startOfDay(dayMillis));
        calendar.add(Calendar.DATE, days);
        return calendar.getTimeInMillis();
    }

    /** Converts a DatePicker selection (month is zero-based) into local midnight. */
    public static long fromPickerDate(int year, int monthZeroBased, int dayOfMonth) {
        Calendar calendar = Calendar.getInstance();
        calendar.clear();
        calendar.set(year, monthZeroBased, dayOfMonth);
        return startOfDay(calendar.getTimeInMillis());
    }

    /** Number of local calendar days in the inclusive [startDay, endDay] range. */
    public static int daysInclusive(long startDayMillis, long endDayMillis) {
        long start = startOfDay(startDayMillis);
        long end = startOfDay(endDayMillis);
        if (end < start) return 0;
        int days = 0;
        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(start);
        while (calendar.getTimeInMillis() <= end) {
            days++;
            calendar.add(Calendar.DATE, 1);
        }
        return days;
    }

    public static String formatDay(long millis) {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(millis));
    }

    public static String formatDateTime(long millis) {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date(millis));
    }

    public static String formatTime(long millis) {
        return new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date(millis));
    }

    /** Compact "MM-dd" label used by multi-day chart axes and report summaries. */
    public static String formatMonthDay(long millis) {
        return new SimpleDateFormat("MM-dd", Locale.US).format(new Date(millis));
    }

    /** "yyyy-MM-dd" for one day, "yyyy-MM-dd 至 yyyy-MM-dd" for an inclusive range. */
    public static String formatRange(long startDayMillis, long endDayMillis) {
        String start = formatDay(startDayMillis);
        String end = formatDay(endDayMillis);
        return start.equals(end) ? start : start + " 至 " + end;
    }

    /** Thins day-axis labels to at most roughly {@code maxLabels} positions. */
    public static int axisTickStep(int dayCount, int maxLabels) {
        if (dayCount <= 1 || maxLabels <= 0) return 1;
        return Math.max(1, (int) Math.ceil(dayCount / (double) maxLabels));
    }
}
