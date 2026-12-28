package com.leyutek.nibpmonitor.report;

import com.leyutek.nibpmonitor.a.report.AuxiliaryHealthStatsProvider;
import com.leyutek.nibpmonitor.config.AppConfig;
import com.leyutek.nibpmonitor.data.AlarmRecord;
import com.leyutek.nibpmonitor.data.Measurement;
import com.leyutek.nibpmonitor.data.WaveformSummary;
import com.leyutek.nibpmonitor.util.DateRanges;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Pure report assembly (JVM-testable, no Android classes). It filters rows to
 * the selected local day, delegates statistics exclusively to the injected
 * HealthStatsProvider and the assessment to HealthEvaluator, then freezes a
 * ReportData snapshot. An empty day is an explicit NO_DATA result.
 */
public final class DailyReportAssembler {
    private final HealthStatsProvider statsProvider;
    private final HealthEvaluator evaluator;

    public DailyReportAssembler() {
        // 分工 A 整改：默认兜底不再使用 Mock，统一为 A 的正式统计提供方。
        this(new AuxiliaryHealthStatsProvider(), new HealthEvaluator());
    }

    public DailyReportAssembler(HealthStatsProvider statsProvider, HealthEvaluator evaluator) {
        if (statsProvider == null) throw new IllegalArgumentException("statsProvider == null");
        if (evaluator == null) throw new IllegalArgumentException("evaluator == null");
        this.statsProvider = statsProvider;
        this.evaluator = evaluator;
    }

    public ReportAssemblyResult assemble(DailyReportInput input) {
        if (input == null) return ReportAssemblyResult.invalidInput("报告输入为空");
        AppConfig configSnapshot = input.getConfigSnapshot();
        if (configSnapshot == null) {
            return ReportAssemblyResult.invalidInput("缺少阈值快照，无法生成报告");
        }
        if (input.getGeneratedAtMillis() <= 0L) {
            return ReportAssemblyResult.invalidInput("缺少报告生成时间");
        }

        final long dayStart = DateRanges.startOfDay(input.getDayStartMillis());
        final long dayEnd = DateRanges.endExclusive(dayStart);
        List<Measurement> measurements = new ArrayList<Measurement>();
        for (Measurement measurement : input.getMeasurements()) {
            if (measurement.getMeasuredAt() >= dayStart
                    && measurement.getMeasuredAt() < dayEnd) {
                measurements.add(measurement);
            }
        }
        if (measurements.isEmpty()) {
            return ReportAssemblyResult.noData("selected day has no measurements");
        }
        Collections.sort(measurements, new Comparator<Measurement>() {
            @Override
            public int compare(Measurement left, Measurement right) {
                int byTime = Long.compare(left.getMeasuredAt(), right.getMeasuredAt());
                if (byTime != 0) return byTime;
                return Long.compare(left.getId(), right.getId());
            }
        });
        Set<Long> measurementIds = new HashSet<Long>();
        for (Measurement measurement : measurements) measurementIds.add(measurement.getId());

        List<AlarmRecord> alarms = new ArrayList<AlarmRecord>();
        for (AlarmRecord alarm : input.getAlarms()) {
            if (measurementIds.contains(alarm.getMeasurementId())) alarms.add(alarm);
        }
        Collections.sort(alarms, new Comparator<AlarmRecord>() {
            @Override
            public int compare(AlarmRecord left, AlarmRecord right) {
                int byTime = Long.compare(left.getAlarmAt(), right.getAlarmAt());
                if (byTime != 0) return byTime;
                return Long.compare(left.getId(), right.getId());
            }
        });

        List<WaveformSummary> waveformSummaries = new ArrayList<WaveformSummary>();
        for (WaveformSummary summary : input.getWaveformSummaries()) {
            if (measurementIds.contains(summary.getMeasurementId())) {
                waveformSummaries.add(summary);
            }
        }
        Collections.sort(waveformSummaries, new Comparator<WaveformSummary>() {
            @Override
            public int compare(WaveformSummary left, WaveformSummary right) {
                return Long.compare(left.getMeasurementId(), right.getMeasurementId());
            }
        });

        final HealthStats stats;
        try {
            stats = statsProvider.getStats(dayStart, Collections.unmodifiableList(measurements),
                    Collections.unmodifiableList(alarms), configSnapshot);
        } catch (RuntimeException error) {
            return ReportAssemblyResult.invalidInput("统计接口失败：" + describe(error));
        }
        if (stats == null) {
            return ReportAssemblyResult.invalidInput("统计接口未返回结果");
        }
        if (stats.getDayStartMillis() != dayStart) {
            return ReportAssemblyResult.invalidInput("统计接口返回的日期与报告日期不一致");
        }
        if (stats.getMeasurementCount() != measurements.size()) {
            return ReportAssemblyResult.invalidInput("统计接口返回的测量次数与报告明细不一致");
        }

        final HealthAssessment assessment;
        try {
            assessment = evaluator.evaluate(stats, configSnapshot);
        } catch (RuntimeException error) {
            return ReportAssemblyResult.invalidInput("健康评估失败：" + describe(error));
        }

        ReportData report = new ReportData(
                dayStart, patientLabel(measurements), input.getGeneratedAtMillis(),
                configSnapshot, stats, assessment, measurements, alarms, waveformSummaries,
                WaveformDaySummary.from(waveformSummaries));
        return ReportAssemblyResult.success(report);
    }

    private static String patientLabel(List<Measurement> measurements) {
        LinkedHashSet<String> ids = new LinkedHashSet<String>();
        for (Measurement measurement : measurements) {
            String id = measurement.getPatientId();
            if (id != null && id.trim().length() > 0) ids.add(id.trim());
        }
        if (ids.isEmpty()) return "未登记";
        if (ids.size() == 1) return ids.iterator().next();
        return "多个（" + ids.size() + " 个）";
    }

    private static String describe(Throwable error) {
        if (error == null) return "未知错误";
        return error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
    }
}
