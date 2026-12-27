package com.leyutek.nibpmonitor.a.alarm;

import com.leyutek.nibpmonitor.a.calc.GradeLevel;
import com.leyutek.nibpmonitor.a.model.NibpReading;
import com.leyutek.nibpmonitor.a.model.TemperatureReading;
import com.leyutek.nibpmonitor.config.AppConfig;
import com.leyutek.nibpmonitor.config.ConfigDefaults;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 分工 A：报警规则引擎单元测试（纯 JVM）。
 * 使用 C 的 AppConfig 快照作为唯一阈值来源；为便于验证计时，除默认值专项外把复测间隔设为 1 分钟。
 */
public class AlarmRuleEngineTest {

    private static final long PATIENT = 1L;
    private static final long MS_PER_MINUTE = 60_000L;
    private static final long INTERVAL = 1L * MS_PER_MINUTE;

    private static AppConfig timingConfig() {
        return new AppConfig.Builder().retestIntervalMinutes(1).build();
    }

    private static AlarmRuleEngine newEngine() {
        return new AlarmRuleEngine(timingConfig());
    }

    private static TemperatureReading temp(double t1, long atMs) {
        return new TemperatureReading(PATIENT, atMs, t1, 36.4, true, true);
    }

    private static TemperatureReading tempDetached(long atMs) {
        return new TemperatureReading(PATIENT, atMs, 0.0, 36.4, false, true);
    }

    private static NibpReading bp(int sys, int dia, long atMs) {
        int map = (int) Math.round(dia + (sys - dia) / 3.0);
        return new NibpReading(PATIENT, atMs, sys, dia, map, true);
    }

    private static NibpReading bpWithDeviceMap(int sys, int dia, int deviceMap, long atMs) {
        return new NibpReading(PATIENT, atMs, sys, dia, deviceMap, true);
    }

    private static AlarmEvent triggerTemperature(AlarmRuleEngine engine, double value, long startAt) {
        AlarmEvent event = null;
        for (int i = 0; i < 3; i++) {
            List<AlarmEvent> events = engine.onTemperatureReading(temp(value, startAt + i * 1000L));
            if (i < 2) {
                assertTrue("前两次未达 N 不应触发", events.isEmpty());
            } else {
                assertEquals(1, events.size());
                event = events.get(0);
            }
        }
        return event;
    }

    private static AlarmEvent triggerBloodPressure(AlarmRuleEngine engine, int sys, int dia, long startAt) {
        AlarmEvent event = null;
        for (int i = 0; i < 3; i++) {
            List<AlarmEvent> events = engine.onBloodPressureReading(bp(sys, dia, startAt + i * 1000L));
            if (i < 2) {
                assertTrue("前两次未达 N 不应触发", events.isEmpty());
            } else {
                assertEquals(1, events.size());
                event = events.get(0);
            }
        }
        return event;
    }

    // ---------------------------------------------------------------------
    // 体温：阈值、连续 N 次、单次主报警、正常复位
    // ---------------------------------------------------------------------

    @Test
    public void temperature_threeConsecutiveAbnormalsTriggerExactlyOneMainAlarm() {
        AlarmRuleEngine engine = newEngine();

        assertTrue(engine.onTemperatureReading(temp(36.5, 1000)).isEmpty()); // 正常
        assertEquals(0, engine.consecutiveCount(AlarmCategory.TEMPERATURE));

        assertTrue(engine.onTemperatureReading(temp(38.5, 2000)).isEmpty()); // 第1次异常
        assertEquals(1, engine.consecutiveCount(AlarmCategory.TEMPERATURE));
        assertFalse(engine.isAlarmActive(AlarmCategory.TEMPERATURE));

        assertTrue(engine.onTemperatureReading(temp(38.5, 3000)).isEmpty()); // 第2次异常
        assertEquals(2, engine.consecutiveCount(AlarmCategory.TEMPERATURE));
        assertFalse(engine.isAlarmActive(AlarmCategory.TEMPERATURE));
        assertEquals(AlarmRuleEngine.NO_REMINDER,
                engine.nextReminderDueMs(AlarmCategory.TEMPERATURE));

        List<AlarmEvent> events = engine.onTemperatureReading(temp(38.5, 4000)); // 第3次 → 触发
        assertEquals(1, events.size());
        AlarmEvent event = events.get(0);
        assertEquals(PATIENT, event.patientId);
        assertEquals(4000L, event.eventTimeMs);
        assertEquals(AlarmType.TEMPERATURE_HIGH, event.type);
        assertEquals(3, event.consecutiveCount);
        assertFalse(event.isReminder());
        assertTrue(event.title.contains("体温报警"));
        assertTrue(event.title.contains("偏高"));
        assertTrue(event.message.contains("38.5"));
        assertTrue(event.message.contains("37.3"));
        assertTrue(event.message.contains("已连续 3 次异常"));
        assertTrue(engine.isAlarmActive(AlarmCategory.TEMPERATURE));
        assertEquals(4000L + INTERVAL, engine.nextReminderDueMs(AlarmCategory.TEMPERATURE));
        assertFalse(engine.isAlarmActive(AlarmCategory.BLOOD_PRESSURE)); // 独立

        // 同一异常周期继续异常：不重复发主报警；复测计时从最新一次异常测量重新开始。
        List<AlarmEvent> again = engine.onTemperatureReading(temp(38.6, 5000));
        assertTrue(again.isEmpty());
        assertEquals(4, engine.consecutiveCount(AlarmCategory.TEMPERATURE));
        assertEquals(5000L + INTERVAL, engine.nextReminderDueMs(AlarmCategory.TEMPERATURE));

        // 有效正常读数：结束异常周期、清零计数、取消提醒。
        assertTrue(engine.onTemperatureReading(temp(36.6, 6000)).isEmpty());
        assertEquals(0, engine.consecutiveCount(AlarmCategory.TEMPERATURE));
        assertFalse(engine.isAlarmActive(AlarmCategory.TEMPERATURE));
        assertEquals(AlarmRuleEngine.NO_REMINDER,
                engine.nextReminderDueMs(AlarmCategory.TEMPERATURE));

        // 正常之后必须重新累计满 N 次才形成新的报警事件。
        assertTrue(engine.onTemperatureReading(temp(38.5, 7000)).isEmpty());
        assertEquals(1, engine.consecutiveCount(AlarmCategory.TEMPERATURE));
        assertTrue(engine.onTemperatureReading(temp(38.5, 8000)).isEmpty());
        assertEquals(2, engine.consecutiveCount(AlarmCategory.TEMPERATURE));
        List<AlarmEvent> secondCycle = engine.onTemperatureReading(temp(38.5, 9000));
        assertEquals(1, secondCycle.size());
        assertEquals(AlarmType.TEMPERATURE_HIGH, secondCycle.get(0).type);
        assertEquals(9000L, secondCycle.get(0).eventTimeMs);
    }

    @Test
    public void temperature_invalidAndDuplicateReadingsDoNotCountOrReset() {
        AlarmRuleEngine engine = newEngine();

        TemperatureReading high = temp(38.5, 1000);
        assertTrue(engine.onTemperatureReading(high).isEmpty());
        assertEquals(1, engine.consecutiveCount(AlarmCategory.TEMPERATURE));

        // 同一条读数重复投递（同 patientId 同 measuredAtMs）：不重复计数。
        assertTrue(engine.onTemperatureReading(high).isEmpty());
        assertEquals(1, engine.consecutiveCount(AlarmCategory.TEMPERATURE));

        // 导联脱落：无效，不计入异常，也不把已累计的 1 次清零。
        assertTrue(engine.onTemperatureReading(tempDetached(2000)).isEmpty());
        assertEquals(1, engine.consecutiveCount(AlarmCategory.TEMPERATURE));

        // 超量程 / NaN：同样无效，不清零。
        assertTrue(engine.onTemperatureReading(temp(50.0, 3000)).isEmpty());
        assertEquals(1, engine.consecutiveCount(AlarmCategory.TEMPERATURE));
        assertTrue(engine.onTemperatureReading(temp(Double.NaN, 3500)).isEmpty());
        assertEquals(1, engine.consecutiveCount(AlarmCategory.TEMPERATURE));

        // T2 异常不参与当前报警主口径：T1 正常且 T2=42.0 时计数清零。
        TemperatureReading t2HotOnly = new TemperatureReading(PATIENT, 4000, 36.5, 42.0, true, true);
        assertTrue(engine.onTemperatureReading(t2HotOnly).isEmpty());
        assertEquals(0, engine.consecutiveCount(AlarmCategory.TEMPERATURE));

        // 之后再从 0 累计，无效读数不打断累计。
        assertTrue(engine.onTemperatureReading(temp(38.5, 5000)).isEmpty());
        assertTrue(engine.onTemperatureReading(tempDetached(6000)).isEmpty());
        assertEquals(1, engine.consecutiveCount(AlarmCategory.TEMPERATURE));
        assertTrue(engine.onTemperatureReading(temp(38.5, 7000)).isEmpty());
        List<AlarmEvent> events = engine.onTemperatureReading(temp(38.5, 8000));
        assertEquals(1, events.size());
        assertEquals(AlarmType.TEMPERATURE_HIGH, events.get(0).type);
    }

    @Test
    public void temperature_alarmTypesFollowConfiguredLowHighLimits() {
        AlarmEvent high = triggerTemperature(newEngine(), 38.2, 1000);
        assertEquals(AlarmType.TEMPERATURE_HIGH, high.type);
        assertEquals("体温报警 · 偏高", high.title);
        assertTrue(high.message.contains("高于高限 37.3℃"));

        AlarmEvent low = triggerTemperature(newEngine(), 35.5, 1000);
        assertEquals(AlarmType.TEMPERATURE_LOW, low.type);
        assertEquals("体温报警 · 偏低", low.title);
        assertTrue(low.message.contains("体温偏低"));
        assertTrue(low.message.contains("低于低限 36.0℃"));

        // C 的 AppConfig 没有体温危急阈值：39.5 仍按“高于高限”的偏高处理，不产生自造的 CRITICAL。
        AlarmEvent veryHigh = triggerTemperature(newEngine(), 39.5, 1000);
        assertEquals(AlarmType.TEMPERATURE_HIGH, veryHigh.type);
        assertEquals("体温报警 · 偏高", veryHigh.title);
        assertTrue(veryHigh.message.contains("体温偏高"));
        assertTrue(!veryHigh.message.contains("危重"));
    }

    @Test
    public void temperature_customConfigLimitsDriveAlarmDecision() {
        // 自定义低限 35.0、高限 38.0：默认会报的 37.5 现在正常；38.1 才偏高；34.9 偏低。
        AlarmRuleEngine engine = new AlarmRuleEngine(new AppConfig.Builder()
                .temperatureLowC(35.0).temperatureHighC(38.0).retestIntervalMinutes(1).build());
        assertTrue(engine.onTemperatureReading(temp(37.5, 1000)).isEmpty());
        assertTrue(engine.onTemperatureReading(temp(38.1, 2000)).isEmpty());
        assertTrue(engine.onTemperatureReading(temp(38.1, 3000)).isEmpty());
        List<AlarmEvent> highEvents = engine.onTemperatureReading(temp(38.1, 4000));
        assertEquals(1, highEvents.size());
        assertTrue(highEvents.get(0).message.contains("38.0℃"));

        AlarmRuleEngine lowEngine = new AlarmRuleEngine(new AppConfig.Builder()
                .temperatureLowC(35.0).temperatureHighC(38.0).retestIntervalMinutes(1).build());
        AlarmEvent low = triggerTemperature(lowEngine, 34.9, 1000);
        assertEquals(AlarmType.TEMPERATURE_LOW, low.type);
        assertTrue(low.message.contains("低于低限 35.0℃"));
    }

    // ---------------------------------------------------------------------
    // 血压：C 的 1/2/3 级阈值、连续 N 次、正常复位、无效/未结束忽略
    // ---------------------------------------------------------------------

    @Test
    public void bloodPressure_gradeAlarmTypesAndReasonContent() {
        AlarmEvent grade2 = triggerBloodPressure(newEngine(), 165, 102, 1000);
        assertEquals(AlarmType.BLOOD_PRESSURE_HIGH, grade2.type);
        assertEquals("血压报警 · 高血压2级", grade2.title);
        assertTrue(grade2.message.contains("165/102"));
        assertTrue(grade2.message.contains("MAP 123"));
        assertTrue(grade2.message.contains("设备值"));
        assertTrue(grade2.message.contains("高血压2级"));
        assertTrue(grade2.message.contains("已连续 3 次异常"));
        assertFalse(grade2.isReminder());

        AlarmEvent grade1 = triggerBloodPressure(newEngine(), 145, 92, 1000);
        assertEquals(AlarmType.BLOOD_PRESSURE_HIGH, grade1.type);
        assertEquals("血压报警 · 高血压1级", grade1.title);
        assertTrue(grade1.message.contains("140/90"));
        assertTrue(grade1.message.contains("1级阈值"));

        AlarmEvent grade3 = triggerBloodPressure(newEngine(), 185, 112, 1000);
        assertEquals(AlarmType.BLOOD_PRESSURE_CRITICAL, grade3.type);
        assertEquals("血压报警 · 高血压3级（危重）", grade3.title);
        assertTrue(grade3.message.contains("高血压3级（危重）"));
        assertTrue(grade3.message.contains("180/110"));

        // SYS=145 为1级、DIA=105 达2级，取更重的一档 → 高血压2级。
        AlarmEvent mixed = triggerBloodPressure(newEngine(), 145, 105, 1000);
        assertEquals(AlarmType.BLOOD_PRESSURE_HIGH, mixed.type);
        assertEquals("血压报警 · 高血压2级", mixed.title);
        assertTrue(mixed.message.contains("2级阈值"));
    }

    @Test
    public void bloodPressure_missingDeviceMapFallsBackToEstimateInReason() {
        AlarmRuleEngine engine = newEngine();
        AlarmEvent event = null;
        for (int i = 0; i < 3; i++) {
            List<AlarmEvent> events = engine.onBloodPressureReading(
                    bpWithDeviceMap(165, 102, 0, 1000 + i * 1000L));
            if (i == 2) {
                event = events.get(0);
            }
        }
        assertEquals(AlarmType.BLOOD_PRESSURE_HIGH, event.type);
        // 估算：102 + (165-102)/3 = 123。
        assertTrue(event.message.contains("MAP 123"));
        assertTrue(event.message.contains("公式估算"));
    }

    @Test
    public void bloodPressure_belowGradeOneIsNormalUnderCConfigAndResetsSequence() {
        AlarmRuleEngine engine = newEngine();

        assertTrue(engine.onBloodPressureReading(bp(165, 102, 1000)).isEmpty());
        assertTrue(engine.onBloodPressureReading(bp(165, 102, 2000)).isEmpty());
        assertEquals(2, engine.consecutiveCount(AlarmCategory.BLOOD_PRESSURE));

        // C 的 AppConfig 没有低血压/正常高值字段：未达1级起算线的有效读数都归正常档，会清零序列。
        // 因此 A 不会在这里自造 BP_LOW 或 ELEVATED 报警。
        assertTrue(engine.onBloodPressureReading(bp(125, 80, 3000)).isEmpty());
        assertEquals(0, engine.consecutiveCount(AlarmCategory.BLOOD_PRESSURE));
        assertFalse(engine.isAlarmActive(AlarmCategory.BLOOD_PRESSURE));

        for (int i = 0; i < 3; i++) {
            assertTrue(engine.onBloodPressureReading(bp(86, 54, 4000 + i * 1000L)).isEmpty());
        }
        assertEquals(0, engine.consecutiveCount(AlarmCategory.BLOOD_PRESSURE));

        assertTrue(engine.onBloodPressureReading(bp(165, 102, 7000)).isEmpty());
        assertEquals(1, engine.consecutiveCount(AlarmCategory.BLOOD_PRESSURE));
        assertTrue(engine.onBloodPressureReading(bp(165, 102, 8000)).isEmpty());
        List<AlarmEvent> events = engine.onBloodPressureReading(bp(165, 102, 9000));
        assertEquals(1, events.size());
        assertEquals(AlarmType.BLOOD_PRESSURE_HIGH, events.get(0).type);
    }

    @Test
    public void bloodPressure_incompleteOrInvalidReadingsAreIgnored() {
        AlarmRuleEngine engine = newEngine();

        // complete=false：即使数值看似异常也忽略，不计数不清零。
        assertTrue(engine.onBloodPressureReading(
                new NibpReading(PATIENT, 1000, 165, 102, 123, false)).isEmpty());
        assertEquals(0, engine.consecutiveCount(AlarmCategory.BLOOD_PRESSURE));

        assertTrue(engine.onBloodPressureReading(bp(165, 102, 1500)).isEmpty());
        assertEquals(1, engine.consecutiveCount(AlarmCategory.BLOOD_PRESSURE));
        assertTrue(engine.onBloodPressureReading(
                new NibpReading(PATIENT, 2000, 0, 102, 0, true)).isEmpty());
        assertTrue(engine.onBloodPressureReading(
                new NibpReading(PATIENT, 2500, 102, 165, 0, true)).isEmpty()); // SYS<DIA 非法
        assertEquals(1, engine.consecutiveCount(AlarmCategory.BLOOD_PRESSURE));

        // 重复投递同一测量时间：不重复计数。
        NibpReading second = bp(165, 102, 3000);
        assertTrue(engine.onBloodPressureReading(second).isEmpty());
        assertTrue(engine.onBloodPressureReading(second).isEmpty());
        assertEquals(2, engine.consecutiveCount(AlarmCategory.BLOOD_PRESSURE));

        List<AlarmEvent> events = engine.onBloodPressureReading(bp(165, 102, 4000));
        assertEquals(1, events.size());
        assertEquals(AlarmType.BLOOD_PRESSURE_HIGH, events.get(0).type);
    }

    @Test
    public void bloodPressure_customGradeThresholdsDriveAlarmType() {
        AlarmRuleEngine engine = new AlarmRuleEngine(new AppConfig.Builder()
                .systolicGrade1MinMmHg(150).systolicGrade2MinMmHg(170).systolicGrade3MinMmHg(190)
                .diastolicGrade1MinMmHg(95).diastolicGrade2MinMmHg(105).diastolicGrade3MinMmHg(120)
                .retestIntervalMinutes(1).build());
        // 140/90 默认是1级；自定义阈值下未达线，不报警并清零序列。
        engine.onBloodPressureReading(bp(165, 102, 1000));
        engine.onBloodPressureReading(bp(165, 102, 2000));
        assertEquals(2, engine.consecutiveCount(AlarmCategory.BLOOD_PRESSURE));
        assertTrue(engine.onBloodPressureReading(bp(140, 90, 3000)).isEmpty());
        assertEquals(0, engine.consecutiveCount(AlarmCategory.BLOOD_PRESSURE));

        // 150/96 达自定义1级。
        AlarmEvent ev = triggerBloodPressure(engine, 150, 96, 4000);
        assertEquals(AlarmType.BLOOD_PRESSURE_HIGH, ev.type);
        assertTrue(ev.title.contains("高血压1级"));

        // 190/80 达自定义3级 → CRITICAL 类型。
        AlarmRuleEngine e3 = new AlarmRuleEngine(new AppConfig.Builder()
                .systolicGrade1MinMmHg(150).systolicGrade2MinMmHg(170).systolicGrade3MinMmHg(190)
                .diastolicGrade1MinMmHg(95).diastolicGrade2MinMmHg(105).diastolicGrade3MinMmHg(120)
                .retestIntervalMinutes(1).build());
        AlarmEvent critical = triggerBloodPressure(e3, 190, 80, 1000);
        assertEquals(AlarmType.BLOOD_PRESSURE_CRITICAL, critical.type);
        assertEquals(GradeLevel.CRITICAL, com.leyutek.nibpmonitor.a.calc.AuxiliaryCalculator
                .gradeBloodPressure(190, 80, e3.getConfig()).level);
    }

    // ---------------------------------------------------------------------
    // 类别独立计数
    // ---------------------------------------------------------------------

    @Test
    public void temperatureAndBloodPressureCountersAreIndependent() {
        AlarmRuleEngine engine = newEngine();

        assertTrue(engine.onTemperatureReading(temp(38.5, 1000)).isEmpty());
        assertTrue(engine.onBloodPressureReading(bp(165, 102, 1100)).isEmpty());
        assertTrue(engine.onTemperatureReading(temp(38.5, 2000)).isEmpty());
        assertTrue(engine.onBloodPressureReading(bp(165, 102, 2100)).isEmpty());

        assertEquals(2, engine.consecutiveCount(AlarmCategory.TEMPERATURE));
        assertEquals(2, engine.consecutiveCount(AlarmCategory.BLOOD_PRESSURE));
        assertFalse(engine.isAlarmActive(AlarmCategory.TEMPERATURE));
        assertFalse(engine.isAlarmActive(AlarmCategory.BLOOD_PRESSURE));

        List<AlarmEvent> tempEvents = engine.onTemperatureReading(temp(38.5, 3000));
        assertEquals(1, tempEvents.size());
        assertEquals(AlarmType.TEMPERATURE_HIGH, tempEvents.get(0).type);
        assertTrue(engine.isAlarmActive(AlarmCategory.TEMPERATURE));
        assertFalse(engine.isAlarmActive(AlarmCategory.BLOOD_PRESSURE));
        assertEquals(2, engine.consecutiveCount(AlarmCategory.BLOOD_PRESSURE));

        List<AlarmEvent> bpEvents = engine.onBloodPressureReading(bp(165, 102, 3100));
        assertEquals(1, bpEvents.size());
        assertEquals(AlarmType.BLOOD_PRESSURE_HIGH, bpEvents.get(0).type);
        assertTrue(engine.isAlarmActive(AlarmCategory.BLOOD_PRESSURE));

        // 正常体温只复位体温，不影响血压的报警周期。
        assertTrue(engine.onTemperatureReading(temp(36.5, 4000)).isEmpty());
        assertFalse(engine.isAlarmActive(AlarmCategory.TEMPERATURE));
        assertTrue(engine.isAlarmActive(AlarmCategory.BLOOD_PRESSURE));
        assertEquals(3100L + INTERVAL, engine.nextReminderDueMs(AlarmCategory.BLOOD_PRESSURE));
    }

    // ---------------------------------------------------------------------
    // 复测提醒
    // ---------------------------------------------------------------------

    @Test
    public void defaultConfigRetestIntervalMinutesIsConvertedToMilliseconds() {
        AlarmRuleEngine engine = new AlarmRuleEngine(ConfigDefaults.create());
        AlarmEvent alarm = triggerTemperature(engine, 38.5, 1000); // t=3000
        assertEquals(AlarmType.TEMPERATURE_HIGH, alarm.type);
        long expectedInterval = ConfigDefaults.RETEST_INTERVAL_MINUTES * MS_PER_MINUTE;
        assertEquals(3000L + expectedInterval, engine.nextReminderDueMs(AlarmCategory.TEMPERATURE));
        assertTrue(engine.pollDue(3000L + expectedInterval - 1).isEmpty());
        List<AlarmEvent> due = engine.pollDue(3000L + expectedInterval);
        assertEquals(1, due.size());
        assertTrue(due.get(0).message.contains(ConfigDefaults.RETEST_INTERVAL_MINUTES + " 分钟"));
    }

    @Test
    public void retestReminder_firesAtIntervalAndRepeatsUntilNormal() {
        AlarmRuleEngine engine = newEngine();
        AlarmEvent alarm = triggerTemperature(engine, 38.5, 1000); // 触发于 t=3000
        assertEquals(AlarmType.TEMPERATURE_HIGH, alarm.type);
        assertEquals(3000L + INTERVAL, engine.earliestReminderDueMs());

        assertTrue("未到期不应提醒", engine.pollDue(3000L + INTERVAL - 1).isEmpty());

        List<AlarmEvent> firstDue = engine.pollDue(3000L + INTERVAL);
        assertEquals(1, firstDue.size());
        AlarmEvent reminder = firstDue.get(0);
        assertEquals(AlarmType.TEMPERATURE_RETEST_REMINDER, reminder.type);
        assertTrue(reminder.isReminder());
        assertEquals(PATIENT, reminder.patientId);
        assertEquals(3000L + INTERVAL, reminder.eventTimeMs);
        assertEquals("复测提醒 · 体温", reminder.title);
        assertTrue(reminder.message.contains("体温"));
        assertTrue(reminder.message.contains("请复测体温"));
        assertTrue(reminder.message.contains("1 分钟"));
        assertEquals(3, reminder.consecutiveCount);

        // 同一时刻再次 poll 不重复提醒。
        assertTrue(engine.pollDue(3000L + INTERVAL).isEmpty());
        // 下一个周期到期再提醒。
        assertEquals(3000L + 2 * INTERVAL, engine.nextReminderDueMs(AlarmCategory.TEMPERATURE));
        assertTrue(engine.pollDue(3000L + 2 * INTERVAL - 1).isEmpty());
        assertEquals(1, engine.pollDue(3000L + 2 * INTERVAL).size());

        // 有效正常测量 → 取消提醒，之后到期也无事件。
        assertTrue(engine.onTemperatureReading(temp(36.5, 3000L + 2 * INTERVAL + 1000)).isEmpty());
        assertFalse(engine.isAlarmActive(AlarmCategory.TEMPERATURE));
        assertTrue(engine.pollDue(3000L + 10 * INTERVAL).isEmpty());
        assertEquals(AlarmRuleEngine.NO_REMINDER, engine.earliestReminderDueMs());
    }

    @Test
    public void retestReminder_newAbnormalMeasurementRestartsInterval() {
        AlarmRuleEngine engine = newEngine();
        triggerTemperature(engine, 38.5, 1000); // 触发 3000，原到期 63000

        // 期间新的有效仍异常测量：不重复主报警，从 10000 起重新计时 → 到期 70000。
        assertTrue(engine.onTemperatureReading(temp(38.6, 10_000)).isEmpty());
        assertEquals(10_000L + INTERVAL, engine.nextReminderDueMs(AlarmCategory.TEMPERATURE));
        assertTrue(engine.pollDue(63_000).isEmpty());
        assertTrue(engine.pollDue(69_999).isEmpty());

        List<AlarmEvent> due = engine.pollDue(70_000);
        assertEquals(1, due.size());
        assertEquals(AlarmType.TEMPERATURE_RETEST_REMINDER, due.get(0).type);
        assertEquals(70_000L, due.get(0).eventTimeMs);
        // 提醒不会把连续异常次数清零，报警周期仍持续。
        assertTrue(engine.isAlarmActive(AlarmCategory.TEMPERATURE));
        assertEquals(4, engine.consecutiveCount(AlarmCategory.TEMPERATURE));
    }

    @Test
    public void retestReminder_invalidReadingDoesNotCancelPendingReminder() {
        AlarmRuleEngine engine = newEngine();
        triggerTemperature(engine, 38.5, 1000); // 到期 63000

        assertTrue(engine.onTemperatureReading(tempDetached(10_000)).isEmpty());
        assertTrue(engine.onTemperatureReading(temp(50.0, 15_000)).isEmpty());
        assertTrue(engine.isAlarmActive(AlarmCategory.TEMPERATURE));

        List<AlarmEvent> due = engine.pollDue(63_000);
        assertEquals(1, due.size());
        assertEquals(AlarmType.TEMPERATURE_RETEST_REMINDER, due.get(0).type);
    }

    @Test
    public void retestReminder_bloodPressureCategoryUsesItsOwnReminderType() {
        AlarmRuleEngine engine = newEngine();
        AlarmEvent alarm = triggerBloodPressure(engine, 165, 102, 1000); // 到期 63000
        assertEquals(AlarmType.BLOOD_PRESSURE_HIGH, alarm.type);

        assertTrue(engine.pollDue(62_999).isEmpty());
        List<AlarmEvent> due = engine.pollDue(63_000);
        assertEquals(1, due.size());
        AlarmEvent reminder = due.get(0);
        assertEquals(AlarmType.BLOOD_PRESSURE_RETEST_REMINDER, reminder.type);
        assertTrue(reminder.isReminder());
        assertTrue(reminder.title.contains("复测提醒"));
        assertTrue(reminder.title.contains("血压"));
        assertTrue(reminder.message.contains("请复测血压"));

        // 有效血压正常 → 取消。
        assertTrue(engine.onBloodPressureReading(bp(118, 76, 70_000)).isEmpty());
        assertFalse(engine.isAlarmActive(AlarmCategory.BLOOD_PRESSURE));
        assertTrue(engine.pollDue(200_000).isEmpty());
    }

    @Test
    public void retestReminder_bothCategoriesCanBeDueInOnePoll() {
        AlarmRuleEngine engine = newEngine();
        triggerTemperature(engine, 38.5, 1000);       // 触发3000，到期63000
        triggerBloodPressure(engine, 165, 102, 0);    // 触发2000，到期62000

        assertTrue(engine.pollDue(61_999).isEmpty());
        List<AlarmEvent> at62 = engine.pollDue(62_000);
        assertEquals(1, at62.size());
        assertEquals(AlarmType.BLOOD_PRESSURE_RETEST_REMINDER, at62.get(0).type);
        assertEquals(63_000L, engine.earliestReminderDueMs());

        List<AlarmEvent> at63 = engine.pollDue(63_000);
        assertEquals(1, at63.size());
        assertEquals(AlarmType.TEMPERATURE_RETEST_REMINDER, at63.get(0).type);
    }

    // ---------------------------------------------------------------------
    // 配置变更
    // ---------------------------------------------------------------------

    @Test
    public void updateConfig_resetsCountersAndUsesNewNAndInterval() {
        AlarmRuleEngine engine = newEngine();
        assertTrue(engine.onTemperatureReading(temp(38.5, 1000)).isEmpty());
        assertTrue(engine.onTemperatureReading(temp(38.5, 2000)).isEmpty());
        assertEquals(2, engine.consecutiveCount(AlarmCategory.TEMPERATURE));

        AppConfig faster = new AppConfig.Builder()
                .consecutiveAbnormalCount(2)
                .retestIntervalMinutes(2)
                .build();
        engine.updateConfig(faster);
        assertEquals(0, engine.consecutiveCount(AlarmCategory.TEMPERATURE));
        assertFalse(engine.isAlarmActive(AlarmCategory.TEMPERATURE));

        assertTrue(engine.onTemperatureReading(temp(38.5, 3000)).isEmpty());
        assertEquals(1, engine.consecutiveCount(AlarmCategory.TEMPERATURE));
        List<AlarmEvent> events = engine.onTemperatureReading(temp(38.5, 4000));
        assertEquals(1, events.size());
        assertEquals(2, events.get(0).consecutiveCount);
        assertTrue(events.get(0).message.contains("触发次数 2"));
        assertEquals(4000L + 2 * MS_PER_MINUTE, engine.nextReminderDueMs(AlarmCategory.TEMPERATURE));

        List<AlarmEvent> due = engine.pollDue(4000L + 2 * MS_PER_MINUTE);
        assertEquals(1, due.size());
        assertTrue(due.get(0).message.contains("2 分钟"));

        // 重置运行期状态后计数/提醒都清空。
        engine.reset();
        assertEquals(0, engine.consecutiveCount(AlarmCategory.TEMPERATURE));
        assertFalse(engine.isAlarmActive(AlarmCategory.TEMPERATURE));
        assertTrue(engine.pollDue(10_000_000L).isEmpty());
    }
}
