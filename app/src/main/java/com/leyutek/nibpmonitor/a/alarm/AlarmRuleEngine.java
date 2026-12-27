package com.leyutek.nibpmonitor.a.alarm;

import com.leyutek.nibpmonitor.a.calc.AuxiliaryCalculator;
import com.leyutek.nibpmonitor.a.calc.DerivedMetrics;
import com.leyutek.nibpmonitor.a.calc.GradeLevel;
import com.leyutek.nibpmonitor.a.calc.GradeResult;
import com.leyutek.nibpmonitor.a.model.NibpReading;
import com.leyutek.nibpmonitor.a.model.TemperatureReading;
import com.leyutek.nibpmonitor.config.AppConfig;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * 分工 A：报警规则引擎（纯 Java，可脱离 Android 做单元测试）。
 *
 * <p>核心规则：有效新测量 → 辅助计算分级 → 异常则对应类别连续计数 → 连续 N 次触发一次主报警
 * → 启动复测提醒计时（按配置间隔重复，直到新的有效正常测量解除）。</p>
 *
 * <p>所有阈值/规则参数只来自 C 的 {@link AppConfig}：</p>
 * <ul>
 *   <li>体温低/高限：判定 T1 偏低/偏高；</li>
 *   <li>血压 1/2/3 级起算值：判定高血压1/2/3级，3 级为 CRITICAL；</li>
 *   <li>consecutiveAbnormalCount：连续异常触发次数 N；</li>
 *   <li>retestIntervalMinutes：复测间隔（分钟），内部换算为毫秒计时。</li>
 * </ul>
 *
 * <p>本类不读取 SharedPreferences、不复制默认值、不负责弹窗/通知/持久化，只产生 AlarmEvent。</p>
 */
public final class AlarmRuleEngine {

    public static final long NO_REMINDER = Long.MAX_VALUE;
    private static final long MS_PER_MINUTE = 60_000L;

    private AppConfig config;
    private final CategoryState temperatureState = new CategoryState();
    private final CategoryState bloodPressureState = new CategoryState();

    // 事件去重：同一类别收到完全相同时间戳的重复投递（如轮询重复）不重复计数。
    private long lastTemperaturePatientId = Long.MIN_VALUE;
    private long lastTemperatureEventAtMs = Long.MIN_VALUE;
    private long lastNibpPatientId = Long.MIN_VALUE;
    private long lastNibpEventAtMs = Long.MIN_VALUE;

    public AlarmRuleEngine(AppConfig config) {
        this.config = Objects.requireNonNull(config, "config");
    }

    /**
     * 配置变更（C 保存新阈值后）调用：清空在途计数/计时，全部按新快照重新评估。
     */
    public synchronized void updateConfig(AppConfig newConfig) {
        this.config = Objects.requireNonNull(newConfig, "newConfig");
        reset();
    }

    /** 清空运行期的连续计数、报警周期与复测计时（不做持久化）。 */
    public synchronized void reset() {
        temperatureState.reset();
        bloodPressureState.reset();
        lastTemperaturePatientId = Long.MIN_VALUE;
        lastTemperatureEventAtMs = Long.MIN_VALUE;
        lastNibpPatientId = Long.MIN_VALUE;
        lastNibpEventAtMs = Long.MIN_VALUE;
    }

    // ---------------------------------------------------------------------
    // 输入新测量事件
    // ---------------------------------------------------------------------

    /**
     * 提交一条新的体温读数。主判读口径为 T1；T2 按示例继续展示，但不触发当前报警。
     *
     * @return 本次触发的主报警事件；未触发/无效/重复时为空列表
     */
    public synchronized List<AlarmEvent> onTemperatureReading(TemperatureReading reading) {
        if (reading == null
                || !reading.t1LeadConnected
                || !AuxiliaryCalculator.isValidTemperature(reading.t1Celsius)) {
            // 导联脱落 / 数据无效：不计数，也不清零在途连续异常。
            return Collections.emptyList();
        }
        if (reading.patientId == lastTemperaturePatientId
                && reading.measuredAtMs == lastTemperatureEventAtMs) {
            return Collections.emptyList(); // 同一读数重复投递，不重复算一次测量
        }
        lastTemperaturePatientId = reading.patientId;
        lastTemperatureEventAtMs = reading.measuredAtMs;

        GradeResult grade = AuxiliaryCalculator.gradeTemperature(reading.t1Celsius, config);
        if (!isAlarmLevel(grade.level)) {
            temperatureState.reset();
            return Collections.emptyList();
        }

        temperatureState.consecutiveCount++;
        if (temperatureState.alarmActive) {
            // 同一异常周期内再次异常：不重复发主报警，只从本次起重新计算复测间隔。
            temperatureState.nextReminderDueMs = reading.measuredAtMs + retestIntervalMs(config);
            return Collections.emptyList();
        }
        if (temperatureState.consecutiveCount < config.getConsecutiveAbnormalCount()) {
            return Collections.emptyList();
        }

        temperatureState.alarmActive = true;
        temperatureState.activePatientId = reading.patientId;
        temperatureState.nextReminderDueMs = reading.measuredAtMs + retestIntervalMs(config);

        AlarmType type = grade.level == GradeLevel.LOW
                ? AlarmType.TEMPERATURE_LOW : AlarmType.TEMPERATURE_HIGH;
        String title = "体温报警 · " + (grade.level == GradeLevel.LOW ? "偏低" : "偏高");
        String message = buildTemperatureReason(reading, grade);
        return Collections.singletonList(new AlarmEvent(
                reading.patientId,
                reading.measuredAtMs,
                type,
                title,
                message,
                temperatureState.consecutiveCount));
    }

    /**
     * 提交一次测量结束的完整血压结果（SYS、DIA、MAP）。
     *
     * @return 本次触发的主报警事件；未触发/无效/重复时为空列表
     */
    public synchronized List<AlarmEvent> onBloodPressureReading(NibpReading reading) {
        if (reading == null
                || !reading.complete
                || !AuxiliaryCalculator.isValidBloodPressure(reading.systolicMmHg, reading.diastolicMmHg)) {
            return Collections.emptyList();
        }
        if (reading.patientId == lastNibpPatientId && reading.measuredAtMs == lastNibpEventAtMs) {
            return Collections.emptyList();
        }
        lastNibpPatientId = reading.patientId;
        lastNibpEventAtMs = reading.measuredAtMs;

        GradeResult grade = AuxiliaryCalculator.gradeBloodPressure(
                reading.systolicMmHg, reading.diastolicMmHg, config);
        if (!isAlarmLevel(grade.level)) {
            bloodPressureState.reset();
            return Collections.emptyList();
        }

        bloodPressureState.consecutiveCount++;
        if (bloodPressureState.alarmActive) {
            bloodPressureState.nextReminderDueMs = reading.measuredAtMs + retestIntervalMs(config);
            return Collections.emptyList();
        }
        if (bloodPressureState.consecutiveCount < config.getConsecutiveAbnormalCount()) {
            return Collections.emptyList();
        }

        bloodPressureState.alarmActive = true;
        bloodPressureState.activePatientId = reading.patientId;
        bloodPressureState.nextReminderDueMs = reading.measuredAtMs + retestIntervalMs(config);

        AlarmType type = grade.level == GradeLevel.CRITICAL
                ? AlarmType.BLOOD_PRESSURE_CRITICAL : AlarmType.BLOOD_PRESSURE_HIGH;
        String title = "血压报警 · " + grade.label;
        String message = buildBloodPressureReason(reading, grade);
        return Collections.singletonList(new AlarmEvent(
                reading.patientId,
                reading.measuredAtMs,
                type,
                title,
                message,
                bloodPressureState.consecutiveCount));
    }

    // ---------------------------------------------------------------------
    // 复测提醒（时间驱动）
    // ---------------------------------------------------------------------

    /**
     * 由调度器（MainActivity 主线程 Handler）在到期时调用：产生所有到期的复测提醒事件。
     *
     * <p>到期且该类仍处于异常报警周期 → 发一次提醒事件，并把下一次到期时间设为
     * now + 配置的复测间隔。正常测量会在 onXxxReading 中取消提醒；无效读数不取消。</p>
     */
    public synchronized List<AlarmEvent> pollDue(long nowMs) {
        List<AlarmEvent> events = null;
        events = appendReminderIfDue(temperatureState, AlarmCategory.TEMPERATURE, nowMs, events);
        events = appendReminderIfDue(bloodPressureState, AlarmCategory.BLOOD_PRESSURE, nowMs, events);
        return events == null ? Collections.emptyList() : events;
    }

    private List<AlarmEvent> appendReminderIfDue(CategoryState state,
                                                AlarmCategory category,
                                                long nowMs,
                                                List<AlarmEvent> events) {
        if (!state.alarmActive
                || state.nextReminderDueMs == NO_REMINDER
                || nowMs < state.nextReminderDueMs) {
            return events;
        }
        if (events == null) {
            events = new ArrayList<AlarmEvent>(2);
        }
        AlarmType type = category == AlarmCategory.TEMPERATURE
                ? AlarmType.TEMPERATURE_RETEST_REMINDER
                : AlarmType.BLOOD_PRESSURE_RETEST_REMINDER;
        String title = "复测提醒 · " + category.displayName;
        String message = category.displayName + "异常报警持续中，已到复测间隔（"
                + formatIntervalMinutes(config) + "），请复测" + category.displayName
                + "。若复测结果为有效正常，提醒将自动解除。";
        events.add(new AlarmEvent(
                state.activePatientId,
                nowMs,
                type,
                title,
                message,
                state.consecutiveCount));
        // 一次只发一条到期提醒；下一次从实际发出时重新计时，避免积压后连续刷屏。
        state.nextReminderDueMs = nowMs + retestIntervalMs(config);
        return events;
    }

    // ---------------------------------------------------------------------
    // 对外只读状态（供页面显示报警条 / 调试）
    // ---------------------------------------------------------------------

    public synchronized int consecutiveCount(AlarmCategory category) {
        return stateOf(category).consecutiveCount;
    }

    public synchronized boolean isAlarmActive(AlarmCategory category) {
        return stateOf(category).alarmActive;
    }

    /** 下一次复测提醒到期时间；没有在途提醒时返回 {@link #NO_REMINDER}。 */
    public synchronized long nextReminderDueMs(AlarmCategory category) {
        CategoryState state = stateOf(category);
        return state.alarmActive ? state.nextReminderDueMs : NO_REMINDER;
    }

    /** 两类报警中最早的下一次复测到期时间；都无提醒时返回 {@link #NO_REMINDER}。 */
    public synchronized long earliestReminderDueMs() {
        long t = temperatureState.alarmActive ? temperatureState.nextReminderDueMs : NO_REMINDER;
        long b = bloodPressureState.alarmActive ? bloodPressureState.nextReminderDueMs : NO_REMINDER;
        return Math.min(t, b);
    }

    public synchronized AppConfig getConfig() {
        return config;
    }

    // ---------------------------------------------------------------------
    // 内部：类型、文案、状态
    // ---------------------------------------------------------------------

    private CategoryState stateOf(AlarmCategory category) {
        return category == AlarmCategory.TEMPERATURE ? temperatureState : bloodPressureState;
    }

    private static boolean isAlarmLevel(GradeLevel level) {
        return level == GradeLevel.LOW || level == GradeLevel.HIGH || level == GradeLevel.CRITICAL;
    }

    private static long retestIntervalMs(AppConfig cfg) {
        return cfg.getRetestIntervalMinutes() * MS_PER_MINUTE;
    }

    private String buildTemperatureReason(TemperatureReading reading, GradeResult grade) {
        String relation;
        if ("TEMP_LOW".equals(grade.code)) {
            relation = "低于低限 " + fmt(config.getTemperatureLowC()) + "℃";
        } else {
            relation = "高于高限 " + fmt(config.getTemperatureHighC()) + "℃";
        }
        return String.format(Locale.ROOT,
                "T1 体温 %s℃，%s，判定：%s；已连续 %d 次异常（触发次数 %d）。",
                fmt(reading.t1Celsius),
                relation,
                grade.label,
                temperatureState.consecutiveCount,
                config.getConsecutiveAbnormalCount());
    }

    private String buildBloodPressureReason(NibpReading reading, GradeResult grade) {
        Optional<DerivedMetrics> derived = AuxiliaryCalculator.deriveBloodPressureMetrics(
                reading.systolicMmHg, reading.diastolicMmHg);
        int map = reading.deviceMapMmHg > 0
                ? reading.deviceMapMmHg
                : derived.get().roundedMapEstimateMmHg();
        String mapSource = reading.deviceMapMmHg > 0 ? "设备值" : "公式估算";
        String basis;
        switch (grade.code) {
            case "BP_GRADE_3":
                basis = "SYS/DIA 达到 " + config.getSystolicGrade3MinMmHg() + "/"
                        + config.getDiastolicGrade3MinMmHg() + " mmHg 的3级阈值";
                break;
            case "BP_GRADE_2":
                basis = "SYS/DIA 达到 " + config.getSystolicGrade2MinMmHg() + "/"
                        + config.getDiastolicGrade2MinMmHg() + " mmHg 的2级阈值";
                break;
            case "BP_GRADE_1":
            default:
                basis = "SYS/DIA 达到 " + config.getSystolicGrade1MinMmHg() + "/"
                        + config.getDiastolicGrade1MinMmHg() + " mmHg 的1级阈值";
                break;
        }
        return String.format(Locale.ROOT,
                "血压 %d/%d mmHg（MAP %d，%s），%s，判定：%s；已连续 %d 次异常（触发次数 %d）。",
                reading.systolicMmHg,
                reading.diastolicMmHg,
                map,
                mapSource,
                basis,
                grade.label,
                bloodPressureState.consecutiveCount,
                config.getConsecutiveAbnormalCount());
    }

    private static String fmt(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private static String formatIntervalMinutes(AppConfig cfg) {
        return cfg.getRetestIntervalMinutes() + " 分钟";
    }

    private static final class CategoryState {
        int consecutiveCount;
        boolean alarmActive;
        long activePatientId = Long.MIN_VALUE;
        long nextReminderDueMs = NO_REMINDER;

        void reset() {
            consecutiveCount = 0;
            alarmActive = false;
            activePatientId = Long.MIN_VALUE;
            nextReminderDueMs = NO_REMINDER;
        }
    }
}
