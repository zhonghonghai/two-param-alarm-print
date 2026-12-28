package com.leyutek.nibpmonitor.a.alarm;

import com.leyutek.nibpmonitor.config.AppConfig;
import com.leyutek.nibpmonitor.config.ConfigDefaults;
import com.leyutek.nibpmonitor.data.AlarmRecord;
import com.leyutek.nibpmonitor.data.Measurement;
import com.leyutek.nibpmonitor.recording.AlarmRecorder;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** A 的正式评估器实现 B 的 AlarmRecorder，并输出可被 B 原子关联落库的结构化行。 */
public class ModuleAAlarmRecorderTest {

    @Test
    public void implementsBContractAndSplitsTemperatureAndBloodPressureChannels() {
        AlarmRecorder recorder = new ModuleAAlarmRecorder();
        Measurement m = base().id(0L).patientId("P-A").measuredAt(12_345L)
                .temp1(35.5f).temp2(38.0f).temp1Lead(true).temp2Lead(true)
                .sys(185).dia(105).pulseRate(50).hasNibp(true).build();

        List<AlarmRecord> rows = recorder.evaluate(m, ConfigDefaults.create());
        assertEquals(5, rows.size());
        assertRow(rows.get(0), AlarmRecord.TYPE_TEMP_LOW, 0, 35.5, 36.0, "°C", m);
        assertRow(rows.get(1), AlarmRecord.TYPE_TEMP_HIGH, 0, 38.0, 37.3, "°C", m);
        assertRow(rows.get(2), AlarmRecord.TYPE_SYS_GRADE3, 3, 185.0, 180.0, "mmHg", m);
        assertRow(rows.get(3), AlarmRecord.TYPE_DIA_GRADE2, 2, 105.0, 100.0, "mmHg", m);
        assertRow(rows.get(4), AlarmRecord.TYPE_PULSE_LOW, 0, 50.0, 60.0, "次/分", m);
        assertTrue(rows.get(0).getMessage().contains("通道1"));
        assertTrue(rows.get(1).getMessage().contains("通道2"));
        assertTrue(rows.get(2).getMessage().contains("收缩压"));
        assertTrue(rows.get(3).getMessage().contains("舒张压"));
        assertTrue(rows.get(4).getMessage().contains("脉率"));
        for (AlarmRecord row : rows) {
            assertEquals(0L, row.getMeasurementId()); // B insertSession 回填正式 id
            assertEquals("P-A", row.getPatientId());
            assertFalse(row.isAcknowledged());
        }
    }

    @Test
    public void outputsEachDiaGradeAndPulseDirectionWithTheCurrentSnapshot() {
        Measurement m = base().measuredAt(99L).temp1(36.5f).temp2(36.5f)
                .sys(140).dia(112).pulseRate(101).hasNibp(true).build();
        List<AlarmRecord> rows = new ModuleAAlarmRecorder().evaluate(m, ConfigDefaults.create());
        assertEquals(3, rows.size());
        assertEquals(AlarmRecord.TYPE_SYS_GRADE1, rows.get(0).getAlarmType());
        assertEquals(AlarmRecord.TYPE_DIA_GRADE3, rows.get(1).getAlarmType());
        assertEquals(AlarmRecord.TYPE_PULSE_HIGH, rows.get(2).getAlarmType());
        assertEquals(110.0, rows.get(1).getThresholdValue(), 0.001);
        assertEquals(100.0, rows.get(2).getThresholdValue(), 0.001);

        AppConfig custom = ConfigDefaults.create().toBuilder()
                .temperatureLowC(34.0).temperatureHighC(39.0)
                .systolicGrade1MinMmHg(150).diastolicGrade1MinMmHg(95)
                .pulseLowBpm(50).pulseHighBpm(120).build();
        Measurement stillNormal = base().temp1(38.5f).temp1Lead(true).temp2(36.0f).temp2Lead(true)
                .sys(145).dia(92).pulseRate(110).hasNibp(true).build();
        assertTrue(new ModuleAAlarmRecorder().evaluate(stillNormal, custom).isEmpty());
    }

    @Test
    public void neverInventsUnsupportedCriticalTemperatureOrLowBloodPressureTypes() {
        Measurement m = base().temp1(60.0f).temp2(0.0f).temp1Lead(true).temp2Lead(true)
                .sys(60).dia(30).pulseRate(0).hasNibp(true).build();
        List<AlarmRecord> rows = new ModuleAAlarmRecorder().evaluate(m, ConfigDefaults.create());
        assertEquals(1, rows.size());
        assertEquals(AlarmRecord.TYPE_TEMP_HIGH, rows.get(0).getAlarmType());
        assertNull(rows.get(0).getPatientId());
    }

    @Test
    public void returnsEmptyForInvalidOrDetachedMeasurements() {
        Measurement m = base().temp1(0.0f).temp2(500.0f).temp1Lead(true).temp2Lead(true)
                .sys(120).dia(120).pulseRate(70).hasNibp(false).build();
        List<AlarmRecord> rows = new ModuleAAlarmRecorder().evaluate(m, ConfigDefaults.create());
        assertTrue(rows.isEmpty());
    }

    private static void assertRow(AlarmRecord row, String type, int grade, double value,
                                  double threshold, String unit, Measurement source) {
        assertEquals(type, row.getAlarmType());
        assertEquals(grade, row.getGrade());
        assertEquals(value, row.getParamValue(), 0.001);
        assertEquals(threshold, row.getThresholdValue(), 0.001);
        assertEquals(unit, row.getUnit());
        assertEquals(source.getMeasuredAt(), row.getAlarmAt());
        assertFalse(row.isAcknowledged());
        assertTrue(row.getMessage() != null && row.getMessage().length() > 0);
    }

    private static Measurement.Builder base() {
        return Measurement.builder().id(0L).measuredAt(900L).createdAt(900L)
                .temp1(36.5f).temp2(36.5f).sys(0).dia(0).map(0).pulseRate(0).hasNibp(false);
    }
}
