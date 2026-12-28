package com.leyutek.nibpmonitor.recording;

import com.leyutek.nibpmonitor.config.AppConfig;
import com.leyutek.nibpmonitor.config.ConfigDefaults;
import com.leyutek.nibpmonitor.data.AlarmRecord;
import com.leyutek.nibpmonitor.data.Measurement;

import org.junit.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ThresholdAlarmRecorderTest {
    private final ThresholdAlarmRecorder recorder = new ThresholdAlarmRecorder();

    @Test
    public void reportsAllPlaceholderThresholdTypesWithCurrentSnapshotValues() {
        AppConfig config = ConfigDefaults.create();
        Measurement m = base().temp1(38.0f).temp2(35.5f).temp1Lead(true).temp2Lead(true)
                .sys(185).dia(105).map(132).pulseRate(50).hasNibp(true).build();

        List<AlarmRecord> alarms = recorder.evaluate(m, config);
        assertEquals(5, alarms.size());
        Map<String, AlarmRecord> byType = new HashMap<String, AlarmRecord>();
        for (AlarmRecord a : alarms) byType.put(a.getAlarmType(), a);

        AlarmRecord tempHigh = byType.get(AlarmRecord.TYPE_TEMP_HIGH);
        assertEquals(0, tempHigh.getGrade());
        assertEquals(38.0, tempHigh.getParamValue(), 0.001);
        assertEquals(37.3, tempHigh.getThresholdValue(), 0.001);
        assertEquals("°C", tempHigh.getUnit());
        assertEquals(900L, tempHigh.getAlarmAt());
        assertEquals(0L, tempHigh.getMeasurementId());
        assertTrue(tempHigh.getMessage().contains("高于高限"));
        assertTrue(byType.containsKey(AlarmRecord.TYPE_TEMP_LOW));
        assertEquals(3, byType.get(AlarmRecord.TYPE_SYS_GRADE3).getGrade());
        assertEquals(180.0, byType.get(AlarmRecord.TYPE_SYS_GRADE3).getThresholdValue(), 0.001);
        assertEquals(2, byType.get(AlarmRecord.TYPE_DIA_GRADE2).getGrade());
        assertEquals(100.0, byType.get(AlarmRecord.TYPE_DIA_GRADE2).getThresholdValue(), 0.001);
        assertEquals(AlarmRecord.TYPE_PULSE_LOW, alarms.get(4).getAlarmType());
    }

    @Test
    public void thresholdBoundariesAreInclusiveForGradesAndExclusiveForHighTempAndPulse() {
        AppConfig config = ConfigDefaults.create();
        Measurement normal = base().temp1(37.3f).temp2(36.0f).temp1Lead(true).temp2Lead(true)
                .sys(139).dia(89).pulseRate(100).hasNibp(true).build();
        assertTrue(recorder.evaluate(normal, config).isEmpty());

        List<AlarmRecord> grade1 = recorder.evaluate(
                base().sys(140).dia(90).pulseRate(60).hasNibp(true).build(), config);
        assertEquals(2, grade1.size());
        assertEquals(AlarmRecord.TYPE_SYS_GRADE1, grade1.get(0).getAlarmType());
        assertEquals(AlarmRecord.TYPE_DIA_GRADE1, grade1.get(1).getAlarmType());

        List<AlarmRecord> grade2 = recorder.evaluate(
                base().sys(160).dia(100).pulseRate(60).hasNibp(true).build(), config);
        assertEquals(AlarmRecord.TYPE_SYS_GRADE2, grade2.get(0).getAlarmType());
        assertEquals(AlarmRecord.TYPE_DIA_GRADE2, grade2.get(1).getAlarmType());

        List<AlarmRecord> grade3 = recorder.evaluate(
                base().sys(180).dia(110).pulseRate(101).hasNibp(true).build(), config);
        assertEquals(AlarmRecord.TYPE_SYS_GRADE3, grade3.get(0).getAlarmType());
        assertEquals(AlarmRecord.TYPE_DIA_GRADE3, grade3.get(1).getAlarmType());
        assertEquals(AlarmRecord.TYPE_PULSE_HIGH, grade3.get(2).getAlarmType());
    }

    @Test
    public void invalidBloodPressureAndDetachedTemperatureAreNotClassified() {
        Measurement m = base().temp1(40.0f).temp2(34.0f).temp1Lead(false).temp2Lead(false)
                .sys(190).dia(120).pulseRate(130).hasNibp(false).build();
        assertTrue(recorder.evaluate(m, ConfigDefaults.create()).isEmpty());
    }

    @Test
    public void usesConfiguredSnapshotInsteadOfHardCodedDefaults() {
        AppConfig custom = ConfigDefaults.create().toBuilder()
                .temperatureHighC(38.5).systolicGrade1MinMmHg(150).build();
        Measurement m = base().temp1(38.0f).temp1Lead(true)
                .sys(145).dia(70).pulseRate(70).hasNibp(true).build();
        assertTrue(recorder.evaluate(m, custom).isEmpty());
    }

    private static Measurement.Builder base() {
        return Measurement.builder().id(0L).measuredAt(900L).createdAt(900L)
                .temp1(36.5f).temp2(36.5f).sys(0).dia(0).map(0).pulseRate(0).hasNibp(false);
    }
}
