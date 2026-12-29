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

/** A 实时报警：每个异常周期首次异常立即报警一次；持续异常不重复弹窗，恢复正常后可再次报警。 */
public class AlarmRuleEngineTest {

    private static final String PATIENT = "P-A";
    private static final String NOTICE = "，数据仅供参考，请结合临床诊断。";

    @Test
    public void firstAbnormalTemperatureReadingImmediatelyAlertsBothChannels() {
        AppConfig config = config().consecutiveAbnormalCount(99).retestIntervalMinutes(999).build();
        AlarmRuleEngine engine = new AlarmRuleEngine(config);

        List<RealtimeAlert> alerts = engine.onTemperatureReading(
                temp(1_000L, 38.0, 35.0, true, true));
        assertEquals(2, alerts.size());
        assertEquals(AlarmCategory.TEMPERATURE_T1, alerts.get(0).category);
        assertEquals(AlarmRecord.TYPE_TEMP_HIGH, alerts.get(0).alarmType);
        assertTrue(alerts.get(0).title.contains("T1"));
        assertTrue(alerts.get(0).title.contains("38.0"));
        assertTrue(alerts.get(0).title.contains("偏高"));
        assertEquals("T1 体温数据异常" + NOTICE, alerts.get(0).message);
        assertEquals(AlarmCategory.TEMPERATURE_T2, alerts.get(1).category);
        assertEquals(AlarmRecord.TYPE_TEMP_LOW, alerts.get(1).alarmType);
        assertTrue(alerts.get(1).title.contains("T2"));
        assertTrue(alerts.get(1).title.contains("35.0"));
        assertEquals("T2 体温数据异常" + NOTICE, alerts.get(1).message);

        // 同一异常周期内后续异常帧不再弹窗；有效正常结束周期后再次异常会重新报警。
        assertTrue(engine.isAlarmActive(AlarmCategory.TEMPERATURE_T1));
        assertTrue(engine.isAlarmActive(AlarmCategory.TEMPERATURE_T2));
        assertTrue(engine.onTemperatureReading(temp(1_500L, 37.9, 35.1, true, true)).isEmpty());
        assertTrue(engine.onTemperatureReading(temp(2_000L, 36.5, 36.5, true, true)).isEmpty());
        assertFalse(engine.isAlarmActive(AlarmCategory.TEMPERATURE_T1));
        assertFalse(engine.isAlarmActive(AlarmCategory.TEMPERATURE_T2));
        List<RealtimeAlert> again = engine.onTemperatureReading(
                temp(3_000L, 38.0, 35.0, true, true));
        assertEquals(2, again.size());
    }

    @Test
    public void sameEventIsDeduplicatedAndSustainedAbnormalAlertsOncePerEpisode() {
        AlarmRuleEngine engine = new AlarmRuleEngine(config().build());
        assertEquals(2, engine.onTemperatureReading(temp(1_000L, 38.0, 35.0, true, true)).size());
        assertTrue(engine.onTemperatureReading(temp(1_000L, 38.0, 35.0, true, true)).isEmpty());
        assertTrue(engine.onTemperatureReading(temp(1_001L, 38.1, 34.9, true, true)).isEmpty());

        // T1 恢复正常只结束 T1 周期；T2 持续异常保持活动且不重复弹窗。
        assertTrue(engine.onTemperatureReading(temp(2_000L, 36.5, 34.9, true, true)).isEmpty());
        assertFalse(engine.isAlarmActive(AlarmCategory.TEMPERATURE_T1));
        assertTrue(engine.isAlarmActive(AlarmCategory.TEMPERATURE_T2));
        assertTrue(engine.onTemperatureReading(temp(2_500L, 36.5, 34.8, true, true)).isEmpty());

        assertTrue(engine.onTemperatureReading(temp(3_000L, 36.5, 36.5, true, true)).isEmpty());
        assertFalse(engine.isAlarmActive(AlarmCategory.TEMPERATURE_T2));
        assertEquals(2, engine.onTemperatureReading(temp(4_000L, 38.0, 35.0, true, true)).size());
    }

    @Test
    public void bloodPressureAndPulseAlertIndependentlyOncePerEpisode() {
        AlarmRuleEngine engine = new AlarmRuleEngine(config().consecutiveAbnormalCount(50).build());
        List<RealtimeAlert> alerts = engine.onBloodPressureReading(
                bp(1_000L, 140, 112, 130, 50));
        assertEquals(2, alerts.size());
        RealtimeAlert bloodPressure = alerts.get(0);
        assertEquals(AlarmCategory.BLOOD_PRESSURE, bloodPressure.category);
        assertEquals(AlarmRecord.TYPE_DIA_GRADE3, bloodPressure.alarmType);
        assertEquals(3, bloodPressure.grade);
        assertTrue(bloodPressure.title.contains("140/112"));
        assertEquals("血压数据异常" + NOTICE, bloodPressure.message);
        RealtimeAlert pulse = alerts.get(1);
        assertEquals(AlarmCategory.PULSE, pulse.category);
        assertEquals(AlarmRecord.TYPE_PULSE_LOW, pulse.alarmType);
        assertTrue(pulse.title.contains("50"));
        assertEquals("脉搏数据异常" + NOTICE, pulse.message);

        // 同一异常周期内再次异常不重复弹窗。
        assertTrue(engine.onBloodPressureReading(bp(1_500L, 141, 113, 130, 49)).isEmpty());
        assertTrue(engine.onBloodPressureReading(bp(2_000L, 120, 80, 93, 70)).isEmpty());
        List<RealtimeAlert> next = engine.onBloodPressureReading(bp(3_000L, 120, 80, 93, 101));
        assertEquals(1, next.size());
        assertEquals(AlarmRecord.TYPE_PULSE_HIGH, next.get(0).alarmType);
        assertEquals(AlarmCategory.PULSE, next.get(0).category);
    }

    @Test
    public void invalidOrDetachedReadingsDoNotProduceAlerts() {
        AlarmRuleEngine engine = new AlarmRuleEngine(config().build());
        assertTrue(engine.onTemperatureReading(temp(1_000L, 40.0, 34.0, false, false)).isEmpty());
        assertTrue(engine.onTemperatureReading(temp(2_000L, 0.0, 500.0, true, true)).isEmpty());
        assertTrue(engine.onBloodPressureReading(new NibpReading(
                PATIENT, 3_000L, 190, 110, 140, 130, false)).isEmpty());
        assertTrue(engine.onBloodPressureReading(bp(4_000L, 120, 120, 90, 50)).isEmpty());
    }

    @Test
    public void updateConfigChangesTheThresholdImmediately() {
        AlarmRuleEngine engine = new AlarmRuleEngine(config().build());
        assertEquals(1, engine.onTemperatureReading(temp(1_000L, 38.0, 36.5, true, true)).size());

        AppConfig newer = config().temperatureHighC(39.0)
                .systolicGrade1MinMmHg(150).build();
        engine.updateConfig(newer);
        assertTrue(engine.onTemperatureReading(temp(2_000L, 38.5, 36.5, true, true)).isEmpty());
        assertEquals(1, engine.onTemperatureReading(temp(3_000L, 39.1, 36.5, true, true)).size());
        assertTrue(engine.onBloodPressureReading(bp(4_000L, 149, 70, 96, 70)).isEmpty());
        assertEquals(1, engine.onBloodPressureReading(bp(5_000L, 150, 70, 97, 70)).size());
    }

    @Test
    public void everyCategoryUsesTheRequiredReferenceAndClinicalNoticeWithoutReminders() {
        AlarmRuleEngine engine = new AlarmRuleEngine(config().build());
        List<RealtimeAlert> temperature = engine.onTemperatureReading(
                temp(1_000L, 38.0, 35.0, true, true));
        List<RealtimeAlert> pressure = engine.onBloodPressureReading(
                bp(2_000L, 185, 105, 130, 50));
        assertEquals(2, temperature.size());
        assertEquals(2, pressure.size());
        for (RealtimeAlert alert : temperature) {
            assertTrue(alert.message.endsWith("数据异常，数据仅供参考，请结合临床诊断。"));
            assertFalse(alert.message.contains("复测"));
            assertFalse(alert.message.contains("连续"));
        }
        for (RealtimeAlert alert : pressure) {
            assertTrue(alert.message.endsWith("数据异常，数据仅供参考，请结合临床诊断。"));
            assertFalse(alert.message.contains("复测"));
            assertFalse(alert.message.contains("连续"));
        }
    }

    private static AppConfig.Builder config() {
        // 即使旧配置里还有较大 N/间隔，A 的实时报警也不再使用它们作为触发条件。
        return ConfigDefaults.create().toBuilder()
                .consecutiveAbnormalCount(ConfigDefaults.CONSECUTIVE_ABNORMAL_COUNT)
                .retestIntervalMinutes(ConfigDefaults.RETEST_INTERVAL_MINUTES);
    }

    private static TemperatureReading temp(long at, double t1, double t2, boolean l1, boolean l2) {
        return new TemperatureReading(PATIENT, at, t1, t2, l1, l2);
    }

    private static NibpReading bp(long at, int sys, int dia, int map, int pulse) {
        return new NibpReading(PATIENT, at, sys, dia, map, pulse, true);
    }
}
