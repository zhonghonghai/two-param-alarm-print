package com.leyutek.nibpmonitor.report;

import com.leyutek.nibpmonitor.config.AppConfig;
import com.leyutek.nibpmonitor.data.AlarmRecord;
import com.leyutek.nibpmonitor.data.Measurement;
import com.leyutek.nibpmonitor.data.WaveformSummary;
import com.leyutek.nibpmonitor.util.DateRanges;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Immutable, fully assembled single-day or multi-day report model consumed by
 * PDF rendering and trend analysis. The legacy single-day constructor keeps
 * previous callers/tests source-compatible: both period bounds are the same.
 */
public final class ReportData {
    public static final String DISCLAIMER = "本报告仅供健康管理参考，不作为临床诊断依据";

    private final long startDayStartMillis;
    private final long endDayStartMillis;
    private final String patientIdLabel;
    private final long generatedAtMillis;
    private final AppConfig thresholds;
    private final HealthStats stats;
    private final HealthAssessment assessment;
    private final List<Measurement> measurements;
    private final List<AlarmRecord> alarms;
    private final List<WaveformSummary> waveformSummaries;
    private final WaveformDaySummary waveformDaySummary;
    private final List<DailyReportSummary> dailySummaries;

    /** Legacy single-day constructor: period start and inclusive end are the same day. */
    public ReportData(long dayStartMillis, String patientIdLabel, long generatedAtMillis,
                      AppConfig thresholds, HealthStats stats, HealthAssessment assessment,
                      List<Measurement> measurements, List<AlarmRecord> alarms,
                      List<WaveformSummary> waveformSummaries,
                      WaveformDaySummary waveformDaySummary) {
        this(dayStartMillis, dayStartMillis, patientIdLabel, generatedAtMillis, thresholds,
                stats, assessment, measurements, alarms, waveformSummaries,
                waveformDaySummary, Collections.<DailyReportSummary>emptyList());
    }

    /** Full constructor for a single day or an inclusive local-day range. */
    public ReportData(long startDayStartMillis, long endDayStartMillis,
                      String patientIdLabel, long generatedAtMillis,
                      AppConfig thresholds, HealthStats stats, HealthAssessment assessment,
                      List<Measurement> measurements, List<AlarmRecord> alarms,
                      List<WaveformSummary> waveformSummaries,
                      WaveformDaySummary waveformDaySummary,
                      List<DailyReportSummary> dailySummaries) {
        if (endDayStartMillis < startDayStartMillis) {
            throw new IllegalArgumentException("endDayStartMillis < startDayStartMillis");
        }
        this.startDayStartMillis = startDayStartMillis;
        this.endDayStartMillis = endDayStartMillis;
        this.patientIdLabel = patientIdLabel == null ? "未登记" : patientIdLabel;
        this.generatedAtMillis = generatedAtMillis;
        this.thresholds = thresholds;
        this.stats = stats;
        this.assessment = assessment;
        this.measurements = Collections.unmodifiableList(
                new ArrayList<Measurement>(measurements));
        this.alarms = Collections.unmodifiableList(new ArrayList<AlarmRecord>(alarms));
        this.waveformSummaries = Collections.unmodifiableList(
                new ArrayList<WaveformSummary>(waveformSummaries));
        this.waveformDaySummary = waveformDaySummary;
        this.dailySummaries = Collections.unmodifiableList(
                new ArrayList<DailyReportSummary>(dailySummaries));
    }

    public long getDayStartMillis() { return startDayStartMillis; }
    public long getPeriodStartMillis() { return startDayStartMillis; }
    public long getEndDayStartMillis() { return endDayStartMillis; }
    public boolean isRangeReport() { return endDayStartMillis > startDayStartMillis; }
    public String getReportDate() { return DateRanges.formatDay(startDayStartMillis); }
    public String getReportRangeLabel() {
        return DateRanges.formatRange(startDayStartMillis, endDayStartMillis);
    }
    public String getReportTitle() {
        if (!isRangeReport()) return "NIBPMonitor 单日健康报告";
        return "NIBPMonitor 多日健康报告（" + getReportRangeLabel() + "）";
    }
    public int getCoveredDayCount() {
        return DateRanges.daysInclusive(startDayStartMillis, endDayStartMillis);
    }
    public String getPatientIdLabel() { return patientIdLabel; }
    public long getGeneratedAtMillis() { return generatedAtMillis; }
    public AppConfig getThresholds() { return thresholds; }
    public HealthStats getStats() { return stats; }
    public HealthAssessment getAssessment() { return assessment; }
    public List<Measurement> getMeasurements() { return measurements; }
    /** True when any measurement is an explicitly generated SIM-DEMO record. */
    public boolean isSimulatedData() {
        for (Measurement measurement : measurements) {
            if (measurement.isSimulated()) return true;
        }
        return false;
    }
    public List<AlarmRecord> getAlarms() { return alarms; }
    public List<WaveformSummary> getWaveformSummaries() { return waveformSummaries; }
    public WaveformDaySummary getWaveformDaySummary() { return waveformDaySummary; }
    public List<DailyReportSummary> getDailySummaries() { return dailySummaries; }
    public String getDisclaimer() {
        if (isSimulatedData()) {
            return "本报告为模拟演示数据，不是真实测量，不构成医疗建议";
        }
        return DISCLAIMER;
    }

    /**
     * Pagination detail-row count. A multi-day report adds one full-width
     * date-group row before each day's measurements; a single-day report
     * remains one row per measurement.
     */
    public int getDetailRowCount() {
        if (!isRangeReport()) return measurements.size();
        int rows = 0;
        long previousDay = Long.MIN_VALUE;
        for (Measurement measurement : measurements) {
            long day = DateRanges.startOfDay(measurement.getMeasuredAt());
            if (day != previousDay) {
                rows++;
                previousDay = day;
            }
            rows++;
        }
        return rows;
    }

    public DailyReportSummary getDailySummary(long dayStartMillis) {
        for (DailyReportSummary summary : dailySummaries) {
            if (summary.getDayStartMillis() == dayStartMillis) return summary;
        }
        return null;
    }

    /** "覆盖 N 天 · 每日记录：MM-dd N 条；..." clipped for a one-line PDF header. */
    public String getDailyOverviewText(int maxChars) {
        int days = getCoveredDayCount();
        if (dailySummaries.isEmpty()) return "覆盖 " + days + " 天";
        StringBuilder out = new StringBuilder();
        out.append("覆盖 ").append(days).append(" 天 · 每日记录：");
        int shown = 0;
        boolean truncated = false;
        for (DailyReportSummary summary : dailySummaries) {
            String part = summary.getShortDateLabel() + " " + summary.getRecordCount() + " 条";
            String separator = shown == 0 ? "" : "；";
            if (out.length() + separator.length() + part.length() + 12 > maxChars) {
                truncated = true;
                break;
            }
            out.append(separator).append(part);
            shown++;
        }
        if (truncated) {
            out.append("；…（共 ").append(dailySummaries.size()).append(" 天）");
        }
        return out.toString();
    }
}
