package com.leyutek.nibpmonitor.a.alarm;

import com.leyutek.nibpmonitor.a.calc.AuxiliaryCalculator;
import com.leyutek.nibpmonitor.a.calc.DerivedMetrics;
import com.leyutek.nibpmonitor.a.calc.GradeLevel;
import com.leyutek.nibpmonitor.a.calc.GradeResult;
import com.leyutek.nibpmonitor.a.calc.MapValue;
import com.leyutek.nibpmonitor.a.model.NibpReading;
import com.leyutek.nibpmonitor.a.model.TemperatureReading;
import com.leyutek.nibpmonitor.config.AppConfig;
import com.leyutek.nibpmonitor.data.AlarmRecord;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * 分工 A：实时报警/复测提醒规则引擎（纯 Java，可 JVM 单测）。
 *
 * <p>整改后范围与 r5 B/C 契约对齐：T1、T2 两路体温各自独立判读与计数；血压按
 * SYS/DIA 各自分级取整体最重级别用于整体提醒；脉率按 C 的 pulseLowBpm/pulseHighBpm
 * 独立判读。所有阈值只来自 C 的 AppConfig（不硬编码、不存默认值）。</p>
 *
 * <p>本类只产生运行期 {@link RealtimeAlert} 供应用内弹窗/状态栏通知/实时页报警条。
 * 真正落库的每测量异常项由 {@link ModuleAAlarmRecorder} 输出 B 的 AlarmRecord，经
 * MeasurementRecorder → HealthRepository.insertSession 关联 measurementId 写入 SQLite；
 * 两层使用同一套 AuxiliaryCalculator 计算口径，但提醒事件不冒充已入库。</p>
 *
 * <p>连续 N 次：只对有效新测量事件计数；无效/脱落/未结束不计数也不清零；有效正常读数清零
 * 并结束异常周期；连续异常达到 N 时同一异常周期只触发一次主提醒；继续异常只重新开始复测计时。</p>
 */
public final class AlarmRuleEngine {

    public static final long NO_REMINDER = Long.MAX_VALUE;
    private static final long MS_PER_MINUTE = 60_000L;

    private AppConfig config;
    private final Map<AlarmCategory, CategoryState> states = new EnumMap<AlarmCategory, CategoryState>(AlarmCategory.class);

    private String lastTemperaturePatientId;
    private long lastTemperatureEventAtMs = Long.MIN_VALUE;
    private boolean hasLastTemperature;
    private String lastNibpPatientId;
    private long lastNibpEventAtMs = Long.MIN_VALUE;
    private boolean hasLastNibp;

    public AlarmRuleEngine(AppConfig config) {
        this.config = Objects.requireNonNull(config, "config");
        for (AlarmCategory c : AlarmCategory.values()) states.put(c, new CategoryState());
    }

    /** C 保存新配置后调用：清运行期计数/计时，全部按新快照评估。 */
    public synchronized void updateConfig(AppConfig newConfig) {
        this.config = Objects.requireNonNull(newConfig, "newConfig");
        reset();
    }

    public synchronized void reset() {
        for (CategoryState s : states.values()) s.reset();
        hasLastTemperature = false;
        hasLastNibp = false;
        lastTemperaturePatientId = null;
        lastNibpPatientId = null;
        lastTemperatureEventAtMs = Long.MIN_VALUE;
        lastNibpEventAtMs = Long.MIN_VALUE;
    }

    // ---------------------------------------------------------------------
    // 输入新测量
    // ---------------------------------------------------------------------

    /** 一条新的体温读数：分别处理 T1、T2 两路（同一读数里可同时产生两条提醒）。 */
    public synchronized List<RealtimeAlert> onTemperatureReading(TemperatureReading r) {
        if (r == null) return Collections.emptyList();
        if (hasLastTemperature && r.measuredAtMs == lastTemperatureEventAtMs
                && equal(r.patientId, lastTemperaturePatientId)) {
            return Collections.emptyList();
        }
        hasLastTemperature = true;
        lastTemperaturePatientId = r.patientId;
        lastTemperatureEventAtMs = r.measuredAtMs;

        List<RealtimeAlert> out = new ArrayList<RealtimeAlert>(2);
        if (r.t1LeadConnected && AuxiliaryCalculator.isValidTemperature(r.t1Celsius)) {
            GradeResult g = AuxiliaryCalculator.gradeTemperature(r.t1Celsius, config);
            appendTemperature(out, r, 1, r.t1Celsius, g);
        }
        if (r.t2LeadConnected && AuxiliaryCalculator.isValidTemperature(r.t2Celsius)) {
            GradeResult g = AuxiliaryCalculator.gradeTemperature(r.t2Celsius, config);
            appendTemperature(out, r, 2, r.t2Celsius, g);
        }
        return out;
    }

    /** 一次测量结束的完整 NIBP 结果：同时处理血压与脉率（两者独立计数）。 */
    public synchronized List<RealtimeAlert> onBloodPressureReading(NibpReading r) {
        if (r == null || !r.complete
                || !AuxiliaryCalculator.isValidBloodPressure(r.systolicMmHg, r.diastolicMmHg)) {
            return Collections.emptyList();
        }
        if (hasLastNibp && r.measuredAtMs == lastNibpEventAtMs && equal(r.patientId, lastNibpPatientId)) {
            return Collections.emptyList();
        }
        hasLastNibp = true;
        lastNibpPatientId = r.patientId;
        lastNibpEventAtMs = r.measuredAtMs;

        List<RealtimeAlert> out = new ArrayList<RealtimeAlert>(2);
        appendBloodPressure(out, r);
        if (AuxiliaryCalculator.isValidPulse(r.pulseRateBpm)) {
            appendPulse(out, r);
        }
        return out;
    }

    // ---------------------------------------------------------------------
    // 各指标实时提醒
    // ---------------------------------------------------------------------

    private void appendTemperature(List<RealtimeAlert> out, TemperatureReading r, int channel,
                                   double value, GradeResult grade) {
        AlarmCategory category = channel == 1 ? AlarmCategory.TEMPERATURE_T1 : AlarmCategory.TEMPERATURE_T2;
        CategoryState s = states.get(category);
        if (!grade.level.isAlarmLevel()) {
            s.reset();
            return;
        }
        s.consecutiveCount++;
        long due = r.measuredAtMs + retestIntervalMs(config);
        if (s.alarmActive) {
            s.nextReminderDueMs = due;
            return;
        }
        if (s.consecutiveCount < config.getConsecutiveAbnormalCount()) return;
        s.alarmActive = true;
        s.activePatientId = r.patientId;
        s.nextReminderDueMs = due;
        boolean low = grade.level == GradeLevel.LOW;
        double threshold = low ? config.getTemperatureLowC() : config.getTemperatureHighC();
        String relation = low ? "低于低限 " : "高于高限 ";
        String title = "T" + channel + " 体温报警 · " + (low ? "偏低" : "偏高");
        String message = String.format(Locale.ROOT,
                "T%d 体温 %s℃，%s%s℃，判定：%s；已连续 %d 次异常（触发次数 %d）。",
                channel, fmt(value), relation, fmt(threshold), grade.label,
                s.consecutiveCount, config.getConsecutiveAbnormalCount());
        out.add(new RealtimeAlert(category, false,
                low ? AlarmRecord.TYPE_TEMP_LOW : AlarmRecord.TYPE_TEMP_HIGH, 0,
                r.measuredAtMs, title, message, s.consecutiveCount));
    }

    private void appendBloodPressure(List<RealtimeAlert> out, NibpReading r) {
        CategoryState s = states.get(AlarmCategory.BLOOD_PRESSURE);
        int sysGrade = AuxiliaryCalculator.systolicGrade(r.systolicMmHg, config);
        int diaGrade = AuxiliaryCalculator.diastolicGrade(r.diastolicMmHg, config);
        int grade = Math.max(sysGrade, diaGrade);
        if (grade == 0) {
            s.reset();
            return;
        }
        s.consecutiveCount++;
        long due = r.measuredAtMs + retestIntervalMs(config);
        if (s.alarmActive) {
            s.nextReminderDueMs = due;
            return;
        }
        if (s.consecutiveCount < config.getConsecutiveAbnormalCount()) return;
        s.alarmActive = true;
        s.activePatientId = r.patientId;
        s.nextReminderDueMs = due;

        boolean useSys = sysGrade >= diaGrade; // 同级别时选 SYS 作为主报类型
        String type = useSys
                ? (sysGrade == 3 ? AlarmRecord.TYPE_SYS_GRADE3 : sysGrade == 2 ? AlarmRecord.TYPE_SYS_GRADE2 : AlarmRecord.TYPE_SYS_GRADE1)
                : (diaGrade == 3 ? AlarmRecord.TYPE_DIA_GRADE3 : diaGrade == 2 ? AlarmRecord.TYPE_DIA_GRADE2 : AlarmRecord.TYPE_DIA_GRADE1);
        GradeResult overall = AuxiliaryCalculator.gradeBloodPressure(r.systolicMmHg, r.diastolicMmHg, config);
        Optional<DerivedMetrics> derived = AuxiliaryCalculator.deriveBloodPressureMetrics(r.systolicMmHg, r.diastolicMmHg);
        MapValue map = AuxiliaryCalculator.selectMap(r.deviceMapMmHg, derived.get().meanArterialPressureEstimateMmHg);
        String title = "血压报警 · " + overall.label;
        String message = String.format(Locale.ROOT,
                "血压 %d/%d mmHg（MAP %d，%s），判定：%s；已连续 %d 次异常（触发次数 %d）。",
                r.systolicMmHg, r.diastolicMmHg, map.valueMmHg,
                map.isFromDevice() ? "设备值" : "公式估算", overall.label,
                s.consecutiveCount, config.getConsecutiveAbnormalCount());
        out.add(new RealtimeAlert(AlarmCategory.BLOOD_PRESSURE, false, type, grade,
                r.measuredAtMs, title, message, s.consecutiveCount));
    }

    private void appendPulse(List<RealtimeAlert> out, NibpReading r) {
        AlarmCategory category = AlarmCategory.PULSE;
        CategoryState s = states.get(category);
        GradeResult grade = AuxiliaryCalculator.gradePulse(r.pulseRateBpm, config);
        if (!grade.level.isAlarmLevel()) {
            s.reset();
            return;
        }
        s.consecutiveCount++;
        long due = r.measuredAtMs + retestIntervalMs(config);
        if (s.alarmActive) {
            s.nextReminderDueMs = due;
            return;
        }
        if (s.consecutiveCount < config.getConsecutiveAbnormalCount()) return;
        s.alarmActive = true;
        s.activePatientId = r.patientId;
        s.nextReminderDueMs = due;
        boolean low = grade.level == GradeLevel.LOW;
        double threshold = low ? config.getPulseLowBpm() : config.getPulseHighBpm();
        String relation = low ? "低于低限 " : "高于高限 ";
        String title = "脉搏报警 · " + (low ? "偏低" : "偏高");
        String message = String.format(Locale.ROOT,
                "脉率 %d 次/分，%s%d 次/分，判定：%s；已连续 %d 次异常（触发次数 %d）。",
                r.pulseRateBpm, relation, (int) threshold, grade.label,
                s.consecutiveCount, config.getConsecutiveAbnormalCount());
        out.add(new RealtimeAlert(category, false,
                low ? AlarmRecord.TYPE_PULSE_LOW : AlarmRecord.TYPE_PULSE_HIGH, 0,
                r.measuredAtMs, title, message, s.consecutiveCount));
    }

    // ---------------------------------------------------------------------
    // 复测提醒 / 状态
    // ---------------------------------------------------------------------

    public synchronized List<RealtimeAlert> pollDue(long nowMs) {
        List<RealtimeAlert> out = null;
        for (AlarmCategory c : AlarmCategory.values()) {
            CategoryState s = states.get(c);
            if (!s.alarmActive || s.nextReminderDueMs == NO_REMINDER || nowMs < s.nextReminderDueMs) continue;
            if (out == null) out = new ArrayList<RealtimeAlert>(2);
            String type = reminderType(c);
            String title = "复测提醒 · " + c.displayName;
            String message = c.displayName + "异常报警持续中，已到复测间隔（" + config.getRetestIntervalMinutes()
                    + " 分钟），请复测" + c.displayName + "。若复测结果为有效正常，提醒将自动解除。";
            out.add(new RealtimeAlert(c, true, type, 0, nowMs, title, message, s.consecutiveCount));
            s.nextReminderDueMs = nowMs + retestIntervalMs(config);
        }
        return out == null ? Collections.<RealtimeAlert>emptyList() : out;
    }

    private static String reminderType(AlarmCategory c) {
        if (c == AlarmCategory.TEMPERATURE_T1) return "temp1_retest_reminder";
        if (c == AlarmCategory.TEMPERATURE_T2) return "temp2_retest_reminder";
        if (c == AlarmCategory.BLOOD_PRESSURE) return "bp_retest_reminder";
        return "pulse_retest_reminder";
    }

    public synchronized int consecutiveCount(AlarmCategory category) {
        return states.get(category).consecutiveCount;
    }

    public synchronized boolean isAlarmActive(AlarmCategory category) {
        return states.get(category).alarmActive;
    }

    /** 任一类别仍处于异常报警周期时返回 true；用于持续提示音的解险停止判断。 */
    public synchronized boolean hasActiveAlarm() {
        for (CategoryState s : states.values()) {
            if (s.alarmActive) return true;
        }
        return false;
    }

    public synchronized long nextReminderDueMs(AlarmCategory category) {
        CategoryState s = states.get(category);
        return s.alarmActive ? s.nextReminderDueMs : NO_REMINDER;
    }

    public synchronized long earliestReminderDueMs() {
        long min = NO_REMINDER;
        for (CategoryState s : states.values()) {
            if (s.alarmActive) min = Math.min(min, s.nextReminderDueMs);
        }
        return min;
    }

    public synchronized AppConfig getConfig() { return config; }

    private static boolean equal(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    private static long retestIntervalMs(AppConfig c) {
        return c.getRetestIntervalMinutes() * MS_PER_MINUTE;
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%.1f", v);
    }

    private static final class CategoryState {
        int consecutiveCount;
        boolean alarmActive;
        String activePatientId;
        long nextReminderDueMs = NO_REMINDER;

        void reset() {
            consecutiveCount = 0;
            alarmActive = false;
            activePatientId = null;
            nextReminderDueMs = NO_REMINDER;
        }
    }
}
