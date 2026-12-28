package com.leyutek.nibpmonitor.util;

import org.junit.Test;

import java.util.Calendar;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class DateRangesTest {
    @Test
    public void startAndEndUseLocalCalendarMidnight() {
        Calendar c = Calendar.getInstance();
        c.set(2026, Calendar.DECEMBER, 27, 15, 4, 5);
        c.set(Calendar.MILLISECOND, 321);
        long start = DateRanges.startOfDay(c.getTimeInMillis());
        Calendar normalized = Calendar.getInstance();
        normalized.setTimeInMillis(start);
        assertEquals(0, normalized.get(Calendar.HOUR_OF_DAY));
        assertEquals(0, normalized.get(Calendar.MINUTE));
        assertEquals(0, normalized.get(Calendar.SECOND));
        assertEquals(0, normalized.get(Calendar.MILLISECOND));
        assertEquals("2026-12-27", DateRanges.formatDay(start));
        assertEquals(DateRanges.addDays(start, 1), DateRanges.endExclusive(start));
        assertTrue(DateRanges.endExclusive(start) > start);
    }

    @Test
    public void pickerDateConvertsZeroBasedMonthToLocalMidnight() {
        long start = DateRanges.fromPickerDate(2026, Calendar.DECEMBER, 27);
        assertEquals("2026-12-27", DateRanges.formatDay(start));
        assertEquals(start, DateRanges.startOfDay(start));
    }

    @Test
    public void inclusiveDayCountRangeLabelAndMonthDayCoverMultipleDays() {
        long start = DateRanges.fromPickerDate(2026, Calendar.DECEMBER, 24);
        long end = DateRanges.fromPickerDate(2026, Calendar.DECEMBER, 27);
        assertEquals(4, DateRanges.daysInclusive(start, end));
        assertEquals(1, DateRanges.daysInclusive(start, start));
        assertEquals(0, DateRanges.daysInclusive(end, start));
        assertEquals("12-27", DateRanges.formatMonthDay(end));
        assertEquals("2026-12-24 至 2026-12-27", DateRanges.formatRange(start, end));
        assertEquals("2026-12-24", DateRanges.formatRange(start, start));
        assertEquals(1, DateRanges.axisTickStep(3, 5));
        assertEquals(15, DateRanges.axisTickStep(90, 6));
        assertEquals(45, DateRanges.axisTickStep(90, 2));
        assertEquals(1, DateRanges.axisTickStep(0, 6));
    }
}
