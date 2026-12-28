package com.leyutek.nibpmonitor.a.report;

import com.leyutek.nibpmonitor.a.alarm.ModuleAAlarmRecorder;
import com.leyutek.nibpmonitor.config.AppConfig;
import com.leyutek.nibpmonitor.config.ConfigDefaults;
import com.leyutek.nibpmonitor.data.AlarmRecord;
import com.leyutek.nibpmonitor.data.Measurement;
import com.leyutek.nibpmonitor.data.WaveformSummary;
import com.leyutek.nibpmonitor.report.DailyReportAssembler;
import com.leyutek.nibpmonitor.report.DailyReportInput;
import com.leyutek.nibpmonitor.report.HealthStats;
import com.leyutek.nibpmonitor.report.ReportAssemblyResult;
import com.leyutek.nibpmonitor.report.ReportData;
import com.leyutek.nibpmonitor.util.DateRanges;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** A 的正式 HealthStatsProvider：单日/区间、有效样本和报警计数口径与 B 报告一致。 */
public class AuxiliaryHealthStatsProviderTest {
    private static final long DAY = DateRanges.fromPickerDate(2026, 11, 27);
    private final AuxiliaryHealthStatsProvider provider = new AuxiliaryHealthStatsProvider();

    @Test
    public void derivesCountsAveragesExtremesAndAlarmGroupings() {
        Measurement m1 = measurement(1L, DAY + 1L * 3600_000L, 36.6f, true, 36.4f, true,
                120, 80, 93, 50, true);
        Measurement m2 = measurement(2L, DAY + 2L * 3600_000L, 38.0f, true, 36.0f, false,
                160, 100, 120, 90, true);
        Measurement m3 = measurement(3L, DAY + 3L * 3600_000L, 36.2f, true, 36.3f, true,
                0, 0, 0, 0, false);
        List<AlarmRecord> alarms = Arrays.asList(
                alarm(2L, AlarmRecord.TYPE_SYS_GRADE2, DAY + 2L * 3600_000L),
                alarm(2L, AlarmRecord.TYPE_DIA_GRADE2, DAY + 2L * 3600_000L),
                alarm(2L, AlarmRecord.TYPE_TEMP_HIGH, DAY + 2L * 3600_000L),
                alarm(1L, AlarmRecord.TYPE_PULSE_LOW, DAY + 1L * 3600_000L));

        HealthStats stats = provider.getStats(DAY, Arrays.asList(m3, m1, m2), alarms,
                ConfigDefaults.create());

        assertEquals(DAY, stats.getDayStartMillis());
        assertEquals(DAY, stats.getPeriodEndMillis());
        assertFalse(stats.isMultiDayPeriod());
        assertEquals(3, stats.getMeasurementCount());
        assertEquals(2, stats.getValidBloodPressureCount());
        assertEquals(4, stats.getAbnormalEventCount());
        assertEquals(2, stats.getAbnormalMeasurementCount());
        assertEquals(140.0, stats.getAverageSystolic(), 0.0001);
        assertEquals(Integer.valueOf(120), stats.getMinSystolic());
        assertEquals(Integer.valueOf(160), stats.getMaxSystolic());
        assertEquals(90.0, stats.getAverageDiastolic(), 0.0001);
        assertEquals(Integer.valueOf(80), stats.getMinDiastolic());
        assertEquals(Integer.valueOf(100), stats.getMaxDiastolic());
        assertEquals(70.0, stats.getAveragePulseRate(), 0.0001);
        assertEquals(Integer.valueOf(50), stats.getMinPulseRate());
        assertEquals(Integer.valueOf(90), stats.getMaxPulseRate());

        assertEquals(5, stats.getTemperatureSampleCount());
        assertEquals(36.7, stats.getAverageTemperatureC(), 0.0001);
        assertEquals(36.2, stats.getMinTemperatureC(), 0.0001);
        assertEquals(38.0, stats.getMaxTemperatureC(), 0.0001);

        assertEquals(1, stats.getSystolicGrade2Count());
        assertEquals(1, stats.getDiastolicGrade2Count());
        assertEquals(0, stats.getSystolicGrade1Count());
        assertEquals(0, stats.getSystolicGrade3Count());
        assertEquals(2, stats.getBloodPressureAbnormalCount());
        assertEquals(1, stats.getTemperatureAbnormalCount());
        assertEquals(1, stats.getPulseAbnormalCount());
    }

    @Test
    public void reportsNullMetricsWhenThereIsNoValidSample() {
        Measurement m = measurement(9L, DAY + 3600_000L, 0f, false, 0f, false,
                0, 0, 0, 0, false);
        HealthStats stats = provider.getStats(DAY, Collections.singletonList(m),
                Collections.<AlarmRecord>emptyList(), ConfigDefaults.create());

        assertEquals(1, stats.getMeasurementCount());
        assertEquals(0, stats.getValidBloodPressureCount());
        assertEquals(0, stats.getAbnormalEventCount());
        assertEquals(0, stats.getTemperatureSampleCount());
        assertNull(stats.getAverageSystolic());
        assertNull(stats.getMinSystolic());
        assertNull(stats.getMaxSystolic());
        assertNull(stats.getAverageDiastolic());
        assertNull(stats.getAveragePulseRate());
        assertNull(stats.getAverageTemperatureC());
        assertNull(stats.getMinTemperatureC());
        assertNull(stats.getMaxTemperatureC());
    }

    @Test
    public void rangeOverloadCarriesInclusivePeriodAndDistinctAbnormalMeasurements() {
        long endDay = DateRanges.addDays(DAY, 2);
        Measurement first = measurement(1L, DAY + 3600_000L, 36.5f, true, 36.4f, true,
                120, 80, 93, 70, true);
        Measurement last = measurement(2L, endDay + 23L * 3600_000L, 37.9f, true, 36.5f, true,
                180, 110, 133, 105, true);
        List<AlarmRecord> alarms = Arrays.asList(
                alarm(2L, AlarmRecord.TYPE_TEMP_HIGH, last.getMeasuredAt()),
                alarm(2L, AlarmRecord.TYPE_SYS_GRADE3, last.getMeasuredAt()),
                alarm(2L, AlarmRecord.TYPE_DIA_GRADE3, last.getMeasuredAt()),
                alarm(2L, AlarmRecord.TYPE_PULSE_HIGH, last.getMeasuredAt()));

        HealthStats stats = provider.getStats(DAY, endDay, Arrays.asList(first, last), alarms,
                ConfigDefaults.create());

        assertEquals(DAY, stats.getDayStartMillis());
        assertEquals(endDay, stats.getPeriodEndMillis());
        assertTrue(stats.isMultiDayPeriod());
        assertEquals(2, stats.getMeasurementCount());
        assertEquals(4, stats.getAbnormalEventCount());
        assertEquals(1, stats.getAbnormalMeasurementCount());
        assertEquals(150.0, stats.getAverageSystolic(), 0.0001);
        assertEquals(1, stats.getSystolicGrade3Count());
    }

    @Test
    public void aEvaluatorOutputsAndTheDefaultReportPathShareOneReconciledSource() {
        AppConfig config = ConfigDefaults.create();
        Measurement abnormal = measurement(1L, DAY + 3600_000L, 35.5f, true, 38.0f, true,
                185, 105, 132, 50, true);
        Measurement normal = measurement(2L, DAY + 7200_000L, 36.6f, true, 36.5f, true,
                120, 80, 93, 70, true);
        List<Measurement> measurements = Arrays.asList(abnormal, normal);
        List<AlarmRecord> alarms = new ModuleAAlarmRecorder().evaluate(abnormal, config);
        assertEquals(5, alarms.size());

        HealthStats direct = provider.getStats(DAY, measurements, alarms, config);
        assertEquals(5, direct.getAbnormalEventCount());
        assertEquals(1, direct.getAbnormalMeasurementCount());
        assertEquals(2, direct.getTemperatureAbnormalCount());
        assertEquals(1, direct.getSystolicGrade3Count());
        assertEquals(1, direct.getDiastolicGrade2Count());
        assertEquals(2, direct.getBloodPressureAbnormalCount());
        assertEquals(1, direct.getPulseAbnormalCount());
        assertEquals(4, direct.getTemperatureSampleCount());

        DailyReportInput input = new DailyReportInput(DAY, measurements, alarms,
                Collections.<WaveformSummary>emptyList(), config, 1_800_000_000_000L);
        ReportAssemblyResult result = new DailyReportAssembler().assemble(input);
        assertTrue(result.isSuccess());
        ReportData report = result.getReport();
        assertNotNull(report);
        HealthStats reported = report.getStats();
        assertEquals(direct.getMeasurementCount(), reported.getMeasurementCount());
        assertEquals(direct.getValidBloodPressureCount(), reported.getValidBloodPressureCount());
        assertEquals(direct.getAbnormalEventCount(), reported.getAbnormalEventCount());
        assertEquals(direct.getAbnormalMeasurementCount(), reported.getAbnormalMeasurementCount());
        assertEquals(direct.getTemperatureAbnormalCount(), reported.getTemperatureAbnormalCount());
        assertEquals(direct.getBloodPressureAbnormalCount(), reported.getBloodPressureAbnormalCount());
        assertEquals(direct.getPulseAbnormalCount(), reported.getPulseAbnormalCount());
        assertEquals(direct.getSystolicGrade3Count(), reported.getSystolicGrade3Count());
        assertEquals(direct.getAverageSystolic(), reported.getAverageSystolic(), 0.0001);
        assertEquals(direct.getAverageTemperatureC(), reported.getAverageTemperatureC(), 0.0001);
    }

    private static Measurement measurement(long id, long at, float t1, boolean l1,
                                          float t2, boolean l2, int sys, int dia,
                                          int map, int pulse, boolean hasNibp) {
        return Measurement.builder().id(id).patientId(null).measuredAt(at).createdAt(at + 1L)
                .temp1(t1).temp1Lead(l1).temp2(t2).temp2Lead(l2)
                .sys(sys).dia(dia).map(map).pulseRate(pulse).hasNibp(hasNibp).build();
    }

    private static AlarmRecord alarm(long measurementId, String type, long at) {
        return AlarmRecord.builder().measurementId(measurementId).patientId(null)
                .alarmType(type).grade(0).paramValue(1).thresholdValue(1).unit("u")
                .message("data").alarmAt(at).acknowledged(false).build();
    }
}
