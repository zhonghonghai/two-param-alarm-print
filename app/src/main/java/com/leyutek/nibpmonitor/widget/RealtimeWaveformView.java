package com.leyutek.nibpmonitor.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.support.v4.content.ContextCompat;
import android.util.AttributeSet;
import android.view.View;

import com.leyutek.nibpmonitor.R;

import java.util.Locale;

/**
 * Rolling 60-second live waveform for the main page. Samples are appended by
 * MainActivity only from the existing temperature/NIBP pollers; this view
 * never synthesizes values. It draws a shared time grid and independent value
 * axes for temperature, cuff pressure and pulse (cuff on the left, pulse on
 * the right). Empty lanes still show the full axes and idle guidance.
 */
public final class RealtimeWaveformView extends View {
    private static final float[] TIME_FRACTIONS = {0f, 0.25f, 0.5f, 0.75f, 1f};
    private static final int MAX_TICKS = 8;

    private final RealtimeWaveformBuffer buffer = new RealtimeWaveformBuffer();
    private final RectF tempRect = new RectF();
    private final RectF vitalRect = new RectF();
    private final RectF tempPlotArea = new RectF();
    private final RectF vitalPlotArea = new RectF();
    private final RectF hintRect = new RectF();
    private final Path temp1Path = new Path();
    private final Path temp2Path = new Path();
    private final Path pulsePath = new Path();
    private final Path cuffPath = new Path();
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint curvePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hintBackgroundPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final AxisScale tempScale = new AxisScale();
    private final AxisScale cuffScale = new AxisScale();
    private final AxisScale pulseScale = new AxisScale();

    private final int colorT1;
    private final int colorT2;
    private final int colorPulse;
    private final int colorCuff;
    private final int colorTextPrimary;
    private final int colorTextSecondary;
    private final int colorBorder;
    private final int colorSurface;
    private final String titleTemp;
    private final String titleVital;
    private final String legendT1;
    private final String legendT2;
    private final String legendPulse;
    private final String legendCuff;
    private final String hintDisconnected;
    private final String hintConnectedIdle;
    private final String hintWaiting;
    private final String hintMeasuring;
    private final String hintWaitTemp;
    private final String hintWaitVital;
    private final String unitCelsius;
    private final String unitCuff;
    private final String unitPulse;
    private final String[] timeLabels = new String[TIME_FRACTIONS.length];

    private boolean deviceConnected;
    private boolean monitoring;
    private boolean nibpMeasuring;

    public RealtimeWaveformView(Context context) {
        this(context, null);
    }

    public RealtimeWaveformView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public RealtimeWaveformView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        colorT1 = ContextCompat.getColor(context, R.color.ui_primary);
        colorT2 = ContextCompat.getColor(context, R.color.ui_warning_text);
        colorPulse = ContextCompat.getColor(context, R.color.ui_success);
        colorCuff = ContextCompat.getColor(context, R.color.ui_error);
        colorTextPrimary = ContextCompat.getColor(context, R.color.ui_text_primary);
        colorTextSecondary = ContextCompat.getColor(context, R.color.ui_text_secondary);
        colorBorder = ContextCompat.getColor(context, R.color.ui_border);
        colorSurface = ContextCompat.getColor(context, R.color.ui_surface);
        titleTemp = context.getString(R.string.main_wave_temp_lane);
        titleVital = context.getString(R.string.main_wave_vital_lane);
        legendT1 = context.getString(R.string.main_t1_label);
        legendT2 = context.getString(R.string.main_t2_label);
        legendPulse = context.getString(R.string.main_pulse_title);
        legendCuff = context.getString(R.string.nbp_cuff_pressure);
        hintDisconnected = context.getString(R.string.main_wave_disconnected);
        hintConnectedIdle = context.getString(R.string.main_wave_connected_idle);
        hintWaiting = context.getString(R.string.main_wave_waiting);
        hintMeasuring = context.getString(R.string.main_wave_measuring_wait);
        hintWaitTemp = context.getString(R.string.main_wave_wait_temp);
        hintWaitVital = context.getString(R.string.main_wave_wait_vital);
        unitCelsius = context.getString(R.string.main_unit_celsius);
        unitCuff = context.getString(R.string.main_unit_mmhg);
        unitPulse = context.getString(R.string.main_unit_bpm);
        String now = context.getString(R.string.main_wave_axis_now);
        for (int i = 0; i < TIME_FRACTIONS.length; i++) {
            int seconds = Math.round((1f - TIME_FRACTIONS[i]) * 60f);
            timeLabels[i] = seconds == 0 ? now : "-" + seconds + "s";
        }
        curvePaint.setStyle(Paint.Style.STROKE);
        curvePaint.setStrokeCap(Paint.Cap.ROUND);
        curvePaint.setStrokeJoin(Paint.Join.ROUND);
        curvePaint.setStrokeWidth(dp(1.8f));
        dotPaint.setStyle(Paint.Style.FILL);
        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(dp(1f));
        hintBackgroundPaint.setStyle(Paint.Style.FILL);
        hintBackgroundPaint.setColor(colorSurface);
        hintBackgroundPaint.setAlpha(235);
    }

    public void setDeviceConnected(boolean connected) {
        if (deviceConnected == connected) return;
        deviceConnected = connected;
        invalidate();
    }

    public void setMonitoring(boolean running) {
        if (monitoring == running) return;
        monitoring = running;
        invalidate();
    }

    public void beginNibpMeasurement() {
        buffer.resetNibp();
        nibpMeasuring = true;
        invalidate();
    }

    public void endNibpMeasurement() {
        if (!nibpMeasuring) return;
        nibpMeasuring = false;
        invalidate();
    }

    /** Adds one temperature poll. Pass Float.NaN for an invalid/disconnected channel. */
    public void addTemperatureSample(long timeMs, float t1, float t2) {
        buffer.addTemperature(timeMs, t1, t2);
        invalidate();
    }

    /** Adds one NIBP poll. Pass Float.NaN for an invalid/absent pulse reading. */
    public void addPulseSample(long timeMs, float pulse) {
        buffer.addPulse(timeMs, pulse);
        invalidate();
    }

    public void addCuffSample(long timeMs, float cuffPressure) {
        buffer.addCuff(timeMs, cuffPressure);
        invalidate();
    }

    public void clearSamples() {
        buffer.clear();
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float width = getWidth();
        float height = getHeight();
        if (width <= 0f || height <= 0f) return;
        float left = dp(4f);
        float right = width - dp(4f);
        float top = dp(1f);
        float timeAxisHeight = dp(18f);
        float bottom = height - timeAxisHeight;
        float usable = bottom - top;
        if (usable < dp(52f)) return;

        float gap = Math.max(dp(10f), Math.min(dp(18f), usable * 0.055f));
        float tempHeight = usable * 0.43f;
        tempRect.set(left, top, right, top + tempHeight);
        vitalRect.set(left, tempRect.bottom + gap, right, bottom);

        drawLaneTitle(canvas, tempRect, titleTemp);
        float legendRight = drawLegend(canvas, tempRect.right, tempRect.top + dp(11f),
                legendT1, colorT1);
        drawLegend(canvas, legendRight, tempRect.top + dp(11f), legendT2, colorT2);

        drawLaneTitle(canvas, vitalRect, titleVital);
        legendRight = drawLegend(canvas, vitalRect.right, vitalRect.top + dp(11f),
                legendPulse, colorPulse);
        drawLegend(canvas, legendRight, vitalRect.top + dp(11f), legendCuff, colorCuff);

        float tempLeft = tempRect.left + dp(34f);
        float tempRight = tempRect.right - dp(3f);
        float tempTop = tempRect.top + dp(22f);
        float tempBottom = tempRect.bottom - dp(2f);
        float vitalLeft = vitalRect.left + dp(48f);
        float vitalRight = vitalRect.right - dp(48f);
        float vitalTop = vitalRect.top + dp(22f);
        float vitalBottom = vitalRect.bottom - dp(2f);
        tempPlotArea.set(tempLeft, tempTop, tempRight, tempBottom);
        vitalPlotArea.set(vitalLeft, vitalTop, vitalRight, vitalBottom);

        RealtimeWaveformBuffer.Series temp1 = buffer.getTemp1();
        RealtimeWaveformBuffer.Series temp2 = buffer.getTemp2();
        RealtimeWaveformBuffer.Series pulse = buffer.getPulse();
        RealtimeWaveformBuffer.Series cuff = buffer.getCuff();
        int tempDesiredTicks = tempBottom - tempTop >= dp(62f) ? 5 : 4;
        configureScale(tempScale, temp1, temp2, true, 35f, 42f,
                tempDesiredTicks, 5, 0.3f, 0.12f, false);
        configureScale(cuffScale, cuff, null, false, 0f, 300f,
                4, 5, 5f, 0.12f, true);
        configureScale(pulseScale, pulse, null, false, 40f, 200f,
                5, 5, 4f, 0.12f, false);

        float tickTextSize = sp(height >= dp(230f) ? 9.5f : 8.5f);
        drawTimeGrid(canvas, tempLeft, tempRight, tempTop, tempBottom);
        drawTimeGrid(canvas, vitalLeft, vitalRight, vitalTop, vitalBottom);
        drawHorizontalGrid(canvas, tempScale, tempLeft, tempRight, tempTop, tempBottom, 115);
        drawHorizontalGrid(canvas, cuffScale, vitalLeft, vitalRight, vitalTop, vitalBottom, 110);
        drawHorizontalGrid(canvas, pulseScale, vitalLeft, vitalRight, vitalTop, vitalBottom, 80);
        drawAxisLines(canvas, tempLeft, tempRight, tempTop, tempBottom,
                vitalLeft, vitalRight, vitalTop, vitalBottom);

        boolean tempAny = drawTemperature(canvas, tempLeft, tempRight, tempTop, tempBottom);
        boolean vitalAny = drawVitals(canvas, vitalLeft, vitalRight, vitalTop, vitalBottom);

        drawTemperatureLabels(canvas, tickTextSize, tempLeft, tempTop, tempBottom);
        drawCuffLabels(canvas, tickTextSize, vitalLeft, vitalTop, vitalBottom);
        drawPulseLabels(canvas, tickTextSize, vitalRight, vitalTop, vitalBottom);
        drawTimeLabels(canvas, tickTextSize, vitalLeft, vitalRight, height);
        if (tempAny || vitalAny) {
            if (!tempAny) drawCenteredText(canvas, tempPlotArea, hintWaitTemp,
                    colorTextSecondary, sp(10.5f));
            if (!vitalAny) drawCenteredText(canvas, vitalPlotArea, hintWaitVital,
                    colorTextSecondary, sp(10.5f));
        } else {
            drawCenteredText(canvas, vitalPlotArea, idleHint(), colorTextSecondary, sp(12f));
        }
    }

    private boolean drawTemperature(Canvas canvas, float plotLeft, float plotRight,
                                    float plotTop, float plotBottom) {
        RealtimeWaveformBuffer.Series t1 = buffer.getTemp1();
        RealtimeWaveformBuffer.Series t2 = buffer.getTemp2();
        if (t1.hasValidValue()) {
            drawSeries(canvas, t1, plotLeft, plotRight, plotTop, plotBottom,
                    temp1Path, colorT1, 2500L, tempScale);
        }
        if (t2.hasValidValue()) {
            drawSeries(canvas, t2, plotLeft, plotRight, plotTop, plotBottom,
                    temp2Path, colorT2, 2500L, tempScale);
        }
        return t1.hasValidValue() || t2.hasValidValue();
    }

    private boolean drawVitals(Canvas canvas, float plotLeft, float plotRight,
                               float plotTop, float plotBottom) {
        RealtimeWaveformBuffer.Series pulse = buffer.getPulse();
        RealtimeWaveformBuffer.Series cuff = buffer.getCuff();
        boolean pulseAny = pulse.hasValidValue();
        boolean cuffAny = cuff.hasValidValue();
        if (pulseAny) {
            drawSeries(canvas, pulse, plotLeft, plotRight, plotTop, plotBottom,
                    pulsePath, colorPulse, 1800L, pulseScale);
        }
        if (cuffAny) {
            drawSeries(canvas, cuff, plotLeft, plotRight, plotTop, plotBottom,
                    cuffPath, colorCuff, 1800L, cuffScale);
        }
        return pulseAny || cuffAny;
    }

    /**
     * Computes nice independent ticks for one lane scale. Temperature uses both
     * series; cuff and pulse each call this with their own series and units.
     */
    private void configureScale(AxisScale out,
                                RealtimeWaveformBuffer.Series first,
                                RealtimeWaveformBuffer.Series second,
                                boolean includeSecond,
                                float fallbackMin, float fallbackMax,
                                int desiredTicks, int maxTicks,
                                float minPad, float padFraction,
                                boolean clampNonNegative) {
        float min = Float.MAX_VALUE;
        float max = -Float.MAX_VALUE;
        boolean found = false;
        for (int i = 0; i < first.size(); i++) {
            float value = first.valueAt(i);
            if (Float.isNaN(value) || Float.isInfinite(value)) continue;
            if (value < min) min = value;
            if (value > max) max = value;
            found = true;
        }
        if (includeSecond && second != null) {
            for (int i = 0; i < second.size(); i++) {
                float value = second.valueAt(i);
                if (Float.isNaN(value) || Float.isInfinite(value)) continue;
                if (value < min) min = value;
                if (value > max) max = value;
                found = true;
            }
        }
        float rangeMin;
        float rangeMax;
        if (found) {
            float span = max - min;
            float pad = Math.max(minPad, span * padFraction);
            rangeMin = min - pad;
            rangeMax = max + pad;
            if (clampNonNegative && rangeMin < 0f) rangeMin = 0f;
        } else {
            rangeMin = fallbackMin;
            rangeMax = fallbackMax;
        }
        if (rangeMax <= rangeMin) rangeMax = rangeMin + Math.max(1f, minPad * 2f);

        float rawStep = (rangeMax - rangeMin) / Math.max(1, desiredTicks - 1);
        float step = niceCeil(rawStep);
        float niceMin = rangeMin;
        float niceMax = rangeMax;
        int count = 0;
        for (int attempt = 0; attempt < 12; attempt++) {
            niceMin = (float) Math.floor(rangeMin / step) * step;
            niceMax = (float) Math.ceil(rangeMax / step) * step;
            count = Math.round((niceMax - niceMin) / step) + 1;
            if (count >= 2 && count <= maxTicks && count <= MAX_TICKS) break;
            step = nextNice(step);
        }
        out.min = niceMin;
        out.max = Math.max(niceMax, niceMin + step);
        out.step = step;
        out.decimals = step >= 1f ? (isWhole(step) ? 0 : 1) : (step >= 0.1f ? 1 : 2);
        out.count = Math.max(2, Math.min(count, MAX_TICKS));
        for (int i = 0; i < out.count; i++) {
            out.values[i] = niceMin + step * i;
        }
    }

    private void drawSeries(Canvas canvas, RealtimeWaveformBuffer.Series series,
                            float plotLeft, float plotRight, float plotTop, float plotBottom,
                            Path path, int color, long maxGapMs, AxisScale scale) {
        if (series == null || series.size() == 0) return;
        long latest = buffer.getLatestTimeMs();
        long windowStart = latest - RealtimeWaveformBuffer.WINDOW_MS;
        float plotWidth = Math.max(1f, plotRight - plotLeft);
        float plotHeight = Math.max(1f, plotBottom - plotTop);
        float valueRange = Math.max(0.0001f, scale.max - scale.min);
        path.rewind();
        boolean started = false;
        boolean any = false;
        float lastX = 0f;
        float lastY = 0f;
        long previousTime = 0L;
        for (int i = 0; i < series.size(); i++) {
            float value = series.valueAt(i);
            if (Float.isNaN(value)) {
                started = false;
                continue;
            }
            long delta = Math.max(0L, series.timeAt(i) - windowStart);
            if (started && series.timeAt(i) - previousTime > maxGapMs) {
                started = false;
            }
            float fraction = Math.min(1f, delta / (float) RealtimeWaveformBuffer.WINDOW_MS);
            float x = plotLeft + plotWidth * fraction;
            float normalized = Math.max(0f, Math.min(1f, (value - scale.min) / valueRange));
            float y = plotBottom - normalized * plotHeight;
            if (started) path.lineTo(x, y); else path.moveTo(x, y);
            started = true;
            any = true;
            lastX = x;
            lastY = y;
            previousTime = series.timeAt(i);
        }
        if (!any) return;
        curvePaint.setColor(color);
        canvas.drawPath(path, curvePaint);
        dotPaint.setColor(color);
        canvas.drawCircle(lastX, lastY, dp(2.1f), dotPaint);
    }

    private void drawTimeGrid(Canvas canvas, float left, float right, float top, float bottom) {
        gridPaint.setColor(colorBorder);
        gridPaint.setStrokeWidth(dp(0.8f));
        gridPaint.setAlpha(95);
        for (float fraction : TIME_FRACTIONS) {
            float x = left + (right - left) * fraction;
            canvas.drawLine(x, top, x, bottom, gridPaint);
        }
        gridPaint.setAlpha(255);
        gridPaint.setStrokeWidth(dp(1f));
    }

    private void drawHorizontalGrid(Canvas canvas, AxisScale scale, float left, float right,
                                    float top, float bottom, int alpha) {
        float valueRange = Math.max(0.0001f, scale.max - scale.min);
        gridPaint.setColor(colorBorder);
        gridPaint.setStrokeWidth(dp(0.8f));
        gridPaint.setAlpha(alpha);
        for (int i = 0; i < scale.count; i++) {
            float normalized = (scale.values[i] - scale.min) / valueRange;
            float y = bottom - normalized * (bottom - top);
            canvas.drawLine(left, y, right, y, gridPaint);
        }
        gridPaint.setAlpha(255);
        gridPaint.setStrokeWidth(dp(1f));
    }

    private void drawAxisLines(Canvas canvas, float tempLeft, float tempRight,
                               float tempTop, float tempBottom,
                               float vitalLeft, float vitalRight,
                               float vitalTop, float vitalBottom) {
        gridPaint.setColor(colorBorder);
        gridPaint.setStrokeWidth(dp(1f));
        gridPaint.setAlpha(210);
        canvas.drawLine(tempLeft, tempTop, tempLeft, tempBottom, gridPaint);
        canvas.drawLine(tempLeft, tempBottom, tempRight, tempBottom, gridPaint);
        canvas.drawLine(vitalLeft, vitalTop, vitalLeft, vitalBottom, gridPaint);
        canvas.drawLine(vitalRight, vitalTop, vitalRight, vitalBottom, gridPaint);
        canvas.drawLine(vitalLeft, vitalBottom, vitalRight, vitalBottom, gridPaint);
        gridPaint.setAlpha(255);
    }

    private void drawTemperatureLabels(Canvas canvas, float textSize, float plotLeft,
                                       float top, float bottom) {
        float range = Math.max(0.0001f, tempScale.max - tempScale.min);
        for (int i = 0; i < tempScale.count; i++) {
            float value = tempScale.values[i];
            float normalized = (value - tempScale.min) / range;
            float y = bottom - normalized * (bottom - top);
            String label = formatTick(value, tempScale.decimals) + unitCelsius;
            drawLabel(canvas, label, plotLeft - dp(4f), y, Paint.Align.RIGHT, textSize);
        }
    }

    private void drawCuffLabels(Canvas canvas, float textSize, float plotLeft,
                                float top, float bottom) {
        float range = Math.max(0.0001f, cuffScale.max - cuffScale.min);
        for (int i = 0; i < cuffScale.count; i++) {
            float value = cuffScale.values[i];
            float normalized = (value - cuffScale.min) / range;
            float y = bottom - normalized * (bottom - top);
            String label = formatTick(value, cuffScale.decimals);
            if (i == cuffScale.count - 1) label += " " + unitCuff;
            drawLabel(canvas, label, plotLeft - dp(4f), y, Paint.Align.RIGHT, textSize);
        }
    }

    private void drawPulseLabels(Canvas canvas, float textSize, float plotRight,
                                 float top, float bottom) {
        float range = Math.max(0.0001f, pulseScale.max - pulseScale.min);
        for (int i = 0; i < pulseScale.count; i++) {
            float value = pulseScale.values[i];
            float normalized = (value - pulseScale.min) / range;
            float y = bottom - normalized * (bottom - top);
            String label = formatTick(value, pulseScale.decimals);
            if (i == pulseScale.count - 1) label += " " + unitPulse;
            drawLabel(canvas, label, plotRight + dp(4f), y, Paint.Align.LEFT, textSize);
        }
    }

    private void drawTimeLabels(Canvas canvas, float textSize, float left, float right,
                                float viewHeight) {
        float yCenter = viewHeight - dp(8.5f);
        for (int i = 0; i < TIME_FRACTIONS.length; i++) {
            float x = left + (right - left) * TIME_FRACTIONS[i];
            Paint.Align align = i == 0 ? Paint.Align.LEFT
                    : (i == TIME_FRACTIONS.length - 1 ? Paint.Align.RIGHT : Paint.Align.CENTER);
            drawLabel(canvas, timeLabels[i], x, yCenter, align, textSize);
        }
    }

    private void drawLabel(Canvas canvas, String text, float x, float yCenter,
                           Paint.Align align, float textSize) {
        textPaint.setTypeface(Typeface.DEFAULT);
        textPaint.setTextSize(textSize);
        textPaint.setTextAlign(align);
        textPaint.setColor(colorTextSecondary);
        float baseline = yCenter - (textPaint.ascent() + textPaint.descent()) / 2f;
        canvas.drawText(text, x, baseline, textPaint);
    }

    private void drawLaneTitle(Canvas canvas, RectF lane, String text) {
        textPaint.setTypeface(Typeface.DEFAULT_BOLD);
        textPaint.setTextAlign(Paint.Align.LEFT);
        textPaint.setTextSize(sp(10.5f));
        textPaint.setColor(colorTextPrimary);
        canvas.drawText(text, lane.left + dp(3f), lane.top + dp(11f), textPaint);
    }

    /** Draws one legend and returns the x position where the next (left) legend ends. */
    private float drawLegend(Canvas canvas, float right, float baseline, String label, int color) {
        textPaint.setTypeface(Typeface.DEFAULT);
        textPaint.setTextAlign(Paint.Align.LEFT);
        textPaint.setTextSize(sp(9.5f));
        textPaint.setColor(colorTextSecondary);
        float textWidth = textPaint.measureText(label);
        float textX = right - textWidth;
        canvas.drawText(label, textX, baseline, textPaint);
        curvePaint.setColor(color);
        curvePaint.setStrokeWidth(dp(1.4f));
        canvas.drawLine(textX - dp(15f), baseline - dp(3f), textX - dp(5f),
                baseline - dp(3f), curvePaint);
        curvePaint.setStrokeWidth(dp(1.8f));
        return textX - dp(19f);
    }

    private void drawCenteredText(Canvas canvas, RectF area, String text, int color, float sizePx) {
        textPaint.setTypeface(Typeface.DEFAULT);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextSize(sizePx);
        textPaint.setColor(color);
        float baseline = area.centerY() - (textPaint.ascent() + textPaint.descent()) / 2f;
        float halfWidth = textPaint.measureText(text) / 2f + dp(6f);
        hintRect.set(area.centerX() - halfWidth, baseline + textPaint.ascent() - dp(2f),
                area.centerX() + halfWidth, baseline + textPaint.descent() + dp(2f));
        canvas.drawRoundRect(hintRect, dp(4f), dp(4f), hintBackgroundPaint);
        canvas.drawText(text, area.centerX(), baseline, textPaint);
    }

    private static String formatTick(float value, int decimals) {
        if (Math.abs(value - Math.round(value)) < 0.0001f) {
            return String.valueOf(Math.round(value));
        }
        if (decimals <= 1) return String.format(Locale.ROOT, "%.1f", value);
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private static boolean isWhole(float value) {
        return Math.abs(value - Math.round(value)) < 0.0001f;
    }

    private static float niceCeil(float raw) {
        if (raw <= 0f || Float.isNaN(raw)) return 1f;
        double exponent = Math.floor(Math.log10(raw));
        double base = Math.pow(10d, exponent);
        float normalized = (float) (raw / base);
        float[] fractions = {1f, 2f, 2.5f, 4f, 5f, 10f};
        for (float fraction : fractions) {
            if (fraction >= normalized - 0.00001f) return (float) (fraction * base);
        }
        return (float) (10d * base);
    }

    private static float nextNice(float current) {
        if (current <= 0f || Float.isNaN(current)) return 1f;
        double exponent = Math.floor(Math.log10(current));
        double base = Math.pow(10d, exponent);
        float normalized = (float) (current / base);
        float[] fractions = {1f, 2f, 2.5f, 4f, 5f, 10f};
        for (float fraction : fractions) {
            if (fraction > normalized + 0.00001f) return (float) (fraction * base);
        }
        return (float) (10d * base);
    }

    private String idleHint() {
        if (!deviceConnected) return hintDisconnected;
        if (nibpMeasuring) return hintMeasuring;
        if (monitoring) return hintWaiting;
        return hintConnectedIdle;
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }

    private float sp(float value) {
        return value * getResources().getDisplayMetrics().scaledDensity;
    }

    private static final class AxisScale {
        float min;
        float max;
        float step;
        int decimals;
        int count;
        final float[] values = new float[MAX_TICKS];
    }
}
