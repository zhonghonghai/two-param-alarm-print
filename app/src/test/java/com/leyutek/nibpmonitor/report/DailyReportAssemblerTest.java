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
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class DailyReportAssemblerTest {
    private static final long DAY = DateRanges.fromPickerDate(2026, Calendar.NOVEMBER, 27);
    private static final long GENERATED = 1_800_000_000_000L;
    private final DailyReportAssembler assembler = new DailyReportAssembler();

    @Test
    public void emptyDayReturnsExplicitNoDataInsteadOfFakeReport() {
        DailyReportInput input = new DailyReportInput(DAY,
                Collections.<Measurement>emptyList(), Collections.<AlarmRecord>emptyList(),
                Collections.<WaveformSummary>emptyList(), ConfigDefaults.create(), GENERATED);
        ReportAssemblyResult result = assembler.assemble(input);

        assertEquals(ReportAssemblyResult.Status.NO_DATA, result.getStatus());
        assertFalse(result.isSuccess());
        assertNull(result.getReport());
        assertNotNull(result.getMessage());
    }

    @Test
    public void assemblesSortedSnapshotWithMockStatsThresholdsAndWaveformDigest() {
        Measurement later = measurement(1L, DAY + 2L * 3600_000L, "P-001",
                38.0f, true, 36.5f, false, 120, 80, 93, 70, true);
        Measurement earlier = measurement(2L, DAY + 3600_000L, null,
                36.5f, true, 36.5f, true, 190, 115, 140, 110, true);
        AlarmRecord tempHigh = alarm(1L, 1L, AlarmRecord.TYPE_TEMP_HIGH, later.getMeasuredAt());
        AlarmRecord sysGrade3 = alarm(2L, 2L, AlarmRecord.TYPE_SYS_GRADE3, earlier.getMeasuredAt());
        AlarmRecord diaGrade2 = alarm(3L, 2L, AlarmRecord.TYPE_DIA_GRADE2, earlier.getMeasuredAt());
        AlarmRecord outsider = alarm(4L, 999L, AlarmRecord.TYPE_PULSE_LOW, earlier.getMeasuredAt());
        WaveformSummary laterWave = new WaveformSummary(1L, 5, 2, 0, 3_000L);
        WaveformSummary earlierWave = new WaveformSummary(2L, 7, 3, 4, 5_000L);
        WaveformSummary outsiderWave = new WaveformSummary(999L, 99, 99, 99, 99_000L);
        AppConfig custom = ConfigDefaults.create().toBuilder().temperatureHighC(37.5).build();

        DailyReportInput input = new DailyReportInput(DAY,
                Arrays.asList(later, earlier),
                Arrays.asList(tempHigh, sysGrade3, diaGrade2, outsider),
                Arrays.asList(laterWave, earlierWave, outsiderWave), custom, GENERATED);
        ReportAssemblyResult result = assembler.assemble(input);

        assertTrue(result.isSuccess());
        ReportData report = result.getReport();
        assertNotNull(report);
        assertEquals(DAY, report.getDayStartMillis());
        assertEquals("2026-11-27", report.getReportDate());
        assertEquals(GENERATED, report.getGeneratedAtMillis());
        assertEquals("P-001", report.getPatientIdLabel());
        assertSame(custom, report.getThresholds());
        assertEquals(ReportData.DISCLAIMER, report.getDisclaimer());

        // Unsorted input must come out chronologically for the PDF.
        assertEquals(2, report.getMeasurements().size());
        assertEquals(2L, report.getMeasurements().get(0).getId());
        assertEquals(1L, report.getMeasurements().get(1).getId());
        assertEquals(3, report.getAlarms().size());
        assertEquals(2L, report.getAlarms().get(0).getMeasurementId());
        assertEquals(1L, report.getAlarms().get(2).getMeasurementId());
        assertEquals(2, report.getWaveformSummaries().size());
        assertEquals(1L, report.getWaveformSummaries().get(0).getMeasurementId());
        assertEquals(2L, report.getWaveformSummaries().get(1).getMeasurementId());

        HealthStats stats = report.getStats();
        assertEquals(2, stats.getMeasurementCount());
        assertEquals(2, stats.getValidBloodPressureCount());
        assertEquals(155.0, stats.getAverageSystolic(), 0.0001);
        assertEquals(120, stats.getMinSystolic().intValue());
        assertEquals(190, stats.getMaxSystolic().intValue());
        assertEquals(97.5, stats.getAverageDiastolic(), 0.0001);
        assertEquals(90.0, stats.getAveragePulseRate(), 0.0001);
        assertEquals(37.0, stats.getAverageTemperatureC(), 0.0001);
        assertEquals(36.5, stats.getMinTemperatureC(), 0.0001);
        assertEquals(38.0, stats.getMaxTemperatureC(), 0.0001);
        assertEquals(3, stats.getAbnormalEventCount());
        assertEquals(1, stats.getSystolicGrade3Count());
        assertEquals(1, stats.getDiastolicGrade2Count());
        assertEquals(1, stats.getTemperatureAbnormalCount());
        assertEquals(0, stats.getPulseAbnormalCount());

        assertEquals(HealthAssessment.Level.RETEST, report.getAssessment().getLevel());
        assertTrue(report.getAssessment().getAdvice().length() > 0);
        assertTrue(report.getAssessment().getConclusion().contains("3 级"));

        WaveformDaySummary waves = report.getWaveformDaySummary();
        assertEquals(12, waves.getCuffCount());
        assertEquals(5, waves.getTemp1Count());
        assertEquals(4, waves.getTemp2Count());
        assertEquals(21, waves.getTotalCount());
        assertEquals(2, waves.getMeasurementsWithWaveform());
        assertEquals(5_000L, waves.getLongestDurationMs());
    }

    @Test
    public void rowsOutsideTheSelectedLocalDayAreFilteredOut() {
        Measurement inDay = measurement(1L, DAY + 3600_000L, null,
                36.5f, true, 36.5f, true, 120, 80, 93, 70, true);
        Measurement nextDay = measurement(2L, DAY + 25L * 3600_000L, null,
                36.5f, true, 36.5f, true, 120, 80, 93, 70, true);
        DailyReportInput input = new DailyReportInput(DAY,
                Arrays.asList(inDay, nextDay), Collections.<AlarmRecord>emptyList(),
                Collections.<WaveformSummary>emptyList(), ConfigDefaults.create(), GENERATED);
        ReportAssemblyResult result = assembler.assemble(input);
        assertTrue(result.isSuccess());
        assertEquals(1, result.getReport().getMeasurements().size());
        assertEquals(1L, result.getReport().getMeasurements().get(0).getId());
        assertEquals("未登记", result.getReport().getPatientIdLabel());
        assertEquals(HealthAssessment.Level.NORMAL, result.getReport().getAssessment().getLevel());
    }

    @Test
    public void reportDependsOnProviderInterfaceNotOnItsOwnStatistics() {
        final AtomicInteger calls = new AtomicInteger();
        final HealthStats injected = HealthStats.builder(DAY)
                .measurementCount(1).abnormalEventCount(9)
                .systolicGrade1Count(9).bloodPressureAbnormalCount(9)
                .averageSystolic(222.0).minSystolic(222).maxSystolic(222)
                .build();
        HealthStatsProvider fakeProvider = new HealthStatsProvider() {
            @Override
            public HealthStats getStats(long dayStartMillis, List<Measurement> measurements,
                                        List<AlarmRecord> alarms, AppConfig configSnapshot) {
                calls.incrementAndGet();
                return injected;
            }
        };
        DailyReportAssembler injectedAssembler =
                new DailyReportAssembler(fakeProvider, new HealthEvaluator());
        Measurement only = measurement(1L, DAY + 3600_000L, null,
                0f, false, 0f, false, 0, 0, 0, 0, false);
        ReportAssemblyResult result = injectedAssembler.assemble(new DailyReportInput(DAY,
                Collections.singletonList(only), Collections.<AlarmRecord>emptyList(),
                Collections.<WaveformSummary>emptyList(), ConfigDefaults.create(), GENERATED));

        assertEquals(1, calls.get());
        assertTrue(result.isSuccess());
        assertSame(injected, result.getReport().getStats());
        assertEquals(222.0, result.getReport().getStats().getAverageSystolic(), 0.0001);
        // The evaluator consumes the injected abnormal count (>= threshold) => RETEST.
        assertEquals(HealthAssessment.Level.RETEST, result.getReport().getAssessment().getLevel());
    }

    @Test
    public void inconsistentProviderContractReturnsExplicitInvalidInput() {
        Measurement only = measurement(1L, DAY + 3600_000L, null,
                36.5f, true, 36.5f, true, 120, 80, 93, 70, true);
        HealthStatsProvider wrongDay = new HealthStatsProvider() {
            @Override
            public HealthStats getStats(long dayStartMillis, List<Measurement> measurements,
                                        List<AlarmRecord> alarms, AppConfig configSnapshot) {
                return HealthStats.builder(dayStartMillis + 86_400_000L)
                        .measurementCount(measurements.size()).build();
            }
        };
        ReportAssemblyResult result = new DailyReportAssembler(wrongDay, new HealthEvaluator())
                .assemble(new DailyReportInput(DAY, Collections.singletonList(only),
                        Collections.<AlarmRecord>emptyList(),
                        Collections.<WaveformSummary>emptyList(), ConfigDefaults.create(), GENERATED));
        assertEquals(ReportAssemblyResult.Status.INVALID_INPUT, result.getStatus());
        assertNull(result.getReport());

        HealthStatsProvider wrongCount = new HealthStatsProvider() {
            @Override
            public HealthStats getStats(long dayStartMillis, List<Measurement> measurements,
                                        List<AlarmRecord> alarms, AppConfig configSnapshot) {
                return HealthStats.builder(dayStartMillis).measurementCount(0).build();
            }
        };
        ReportAssemblyResult countResult =
                new DailyReportAssembler(wrongCount, new HealthEvaluator()).assemble(
                        new DailyReportInput(DAY, Collections.singletonList(only),
                                Collections.<AlarmRecord>emptyList(),
                                Collections.<WaveformSummary>emptyList(),
                                ConfigDefaults.create(), GENERATED));
        assertEquals(ReportAssemblyResult.Status.INVALID_INPUT, countResult.getStatus());
    }

    @Test
    public void missingThresholdSnapshotOrGenerationTimeIsInvalidInput() {
        Measurement only = measurement(1L, DAY + 3600_000L, null,
                36.5f, true, 36.5f, true, 120, 80, 93, 70, true);
        ReportAssemblyResult noConfig = assembler.assemble(new DailyReportInput(DAY,
                Collections.singletonList(only), Collections.<AlarmRecord>emptyList(),
                Collections.<WaveformSummary>emptyList(), null, GENERATED));
        assertEquals(ReportAssemblyResult.Status.INVALID_INPUT, noConfig.getStatus());

        ReportAssemblyResult noTime = assembler.assemble(new DailyReportInput(DAY,
                Collections.singletonList(only), Collections.<AlarmRecord>emptyList(),
                Collections.<WaveformSummary>emptyList(), ConfigDefaults.create(), 0L));
        assertEquals(ReportAssemblyResult.Status.INVALID_INPUT, noTime.getStatus());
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
                .alarmType(type).grade(1).paramValue(1).thresholdValue(1).unit("u")
                .message("mock").alarmAt(at).acknowledged(false).build();
    }
}
