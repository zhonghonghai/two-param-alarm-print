package com.leyutek.nibpmonitor.a.alarm;

import com.leyutek.nibpmonitor.a.calc.AuxiliaryCalculator;
import com.leyutek.nibpmonitor.a.calc.GradeLevel;
import com.leyutek.nibpmonitor.a.calc.GradeResult;
import com.leyutek.nibpmonitor.a.model.NibpReading;
import com.leyutek.nibpmonitor.a.model.TemperatureReading;
import com.leyutek.nibpmonitor.config.AppConfig;
import com.leyutek.nibpmonitor.data.AlarmRecord;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * 分工 A：实时报警规则引擎（纯 Java，可 JVM 单测）。
 *
 * <p>整改后的触发口径：每一段异常周期内的第一次有效异常立即产生一次实时报警，不累计次数、
 * 不等待连续 N 次，也不产生 15 分钟复测提醒。T1、T2、整体血压、脉搏各自独立维持异常周期；
 * 同一次读数可同时产生多条提示。持续异常期间不再重复弹窗/报警，只有该类别出现有效正常读数
 * 结束异常周期后，下一次异常才会重新触发。连续相同时间戳/患者的同一事件只处理一次。</p>
 *
 * <p>本类只产生运行期 {@link RealtimeAlert} 供应用内弹窗/状态栏通知/提示音使用；
 * 真正落库的每测量异常项由 {@link ModuleAAlarmRecorder} 输出 B 的 AlarmRecord，经
 * MeasurementRecorder → HealthRepository.insertSession 关联 measurementId 写入 SQLite。
 * 所有阈值仍只来自 C 的 AppConfig（不硬编码、不保存默认值）。</p>
 */
public final class AlarmRuleEngine {

    private static final String CLINICAL_NOTICE = "数据异常，数据仅供参考，请结合临床诊断。";

    private AppConfig config;
    /** 各类别当前是否处于“已报警、尚未恢复正常”的异常周期。 */
    private final EnumSet<AlarmCategory> activeCategories =
            EnumSet.noneOf(AlarmCategory.class);

    private String lastTemperaturePatientId;
    private long lastTemperatureEventAtMs = Long.MIN_VALUE;
    private boolean hasLastTemperature;
    private String lastNibpPatientId;
    private long lastNibpEventAtMs = Long.MIN_VALUE;
    private boolean hasLastNibp;

    public AlarmRuleEngine(AppConfig config) {
        this.config = Objects.requireNonNull(config, "config");
    }

    /** C 保存新配置后调用：立即使用新阈值，并结束旧的异常周期/去重状态。 */
    public synchronized void updateConfig(AppConfig newConfig) {
        this.config = Objects.requireNonNull(newConfig, "newConfig");
        reset();
    }

    /** 结束所有异常周期并清空同事件去重状态。 */
    public synchronized void reset() {
        activeCategories.clear();
        hasLastTemperature = false;
        hasLastNibp = false;
        lastTemperaturePatientId = null;
        lastNibpPatientId = null;
        lastTemperatureEventAtMs = Long.MIN_VALUE;
        lastNibpEventAtMs = Long.MIN_VALUE;
    }

    // ---------------------------------------------------------------------
    // 输入新测量：一次有效异常立即报警一次
    // ---------------------------------------------------------------------

    /** 一条新的体温读数：T1/T2 各自在异常周期第一次异常时产生提示。 */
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
            GradeResult grade = AuxiliaryCalculator.gradeTemperature(r.t1Celsius, config);
            appendTemperature(out, r, 1, r.t1Celsius, grade);
        }
        if (r.t2LeadConnected && AuxiliaryCalculator.isValidTemperature(r.t2Celsius)) {
            GradeResult grade = AuxiliaryCalculator.gradeTemperature(r.t2Celsius, config);
            appendTemperature(out, r, 2, r.t2Celsius, grade);
        }
        return out;
    }

    /** 一次测量结束的完整 NIBP 结果：血压与脉率各自在异常周期第一次异常时产生提示。 */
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

    private void appendTemperature(List<RealtimeAlert> out, TemperatureReading r, int channel,
                                   double value, GradeResult grade) {
        if (!grade.level.isAlarmLevel()) {
            activeCategories.remove(categoryForChannel(channel));
            return;
        }
        AlarmCategory category = categoryForChannel(channel);
        // 同一异常周期内持续异常只弹一次，避免温度帧不断到来时反复入队。 
        if (!activeCategories.add(category)) {
            return;
        }
        boolean low = grade.level == GradeLevel.LOW;
        String title = "T" + channel + " 体温 " + fmt(value) + "℃，" + (low ? "偏低" : "偏高");
        String message = category.displayName + CLINICAL_NOTICE;
        out.add(new RealtimeAlert(category,
                low ? AlarmRecord.TYPE_TEMP_LOW : AlarmRecord.TYPE_TEMP_HIGH, 0,
                r.measuredAtMs, title, message));
    }

    private void appendBloodPressure(List<RealtimeAlert> out, NibpReading r) {
        int sysGrade = AuxiliaryCalculator.systolicGrade(r.systolicMmHg, config);
        int diaGrade = AuxiliaryCalculator.diastolicGrade(r.diastolicMmHg, config);
        int grade = Math.max(sysGrade, diaGrade);
        if (grade == 0) {
            activeCategories.remove(AlarmCategory.BLOOD_PRESSURE);
            return;
        }
        if (!activeCategories.add(AlarmCategory.BLOOD_PRESSURE)) {
            return;
        }
        boolean useSys = sysGrade >= diaGrade; // 同级别时选 SYS 作为主报类型
        String type = useSys
                ? (sysGrade == 3 ? AlarmRecord.TYPE_SYS_GRADE3 : sysGrade == 2 ? AlarmRecord.TYPE_SYS_GRADE2 : AlarmRecord.TYPE_SYS_GRADE1)
                : (diaGrade == 3 ? AlarmRecord.TYPE_DIA_GRADE3 : diaGrade == 2 ? AlarmRecord.TYPE_DIA_GRADE2 : AlarmRecord.TYPE_DIA_GRADE1);
        GradeResult overall = AuxiliaryCalculator.gradeBloodPressure(r.systolicMmHg, r.diastolicMmHg, config);
        String title = "血压 " + r.systolicMmHg + "/" + r.diastolicMmHg + " mmHg，" + overall.label;
        String message = AlarmCategory.BLOOD_PRESSURE.displayName + CLINICAL_NOTICE;
        out.add(new RealtimeAlert(AlarmCategory.BLOOD_PRESSURE, type, grade,
                r.measuredAtMs, title, message));
    }

    private void appendPulse(List<RealtimeAlert> out, NibpReading r) {
        GradeResult grade = AuxiliaryCalculator.gradePulse(r.pulseRateBpm, config);
        if (!grade.level.isAlarmLevel()) {
            activeCategories.remove(AlarmCategory.PULSE);
            return;
        }
        if (!activeCategories.add(AlarmCategory.PULSE)) {
            return;
        }
        boolean low = grade.level == GradeLevel.LOW;
        String title = "脉搏 " + r.pulseRateBpm + " 次/分，" + (low ? "偏低" : "偏高");
        String message = AlarmCategory.PULSE.displayName + CLINICAL_NOTICE;
        out.add(new RealtimeAlert(AlarmCategory.PULSE,
                low ? AlarmRecord.TYPE_PULSE_LOW : AlarmRecord.TYPE_PULSE_HIGH, 0,
                r.measuredAtMs, title, message));
    }

    public synchronized AppConfig getConfig() {
        return config;
    }

    /** 该类别的当前异常周期是否仍有效（用于 UI 只清除已恢复正常的提示）。 */
    public synchronized boolean isAlarmActive(AlarmCategory category) {
        return activeCategories.contains(category);
    }

    private static AlarmCategory categoryForChannel(int channel) {
        return channel == 1 ? AlarmCategory.TEMPERATURE_T1 : AlarmCategory.TEMPERATURE_T2;
    }

    private static boolean equal(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%.1f", v);
    }
}
