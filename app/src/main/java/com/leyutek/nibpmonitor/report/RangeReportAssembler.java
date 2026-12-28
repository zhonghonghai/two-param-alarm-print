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
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure single-day/range assembler (JVM-testable, no Android classes). The
 * half-open query interval is [start day 00:00, next day after inclusive end
 * 00:00). It delegates statistics to the range-aware HealthStatsProvider and
 * assessment to HealthEvaluator, and never fabricates a report for empty data.
 */
public final class RangeReportAssembler {
    private final HealthStatsProvider statsProvider;
    private final HealthEvaluator evaluator;

    public RangeReportAssembler() {
        // 分工 A 整改：单日/区间报告默认构造均使用 A 的正式统计提供方，不再有 Mock 兜底。
        this(new AuxiliaryHealthStatsProvider(), new HealthEvaluator());
    }

    public RangeReportAssembler(HealthStatsProvider statsProvider, HealthEvaluator evaluator) {
        if (statsProvider == null) throw new IllegalArgumentException("statsProvider == null");
        if (evaluator == null) throw new IllegalArgumentException("evaluator == null");
        this.statsProvider = statsProvider;
        this.evaluator = evaluator;
    }

    public ReportAssemblyResult assemble(RangeReportInput input) {
        if (input == null) return ReportAssemblyResult.invalidInput("报告输入为空");
        AppConfig config = input.getConfigSnapshot();
        if (config == null) return ReportAssemblyResult.invalidInput("缺少阈值快照，无法生成报告");
        if (input.getGeneratedAtMillis() <= 0L) {
            return ReportAssemblyResult.invalidInput("缺少报告生成时间");
        }
        final long startDay = DateRanges.startOfDay(input.getStartDayMillis());
        final long endDay = DateRanges.startOfDay(input.getEndDayMillis());
        if (endDay < startDay) {
            return ReportAssemblyResult.invalidInput("结束日期早于开始日期");
        }
        final long endExclusive = DateRanges.endExclusive(endDay);

        List<Measurement> measurements = new ArrayList<Measurement>();
        for (Measurement measurement : input.getMeasurements()) {
            long at = measurement.getMeasuredAt();
            if (at >= startDay && at < endExclusive) measurements.add(measurement);
        }
        if (measurements.isEmpty()) {
            return ReportAssemblyResult.noData("selected range has no measurements");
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

        List<WaveformSummary> waveforms = new ArrayList<WaveformSummary>();
        for (WaveformSummary summary : input.getWaveformSummaries()) {
            if (measurementIds.contains(summary.getMeasurementId())) waveforms.add(summary);
        }
        Collections.sort(waveforms, new Comparator<WaveformSummary>() {
            @Override
            public int compare(WaveformSummary left, WaveformSummary right) {
                return Long.compare(left.getMeasurementId(), right.getMeasurementId());
            }
        });

        final HealthStats stats;
        try {
            stats = statsProvider.getStats(startDay, endDay,
                    Collections.unmodifiableList(measurements),
                    Collections.unmodifiableList(alarms), config);
        } catch (RuntimeException error) {
            return ReportAssemblyResult.invalidInput("统计接口失败：" + describe(error));
        }
        if (stats == null) return ReportAssemblyResult.invalidInput("统计接口未返回结果");
        if (stats.getDayStartMillis() != startDay || stats.getPeriodEndMillis() != endDay) {
            return ReportAssemblyResult.invalidInput("统计接口返回的日期区间与报告不一致");
        }
        if (stats.getMeasurementCount() != measurements.size()) {
            return ReportAssemblyResult.invalidInput("统计接口返回的测量次数与报告明细不一致");
        }

        final HealthAssessment assessment;
        try {
            assessment = evaluator.evaluate(stats, config);
        } catch (RuntimeException error) {
            return ReportAssemblyResult.invalidInput("健康评估失败：" + describe(error));
        }

        List<DailyReportSummary> daily = buildDailySummaries(
                startDay, endDay, measurements, alarms);
        ReportData report = new ReportData(startDay, endDay, patientLabel(measurements),
                input.getGeneratedAtMillis(), config, stats, assessment, measurements,
                alarms, waveforms, WaveformDaySummary.from(waveforms), daily);
        return ReportAssemblyResult.success(report);
    }

    private static List<DailyReportSummary> buildDailySummaries(long startDay, long endDay,
                                                                List<Measurement> measurements,
                                                                List<AlarmRecord> alarms) {
        LinkedHashMap<Long, int[]> counts = new LinkedHashMap<Long, int[]>();
        long day = startDay;
        while (true) {
            counts.put(day, new int[2]);
            if (day >= endDay) break;
            long next = DateRanges.addDays(day, 1);
            if (next <= day) break;
            day = next;
        }
        Map<Long, Long> measurementDay = new HashMap<Long, Long>();
        for (Measurement measurement : measurements) {
            long measuredDay = DateRanges.startOfDay(measurement.getMeasuredAt());
            int[] record = counts.get(measuredDay);
            if (record != null) record[0]++;
            measurementDay.put(measurement.getId(), measuredDay);
        }
        for (AlarmRecord alarm : alarms) {
            Long measuredDay = measurementDay.get(alarm.getMeasurementId());
            if (measuredDay == null) continue;
            int[] alarmCount = counts.get(measuredDay);
            if (alarmCount != null) alarmCount[1]++;
        }
        List<DailyReportSummary> result = new ArrayList<DailyReportSummary>();
        for (Map.Entry<Long, int[]> entry : counts.entrySet()) {
            result.add(new DailyReportSummary(entry.getKey(), entry.getValue()[0],
                    entry.getValue()[1]));
        }
        return result;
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
