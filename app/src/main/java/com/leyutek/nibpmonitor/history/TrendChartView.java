package com.leyutek.nibpmonitor.history;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import com.leyutek.nibpmonitor.data.Measurement;
import com.leyutek.nibpmonitor.util.DateRanges;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Custom-drawn daily trend: two temperature curves share a °C lane, SYS/DIA
 * share a mmHg lane, and pulse has its own bpm lane. All three lanes share the
 * measurement time axis. No chart library or AndroidX is involved.
 */
public class TrendChartView extends View {
    private static final int COLOR_T1 = Color.rgb(166, 27, 27);
    private static final int COLOR_T2 = Color.rgb(30, 107, 77);
    private static final int COLOR_SYS = Color.rgb(166, 27, 27);
    private static final int COLOR_DIA = Color.rgb(10, 110, 146);
    private static final int COLOR_PULSE = Color.rgb(106, 61, 154);
    private static final int COLOR_TEXT = Color.rgb(27, 43, 54);
    private static final int COLOR_SECONDARY = Color.rgb(90, 108, 121);
    private static final int COLOR_LANE = Color.rgb(248, 251, 252);
    private static final int COLOR_BORDER = Color.rgb(216, 226, 233);
    private static final int COLOR_GRID = Color.rgb(221, 231, 237);

    private final float density;
    private final float scaledDensity;
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<Measurement> measurements = new ArrayList<Measurement>();
    private final List<DayAggregate> rangeAggregates = new ArrayList<DayAggregate>();
    private boolean rangeMode;
    private long rangeStartDay;
    private long rangeEndDay;

    private static final int SERIES_T1 = 0;
    private static final int SERIES_T2 = 1;
    private static final int SERIES_SYS = 2;
    private static final int SERIES_DIA = 3;
    private static final int SERIES_PULSE = 4;

    public TrendChartView(Context context) {
        this(context, null);
    }

    public TrendChartView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public TrendChartView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        density = getResources().getDisplayMetrics().density;
        scaledDensity = getResources().getDisplayMetrics().scaledDensity;
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
        textPaint.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL));
    }

    /** Stores a sorted copy; oldest measurement is drawn at the left edge. */
    public void setMeasurements(List<Measurement> source) {
        rangeMode = false;
        rangeAggregates.clear();
        rangeStartDay = 0L;
        rangeEndDay = 0L;
        measurements.clear();
        if (source != null) measurements.addAll(source);
        Collections.sort(measurements, new Comparator<Measurement>() {
            @Override
            public int compare(Measurement left, Measurement right) {
                int byTime = Long.compare(left.getMeasuredAt(), right.getMeasuredAt());
                if (byTime != 0) return byTime;
                return Long.compare(left.getId(), right.getId());
            }
        });
        invalidate();
    }

    /**
     * Range mode: each day contributes one mean point plus a thin min/max
     * whisker per series. All days between startDay and endDay (inclusive)
     * share the x axis, even when a day has no measurements.
     */
    public void setRangeMeasurements(List<Measurement> source, long startDayMillis,
                                     long endDayMillis) {
        measurements.clear();
        rangeAggregates.clear();
        rangeMode = true;
        rangeStartDay = DateRanges.startOfDay(startDayMillis);
        rangeEndDay = DateRanges.startOfDay(endDayMillis);
        if (rangeEndDay < rangeStartDay) {
            long swap = rangeStartDay;
            rangeStartDay = rangeEndDay;
            rangeEndDay = swap;
        }
        long endExclusive = DateRanges.endExclusive(rangeEndDay);
        Map<Long, DayAggregate> byDay = new HashMap<Long, DayAggregate>();
        if (source != null) {
            for (Measurement m : source) {
                long at = m.getMeasuredAt();
                if (at < rangeStartDay || at >= endExclusive) continue;
                long day = DateRanges.startOfDay(at);
                DayAggregate aggregate = byDay.get(day);
                if (aggregate == null) {
                    aggregate = new DayAggregate(day);
                    byDay.put(day, aggregate);
                }
                if (m.isTemp1Lead() && isTempValue(m.getTemp1())) {
                    aggregate.addT1(m.getTemp1());
                }
                if (m.isTemp2Lead() && isTempValue(m.getTemp2())) {
                    aggregate.addT2(m.getTemp2());
                }
                if (m.hasNibp() && m.getSys() > 0 && m.getDia() > 0) {
                    aggregate.addBloodPressure(m.getSys(), m.getDia());
                }
                if (m.hasNibp() && m.getPulseRate() > 0) {
                    aggregate.addPulse(m.getPulseRate());
                }
            }
        }
        for (DayAggregate aggregate : byDay.values()) {
            if (aggregate.hasAny()) rangeAggregates.add(aggregate);
        }
        Collections.sort(rangeAggregates, new Comparator<DayAggregate>() {
            @Override
            public int compare(DayAggregate left, DayAggregate right) {
                return Long.compare(left.dayStartMillis, right.dayStartMillis);
            }
        });
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) return;
        if ((rangeMode && rangeAggregates.isEmpty()) || (!rangeMode && measurements.isEmpty())) {
            drawEmpty(canvas, width, height, "暂无趋势数据");
            return;
        }

        float top = dp(8f);
        float bottom = dp(24f);
        float gap = dp(7f);
        float available = height - top - bottom - 2f * gap;
        if (available < dp(120f)) {
            drawEmpty(canvas, width, height, "图表区域过小");
            return;
        }
        float tempHeight = available * 0.34f;
        float bpHeight = available * 0.34f;
        float pulseHeight = available - tempHeight - bpHeight;
        float laneLeft = dp(4f);
        float laneRight = width - dp(4f);

        RectF tempLane = new RectF(laneLeft, top, laneRight, top + tempHeight);
        RectF bpLane = new RectF(laneLeft, tempLane.bottom + gap, laneRight,
                tempLane.bottom + gap + bpHeight);
        RectF pulseLane = new RectF(laneLeft, bpLane.bottom + gap, laneRight,
                bpLane.bottom + gap + pulseHeight);

        long xMin;
        long xMax;
        if (rangeMode) {
            xMin = rangeStartDay;
            xMax = DateRanges.endExclusive(rangeEndDay);
        } else {
            xMin = measurements.get(0).getMeasuredAt();
            xMax = measurements.get(measurements.size() - 1).getMeasuredAt();
        }

        drawTemperatureLane(canvas, tempLane, xMin, xMax);
        drawBloodPressureLane(canvas, bpLane, xMin, xMax);
        drawPulseLane(canvas, pulseLane, xMin, xMax);

        float xAxisBaseline = height - dp(6f);
        float plotLeft = laneLeft + dp(43f);
        float plotRight = laneRight - dp(10f);
        textPaint.setTextSize(sp(10f));
        textPaint.setColor(COLOR_SECONDARY);
        if (rangeMode) {
            drawRangeXAxis(canvas, plotLeft, plotRight, xAxisBaseline);
        } else {
            textPaint.setTextAlign(Paint.Align.LEFT);
            canvas.drawText(DateRanges.formatTime(xMin), plotLeft, xAxisBaseline, textPaint);
            if (xMin != xMax) {
                textPaint.setTextAlign(Paint.Align.RIGHT);
                canvas.drawText(DateRanges.formatTime(xMax), plotRight, xAxisBaseline, textPaint);
                textPaint.setTextAlign(Paint.Align.CENTER);
                canvas.drawText(DateRanges.formatTime(xMin + (xMax - xMin) / 2L),
                        (plotLeft + plotRight) / 2f, xAxisBaseline, textPaint);
            }
        }
    }

    private void drawTemperatureLane(Canvas canvas, RectF lane, long xMin, long xMax) {
        if (rangeMode) {
            drawRangeTemperatureLane(canvas, lane, xMin, xMax);
            return;
        }
        float min = Float.MAX_VALUE;
        float max = -Float.MAX_VALUE;
        for (Measurement m : measurements) {
            if (m.isTemp1Lead() && isTempValue(m.getTemp1())) {
                min = Math.min(min, m.getTemp1());
                max = Math.max(max, m.getTemp1());
            }
            if (m.isTemp2Lead() && isTempValue(m.getTemp2())) {
                min = Math.min(min, m.getTemp2());
                max = Math.max(max, m.getTemp2());
            }
        }
        RectF plot = prepareLane(canvas, lane, "体温  °C");
        if (plot == null) return;
        float right = drawLegend(canvas, lane.right - dp(10f), lane.top + dp(15f), "T2", COLOR_T2);
        drawLegend(canvas, right, lane.top + dp(15f), "T1", COLOR_T1);
        if (min == Float.MAX_VALUE) {
            drawNoLaneData(canvas, plot, "无有效体温数据");
            return;
        }
        float pad = Math.max(0.3f, (max - min) * 0.15f);
        float low = min - pad;
        float high = max + pad;
        drawYLabels(canvas, plot, formatTemperature(high), formatTemperature(low));
        drawTemperatureSeries(canvas, plot, xMin, xMax, low, high, 1, COLOR_T1);
        drawTemperatureSeries(canvas, plot, xMin, xMax, low, high, 2, COLOR_T2);
    }

    private void drawBloodPressureLane(Canvas canvas, RectF lane, long xMin, long xMax) {
        if (rangeMode) {
            drawRangeBloodPressureLane(canvas, lane, xMin, xMax);
            return;
        }
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        for (Measurement m : measurements) {
            if (!m.hasNibp() || m.getSys() <= 0 || m.getDia() <= 0) continue;
            min = Math.min(min, Math.min(m.getSys(), m.getDia()));
            max = Math.max(max, Math.max(m.getSys(), m.getDia()));
        }
        RectF plot = prepareLane(canvas, lane, "血压  mmHg");
        if (plot == null) return;
        float right = drawLegend(canvas, lane.right - dp(10f), lane.top + dp(15f), "舒张压", COLOR_DIA);
        drawLegend(canvas, right, lane.top + dp(15f), "收缩压", COLOR_SYS);
        if (min == Integer.MAX_VALUE) {
            drawNoLaneData(canvas, plot, "无有效血压数据");
            return;
        }
        float pad = Math.max(8f, (max - min) * 0.15f);
        float low = min - pad;
        float high = max + pad;
        drawYLabels(canvas, plot, String.format(Locale.US, "%.0f", high),
                String.format(Locale.US, "%.0f", low));
        drawBloodPressureSeries(canvas, plot, xMin, xMax, low, high, true, COLOR_SYS);
        drawBloodPressureSeries(canvas, plot, xMin, xMax, low, high, false, COLOR_DIA);
    }

    private void drawPulseLane(Canvas canvas, RectF lane, long xMin, long xMax) {
        if (rangeMode) {
            drawRangePulseLane(canvas, lane, xMin, xMax);
            return;
        }
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        for (Measurement m : measurements) {
            if (!m.hasNibp() || m.getPulseRate() <= 0) continue;
            min = Math.min(min, m.getPulseRate());
            max = Math.max(max, m.getPulseRate());
        }
        RectF plot = prepareLane(canvas, lane, "脉率  次/分");
        if (plot == null) return;
        drawLegend(canvas, lane.right - dp(10f), lane.top + dp(15f), "脉率", COLOR_PULSE);
        if (min == Integer.MAX_VALUE) {
            drawNoLaneData(canvas, plot, "无有效脉率数据");
            return;
        }
        float pad = Math.max(6f, (max - min) * 0.2f);
        float low = Math.max(0f, min - pad);
        float high = max + pad;
        drawYLabels(canvas, plot, String.format(Locale.US, "%.0f", high),
                String.format(Locale.US, "%.0f", low));
        drawPulseSeries(canvas, plot, xMin, xMax, low, high);
    }

    private void drawRangeTemperatureLane(Canvas canvas, RectF lane, long xMin, long xMax) {
        float min = Float.MAX_VALUE;
        float max = -Float.MAX_VALUE;
        for (DayAggregate a : rangeAggregates) {
            if (a.hasT1()) {
                min = Math.min(min, Math.min(a.minT1(), a.meanT1()));
                max = Math.max(max, Math.max(a.maxT1(), a.meanT1()));
            }
            if (a.hasT2()) {
                min = Math.min(min, Math.min(a.minT2(), a.meanT2()));
                max = Math.max(max, Math.max(a.maxT2(), a.meanT2()));
            }
        }
        RectF plot = prepareLane(canvas, lane, "体温  °C");
        if (plot == null) return;
        float right = drawLegend(canvas, lane.right - dp(10f), lane.top + dp(15f), "T2", COLOR_T2);
        drawLegend(canvas, right, lane.top + dp(15f), "T1", COLOR_T1);
        if (min == Float.MAX_VALUE) {
            drawNoLaneData(canvas, plot, "无有效体温数据");
            return;
        }
        float pad = Math.max(0.3f, (max - min) * 0.15f);
        float low = min - pad;
        float high = max + pad;
        drawYLabels(canvas, plot, formatTemperature(high), formatTemperature(low));
        drawAggregatedSeries(canvas, plot, xMin, xMax, low, high, SERIES_T1, COLOR_T1);
        drawAggregatedSeries(canvas, plot, xMin, xMax, low, high, SERIES_T2, COLOR_T2);
    }

    private void drawRangeBloodPressureLane(Canvas canvas, RectF lane, long xMin, long xMax) {
        float min = Float.MAX_VALUE;
        float max = -Float.MAX_VALUE;
        for (DayAggregate a : rangeAggregates) {
            if (!a.hasBloodPressure()) continue;
            min = Math.min(min, Math.min(a.minSys(), Math.min(a.meanSys(), Math.min(a.minDia(), a.meanDia()))));
            max = Math.max(max, Math.max(a.maxSys(), Math.max(a.meanSys(), Math.max(a.maxDia(), a.meanDia()))));
        }
        RectF plot = prepareLane(canvas, lane, "血压  mmHg");
        if (plot == null) return;
        float right = drawLegend(canvas, lane.right - dp(10f), lane.top + dp(15f), "舒张压", COLOR_DIA);
        drawLegend(canvas, right, lane.top + dp(15f), "收缩压", COLOR_SYS);
        if (min == Float.MAX_VALUE) {
            drawNoLaneData(canvas, plot, "无有效血压数据");
            return;
        }
        float pad = Math.max(8f, (max - min) * 0.15f);
        float low = min - pad;
        float high = max + pad;
        drawYLabels(canvas, plot, String.format(Locale.US, "%.0f", high),
                String.format(Locale.US, "%.0f", low));
        drawAggregatedSeries(canvas, plot, xMin, xMax, low, high, SERIES_SYS, COLOR_SYS);
        drawAggregatedSeries(canvas, plot, xMin, xMax, low, high, SERIES_DIA, COLOR_DIA);
    }

    private void drawRangePulseLane(Canvas canvas, RectF lane, long xMin, long xMax) {
        float min = Float.MAX_VALUE;
        float max = -Float.MAX_VALUE;
        for (DayAggregate a : rangeAggregates) {
            if (!a.hasPulse()) continue;
            min = Math.min(min, Math.min(a.minPulse(), a.meanPulse()));
            max = Math.max(max, Math.max(a.maxPulse(), a.meanPulse()));
        }
        RectF plot = prepareLane(canvas, lane, "脉率  次/分");
        if (plot == null) return;
        drawLegend(canvas, lane.right - dp(10f), lane.top + dp(15f), "脉率", COLOR_PULSE);
        if (min == Float.MAX_VALUE) {
            drawNoLaneData(canvas, plot, "无有效脉率数据");
            return;
        }
        float pad = Math.max(6f, (max - min) * 0.2f);
        float low = Math.max(0f, min - pad);
        float high = max + pad;
        drawYLabels(canvas, plot, String.format(Locale.US, "%.0f", high),
                String.format(Locale.US, "%.0f", low));
        drawAggregatedSeries(canvas, plot, xMin, xMax, low, high, SERIES_PULSE, COLOR_PULSE);
    }

    /**
     * Mean line across daily aggregates plus a thin per-day min/max whisker.
     * All measurements of a day are folded into that day's aggregate.
     */
    private void drawAggregatedSeries(Canvas canvas, RectF plot, long xMin, long xMax,
                                      float low, float high, int series, int color) {
        Path path = new Path();
        int points = 0;
        float lastX = 0f;
        float lastY = 0f;
        long previousSeriesDay = Long.MIN_VALUE;
        for (DayAggregate a : rangeAggregates) {
            if (!hasSeries(a, series)) continue;
            float x = xFor(a.sampleTimeMillis, xMin, xMax, plot);
            float meanY = yFor(meanSeries(a, series), low, high, plot);
            float maxY = yFor(maxSeries(a, series), low, high, plot);
            float minY = yFor(minSeries(a, series), low, high, plot);
            if (Math.abs(maxY - minY) > dp(1f)) {
                strokePaint.setStrokeWidth(dp(1.1f));
                strokePaint.setColor(color);
                strokePaint.setAlpha(78);
                canvas.drawLine(x, maxY, x, minY, strokePaint);
                strokePaint.setAlpha(255);
            }
            // Do not connect across a missing day: a gap should stay visible
            // instead of implying an interpolated value.
            boolean consecutive = previousSeriesDay != Long.MIN_VALUE
                    && DateRanges.addDays(previousSeriesDay, 1) == a.dayStartMillis;
            if (!consecutive) path.moveTo(x, meanY); else path.lineTo(x, meanY);
            lastX = x;
            lastY = meanY;
            previousSeriesDay = a.dayStartMillis;
            points++;
        }
        if (points == 0) return;
        strokePaint.setStrokeWidth(dp(2f));
        strokePaint.setColor(color);
        if (points == 1) {
            fillPaint.setStyle(Paint.Style.FILL);
            fillPaint.setColor(color);
            canvas.drawCircle(lastX, lastY, dp(3.5f), fillPaint);
            return;
        }
        canvas.drawPath(path, strokePaint);
        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setColor(color);
        for (DayAggregate a : rangeAggregates) {
            if (!hasSeries(a, series)) continue;
            float x = xFor(a.sampleTimeMillis, xMin, xMax, plot);
            float y = yFor(meanSeries(a, series), low, high, plot);
            canvas.drawCircle(x, y, dp(2.4f), fillPaint);
        }
    }

    private void drawRangeXAxis(Canvas canvas, float plotLeft, float plotRight,
                                float baseline) {
        int days = DateRanges.daysInclusive(rangeStartDay, rangeEndDay);
        if (days <= 0) return;
        int maxLabels = Math.max(2, (int) (Math.max(1f, plotRight - plotLeft) / dp(70f)));
        int step = DateRanges.axisTickStep(days, maxLabels);
        long xMin = rangeStartDay;
        long xMax = DateRanges.endExclusive(rangeEndDay);
        RectF plot = new RectF(plotLeft, 0f, plotRight, 1f);
        textPaint.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < days; i += step) {
            long day = DateRanges.addDays(rangeStartDay, i);
            float x = xFor(daySampleTime(day), xMin, xMax, plot);
            canvas.drawText(DateRanges.formatMonthDay(day), x, baseline, textPaint);
        }
    }

    private static long daySampleTime(long dayStartMillis) {
        long next = DateRanges.addDays(dayStartMillis, 1);
        return dayStartMillis + (next - dayStartMillis) / 2L;
    }

    private static boolean hasSeries(DayAggregate a, int series) {
        switch (series) {
            case SERIES_T1: return a.hasT1();
            case SERIES_T2: return a.hasT2();
            case SERIES_SYS:
            case SERIES_DIA: return a.hasBloodPressure();
            case SERIES_PULSE: return a.hasPulse();
            default: return false;
        }
    }

    private static float meanSeries(DayAggregate a, int series) {
        switch (series) {
            case SERIES_T1: return a.meanT1();
            case SERIES_T2: return a.meanT2();
            case SERIES_SYS: return a.meanSys();
            case SERIES_DIA: return a.meanDia();
            default: return a.meanPulse();
        }
    }

    private static float minSeries(DayAggregate a, int series) {
        switch (series) {
            case SERIES_T1: return a.minT1();
            case SERIES_T2: return a.minT2();
            case SERIES_SYS: return a.minSys();
            case SERIES_DIA: return a.minDia();
            default: return a.minPulse();
        }
    }

    private static float maxSeries(DayAggregate a, int series) {
        switch (series) {
            case SERIES_T1: return a.maxT1();
            case SERIES_T2: return a.maxT2();
            case SERIES_SYS: return a.maxSys();
            case SERIES_DIA: return a.maxDia();
            default: return a.maxPulse();
        }
    }

    /** Mutable accumulator converted conceptually to an immutable daily mean/min/max. */
    private static final class DayAggregate {
        final long dayStartMillis;
        final long sampleTimeMillis;
        int t1Count, t2Count, sysCount, diaCount, pulseCount;
        double sumT1, sumT2, sumSys, sumDia, sumPulse;
        float loT1 = Float.MAX_VALUE, hiT1 = -Float.MAX_VALUE;
        float loT2 = Float.MAX_VALUE, hiT2 = -Float.MAX_VALUE;
        int loSys = Integer.MAX_VALUE, hiSys = Integer.MIN_VALUE;
        int loDia = Integer.MAX_VALUE, hiDia = Integer.MIN_VALUE;
        int loPulse = Integer.MAX_VALUE, hiPulse = Integer.MIN_VALUE;

        DayAggregate(long dayStartMillis) {
            this.dayStartMillis = dayStartMillis;
            this.sampleTimeMillis = daySampleTime(dayStartMillis);
        }

        void addT1(float value) {
            t1Count++; sumT1 += value; loT1 = Math.min(loT1, value); hiT1 = Math.max(hiT1, value);
        }

        void addT2(float value) {
            t2Count++; sumT2 += value; loT2 = Math.min(loT2, value); hiT2 = Math.max(hiT2, value);
        }

        void addBloodPressure(int sys, int dia) {
            sysCount++; sumSys += sys; loSys = Math.min(loSys, sys); hiSys = Math.max(hiSys, sys);
            diaCount++; sumDia += dia; loDia = Math.min(loDia, dia); hiDia = Math.max(hiDia, dia);
        }

        void addPulse(int pulse) {
            pulseCount++; sumPulse += pulse;
            loPulse = Math.min(loPulse, pulse);
            hiPulse = Math.max(hiPulse, pulse);
        }

        boolean hasAny() {
            return t1Count > 0 || t2Count > 0 || sysCount > 0 || pulseCount > 0;
        }

        boolean hasT1() { return t1Count > 0; }
        boolean hasT2() { return t2Count > 0; }
        boolean hasBloodPressure() { return sysCount > 0 && diaCount > 0; }
        boolean hasPulse() { return pulseCount > 0; }
        float meanT1() { return (float) (sumT1 / t1Count); }
        float meanT2() { return (float) (sumT2 / t2Count); }
        float meanSys() { return (float) (sumSys / sysCount); }
        float meanDia() { return (float) (sumDia / diaCount); }
        float meanPulse() { return (float) (sumPulse / pulseCount); }
        float minT1() { return loT1; }
        float maxT1() { return hiT1; }
        float minT2() { return loT2; }
        float maxT2() { return hiT2; }
        float minSys() { return loSys; }
        float maxSys() { return hiSys; }
        float minDia() { return loDia; }
        float maxDia() { return hiDia; }
        float minPulse() { return loPulse; }
        float maxPulse() { return hiPulse; }
    }

    /**
     * Draws the lane background, title and grid. Returns the plot rectangle,
     * or null when the view is too short to draw anything meaningful.
     */
    private RectF prepareLane(Canvas canvas, RectF lane, String title) {
        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setColor(COLOR_LANE);
        canvas.drawRoundRect(lane, dp(8f), dp(8f), fillPaint);
        strokePaint.setStrokeWidth(dp(1f));
        strokePaint.setColor(COLOR_BORDER);
        canvas.drawRoundRect(lane, dp(8f), dp(8f), strokePaint);
        float plotLeft = lane.left + dp(43f);
        float plotRight = lane.right - dp(10f);
        float plotTop = lane.top + dp(24f);
        float plotBottom = lane.bottom - dp(6f);
        if (plotRight <= plotLeft || plotBottom <= plotTop) return null;
        RectF plot = new RectF(plotLeft, plotTop, plotRight, plotBottom);
        strokePaint.setStrokeWidth(dp(1f));
        strokePaint.setColor(COLOR_GRID);
        for (int i = 1; i <= 2; i++) {
            float y = plot.top + plot.height() * i / 3f;
            canvas.drawLine(plot.left, y, plot.right, y, strokePaint);
        }
        for (int i = 1; i <= 2; i++) {
            float x = plot.left + plot.width() * i / 3f;
            canvas.drawLine(x, plot.top, x, plot.bottom, strokePaint);
        }
        textPaint.setColor(COLOR_TEXT);
        textPaint.setTextSize(sp(11f));
        textPaint.setTypeface(android.graphics.Typeface.create("sans-serif",
                android.graphics.Typeface.BOLD));
        textPaint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(title, plot.left + dp(3f), lane.top + dp(15f), textPaint);
        return plot;
    }

    private float drawLegend(Canvas canvas, float right, float baseline, String label, int color) {
        textPaint.setTypeface(android.graphics.Typeface.create("sans-serif",
                android.graphics.Typeface.NORMAL));
        textPaint.setTextSize(sp(10f));
        textPaint.setColor(COLOR_SECONDARY);
        textPaint.setTextAlign(Paint.Align.LEFT);
        float textWidth = textPaint.measureText(label);
        float textX = right - textWidth;
        canvas.drawText(label, textX, baseline, textPaint);
        float lineEnd = textX - dp(5f);
        float lineStart = lineEnd - dp(13f);
        strokePaint.setStrokeWidth(dp(2f));
        strokePaint.setColor(color);
        canvas.drawLine(lineStart, baseline - dp(4f), lineEnd, baseline - dp(4f), strokePaint);
        return lineStart - dp(9f);
    }

    private void drawYLabels(Canvas canvas, RectF plot, String topValue, String bottomValue) {
        textPaint.setTypeface(android.graphics.Typeface.create("sans-serif",
                android.graphics.Typeface.NORMAL));
        textPaint.setTextSize(sp(9f));
        textPaint.setColor(COLOR_SECONDARY);
        textPaint.setTextAlign(Paint.Align.RIGHT);
        float x = plot.left - dp(5f);
        canvas.drawText(topValue, x, plot.top + dp(8f), textPaint);
        canvas.drawText(bottomValue, x, plot.bottom + dp(2f), textPaint);
    }

    private void drawNoLaneData(Canvas canvas, RectF plot, String text) {
        textPaint.setTypeface(android.graphics.Typeface.create("sans-serif",
                android.graphics.Typeface.NORMAL));
        textPaint.setTextSize(sp(11f));
        textPaint.setColor(COLOR_SECONDARY);
        textPaint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(text, plot.centerX(), plot.centerY() + dp(4f), textPaint);
    }

    private void drawTemperatureSeries(Canvas canvas, RectF plot, long xMin, long xMax,
                                       float low, float high, int channel, int color) {
        Path path = new Path();
        int points = 0;
        float lastX = 0f;
        float lastY = 0f;
        for (Measurement m : measurements) {
            float value;
            if (channel == 1) {
                if (!m.isTemp1Lead() || !isTempValue(m.getTemp1())) continue;
                value = m.getTemp1();
            } else {
                if (!m.isTemp2Lead() || !isTempValue(m.getTemp2())) continue;
                value = m.getTemp2();
            }
            float x = xFor(m.getMeasuredAt(), xMin, xMax, plot);
            float y = yFor(value, low, high, plot);
            if (points == 0) path.moveTo(x, y); else path.lineTo(x, y);
            lastX = x;
            lastY = y;
            points++;
        }
        if (points == 0) return;
        strokePaint.setStrokeWidth(dp(2f));
        strokePaint.setColor(color);
        if (points == 1) {
            fillPaint.setStyle(Paint.Style.FILL);
            fillPaint.setColor(color);
            canvas.drawCircle(lastX, lastY, dp(3.5f), fillPaint);
        } else {
            canvas.drawPath(path, strokePaint);
        }
    }

    private void drawBloodPressureSeries(Canvas canvas, RectF plot, long xMin, long xMax,
                                         float low, float high, boolean systolic, int color) {
        Path path = new Path();
        int points = 0;
        float lastX = 0f;
        float lastY = 0f;
        for (Measurement m : measurements) {
            if (!m.hasNibp() || m.getSys() <= 0 || m.getDia() <= 0) continue;
            float value = systolic ? m.getSys() : m.getDia();
            float x = xFor(m.getMeasuredAt(), xMin, xMax, plot);
            float y = yFor(value, low, high, plot);
            if (points == 0) path.moveTo(x, y); else path.lineTo(x, y);
            lastX = x;
            lastY = y;
            points++;
        }
        if (points == 0) return;
        strokePaint.setStrokeWidth(dp(2f));
        strokePaint.setColor(color);
        if (points == 1) {
            fillPaint.setStyle(Paint.Style.FILL);
            fillPaint.setColor(color);
            canvas.drawCircle(lastX, lastY, dp(3.5f), fillPaint);
        } else {
            canvas.drawPath(path, strokePaint);
        }
    }

    private void drawPulseSeries(Canvas canvas, RectF plot, long xMin, long xMax,
                                 float low, float high) {
        Path path = new Path();
        int points = 0;
        float lastX = 0f;
        float lastY = 0f;
        for (Measurement m : measurements) {
            if (!m.hasNibp() || m.getPulseRate() <= 0) continue;
            float x = xFor(m.getMeasuredAt(), xMin, xMax, plot);
            float y = yFor(m.getPulseRate(), low, high, plot);
            if (points == 0) path.moveTo(x, y); else path.lineTo(x, y);
            lastX = x;
            lastY = y;
            points++;
        }
        if (points == 0) return;
        strokePaint.setStrokeWidth(dp(2f));
        strokePaint.setColor(COLOR_PULSE);
        if (points == 1) {
            fillPaint.setStyle(Paint.Style.FILL);
            fillPaint.setColor(COLOR_PULSE);
            canvas.drawCircle(lastX, lastY, dp(3.5f), fillPaint);
        } else {
            canvas.drawPath(path, strokePaint);
        }
    }

    private void drawEmpty(Canvas canvas, int width, int height, String text) {
        textPaint.setTypeface(android.graphics.Typeface.create("sans-serif",
                android.graphics.Typeface.NORMAL));
        textPaint.setTextSize(sp(15f));
        textPaint.setColor(COLOR_SECONDARY);
        textPaint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(text, width / 2f, height / 2f, textPaint);
    }

    private static boolean isTempValue(float value) {
        return !Float.isNaN(value) && !Float.isInfinite(value) && value > 0f && value < 500f;
    }

    private static String formatTemperature(float value) {
        return String.format(Locale.US, "%.1f", value);
    }

    private static float xFor(long time, long xMin, long xMax, RectF plot) {
        if (xMax <= xMin) return plot.centerX();
        float fraction = (float) ((double) (time - xMin) / (double) (xMax - xMin));
        fraction = Math.max(0f, Math.min(1f, fraction));
        return plot.left + plot.width() * fraction;
    }

    private static float yFor(float value, float low, float high, RectF plot) {
        float fraction = (value - low) / (high - low);
        fraction = Math.max(0f, Math.min(1f, fraction));
        return plot.bottom - plot.height() * fraction;
    }

    private float dp(float value) {
        return value * density;
    }

    private float sp(float value) {
        return value * scaledDensity;
    }
}
