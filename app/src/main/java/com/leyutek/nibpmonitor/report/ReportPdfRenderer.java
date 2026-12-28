package com.leyutek.nibpmonitor.report;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;

import com.leyutek.nibpmonitor.config.AppConfig;
import com.leyutek.nibpmonitor.data.AlarmRecord;
import com.leyutek.nibpmonitor.data.Measurement;
import com.leyutek.nibpmonitor.util.AlarmLabels;
import com.leyutek.nibpmonitor.util.DateRanges;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Self-drawn A4 PDF via android.graphics.pdf.PdfDocument. All page/row
 * assignment comes from the pure ReportPagination plan; this class only maps
 * those plans to Canvas drawing. Chinese uses the platform sans-serif fallback
 * so no font asset or third-party library is required.
 */
public final class ReportPdfRenderer {
    private static final float MARGIN = 36f;
    private static final float CONTENT_WIDTH = ReportPagination.PAGE_WIDTH - 2f * MARGIN;
    private static final int COLOR_NAVY = Color.rgb(14, 59, 82);
    private static final int COLOR_PRIMARY = Color.rgb(10, 110, 146);
    private static final int COLOR_TEXT = Color.rgb(27, 43, 54);
    private static final int COLOR_SECONDARY = Color.rgb(90, 108, 121);
    private static final int COLOR_BORDER = Color.rgb(197, 209, 218);
    private static final int COLOR_LIGHT_GRID = Color.rgb(227, 234, 239);
    private static final int COLOR_SUCCESS = Color.rgb(30, 107, 77);
    private static final int COLOR_WARNING = Color.rgb(138, 90, 0);
    private static final int COLOR_ERROR = Color.rgb(166, 27, 27);
    private static final int COLOR_TABLE_HEAD = Color.rgb(229, 239, 245);
    private static final int COLOR_ROW_TINT = Color.rgb(251, 253, 254);

    private static final int[] DETAIL_COLUMN_OFFSETS = {0, 26, 72, 120, 168, 250, 288, 330};
    private static final int[] DETAIL_COLUMN_WIDTHS = {26, 46, 48, 48, 82, 38, 42, 193};
    private static final String[] DETAIL_HEADERS = {
            "序号", "时间", "T1 ℃", "T2 ℃", "血压 mmHg", "MAP", "脉率", "报警摘要"
    };
    private static final int[] RANGE_DETAIL_COLUMN_OFFSETS =
            {0, 22, 66, 106, 150, 194, 270, 304, 340};
    private static final int[] RANGE_DETAIL_COLUMN_WIDTHS =
            {22, 44, 40, 44, 44, 76, 34, 36, 183};
    private static final String[] RANGE_DETAIL_HEADERS = {
            "序号", "日期", "时间", "T1 ℃", "T2 ℃", "血压 mmHg", "MAP", "脉率", "报警摘要"
    };
    private static final int[] ALARM_COLUMN_OFFSETS = {0, 42, 130, 158, 204, 250, 290};
    private static final int[] ALARM_COLUMN_WIDTHS = {42, 88, 28, 46, 46, 40, 233};
    private static final int[] RANGE_ALARM_COLUMN_OFFSETS =
            {0, 64, 146, 174, 220, 266, 306};
    private static final int[] RANGE_ALARM_COLUMN_WIDTHS =
            {64, 82, 28, 46, 46, 40, 217};
    private static final String[] ALARM_HEADERS = {
            "时间", "类型", "分级", "参数值", "阈值", "单位", "说明"
    };

    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private ReportPdfRenderer() {
        linePaint.setStyle(Paint.Style.STROKE);
        fillPaint.setStyle(Paint.Style.FILL);
    }

    /** Renders and writes the complete PDF to {@code out}; the caller closes it. */
    public static void write(ReportData data, OutputStream out) throws IOException {
        if (data == null) throw new IllegalArgumentException("data == null");
        if (out == null) throw new IllegalArgumentException("out == null");
        new ReportPdfRenderer().render(data, out);
    }

    private void render(ReportData data, OutputStream out) throws IOException {
        List<DetailEntry> detailEntries = buildDetailEntries(data);
        ReportPagination.Plan plan = ReportPagination.plan(
                detailEntries.size(), data.getAlarms().size(),
                data.isRangeReport() ? ReportPagination.a4RangeLayout()
                        : ReportPagination.a4Layout());
        Map<Long, List<AlarmRecord>> alarmsByMeasurement = groupAlarms(data.getAlarms());
        PdfDocument document = new PdfDocument();
        try {
            for (ReportPagination.PagePlan pagePlan : plan.getPages()) {
                PdfDocument.PageInfo info = new PdfDocument.PageInfo.Builder(
                        ReportPagination.PAGE_WIDTH, ReportPagination.PAGE_HEIGHT,
                        pagePlan.getPageNumber()).create();
                PdfDocument.Page page = document.startPage(info);
                Canvas canvas = page.getCanvas();
                drawHeader(canvas, data);
                drawPageContent(canvas, data, pagePlan, alarmsByMeasurement, detailEntries);
                drawFooter(canvas, pagePlan.getPageNumber(), plan.getTotalPages(),
                        data.isSimulatedData());
                document.finishPage(page);
            }
            document.writeTo(out);
            out.flush();
        } finally {
            document.close();
        }
    }

    private void drawPageContent(Canvas canvas, ReportData data, ReportPagination.PagePlan plan,
                                 Map<Long, List<AlarmRecord>> alarmsByMeasurement,
                                 List<DetailEntry> detailEntries) {
        float y = ReportPagination.CONTENT_TOP;
        boolean range = data.isRangeReport();
        if (plan.hasFrontMatter()) {
            drawIntro(canvas, data, y);
            y += range ? ReportPagination.RANGE_INTRO_HEIGHT
                    : ReportPagination.INTRO_HEIGHT;
        }

        if (plan.hasDetailsHeading()) {
            String detailHeading;
            if (range) {
                detailHeading = plan.getDetailStart() > 0
                        ? "四、测量明细（按日分组·续）" : "四、测量明细（按日分组）";
            } else {
                detailHeading = plan.getDetailStart() > 0
                        ? "四、测量明细（续）" : "四、测量明细";
            }
            drawSectionHeading(canvas, y, detailHeading);
            y += ReportPagination.DETAIL_HEADING_HEIGHT;
            drawDetailHeader(canvas, y, range);
            y += ReportPagination.DETAIL_HEADER_HEIGHT;
            for (int i = plan.getDetailStart(); i < plan.getDetailEnd(); i++) {
                DetailEntry entry = detailEntries.get(i);
                if (entry.measurement == null) {
                    drawDetailGroupRow(canvas, y, entry.groupLabel);
                } else {
                    drawDetailRow(canvas, y, i, entry.measurementIndex,
                            entry.measurement, alarmsByMeasurement, range);
                }
                y += ReportPagination.DETAIL_ROW_HEIGHT;
            }
        }

        if (plan.hasAlarmsHeading()) {
            if (plan.hasGapBeforeAlarms()) y += ReportPagination.SECTION_GAP;
            drawSectionHeading(canvas, y, plan.getAlarmStart() > 0
                    ? "五、报警 / 异常列表（续）" : "五、报警 / 异常列表");
            y += ReportPagination.ALARM_HEADING_HEIGHT;
            drawAlarmHeader(canvas, y, range);
            y += ReportPagination.ALARM_HEADER_HEIGHT;
            for (int i = plan.getAlarmStart(); i < plan.getAlarmEnd(); i++) {
                if (data.getAlarms().isEmpty()) {
                    drawEmptyAlarmRow(canvas, y, range);
                } else {
                    drawAlarmRow(canvas, y, data.getAlarms().get(i), range);
                }
                y += ReportPagination.ALARM_ROW_HEIGHT;
            }
        }

        if (plan.hasDisclaimer()) {
            if (plan.hasGapBeforeDisclaimer()) y += ReportPagination.SECTION_GAP;
            drawDisclaimer(canvas, y, data.getDisclaimer());
        }
    }

    private void drawHeader(Canvas canvas, ReportData data) {
        setText(10.3f, true, COLOR_NAVY, Paint.Align.LEFT);
        if (data.isSimulatedData()) {
            setText(10.3f, true, COLOR_ERROR, Paint.Align.LEFT);
            canvas.drawText("NIBPMonitor · 模拟演示报告（非真实测量）",
                    MARGIN, 32f, textPaint);
        } else {
            canvas.drawText(data.isRangeReport()
                    ? "NIBPMonitor · 多日健康报告" : "NIBPMonitor · 单日健康报告",
                    MARGIN, 32f, textPaint);
        }
        float right = ReportPagination.PAGE_WIDTH - MARGIN;
        if (data.isRangeReport()) {
            drawFitted(canvas, "报告区间  " + data.getReportRangeLabel(), right, 32f,
                    300f, 9f, false, COLOR_SECONDARY, Paint.Align.RIGHT);
        } else {
            setText(9f, false, COLOR_SECONDARY, Paint.Align.RIGHT);
            canvas.drawText("报告日期  " + data.getReportDate(), right, 32f, textPaint);
        }
        drawHorizontalLine(canvas, 46f, COLOR_BORDER, 1f);
    }

    private void drawFooter(Canvas canvas, int pageNumber, int totalPages, boolean simulated) {
        drawHorizontalLine(canvas, 804f, COLOR_BORDER, 1f);
        setText(8f, false, simulated ? COLOR_WARNING : COLOR_SECONDARY, Paint.Align.LEFT);
        canvas.drawText(simulated ? "NIBPMonitor · 模拟演示数据 · 非真实测量"
                : "NIBPMonitor · 应用私有报告", MARGIN, 821f, textPaint);
        setText(8.3f, false, COLOR_SECONDARY, Paint.Align.RIGHT);
        canvas.drawText("第 " + pageNumber + " 页 / 共 " + totalPages + " 页",
                ReportPagination.PAGE_WIDTH - MARGIN, 821f, textPaint);
    }

    private void drawIntro(Canvas canvas, ReportData data, float startY) {
        float y = startY;
        boolean range = data.isRangeReport();
        drawTitleBlock(canvas, data, y);
        y += (range ? 54f : 42f) + 10f;
        drawThresholds(canvas, data.getThresholds(), y);
        y += 68f + 10f;
        drawStats(canvas, data, y);
        y += 146f + 10f;
        drawAssessment(canvas, data, y);
        y += 76f + 12f;
        // The exact sum is the shared pure constant used by ReportPagination.
        int expectedHeight = range ? ReportPagination.RANGE_INTRO_HEIGHT
                : ReportPagination.INTRO_HEIGHT;
        if (Math.abs((y - startY) - expectedHeight) > 0.001f) {
            throw new IllegalStateException("intro layout height drifted from pagination");
        }
    }

    private void drawTitleBlock(Canvas canvas, ReportData data, float y) {
        String title = data.isSimulatedData()
                ? data.getReportTitle() + "（模拟演示 · 非真实测量）"
                : data.getReportTitle();
        if (data.isRangeReport()) {
            drawFitted(canvas, title, MARGIN, y + 22f, CONTENT_WIDTH,
                    20f, true, COLOR_NAVY, Paint.Align.LEFT);
            String info = "报告区间：" + data.getReportRangeLabel()
                    + "    患者ID：" + data.getPatientIdLabel()
                    + "    生成时间：" + DateRanges.formatDateTime(data.getGeneratedAtMillis());
            drawFitted(canvas, info, MARGIN, y + 39f, CONTENT_WIDTH, 9.4f, false,
                    COLOR_SECONDARY, Paint.Align.LEFT);
            drawFitted(canvas, data.getDailyOverviewText(100), MARGIN, y + 52f,
                    CONTENT_WIDTH, 8.2f, false, COLOR_PRIMARY, Paint.Align.LEFT);
            return;
        }
        if (data.isSimulatedData()) {
            drawFitted(canvas, title, MARGIN, y + 22f, CONTENT_WIDTH,
                    20f, true, COLOR_NAVY, Paint.Align.LEFT);
        } else {
            setText(23f, true, COLOR_NAVY, Paint.Align.LEFT);
            canvas.drawText("NIBPMonitor 单日健康报告", MARGIN, y + 22f, textPaint);
        }
        String info = "报告日期：" + data.getReportDate()
                + "    患者ID：" + data.getPatientIdLabel()
                + "    生成时间：" + DateRanges.formatDateTime(data.getGeneratedAtMillis());
        drawFitted(canvas, info, MARGIN, y + 39f, CONTENT_WIDTH, 9.4f, false,
                COLOR_SECONDARY, Paint.Align.LEFT);
    }

    private void drawThresholds(Canvas canvas, AppConfig config, float y) {
        drawSectionHeading(canvas, y, "一、阈值快照");
        setText(9.2f, false, COLOR_TEXT, Paint.Align.LEFT);
        canvas.drawText(String.format(Locale.US, "体温：低限 %.1f °C / 高限 %.1f °C",
                config.getTemperatureLowC(), config.getTemperatureHighC()),
                MARGIN, y + 31f, textPaint);
        canvas.drawText(String.format(Locale.US,
                "收缩压分级起算（mmHg）：1级 ≥ %d   2级 ≥ %d   3级 ≥ %d",
                config.getSystolicGrade1MinMmHg(), config.getSystolicGrade2MinMmHg(),
                config.getSystolicGrade3MinMmHg()), MARGIN, y + 46f, textPaint);
        drawFitted(canvas, String.format(Locale.US,
                "舒张压分级起算（mmHg）：1级 ≥ %d   2级 ≥ %d   3级 ≥ %d   ·   脉率：%d–%d 次/分",
                config.getDiastolicGrade1MinMmHg(), config.getDiastolicGrade2MinMmHg(),
                config.getDiastolicGrade3MinMmHg(), config.getPulseLowBpm(),
                config.getPulseHighBpm()), MARGIN, y + 61f, CONTENT_WIDTH, 9.2f, false,
                COLOR_TEXT, Paint.Align.LEFT);
    }

    private void drawStats(Canvas canvas, ReportData data, float y) {
        HealthStats s = data.getStats();
        drawSectionHeading(canvas, y,
                data.isRangeReport() ? "二、区间统计摘要" : "二、统计摘要");
        setText(9f, false, COLOR_TEXT, Paint.Align.LEFT);
        canvas.drawText(String.format(Locale.US,
                "测量次数 %d 次  ·  有效血压 %d 次  ·  报警/异常事件 %d 条",
                s.getMeasurementCount(), s.getValidBloodPressureCount(),
                s.getAbnormalEventCount()), MARGIN, y + 32f, textPaint);

        setText(8.4f, true, COLOR_SECONDARY, Paint.Align.LEFT);
        canvas.drawText("指标", MARGIN + 8f, y + 47f, textPaint);
        drawRightText(canvas, "平均", 230f, y + 47f);
        drawRightText(canvas, "最低", 345f, y + 47f);
        drawRightText(canvas, "最高", 470f, y + 47f);
        drawHorizontalLineAt(canvas, y + 51f, MARGIN + 8f,
                ReportPagination.PAGE_WIDTH - MARGIN - 8f, COLOR_LIGHT_GRID, 0.7f);

        drawMetricRow(canvas, y + 60f, "收缩压 (mmHg)", formatDouble(s.getAverageSystolic(), "%.1f"),
                formatInteger(s.getMinSystolic()), formatInteger(s.getMaxSystolic()));
        drawMetricRow(canvas, y + 73f, "舒张压 (mmHg)", formatDouble(s.getAverageDiastolic(), "%.1f"),
                formatInteger(s.getMinDiastolic()), formatInteger(s.getMaxDiastolic()));
        drawMetricRow(canvas, y + 86f, "脉率 (次/分)", formatDouble(s.getAveragePulseRate(), "%.1f"),
                formatInteger(s.getMinPulseRate()), formatInteger(s.getMaxPulseRate()));
        drawMetricRow(canvas, y + 99f, "体温 (°C)", formatDouble(s.getAverageTemperatureC(), "%.1f"),
                formatDouble(s.getMinTemperatureC(), "%.1f"),
                formatDouble(s.getMaxTemperatureC(), "%.1f"));

        drawFitted(canvas, String.format(Locale.US,
                "血压分级报警条目：收缩压 1级 %d / 2级 %d / 3级 %d；舒张压 1级 %d / 2级 %d / 3级 %d",
                s.getSystolicGrade1Count(), s.getSystolicGrade2Count(), s.getSystolicGrade3Count(),
                s.getDiastolicGrade1Count(), s.getDiastolicGrade2Count(),
                s.getDiastolicGrade3Count()), MARGIN, y + 114f, CONTENT_WIDTH, 8.7f, false,
                COLOR_TEXT, Paint.Align.LEFT);
        drawFitted(canvas, String.format(Locale.US,
                "体温异常 %d 条  ·  脉率异常 %d 条  ·  血压异常 %d 条",
                s.getTemperatureAbnormalCount(), s.getPulseAbnormalCount(),
                s.getBloodPressureAbnormalCount()), MARGIN, y + 127f, CONTENT_WIDTH, 8.7f, false,
                COLOR_TEXT, Paint.Align.LEFT);
        WaveformDaySummary w = data.getWaveformDaySummary();
        drawFitted(canvas, String.format(Locale.US,
                "波形摘要：CUFF %d 点  ·  TEMP1 %d 点  ·  TEMP2 %d 点  ·  最长回放 %.1f 秒",
                w.getCuffCount(), w.getTemp1Count(), w.getTemp2Count(),
                w.getLongestDurationMs() / 1000.0), MARGIN, y + 140f, CONTENT_WIDTH, 8.7f,
                false, COLOR_TEXT, Paint.Align.LEFT);
    }

    private void drawMetricRow(Canvas canvas, float baseline, String label,
                               String average, String minimum, String maximum) {
        setText(8.8f, false, COLOR_TEXT, Paint.Align.LEFT);
        canvas.drawText(label, MARGIN + 8f, baseline, textPaint);
        setText(8.8f, false, COLOR_TEXT, Paint.Align.RIGHT);
        canvas.drawText(average, 230f, baseline, textPaint);
        canvas.drawText(minimum, 345f, baseline, textPaint);
        canvas.drawText(maximum, 470f, baseline, textPaint);
    }

    private void drawAssessment(Canvas canvas, ReportData data, float y) {
        HealthAssessment assessment = data.getAssessment();
        drawSectionHeading(canvas, y,
                data.isRangeReport() ? "三、区间健康评估" : "三、健康评估");
        if (data.isSimulatedData()) {
            setText(11f, true, COLOR_WARNING, Paint.Align.LEFT);
            canvas.drawText("模拟演示数据：不进行健康评估，不提供医疗建议。",
                    MARGIN, y + 32f, textPaint);
            return;
        }
        int color = assessment.getLevel() == HealthAssessment.Level.NORMAL
                ? COLOR_SUCCESS
                : (assessment.getLevel() == HealthAssessment.Level.RETEST
                ? COLOR_ERROR : COLOR_WARNING);
        setText(12f, true, color, Paint.Align.LEFT);
        canvas.drawText("评估分档：" + assessment.getLevel().getLabel(),
                MARGIN, y + 32f, textPaint);
        drawFitted(canvas, assessment.getConclusion(), MARGIN, y + 48f,
                CONTENT_WIDTH, 9.2f, false, COLOR_TEXT, Paint.Align.LEFT);
        setText(8.7f, false, COLOR_SECONDARY, Paint.Align.LEFT);
        List<String> advice = wrapLimited(assessment.getAdvice(), CONTENT_WIDTH, 2);
        for (int i = 0; i < advice.size(); i++) {
            canvas.drawText(advice.get(i), MARGIN, y + 62f + i * 12f, textPaint);
        }
    }

    private void drawDetailHeader(Canvas canvas, float y, boolean range) {
        fillPaint.setColor(COLOR_TABLE_HEAD);
        canvas.drawRect(MARGIN, y, MARGIN + CONTENT_WIDTH,
                y + ReportPagination.DETAIL_HEADER_HEIGHT, fillPaint);
        int[] offsets = range ? RANGE_DETAIL_COLUMN_OFFSETS : DETAIL_COLUMN_OFFSETS;
        int[] widths = range ? RANGE_DETAIL_COLUMN_WIDTHS : DETAIL_COLUMN_WIDTHS;
        String[] headers = range ? RANGE_DETAIL_HEADERS : DETAIL_HEADERS;
        setText(7.8f, true, COLOR_NAVY, Paint.Align.LEFT);
        for (int i = 0; i < headers.length; i++) {
            drawFitted(canvas, headers[i], MARGIN + offsets[i] + 2f,
                    y + 13f, widths[i] - 4f, 7.8f, true, COLOR_NAVY,
                    Paint.Align.LEFT);
        }
    }

    private void drawDetailGroupRow(Canvas canvas, float y, String groupLabel) {
        fillPaint.setColor(COLOR_TABLE_HEAD);
        canvas.drawRect(MARGIN, y, MARGIN + CONTENT_WIDTH,
                y + ReportPagination.DETAIL_ROW_HEIGHT, fillPaint);
        drawFitted(canvas, groupLabel, MARGIN + 8f, y + 15.5f,
                CONTENT_WIDTH - 16f, 8.8f, true, COLOR_NAVY, Paint.Align.LEFT);
        drawHorizontalLineAt(canvas, y + 23.6f, MARGIN, MARGIN + CONTENT_WIDTH,
                COLOR_LIGHT_GRID, 0.6f);
    }

    private void drawDetailRow(Canvas canvas, float y, int displayIndex, int measurementIndex,
                               Measurement m,
                               Map<Long, List<AlarmRecord>> alarmsByMeasurement,
                               boolean range) {
        if ((displayIndex & 1) == 1) {
            fillPaint.setColor(COLOR_ROW_TINT);
            canvas.drawRect(MARGIN, y, MARGIN + CONTENT_WIDTH,
                    y + ReportPagination.DETAIL_ROW_HEIGHT, fillPaint);
        }
        String[] values;
        int[] offsets;
        int[] widths;
        if (range) {
            values = new String[]{
                    String.valueOf(measurementIndex + 1),
                    DateRanges.formatMonthDay(m.getMeasuredAt()),
                    DateRanges.formatTime(m.getMeasuredAt()),
                    temperature(m.getTemp1(), m.isTemp1Lead()),
                    temperature(m.getTemp2(), m.isTemp2Lead()),
                    m.hasNibp() ? m.getSys() + "/" + m.getDia() : "--",
                    m.hasNibp() ? String.valueOf(m.getMap()) : "--",
                    m.hasNibp() ? String.valueOf(m.getPulseRate()) : "--",
                    AlarmLabels.summary(alarmsByMeasurement.get(m.getId()))
            };
            offsets = RANGE_DETAIL_COLUMN_OFFSETS;
            widths = RANGE_DETAIL_COLUMN_WIDTHS;
        } else {
            values = new String[]{
                    String.valueOf(measurementIndex + 1),
                    DateRanges.formatTime(m.getMeasuredAt()),
                    temperature(m.getTemp1(), m.isTemp1Lead()),
                    temperature(m.getTemp2(), m.isTemp2Lead()),
                    m.hasNibp() ? m.getSys() + "/" + m.getDia() : "--",
                    m.hasNibp() ? String.valueOf(m.getMap()) : "--",
                    m.hasNibp() ? String.valueOf(m.getPulseRate()) : "--",
                    AlarmLabels.summary(alarmsByMeasurement.get(m.getId()))
            };
            offsets = DETAIL_COLUMN_OFFSETS;
            widths = DETAIL_COLUMN_WIDTHS;
        }
        for (int i = 0; i < values.length; i++) {
            int color = i == values.length - 1 && alarmsByMeasurement.containsKey(m.getId())
                    ? COLOR_ERROR : COLOR_TEXT;
            drawFitted(canvas, values[i], MARGIN + offsets[i] + 2f,
                    y + 15.5f, widths[i] - 4f, 8.2f, false, color,
                    Paint.Align.LEFT);
        }
        drawHorizontalLineAt(canvas, y + 23.6f, MARGIN, MARGIN + CONTENT_WIDTH,
                COLOR_LIGHT_GRID, 0.6f);
    }

    private void drawAlarmHeader(Canvas canvas, float y, boolean range) {
        fillPaint.setColor(COLOR_TABLE_HEAD);
        canvas.drawRect(MARGIN, y, MARGIN + CONTENT_WIDTH,
                y + ReportPagination.ALARM_HEADER_HEIGHT, fillPaint);
        int[] offsets = range ? RANGE_ALARM_COLUMN_OFFSETS : ALARM_COLUMN_OFFSETS;
        int[] widths = range ? RANGE_ALARM_COLUMN_WIDTHS : ALARM_COLUMN_WIDTHS;
        for (int i = 0; i < ALARM_HEADERS.length; i++) {
            drawFitted(canvas, ALARM_HEADERS[i], MARGIN + offsets[i] + 2f,
                    y + 13f, widths[i] - 4f, 7.8f, true, COLOR_NAVY,
                    Paint.Align.LEFT);
        }
    }

    private void drawEmptyAlarmRow(Canvas canvas, float y, boolean range) {
        setText(8.8f, false, COLOR_SECONDARY, Paint.Align.LEFT);
        canvas.drawText(range ? "所选区间未记录报警或异常事件。"
                : "当日未记录报警或异常事件。", MARGIN + 8f, y + 18f, textPaint);
        drawHorizontalLineAt(canvas, y + 27.6f, MARGIN, MARGIN + CONTENT_WIDTH,
                COLOR_LIGHT_GRID, 0.6f);
    }

    private void drawAlarmRow(Canvas canvas, float y, AlarmRecord alarm, boolean range) {
        int[] offsets = range ? RANGE_ALARM_COLUMN_OFFSETS : ALARM_COLUMN_OFFSETS;
        int[] widths = range ? RANGE_ALARM_COLUMN_WIDTHS : ALARM_COLUMN_WIDTHS;
        String time = range
                ? DateRanges.formatMonthDay(alarm.getAlarmAt()) + " "
                + DateRanges.formatTime(alarm.getAlarmAt()).substring(0, 5)
                : DateRanges.formatTime(alarm.getAlarmAt());
        String[] values = new String[]{
                time,
                AlarmLabels.displayName(alarm.getAlarmType()),
                AlarmLabels.gradeLabel(alarm.getGrade()),
                formatNumber(alarm.getParamValue()),
                formatNumber(alarm.getThresholdValue()),
                alarm.getUnit()
        };
        for (int i = 0; i < values.length; i++) {
            drawFitted(canvas, values[i], MARGIN + offsets[i] + 2f,
                    y + 17.5f, widths[i] - 4f, 7.8f, false, COLOR_TEXT,
                    Paint.Align.LEFT);
        }
        setText(7.5f, false, COLOR_TEXT, Paint.Align.LEFT);
        float messageX = MARGIN + offsets[6] + 2f;
        List<String> lines = wrapLimited(alarm.getMessage(), widths[6] - 5f, 2);
        if (lines.size() <= 1) {
            if (!lines.isEmpty()) {
                canvas.drawText(lines.get(0), messageX, y + 17.5f, textPaint);
            }
        } else {
            for (int i = 0; i < lines.size(); i++) {
                canvas.drawText(lines.get(i), messageX, y + 11.5f + i * 11.5f, textPaint);
            }
        }
        drawHorizontalLineAt(canvas, y + 27.6f, MARGIN, MARGIN + CONTENT_WIDTH,
                COLOR_LIGHT_GRID, 0.6f);
    }

    private void drawDisclaimer(Canvas canvas, float y, String disclaimer) {
        drawHorizontalLineAt(canvas, y + 1f, MARGIN, MARGIN + CONTENT_WIDTH, COLOR_BORDER, 0.8f);
        setText(10.5f, true, COLOR_NAVY, Paint.Align.LEFT);
        canvas.drawText("免责声明", MARGIN, y + 16f, textPaint);
        drawFitted(canvas, disclaimer, MARGIN, y + 32f, CONTENT_WIDTH, 9.5f, false,
                COLOR_SECONDARY, Paint.Align.LEFT);
    }

    private void drawSectionHeading(Canvas canvas, float y, String text) {
        setText(12.5f, true, COLOR_NAVY, Paint.Align.LEFT);
        canvas.drawText(text, MARGIN, y + 13f, textPaint);
    }

    private void drawRightText(Canvas canvas, String text, float right, float baseline) {
        textPaint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(text, right, baseline, textPaint);
    }

    private void setText(float size, boolean bold, int color, Paint.Align align) {
        textPaint.setTextSize(size);
        textPaint.setTypeface(Typeface.create("sans-serif",
                bold ? Typeface.BOLD : Typeface.NORMAL));
        textPaint.setColor(color);
        textPaint.setTextAlign(align);
    }

    /** Draws one line, shrinking slightly then ellipsizing if a value is long. */
    private void drawFitted(Canvas canvas, String text, float x, float baseline,
                            float maxWidth, float size, boolean bold, int color,
                            Paint.Align align) {
        if (text == null) text = "";
        setText(size, bold, color, align);
        float fittedSize = size;
        while (fittedSize > 6.2f && textPaint.measureText(text) > maxWidth) {
            fittedSize -= 0.25f;
            textPaint.setTextSize(fittedSize);
        }
        String fitted = textPaint.measureText(text) > maxWidth
                ? ellipsize(textPaint, text, maxWidth) : text;
        canvas.drawText(fitted, x, baseline, textPaint);
    }

    private List<String> wrapLimited(String text, float maxWidth, int maxLines) {
        List<String> lines = new ArrayList<String>();
        String remaining = text == null ? "" : text.trim();
        while (remaining.length() > 0 && lines.size() < maxLines) {
            int count = textPaint.breakText(remaining, true, maxWidth, null);
            if (count <= 0) break;
            if (lines.size() == maxLines - 1 && count < remaining.length()) {
                lines.add(ellipsize(textPaint, remaining, maxWidth));
                remaining = "";
            } else {
                lines.add(remaining.substring(0, count).trim());
                remaining = remaining.substring(count).trim();
            }
        }
        return lines;
    }

    private static String ellipsize(Paint paint, String text, float maxWidth) {
        String ellipsis = "…";
        if (paint.measureText(ellipsis) > maxWidth) return "";
        int end = text.length();
        while (end > 0 && paint.measureText(text, 0, end) + paint.measureText(ellipsis) > maxWidth) {
            end--;
        }
        return text.substring(0, end) + ellipsis;
    }

    private void drawHorizontalLine(Canvas canvas, float y, int color, float width) {
        drawHorizontalLineAt(canvas, y, MARGIN, ReportPagination.PAGE_WIDTH - MARGIN,
                color, width);
    }

    private void drawHorizontalLineAt(Canvas canvas, float y, float startX, float endX,
                                      int color, float width) {
        linePaint.setColor(color);
        linePaint.setStrokeWidth(width);
        canvas.drawLine(startX, y, endX, y, linePaint);
    }

    /**
     * Expands multi-day measurements into table display rows: one full-width
     * date-group row per day followed by that day's measurement rows. The pure
     * paginator receives only this row count, so page breaks and page numbers
     * are planned exactly as for single-day reports.
     */
    private static List<DetailEntry> buildDetailEntries(ReportData data) {
        List<DetailEntry> entries = new ArrayList<DetailEntry>();
        long previousDay = Long.MIN_VALUE;
        int measurementIndex = 0;
        for (Measurement measurement : data.getMeasurements()) {
            long day = DateRanges.startOfDay(measurement.getMeasuredAt());
            if (data.isRangeReport() && day != previousDay) {
                DailyReportSummary summary = data.getDailySummary(day);
                String label = summary != null ? summary.getGroupLabel()
                        : DateRanges.formatDay(day);
                entries.add(DetailEntry.group(label));
                previousDay = day;
            }
            entries.add(DetailEntry.measurement(measurementIndex, measurement));
            measurementIndex++;
        }
        return entries;
    }

    private static final class DetailEntry {
        final String groupLabel;
        final int measurementIndex;
        final Measurement measurement;

        private DetailEntry(String groupLabel, int measurementIndex, Measurement measurement) {
            this.groupLabel = groupLabel;
            this.measurementIndex = measurementIndex;
            this.measurement = measurement;
        }

        static DetailEntry group(String label) {
            return new DetailEntry(label, -1, null);
        }

        static DetailEntry measurement(int index, Measurement measurement) {
            return new DetailEntry(null, index, measurement);
        }
    }

    private static Map<Long, List<AlarmRecord>> groupAlarms(List<AlarmRecord> alarms) {
        Map<Long, List<AlarmRecord>> result = new HashMap<Long, List<AlarmRecord>>();
        for (AlarmRecord alarm : alarms) {
            Long id = alarm.getMeasurementId();
            List<AlarmRecord> list = result.get(id);
            if (list == null) {
                list = new ArrayList<AlarmRecord>();
                result.put(id, list);
            }
            list.add(alarm);
        }
        return result;
    }

    private static String temperature(float value, boolean leadOn) {
        if (!leadOn) return "脱落";
        return String.format(Locale.US, "%.1f", value);
    }

    private static String formatDouble(Double value, String pattern) {
        return value == null ? "--" : String.format(Locale.US, pattern, value);
    }

    private static String formatInteger(Integer value) {
        return value == null ? "--" : String.valueOf(value);
    }

    private static String formatNumber(double value) {
        if (Math.abs(value - Math.rint(value)) < 0.0001) {
            return String.valueOf(Math.round(value));
        }
        return String.format(Locale.US, "%.1f", value);
    }
}
