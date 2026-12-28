package com.leyutek.nibpmonitor.a.alarm;

import com.leyutek.nibpmonitor.a.calc.AuxiliaryCalculator;
import com.leyutek.nibpmonitor.config.AppConfig;
import com.leyutek.nibpmonitor.data.AlarmRecord;
import com.leyutek.nibpmonitor.data.Measurement;
import com.leyutek.nibpmonitor.recording.AlarmRecorder;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 分工 A：正式报警/分级输出，实现 B 的 {@link AlarmRecorder} 接缝。
 *
 * <p>B 的 MeasurementRecorder 在完成一次测量后调用 evaluate，随后
 * HealthRepository.insertSession 在同一事务里插入 measurement + alarms + waveforms，
 * 并把 alarm.measurementId/patientId 重新关联到刚生成的 measurement id。A 不直接写库，
 * 也不使用内存替身。</p>
 *
 * <p>返回的每一行都是 B 的 {@link AlarmRecord} 契约：按通道/级别拆开的稳定类型
 * （temp_high/temp_low、sys_grade1..3、dia_grade1..3、pulse_high/pulse_low），
 * 含 grade、paramValue、thresholdValue、unit、message、alarmAt、acknowledged=false、
 * measurementId=m.getId()（B 会在 insertBundle 中回填正式 id）和 String patientId
 * （来自 Measurement，可空；B 会再对齐）。T1/T2、SYS、DIA、脉率全部按 C 的 AppConfig 判读。</p>
 *
 * <p>一次测量可输出多行（如 SYS、DIA 都高各一行）；这里表达的是“本次测量的异常项”，
 * 与实时观察中“连续 N 次异常才弹窗”的提醒引擎是不同层次，后者不写入 alarm 表。</p>
 */
public final class ModuleAAlarmRecorder implements AlarmRecorder {

    @Override
    public List<AlarmRecord> evaluate(Measurement m, AppConfig config) {
        if (m == null) throw new IllegalArgumentException("measurement == null");
        if (config == null) throw new IllegalArgumentException("config == null");

        List<AlarmRecord> out = new ArrayList<AlarmRecord>();
        evaluateTemperature(out, m, config, 1, m.getTemp1(), m.isTemp1Lead());
        evaluateTemperature(out, m, config, 2, m.getTemp2(), m.isTemp2Lead());
        if (m.hasNibp()) {
            evaluateBloodPressure(out, m, config);
            evaluatePulse(out, m, config);
        }
        return out;
    }

    private static void evaluateTemperature(List<AlarmRecord> out, Measurement m,
                                            AppConfig config, int channel,
                                            float value, boolean leadOn) {
        if (!leadOn || !AuxiliaryCalculator.isValidTemperature(value)) {
            return;
        }
        if (value < config.getTemperatureLowC()) {
            add(out, m, AlarmRecord.TYPE_TEMP_LOW, 0, value,
                    config.getTemperatureLowC(), "°C",
                    String.format(Locale.US, "体温通道%d %.1f°C 低于低限 %.1f°C",
                            channel, value, config.getTemperatureLowC()));
        } else if (value > config.getTemperatureHighC()) {
            add(out, m, AlarmRecord.TYPE_TEMP_HIGH, 0, value,
                    config.getTemperatureHighC(), "°C",
                    String.format(Locale.US, "体温通道%d %.1f°C 高于高限 %.1f°C",
                            channel, value, config.getTemperatureHighC()));
        }
    }

    /**
     * SYS、DIA 各自独立分级，各写一行 AlarmRecord（不是合并成“高血压X级”）。
     * 边界与 r5 B 契约一致：达到起算值（>=）即对应级别；3 级最高。
     */
    private static void evaluateBloodPressure(List<AlarmRecord> out, Measurement m,
                                              AppConfig config) {
        int sysGrade = AuxiliaryCalculator.systolicGrade(m.getSys(), config);
        if (sysGrade > 0) {
            int threshold = AuxiliaryCalculator.systolicThresholdForGrade(sysGrade, config);
            add(out, m, sysType(sysGrade), sysGrade, m.getSys(), threshold, "mmHg",
                    String.format(Locale.US,
                            "收缩压 %d mmHg 达到 %d 级起算值 %d mmHg",
                            m.getSys(), sysGrade, threshold));
        }
        int diaGrade = AuxiliaryCalculator.diastolicGrade(m.getDia(), config);
        if (diaGrade > 0) {
            int threshold = AuxiliaryCalculator.diastolicThresholdForGrade(diaGrade, config);
            add(out, m, diaType(diaGrade), diaGrade, m.getDia(), threshold, "mmHg",
                    String.format(Locale.US,
                            "舒张压 %d mmHg 达到 %d 级起算值 %d mmHg",
                            m.getDia(), diaGrade, threshold));
        }
    }

    private static void evaluatePulse(List<AlarmRecord> out, Measurement m, AppConfig config) {
        int pulse = m.getPulseRate();
        if (!AuxiliaryCalculator.isValidPulse(pulse)) return;
        com.leyutek.nibpmonitor.a.calc.GradeResult grade = AuxiliaryCalculator.gradePulse(pulse, config);
        if (grade.level == com.leyutek.nibpmonitor.a.calc.GradeLevel.LOW) {
            add(out, m, AlarmRecord.TYPE_PULSE_LOW, 0, pulse, config.getPulseLowBpm(), "次/分",
                    String.format(Locale.US, "脉率 %d 次/分 低于低限 %d 次/分",
                            pulse, config.getPulseLowBpm()));
        } else if (grade.level == com.leyutek.nibpmonitor.a.calc.GradeLevel.HIGH) {
            add(out, m, AlarmRecord.TYPE_PULSE_HIGH, 0, pulse, config.getPulseHighBpm(), "次/分",
                    String.format(Locale.US, "脉率 %d 次/分 高于高限 %d 次/分",
                            pulse, config.getPulseHighBpm()));
        }
    }

    private static String sysType(int grade) {
        if (grade == 3) return AlarmRecord.TYPE_SYS_GRADE3;
        if (grade == 2) return AlarmRecord.TYPE_SYS_GRADE2;
        return AlarmRecord.TYPE_SYS_GRADE1;
    }

    private static String diaType(int grade) {
        if (grade == 3) return AlarmRecord.TYPE_DIA_GRADE3;
        if (grade == 2) return AlarmRecord.TYPE_DIA_GRADE2;
        return AlarmRecord.TYPE_DIA_GRADE1;
    }

    private static void add(List<AlarmRecord> out, Measurement m, String type, int grade,
                            double paramValue, double thresholdValue, String unit, String message) {
        out.add(AlarmRecord.builder()
                .measurementId(m.getId())
                .patientId(m.getPatientId())
                .alarmType(type)
                .grade(grade)
                .paramValue(paramValue)
                .thresholdValue(thresholdValue)
                .unit(unit)
                .message(message)
                .alarmAt(m.getMeasuredAt())
                .acknowledged(false)
                .build());
    }
}
