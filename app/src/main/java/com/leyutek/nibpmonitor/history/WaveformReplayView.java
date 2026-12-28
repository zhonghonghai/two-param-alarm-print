package com.leyutek.nibpmonitor.history;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import com.leyutek.nibpmonitor.data.WaveformSample;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Custom waveform canvas for one measurement. It supports two modes:
 * CUFF (one pressure curve) and TEMPERATURE (TEMP1 + TEMP2 on a shared °C
 * scale). The full curve is drawn faintly; the part up to the current playback
 * position is strong, with a vertical cursor. Horizontal touch/drag on the
 * plot seeks, while the Activity's SeekBar remains the accessible control.
 */
public class WaveformReplayView extends View {
    public static final int MODE_CUFF = 0;
    public static final int MODE_TEMPERATURE = 1;

    private static final int COLOR_CUFF = Color.rgb(10, 110, 146);
    private static final int COLOR_T1 = Color.rgb(166, 27, 27);
    private static final int COLOR_T2 = Color.rgb(30, 107, 77);
    private static final int COLOR_TEXT = Color.rgb(27, 43, 54);
    private static final int COLOR_SECONDARY = Color.rgb(90, 108, 121);
    private static final int COLOR_BACKGROUND = Color.rgb(248, 251, 252);
    private static final int COLOR_BORDER = Color.rgb(216, 226, 233);
    private static final int COLOR_GRID = Color.rgb(221, 231, 237);
    private static final int COLOR_CURSOR = Color.rgb(14, 59, 82);

    public interface OnSeekListener {
        /** Called only for a seek initiated by touching this view. */
        void onSeekByTouch(long positionMs, long durationMs);
    }

    private final float density;
    private final float scaledDensity;
    private final int touchSlop;
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<WaveformSample> cuff = new ArrayList<WaveformSample>();
    private final List<WaveformSample> temp1 = new ArrayList<WaveformSample>();
    private final List<WaveformSample> temp2 = new ArrayList<WaveformSample>();
    private int mode = MODE_CUFF;
    private long durationMs;
    private long positionMs;
    private float cuffMax;
    private float tempMin;
    private float tempMax;
    private OnSeekListener seekListener;
    private boolean dragging;
    private boolean touchDown;
    private float touchDownX;
    private float touchDownY;

    public WaveformReplayView(Context context) {
        this(context, null);
    }

    public WaveformReplayView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public WaveformReplayView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        density = getResources().getDisplayMetrics().density;
        scaledDensity = getResources().getDisplayMetrics().scaledDensity;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
    }

    public void setOnSeekListener(OnSeekListener listener) {
        this.seekListener = listener;
    }

    public void setData(List<WaveformSample> samples) {
        cuff.clear();
        temp1.clear();
        temp2.clear();
        durationMs = 0L;
        positionMs = 0L;
        cuffMax = 0f;
        tempMin = Float.MAX_VALUE;
        tempMax = -Float.MAX_VALUE;
        if (samples != null) {
            for (WaveformSample sample : samples) {
                if (WaveformSample.CHANNEL_CUFF.equals(sample.getChannel())) {
                    cuff.add(sample);
                    cuffMax = Math.max(cuffMax, (float) sample.getValue());
                } else if (WaveformSample.CHANNEL_TEMP1.equals(sample.getChannel())) {
                    temp1.add(sample);
                    tempMin = Math.min(tempMin, (float) sample.getValue());
                    tempMax = Math.max(tempMax, (float) sample.getValue());
                } else if (WaveformSample.CHANNEL_TEMP2.equals(sample.getChannel())) {
                    temp2.add(sample);
                    tempMin = Math.min(tempMin, (float) sample.getValue());
                    tempMax = Math.max(tempMax, (float) sample.getValue());
                }
                durationMs = Math.max(durationMs, sample.getOffsetMs());
            }
        }
        sortByOffset(cuff);
        sortByOffset(temp1);
        sortByOffset(temp2);
        invalidate();
    }

    public int getMode() {
        return mode;
    }

    public void setMode(int mode) {
        if (mode != MODE_CUFF && mode != MODE_TEMPERATURE) {
            throw new IllegalArgumentException("unknown waveform mode: " + mode);
        }
        if (this.mode != mode) {
            this.mode = mode;
            invalidate();
        }
    }

    public boolean hasCuffData() { return !cuff.isEmpty(); }
    public boolean hasTemperatureData() { return !temp1.isEmpty() || !temp2.isEmpty(); }
    public int getCuffCount() { return cuff.size(); }
    public int getTemp1Count() { return temp1.size(); }
    public int getTemp2Count() { return temp2.size(); }

    public boolean hasDataForMode(int mode) {
        return mode == MODE_CUFF ? hasCuffData() : hasTemperatureData();
    }

    public long getDurationMs() { return durationMs; }
    public long getPositionMs() { return positionMs; }

    public void setPositionMs(long positionMs) {
        long clamped = Math.max(0L, Math.min(positionMs, durationMs));
        if (clamped != this.positionMs) {
            this.positionMs = clamped;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) return;
        RectF full = new RectF(0f, 0f, width, height);
        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setColor(COLOR_BACKGROUND);
        canvas.drawRoundRect(full, dp(8f), dp(8f), fillPaint);
        strokePaint.setStrokeWidth(dp(1f));
        strokePaint.setColor(COLOR_BORDER);
        canvas.drawRoundRect(full, dp(8f), dp(8f), strokePaint);

        if (!hasDataForMode(mode)) {
            textPaint.setTextSize(sp(14f));
            textPaint.setColor(COLOR_SECONDARY);
            textPaint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(mode == MODE_CUFF ? "本次记录没有袖带压波形数据"
                    : "本次记录没有双通道体温波形数据", width / 2f, height / 2f + dp(5f), textPaint);
            return;
        }

        RectF plot = new RectF(dp(42f), dp(24f), width - dp(10f), height - dp(20f));
        if (plot.width() <= 0f || plot.height() <= 0f) return;
        drawGrid(canvas, plot);

        if (mode == MODE_CUFF) {
            drawCuff(canvas, plot);
        } else {
            drawTemperature(canvas, plot);
        }
        drawCursor(canvas, plot);
        drawTimeLabels(canvas, plot, height);
    }

    private void drawGrid(Canvas canvas, RectF plot) {
        strokePaint.setStrokeWidth(dp(1f));
        strokePaint.setColor(COLOR_GRID);
        for (int i = 1; i <= 3; i++) {
            float y = plot.top + plot.height() * i / 4f;
            canvas.drawLine(plot.left, y, plot.right, y, strokePaint);
        }
        for (int i = 1; i <= 4; i++) {
            float x = plot.left + plot.width() * i / 5f;
            canvas.drawLine(x, plot.top, x, plot.bottom, strokePaint);
        }
    }

    private void drawCuff(Canvas canvas, RectF plot) {
        float high = Math.max(200f, cuffMax * 1.1f);
        drawTitle(canvas, "袖带压（CUFF）  mmHg", plot.left + dp(4f));
        drawLegend(canvas, plot.right, dp(15f), "袖带压", COLOR_CUFF);
        drawYLabels(canvas, plot, String.format(Locale.US, "%.0f", high), "0");
        drawSeries(canvas, cuff, plot, 0f, high, COLOR_CUFF, false, Long.MAX_VALUE);
        drawSeries(canvas, cuff, plot, 0f, high, COLOR_CUFF, true, positionMs);
    }

    private void drawTemperature(Canvas canvas, RectF plot) {
        float low = tempMin;
        float high = tempMax;
        if (high <= low) {
            low -= 0.5f;
            high += 0.5f;
        } else {
            float pad = Math.max(0.3f, (high - low) * 0.15f);
            low -= pad;
            high += pad;
        }
        drawTitle(canvas, "双通道体温  °C", plot.left + dp(4f));
        float right = drawLegend(canvas, plot.right, dp(15f), "T2", COLOR_T2);
        drawLegend(canvas, right, dp(15f), "T1", COLOR_T1);
        drawYLabels(canvas, plot, String.format(Locale.US, "%.1f", high),
                String.format(Locale.US, "%.1f", low));
        drawSeries(canvas, temp1, plot, low, high, COLOR_T1, false, Long.MAX_VALUE);
        drawSeries(canvas, temp2, plot, low, high, COLOR_T2, false, Long.MAX_VALUE);
        drawSeries(canvas, temp1, plot, low, high, COLOR_T1, true, positionMs);
        drawSeries(canvas, temp2, plot, low, high, COLOR_T2, true, positionMs);
    }

    /**
     * Draws all samples at faint alpha or the prefix up to positionMs at full
     * alpha. A single point is rendered as a dot so one-shot data is visible.
     */
    private void drawSeries(Canvas canvas, List<WaveformSample> samples, RectF plot,
                            float low, float high, int color, boolean revealed, long limitMs) {
        if (samples.isEmpty()) return;
        Path path = new Path();
        int points = 0;
        float lastX = 0f;
        float lastY = 0f;
        for (WaveformSample sample : samples) {
            if (revealed && sample.getOffsetMs() > limitMs) break;
            float x = xFor(sample.getOffsetMs(), plot);
            float value = (float) sample.getValue();
            float y = yFor(value, low, high, plot);
            if (points == 0) path.moveTo(x, y); else path.lineTo(x, y);
            lastX = x;
            lastY = y;
            points++;
        }
        if (points == 0) return;
        strokePaint.setStrokeWidth(dp(2f));
        strokePaint.setColor(color);
        strokePaint.setAlpha(revealed ? 255 : 72);
        if (points == 1) {
            fillPaint.setStyle(Paint.Style.FILL);
            fillPaint.setColor(color);
            fillPaint.setAlpha(revealed ? 255 : 72);
            canvas.drawCircle(lastX, lastY, dp(3.5f), fillPaint);
            fillPaint.setAlpha(255);
        } else {
            canvas.drawPath(path, strokePaint);
        }
        strokePaint.setAlpha(255);
    }

    private void drawCursor(Canvas canvas, RectF plot) {
        float x = xFor(positionMs, plot);
        strokePaint.setStrokeWidth(dp(1.5f));
        strokePaint.setColor(COLOR_CURSOR);
        strokePaint.setAlpha(140);
        canvas.drawLine(x, plot.top, x, plot.bottom, strokePaint);
        strokePaint.setAlpha(255);
        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setColor(COLOR_CURSOR);
        canvas.drawCircle(x, plot.top, dp(3f), fillPaint);
    }

    private void drawTimeLabels(Canvas canvas, RectF plot, int height) {
        textPaint.setTypeface(android.graphics.Typeface.create("sans-serif",
                android.graphics.Typeface.NORMAL));
        textPaint.setTextSize(sp(10f));
        textPaint.setColor(COLOR_SECONDARY);
        textPaint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText("0 s", plot.left, height - dp(5f), textPaint);
        textPaint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(formatSeconds(durationMs), plot.right, height - dp(5f), textPaint);
    }

    private void drawTitle(Canvas canvas, String title, float x) {
        textPaint.setTypeface(android.graphics.Typeface.create("sans-serif",
                android.graphics.Typeface.BOLD));
        textPaint.setTextSize(sp(11f));
        textPaint.setColor(COLOR_TEXT);
        textPaint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(title, x, dp(15f), textPaint);
    }

    private void drawYLabels(Canvas canvas, RectF plot, String top, String bottom) {
        textPaint.setTypeface(android.graphics.Typeface.create("sans-serif",
                android.graphics.Typeface.NORMAL));
        textPaint.setTextSize(sp(9f));
        textPaint.setColor(COLOR_SECONDARY);
        textPaint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(top, plot.left - dp(5f), plot.top + dp(8f), textPaint);
        canvas.drawText(bottom, plot.left - dp(5f), plot.bottom + dp(2f), textPaint);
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

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled() || !hasDataForMode(mode) || durationMs <= 0L) return false;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                touchDown = true;
                dragging = false;
                touchDownX = event.getX();
                touchDownY = event.getY();
                // Do not disallow parent interception yet: a vertical swipe
                // belongs to the ScrollView, only a horizontal drag seeks.
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!touchDown) return false;
                float dx = Math.abs(event.getX() - touchDownX);
                float dy = Math.abs(event.getY() - touchDownY);
                if (!dragging && dx > touchSlop && dx > dy) {
                    dragging = true;
                    if (getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    seekFromTouch(event.getX());
                } else if (dragging) {
                    seekFromTouch(event.getX());
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (dragging) {
                    seekFromTouch(event.getX());
                } else if (touchDown
                        && Math.abs(event.getX() - touchDownX) <= touchSlop
                        && Math.abs(event.getY() - touchDownY) <= touchSlop) {
                    // A tap on the plot is also a seek.
                    seekFromTouch(event.getX());
                }
                touchDown = false;
                finishDrag();
                performClick();
                return true;
            case MotionEvent.ACTION_CANCEL:
                touchDown = false;
                finishDrag();
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }

    private void finishDrag() {
        dragging = false;
        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
    }

    private void seekFromTouch(float x) {
        float left = dp(42f);
        float right = getWidth() - dp(10f);
        if (right <= left) return;
        float fraction = Math.max(0f, Math.min(1f, (x - left) / (right - left)));
        long position = Math.round(fraction * durationMs);
        setPositionMs(position);
        if (seekListener != null) seekListener.onSeekByTouch(positionMs, durationMs);
    }

    private float xFor(long offsetMs, RectF plot) {
        if (durationMs <= 0L) return plot.centerX();
        float fraction = Math.max(0f, Math.min(1f, (float) offsetMs / (float) durationMs));
        return plot.left + plot.width() * fraction;
    }

    private static float yFor(float value, float low, float high, RectF plot) {
        if (high <= low) return plot.centerY();
        float fraction = Math.max(0f, Math.min(1f, (value - low) / (high - low)));
        return plot.bottom - plot.height() * fraction;
    }

    private static String formatSeconds(long ms) {
        return String.format(Locale.US, "%.1f s", ms / 1000f);
    }

    private static void sortByOffset(List<WaveformSample> samples) {
        Collections.sort(samples, new Comparator<WaveformSample>() {
            @Override
            public int compare(WaveformSample left, WaveformSample right) {
                int byOffset = Long.compare(left.getOffsetMs(), right.getOffsetMs());
                if (byOffset != 0) return byOffset;
                return Long.compare(left.getSampleIndex(), right.getSampleIndex());
            }
        });
    }

    private float dp(float value) {
        return value * density;
    }

    private float sp(float value) {
        return value * scaledDensity;
    }
}
