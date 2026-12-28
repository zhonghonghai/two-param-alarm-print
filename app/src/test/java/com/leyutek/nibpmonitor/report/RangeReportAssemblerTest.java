package com.leyutek.nibpmonitor.report;

import com.leyutek.nibpmonitor.config.AppConfig;
import com.leyutek.nibpmonitor.config.ConfigDefaults;
import com.leyutek.nibpmonitor.data.AlarmRecord;
import com.leyutek.nibpmonitor.data.Measurement;
import com.leyutek.nibpmonitor.data.WaveformSummary;
import com.leyutek.nibpmonitor.util.DateRanges;

import org.junit.Test;

import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class RangeReportAssemblerTest {
    private static final long D0 = DateRanges.fromPickerDate(2026, Calendar.DECEMBER, 24);
    private static final long D1 = DateRanges.addDays(D0, 1);
    private static final long D2 = DateRanges.addDays(D0, 2);
    private static final long GENERATED = 1_800_000_000_000L;
    private final RangeReportAssembler assembler = new RangeReportAssembler();

    @Test
    public void includesEndDayLastMillisecondAndExcludesDayAfterRange() {
        long lastMillisecond = DateRanges.endExclusive(D2) - 1L;
        Measurement startEdge = measurement(1L, D0, "P-EDGE",
                36.5f, true, 36.5f, true, 120, 80, 93, 70, true);
        Measurement endEdge = measurement(2L, lastMillisecond, null,
                36.6f, true, 36.5f, true, 122, 82, 95, 72, true);
        Measurement nextDay = measurement(3L, DateRanges.endExclusive(D2), null,
                36.5f, true, 36.5f, true, 120, 80, 93, 70, true);
        Measurement beforeStart = measurement(4L, D0 - 1L, null,
                36.5f, true, 36.5f, true, 120, 80, 93, 70, true);
        ReportAssemblyResult result = assembler.assemble(new RangeReportInput(
                D0, D2, Arrays.asList(endEdge, nextDay, startEdge, beforeStart),
                Collections.singletonList(alarm(1L, 2L, AlarmRecord.TYPE_TEMP_HIGH,
                        endEdge.getMeasuredAt())),
                Collections.<WaveformSummary>emptyList(),
                ConfigDefaults.create(), GENERATED));

        assertTrue(result.isSuccess());
        ReportData report = result.getReport();
        assertFalse(report.isSimulatedData());
        assertEquals(2, report.getMeasurements().size());
        assertEquals(1L, report.getMeasurements().get(0).getId());
        assertEquals(2L, report.getMeasurements().get(1).getId());
        assertEquals("2026-12-24 至 2026-12-26", report.getReportRangeLabel());
        assertEquals("NIBPMonitor 多日健康报告（2026-12-24 至 2026-12-26）",
                report.getReportTitle());
        assertTrue(report.isRangeReport());
        assertEquals(3, report.getCoveredDayCount());
        assertEquals(3, report.getDailySummaries().size());
        assertEquals(1, report.getDailySummaries().get(0).getRecordCount());
        assertEquals(0, report.getDailySummaries().get(1).getRecordCount());
        assertEquals(1, report.getDailySummaries().get(2).getRecordCount());
        assertEquals(1, report.getDailySummaries().get(2).getAlarmCount());
        assertTrue(report.getDailyOverviewText(100).contains("12-24 1 条"));
        assertTrue(report.getDailyOverviewText(100).contains("12-26 1 条"));
    }

    @Test
    public void assemblesMultiDayStatsAssessmentDailyCountsAndWaveformDigest() {
        Measurement m1 = measurement(1L, D0 + 9L * 3600_000L, "P-001",
                36.5f, true, 36.4f, true, 120, 80, 93, 55, true);
        Measurement m2 = measurement(2L, D0 + 10L * 3600_000L, "P-001",
                37.8f, true, 36.0f, false, 160, 100, 120, 90, true);
        Measurement m3 = measurement(3L, D1 + 11L * 3600_000L, null,
                36.2f, true, 36.1f, true, 0, 0, 0, 0, false);
        Measurement m4 = measurement(4L, DateRanges.endExclusive(D2) - 2L, "P-002",
                38.0f, true, 36.6f, true, 185, 115, 138, 105, true);
        Measurement outsider = measurement(99L, DateRanges.addDays(D2, 1), null,
                36.5f, true, 36.5f, true, 120, 80, 93, 70, true);
        List<AlarmRecord> alarms = Arrays.asList(
                alarm(1L, 1L, AlarmRecord.TYPE_PULSE_LOW, m1.getMeasuredAt()),
                alarm(2L, 2L, AlarmRecord.TYPE_TEMP_HIGH, m2.getMeasuredAt()),
                alarm(3L, 2L, AlarmRecord.TYPE_SYS_GRADE2, m2.getMeasuredAt()),
                alarm(4L, 2L, AlarmRecord.TYPE_DIA_GRADE2, m2.getMeasuredAt()),
                alarm(5L, 4L, AlarmRecord.TYPE_SYS_GRADE3, m4.getMeasuredAt()),
                alarm(6L, 4L, AlarmRecord.TYPE_DIA_GRADE3, m4.getMeasuredAt()),
                alarm(7L, 4L, AlarmRecord.TYPE_PULSE_HIGH, m4.getMeasuredAt()),
                alarm(8L, 99L, AlarmRecord.TYPE_TEMP_HIGH, outsider.getMeasuredAt()));
        List<WaveformSummary> waves = Arrays.asList(
                new WaveformSummary(4L, 5, 3, 2, 4_000L),
                new WaveformSummary(1L, 2, 1, 0, 1_000L),
                new WaveformSummary(99L, 9, 9, 9, 9_000L));
        AppConfig custom = ConfigDefaults.create().toBuilder().temperatureHighC(37.5).build();
        ReportAssemblyResult result = assembler.assemble(new RangeReportInput(D0, D2,
                Arrays.asList(m4, m2, outsider, m1, m3), alarms, waves,
                custom, GENERATED));

        assertTrue(result.isSuccess());
        ReportData report = result.getReport();
        assertEquals(GENERATED, report.getGeneratedAtMillis());
        assertSame(custom, report.getThresholds());
        assertEquals("多个（2 个）", report.getPatientIdLabel());
        assertEquals("NIBPMonitor 多日健康报告（2026-12-24 至 2026-12-26）",
                report.getReportTitle());
        assertEquals(4, report.getMeasurements().size());
        assertEquals(1L, report.getMeasurements().get(0).getId());
        assertEquals(4L, report.getMeasurements().get(3).getId());
        assertEquals(7, report.getAlarms().size());
        assertEquals(2, report.getWaveformSummaries().size());

        HealthStats stats = report.getStats();
        assertEquals(D0, stats.getDayStartMillis());
        assertEquals(D2, stats.getPeriodEndMillis());
        assertTrue(stats.isMultiDayPeriod());
        assertEquals(4, stats.getMeasurementCount());
        assertEquals(3, stats.getValidBloodPressureCount());
        assertEquals(7, stats.getAbnormalEventCount());
        assertEquals(3, stats.getAbnormalMeasurementCount());
        assertEquals(155.0, stats.getAverageSystolic(), 0.0001);
        assertEquals(120, stats.getMinSystolic().intValue());
        assertEquals(185, stats.getMaxSystolic().intValue());
        assertEquals(98.3333, stats.getAverageDiastolic(), 0.001);
        assertEquals(80, stats.getMinDiastolic().intValue());
        assertEquals(115, stats.getMaxDiastolic().intValue());
        assertEquals(83.3333, stats.getAveragePulseRate(), 0.001);
        assertEquals(55, stats.getMinPulseRate().intValue());
        assertEquals(105, stats.getMaxPulseRate().intValue());
        assertEquals(7, stats.getTemperatureSampleCount());
        assertEquals(36.8, stats.getAverageTemperatureC(), 0.0001);
        assertEquals(36.1, stats.getMinTemperatureC(), 0.0001);
        assertEquals(38.0, stats.getMaxTemperatureC(), 0.0001);
        assertEquals(1, stats.getSystolicGrade2Count());
        assertEquals(1, stats.getSystolicGrade3Count());
        assertEquals(1, stats.getDiastolicGrade2Count());
        assertEquals(1, stats.getDiastolicGrade3Count());
        assertEquals(4, stats.getBloodPressureAbnormalCount());
        assertEquals(1, stats.getTemperatureAbnormalCount());
        assertEquals(2, stats.getPulseAbnormalCount());

        assertEquals(HealthAssessment.Level.RETEST, report.getAssessment().getLevel());
        assertTrue(report.getAssessment().getConclusion().startsWith("所选区间共记录"));
        assertTrue(report.getAssessment().getConclusion().contains("3 级血压报警"));
        assertFalse(report.getAssessment().getConclusion().contains("当日共记录"));

        assertEquals(3, report.getDailySummaries().size());
        assertEquals(2, report.getDailySummaries().get(0).getRecordCount());
        assertEquals(4, report.getDailySummaries().get(0).getAlarmCount());
        assertEquals(1, report.getDailySummaries().get(1).getRecordCount());
        assertEquals(0, report.getDailySummaries().get(1).getAlarmCount());
        assertEquals(1, report.getDailySummaries().get(2).getRecordCount());
        assertEquals(3, report.getDailySummaries().get(2).getAlarmCount());
        assertEquals(7, report.getDetailRowCount()); // 4 measurements + 3 date-group rows

        WaveformDaySummary waveSum = report.getWaveformDaySummary();
        assertEquals(7, waveSum.getCuffCount());
        assertEquals(4, waveSum.getTemp1Count());
        assertEquals(2, waveSum.getTemp2Count());
        assertEquals(4_000L, waveSum.getLongestDurationMs());

        String overview = report.getDailyOverviewText(100);
        assertTrue(overview.contains("覆盖 3 天"));
        assertTrue(overview.contains("12-24 2 条"));
        assertTrue(overview.contains("12-25 1 条"));
        assertTrue(overview.contains("12-26 1 条"));
    }

    @Test
    public void singleDayRangeUsesSingleDayTitleAndNoExtraGroupRows() {
        Measurement m = measurement(1L, D0 + 3600_000L, null,
                36.5f, true, 36.5f, true, 120, 80, 93, 70, true);
        ReportAssemblyResult result = assembler.assemble(new RangeReportInput(
                D0, D0, Collections.singletonList(m), Collections.<AlarmRecord>emptyList(),
                Collections.<WaveformSummary>emptyList(), ConfigDefaults.create(), GENERATED));
        assertTrue(result.isSuccess());
        ReportData report = result.getReport();
        assertFalse(report.isRangeReport());
        assertEquals("NIBPMonitor 单日健康报告", report.getReportTitle());
        assertEquals(1, report.getCoveredDayCount());
        assertEquals(1, report.getDetailRowCount());
        assertEquals(D0, report.getStats().getPeriodEndMillis());
        assertTrue(report.getAssessment().getConclusion().startsWith("当日共记录"));
    }

    @Test
    public void simulatedDataMarksReportAndReplacesMedicalDisclaimer() {
        Measurement mock = measurement(1L, D0 + 3600_000L, Measurement.SIMULATED_PATIENT_ID,
                37.9f, true, 36.5f, true, 180, 110, 133, 105, true);
        ReportAssemblyResult result = assembler.assemble(new RangeReportInput(
                D0, D0, Collections.singletonList(mock),
                Collections.<AlarmRecord>emptyList(), Collections.<WaveformSummary>emptyList(),
                ConfigDefaults.create(), GENERATED));
        assertTrue(result.isSuccess());
        ReportData report = result.getReport();
        assertTrue(report.isSimulatedData());
        assertTrue(report.getDisclaimer().contains("模拟演示数据"));
        assertTrue(report.getDisclaimer().contains("不构成医疗建议"));
        assertFalse(report.getDisclaimer().contains("仅供健康管理参考，不作为临床诊断依据"));
    }

    @Test
    public void emptyOrReversedRangeReturnsExplicitResult() {
        Measurement outside = measurement(1L, D1, null,
                36.5f, true, 36.5f, true, 120, 80, 93, 70, true);
        ReportAssemblyResult empty = assembler.assemble(new RangeReportInput(
                D0, D0, Collections.singletonList(outside),
                Collections.<AlarmRecord>emptyList(), Collections.<WaveformSummary>emptyList(),
                ConfigDefaults.create(), GENERATED));
        assertEquals(ReportAssemblyResult.Status.NO_DATA, empty.getStatus());
        assertNull(empty.getReport());

        ReportAssemblyResult reversed = assembler.assemble(new RangeReportInput(
                D2, D0, Collections.singletonList(outside),
                Collections.<AlarmRecord>emptyList(), Collections.<WaveformSummary>emptyList(),
                ConfigDefaults.create(), GENERATED));
        assertEquals(ReportAssemblyResult.Status.INVALID_INPUT, reversed.getStatus());
        assertTrue(reversed.getMessage().contains("结束日期早于开始日期"));
    }

    @Test
    public void rangeAssemblyDelegatesToRangeAwareStatsProviderContract() {
        final AtomicLong capturedStart = new AtomicLong();
        final AtomicLong capturedEnd = new AtomicLong();
        final HealthStats injected = HealthStats.builder(D0).periodEndMillis(D2)
                .measurementCount(1).abnormalEventCount(9)
                .abnormalMeasurementCount(1).systolicGrade3Count(9)
                .bloodPressureAbnormalCount(9).build();
        HealthStatsProvider provider = new HealthStatsProvider() {
            @Override
            public HealthStats getStats(long dayStartMillis, List<Measurement> measurements,
                                        List<AlarmRecord> alarms, AppConfig configSnapshot) {
                throw new AssertionError("range assembler must call the range overload");
            }

            @Override
            public HealthStats getStats(long startDayMillis, long endDayMillis,
                                        List<Measurement> measurements,
                                        List<AlarmRecord> alarms, AppConfig configSnapshot) {
                capturedStart.set(startDayMillis);
                capturedEnd.set(endDayMillis);
                return injected;
            }
        };
        Measurement m = measurement(1L, D0 + 1000L, null,
                36.5f, true, 36.5f, true, 120, 80, 93, 70, true);
        ReportAssemblyResult result = new RangeReportAssembler(provider, new HealthEvaluator())
                .assemble(new RangeReportInput(D0, D2, Collections.singletonList(m),
                        Collections.<AlarmRecord>emptyList(),
                        Collections.<WaveformSummary>emptyList(), ConfigDefaults.create(), GENERATED));
        assertEquals(D0, capturedStart.get());
        assertEquals(D2, capturedEnd.get());
        assertTrue(result.isSuccess());
        assertSame(injected, result.getReport().getStats());
        assertEquals(HealthAssessment.Level.RETEST, result.getReport().getAssessment().getLevel());
    }

    private static Measurement measurement(long id, long at, String patient, float t1, boolean l1,
                                          float t2, boolean l2, int sys, int dia, int map,
                                          int pulse, boolean hasNibp) {
        return Measurement.builder().id(id).patientId(patient).measuredAt(at).createdAt(at + 1L)
                .temp1(t1).temp1Lead(l1).temp2(t2).temp2Lead(l2)
                .sys(sys).dia(dia).map(map).pulseRate(pulse).hasNibp(hasNibp).build();
    }

    private static AlarmRecord alarm(long id, long measurementId, String type, long at) {
        return AlarmRecord.builder().id(id).measurementId(measurementId).patientId(null)
                .alarmType(type).grade(0).paramValue(1).thresholdValue(1).unit("u")
                .message("mock").alarmAt(at).acknowledged(false).build();
    }
}
