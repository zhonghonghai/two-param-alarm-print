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

/**
 * Rolling 60-second live waveform for the main page. Samples are appended by
 * MainActivity only from the existing temperature/NIBP pollers; this view
 * never synthesizes values. It draws baseline lanes and explicit idle/empty
 * guidance when there is no valid sample, and only repaints when data arrives.
 */
public final class RealtimeWaveformView extends View {
    private final RealtimeWaveformBuffer buffer = new RealtimeWaveformBuffer();
    private final RectF tempRect = new RectF();
    private final RectF vitalRect = new RectF();
    private final Path temp1Path = new Path();
    private final Path temp2Path = new Path();
    private final Path pulsePath = new Path();
    private final Path cuffPath = new Path();
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint curvePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final int colorT1;
    private final int colorT2;
    private final int colorPulse;
    private final int colorCuff;
    private final int colorTextPrimary;
    private final int colorTextSecondary;
    private final int colorBorder;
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

    private boolean deviceConnected;
    private boolean monitoring;
    private boolean nibpMeasuring;
    private float scaleMin;
    private float scaleMax;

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
        curvePaint.setStyle(Paint.Style.STROKE);
        curvePaint.setStrokeCap(Paint.Cap.ROUND);
        curvePaint.setStrokeJoin(Paint.Join.ROUND);
        curvePaint.setStrokeWidth(dp(1.8f));
        dotPaint.setStyle(Paint.Style.FILL);
        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(dp(1f));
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
        float bottom = height - dp(1f);
        float gap = dp(7f);
        float usable = bottom - top;
        if (usable < dp(54f)) return;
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

        RectF tempPlot = tempRect;
        RectF vitalPlot = vitalRect;
        float header = dp(17f);
        float tempTop = tempPlot.top + header;
        float tempBottom = tempPlot.bottom - dp(3f);
        float vitalTop = vitalPlot.top + header;
        float vitalBottom = vitalPlot.bottom - dp(3f);
        drawBaseline(canvas, left + dp(2f), right - dp(2f), (tempTop + tempBottom) / 2f);
        drawBaseline(canvas, left + dp(2f), right - dp(2f), (vitalTop + vitalBottom) / 2f);

        boolean tempAny = drawTemperature(canvas, tempTop, tempBottom);
        boolean vitalAny = drawVitals(canvas, vitalTop, vitalBottom);
        if (tempAny || vitalAny) {
            if (!tempAny) drawCenteredText(canvas, tempRect, hintWaitTemp, colorTextSecondary,
                    dp(10.5f));
            if (!vitalAny) drawCenteredText(canvas, vitalRect, hintWaitVital, colorTextSecondary,
                    dp(10.5f));
        } else {
            drawCenteredText(canvas, vitalRect, idleHint(), colorTextSecondary, dp(12f));
        }
    }

    private boolean drawTemperature(Canvas canvas, float plotTop, float plotBottom) {
        RealtimeWaveformBuffer.Series t1 = buffer.getTemp1();
        RealtimeWaveformBuffer.Series t2 = buffer.getTemp2();
        if (!computeRange(t1, t2, true)) return false;
        float left = tempRect.left + dp(2f);
        float right = tempRect.right - dp(2f);
        if (t1.hasValidValue()) {
            drawSeries(canvas, t1, left, right, plotTop, plotBottom, temp1Path, colorT1, 2500L);
        }
        if (t2.hasValidValue()) {
            drawSeries(canvas, t2, left, right, plotTop, plotBottom, temp2Path, colorT2, 2500L);
        }
        return t1.hasValidValue() || t2.hasValidValue();
    }

    private boolean drawVitals(Canvas canvas, float plotTop, float plotBottom) {
        RealtimeWaveformBuffer.Series pulse = buffer.getPulse();
        RealtimeWaveformBuffer.Series cuff = buffer.getCuff();
        boolean pulseAny = pulse.hasValidValue();
        boolean cuffAny = cuff.hasValidValue();
        float left = vitalRect.left + dp(2f);
        float right = vitalRect.right - dp(2f);
        if (pulseAny && computeRange(pulse, null, false)) {
            drawSeries(canvas, pulse, left, right, plotTop, plotBottom, pulsePath, colorPulse,
                    1800L);
        }
        if (cuffAny && computeRange(cuff, null, false)) {
            drawSeries(canvas, cuff, left, right, plotTop, plotBottom, cuffPath, colorCuff,
                    1800L);
        }
        return pulseAny || cuffAny;
    }

    /** Computes padded min/max into scaleMin/scaleMax; false when there is no finite sample. */
    private boolean computeRange(RealtimeWaveformBuffer.Series first,
                                 RealtimeWaveformBuffer.Series second,
                                 boolean includeSecond) {
        float min = Float.MAX_VALUE;
        float max = -Float.MAX_VALUE;
        boolean found = false;
        for (int i = 0; i < first.size(); i++) {
            float value = first.valueAt(i);
            if (Float.isNaN(value)) continue;
            if (value < min) min = value;
            if (value > max) max = value;
            found = true;
        }
        if (includeSecond && second != null) {
            for (int i = 0; i < second.size(); i++) {
                float value = second.valueAt(i);
                if (Float.isNaN(value)) continue;
                if (value < min) min = value;
                if (value > max) max = value;
                found = true;
            }
        }
        if (!found) return false;
        float span = max - min;
        float pad = span < 0.1f ? Math.max(1f, Math.abs(max) * 0.03f) : span * 0.15f;
        scaleMin = min - pad;
        scaleMax = max + pad;
        if (scaleMin < 0f) scaleMin = 0f;
        return scaleMax > scaleMin;
    }

    private void drawSeries(Canvas canvas, RealtimeWaveformBuffer.Series series,
                            float plotLeft, float plotRight, float plotTop, float plotBottom,
                            Path path, int color, long maxGapMs) {
        if (series == null || series.size() == 0) return;
        long latest = buffer.getLatestTimeMs();
        long windowStart = latest - RealtimeWaveformBuffer.WINDOW_MS;
        float plotWidth = Math.max(1f, plotRight - plotLeft);
        float plotHeight = Math.max(1f, plotBottom - plotTop);
        float range = Math.max(0.0001f, scaleMax - scaleMin);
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
            float normalized = Math.max(0f, Math.min(1f, (value - scaleMin) / range));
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

    private void drawBaseline(Canvas canvas, float left, float right, float y) {
        gridPaint.setColor(colorBorder);
        gridPaint.setAlpha(150);
        canvas.drawLine(left, y, right, y, gridPaint);
        gridPaint.setAlpha(255);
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
        canvas.drawText(text, area.centerX(), baseline, textPaint);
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
}
