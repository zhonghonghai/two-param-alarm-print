package com.leyutek.nibpmonitor.a.alarm;

import com.leyutek.nibpmonitor.a.model.NibpReading;
import com.leyutek.nibpmonitor.a.model.TemperatureReading;
import com.leyutek.nibpmonitor.config.AppConfig;
import com.leyutek.nibpmonitor.config.ConfigDefaults;
import com.leyutek.nibpmonitor.data.AlarmRecord;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** A 实时提醒引擎：T1/T2、SYS/DIA 整体判断、脉搏独立计数及复测计时。 */
public class AlarmRuleEngineTest {

    private static final String PATIENT = "P-A";
    private static final long MINUTE = 60_000L;

    @Test
    public void countsT1AndT2IndependentlyAndTriggersAtConfiguredN() {
        AppConfig config = config().consecutiveAbnormalCount(2).build();
        AlarmRuleEngine engine = new AlarmRuleEngine(config);

        List<RealtimeAlert> first = engine.onTemperatureReading(
                temp(1_000L, 38.0, 35.0, true, true));
        assertTrue(first.isEmpty());
        assertEquals(1, engine.consecutiveCount(AlarmCategory.TEMPERATURE_T1));
        assertEquals(1, engine.consecutiveCount(AlarmCategory.TEMPERATURE_T2));

        List<RealtimeAlert> second = engine.onTemperatureReading(
                temp(2_000L, 38.0, 35.0, true, true));
        assertEquals(2, second.size());
        assertEquals(AlarmCategory.TEMPERATURE_T1, second.get(0).category);
        assertEquals(AlarmRecord.TYPE_TEMP_HIGH, second.get(0).alarmType);
        assertEquals(2, second.get(0).consecutiveCount);
        assertTrue(second.get(0).message.contains("T1"));
        assertEquals(AlarmCategory.TEMPERATURE_T2, second.get(1).category);
        assertEquals(AlarmRecord.TYPE_TEMP_LOW, second.get(1).alarmType);
        assertEquals(2, second.get(1).consecutiveCount);
        assertTrue(second.get(1).message.contains("T2"));
        assertTrue(engine.isAlarmActive(AlarmCategory.TEMPERATURE_T1));
        assertTrue(engine.isAlarmActive(AlarmCategory.TEMPERATURE_T2));
        assertTrue(engine.hasActiveAlarm());

        // T1 有效正常只解除 T1；T2 仍在异常周期内，不再重复弹主报警。
        assertTrue(engine.onTemperatureReading(temp(3_000L, 36.5, 35.0, true, true)).isEmpty());
        assertFalse(engine.isAlarmActive(AlarmCategory.TEMPERATURE_T1));
        assertEquals(0, engine.consecutiveCount(AlarmCategory.TEMPERATURE_T1));
        assertTrue(engine.isAlarmActive(AlarmCategory.TEMPERATURE_T2));
        assertEquals(3, engine.consecutiveCount(AlarmCategory.TEMPERATURE_T2));

        assertTrue(engine.onTemperatureReading(temp(4_000L, 36.5, 36.5, true, true)).isEmpty());
        assertFalse(engine.isAlarmActive(AlarmCategory.TEMPERATURE_T2));
        assertFalse(engine.hasActiveAlarm());
    }

    @Test
    public void deduplicatesTheSameTemperatureEventButKeepsInvalidChannelsNeutral() {
        AlarmRuleEngine engine = new AlarmRuleEngine(config().consecutiveAbnormalCount(2).build());
        engine.onTemperatureReading(temp(1_000L, 38.0, 36.5, true, true));
        engine.onTemperatureReading(temp(1_000L, 38.0, 36.5, true, true));
        assertEquals(1, engine.consecutiveCount(AlarmCategory.TEMPERATURE_T1));

        // 导联脱落/无效值不计数，也不清零已有连续计数。
        engine.onTemperatureReading(temp(2_000L, 40.0, 0.0, false, true));
        assertEquals(1, engine.consecutiveCount(AlarmCategory.TEMPERATURE_T1));
        engine.onTemperatureReading(temp(3_000L, 38.0, 36.5, true, true));
        engine.onTemperatureReading(temp(4_000L, 38.0, 36.5, true, true));
        assertTrue(engine.isAlarmActive(AlarmCategory.TEMPERATURE_T1));
    }

    @Test
    public void bloodPressureUsesTheHeavierChannelAndPulseIsCountedSeparately() {
        AlarmRuleEngine engine = new AlarmRuleEngine(config().consecutiveAbnormalCount(1).build());
        List<RealtimeAlert> alerts = engine.onBloodPressureReading(
                bp(1_000L, 140, 112, 130, 70));
        assertEquals(1, alerts.size());
        RealtimeAlert bloodPressure = alerts.get(0);
        assertEquals(AlarmCategory.BLOOD_PRESSURE, bloodPressure.category);
        assertEquals(AlarmRecord.TYPE_DIA_GRADE3, bloodPressure.alarmType);
        assertEquals(3, bloodPressure.grade);
        assertTrue(bloodPressure.title.contains("3级"));
        assertEquals(1, engine.consecutiveCount(AlarmCategory.BLOOD_PRESSURE));
        assertEquals(0, engine.consecutiveCount(AlarmCategory.PULSE));
        assertFalse(engine.isAlarmActive(AlarmCategory.PULSE));

        List<RealtimeAlert> pulseOnly = engine.onBloodPressureReading(
                bp(2_000L, 140, 80, 100, 55));
        assertEquals(1, pulseOnly.size());
        assertEquals(AlarmCategory.PULSE, pulseOnly.get(0).category);
        assertEquals(AlarmRecord.TYPE_PULSE_LOW, pulseOnly.get(0).alarmType);
        assertTrue(engine.isAlarmActive(AlarmCategory.PULSE));
        // 血压仍处在前一异常周期内，不重复产生主报警。
        assertEquals(2, engine.consecutiveCount(AlarmCategory.BLOOD_PRESSURE));
    }

    @Test
    public void invalidPulseDoesNotPreventBloodPressureAssessment() {
        AlarmRuleEngine engine = new AlarmRuleEngine(config().consecutiveAbnormalCount(1).build());
        List<RealtimeAlert> alerts = engine.onBloodPressureReading(
                bp(1_000L, 185, 105, 130, 0));
        assertEquals(1, alerts.size());
        assertEquals(AlarmCategory.BLOOD_PRESSURE, alerts.get(0).category);
        assertEquals(AlarmRecord.TYPE_SYS_GRADE3, alerts.get(0).alarmType);
        assertEquals(0, engine.consecutiveCount(AlarmCategory.PULSE));

        // 无效血压不计数也不清零；正常血压+正常脉率才解除。
        assertTrue(engine.onBloodPressureReading(bp(2_000L, 0, 0, 0, 70)).isEmpty());
        assertTrue(engine.isAlarmActive(AlarmCategory.BLOOD_PRESSURE));
        assertTrue(engine.onBloodPressureReading(bp(3_000L, 120, 80, 93, 70)).isEmpty());
        assertFalse(engine.isAlarmActive(AlarmCategory.BLOOD_PRESSURE));
    }

    @Test
    public void reminderIsIndependentRepeatingAndCancelledOnlyByValidNormalReading() {
        AlarmRuleEngine engine = new AlarmRuleEngine(
                config().consecutiveAbnormalCount(1).retestIntervalMinutes(10).build());
        engine.onTemperatureReading(temp(1_000L, 38.0, 36.5, true, true));
        assertEquals(1_000L + 10L * MINUTE, engine.nextReminderDueMs(AlarmCategory.TEMPERATURE_T1));

        assertTrue(engine.pollDue(1_000L + 10L * MINUTE - 1L).isEmpty());
        List<RealtimeAlert> due = engine.pollDue(1_000L + 10L * MINUTE);
        assertEquals(1, due.size());
        assertTrue(due.get(0).reminder);
        assertEquals(AlarmCategory.TEMPERATURE_T1, due.get(0).category);
        assertEquals("temp1_retest_reminder", due.get(0).alarmType);
        assertTrue(due.get(0).message.contains("10 分钟"));
        assertTrue(engine.pollDue(1_000L + 10L * MINUTE).isEmpty());

        long secondDue = 1_000L + 20L * MINUTE;
        assertEquals(secondDue, engine.nextReminderDueMs(AlarmCategory.TEMPERATURE_T1));
        assertEquals(1, engine.pollDue(secondDue).size());

        assertTrue(engine.onTemperatureReading(temp(secondDue + 1L, 36.5, 36.5, true, true)).isEmpty());
        assertFalse(engine.isAlarmActive(AlarmCategory.TEMPERATURE_T1));
        assertTrue(engine.pollDue(Long.MAX_VALUE - 1L).isEmpty());
    }

    @Test
    public void updateConfigResetsStateAndCopiesTheNewThresholds() {
        AlarmRuleEngine engine = new AlarmRuleEngine(config().consecutiveAbnormalCount(2).build());
        engine.onTemperatureReading(temp(1_000L, 38.0, 36.5, true, true));
        engine.onTemperatureReading(temp(2_000L, 38.0, 36.5, true, true));
        assertTrue(engine.isAlarmActive(AlarmCategory.TEMPERATURE_T1));

        AppConfig newer = config().consecutiveAbnormalCount(3).temperatureHighC(39.0).build();
        engine.updateConfig(newer);
        assertFalse(engine.isAlarmActive(AlarmCategory.TEMPERATURE_T1));
        assertEquals(0, engine.consecutiveCount(AlarmCategory.TEMPERATURE_T1));
        assertEquals(newer, engine.getConfig());

        // 38.5 在新阈値 39.0 下应为正常，不进入新配置的连续计数。
        engine.onTemperatureReading(temp(3_000L, 38.5, 36.5, true, true));
        assertEquals(0, engine.consecutiveCount(AlarmCategory.TEMPERATURE_T1));
        engine.onTemperatureReading(temp(4_000L, 39.5, 36.5, true, true));
        engine.onTemperatureReading(temp(5_000L, 39.5, 36.5, true, true));
        assertEquals(2, engine.consecutiveCount(AlarmCategory.TEMPERATURE_T1));
        assertTrue(engine.onTemperatureReading(temp(5_000L, 39.5, 36.5, true, true)).isEmpty());
        List<RealtimeAlert> third = engine.onTemperatureReading(temp(6_000L, 39.5, 36.5, true, true));
        assertEquals(1, third.size());
        assertTrue(engine.isAlarmActive(AlarmCategory.TEMPERATURE_T1));
    }

    private static AppConfig.Builder config() {
        return ConfigDefaults.create().toBuilder().retestIntervalMinutes(15);
    }

    private static TemperatureReading temp(long at, double t1, double t2, boolean l1, boolean l2) {
        return new TemperatureReading(PATIENT, at, t1, t2, l1, l2);
    }

    private static NibpReading bp(long at, int sys, int dia, int map, int pulse) {
        return new NibpReading(PATIENT, at, sys, dia, map, pulse, true);
    }
}
