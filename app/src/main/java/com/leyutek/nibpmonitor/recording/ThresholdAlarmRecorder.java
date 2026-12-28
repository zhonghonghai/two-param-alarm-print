package com.leyutek.nibpmonitor.recording;

import com.leyutek.nibpmonitor.config.AppConfig;
import com.leyutek.nibpmonitor.data.AlarmRecord;
import com.leyutek.nibpmonitor.data.Measurement;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * PLACEHOLDER threshold evaluation.
 *
 * <p>TODO(Module A): 待模块 A 接入后替换为真实分级结果。本类只按 ConfigManager
 * 传入的 AppConfig 快照做边界判断，不读取 SharedPreferences，也不做临床诊断。
 * {@link MeasurementRecorder} accepts any {@link AlarmRecorder}, so swapping
 * this implementation is the only change needed when module A is ready.
 */
public final class ThresholdAlarmRecorder implements AlarmRecorder {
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
        if (!leadOn || Float.isNaN(value) || Float.isInfinite(value)
                || value <= 0f || value >= 500f) {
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

    private static void evaluateBloodPressure(List<AlarmRecord> out, Measurement m,
                                              AppConfig config) {
        int sysGrade = bloodPressureGrade(m.getSys(),
                config.getSystolicGrade1MinMmHg(),
                config.getSystolicGrade2MinMmHg(),
                config.getSystolicGrade3MinMmHg());
        if (sysGrade > 0) {
            int threshold = sysThreshold(config, sysGrade);
            add(out, m, "sys_grade" + sysGrade, sysGrade, m.getSys(), threshold, "mmHg",
                    String.format(Locale.US,
                            "收缩压 %d mmHg 达到 %d 级起算值 %d mmHg",
                            m.getSys(), sysGrade, threshold));
        }
        int diaGrade = bloodPressureGrade(m.getDia(),
                config.getDiastolicGrade1MinMmHg(),
                config.getDiastolicGrade2MinMmHg(),
                config.getDiastolicGrade3MinMmHg());
        if (diaGrade > 0) {
            int threshold = diaThreshold(config, diaGrade);
            add(out, m, "dia_grade" + diaGrade, diaGrade, m.getDia(), threshold, "mmHg",
                    String.format(Locale.US,
                            "舒张压 %d mmHg 达到 %d 级起算值 %d mmHg",
                            m.getDia(), diaGrade, threshold));
        }
    }

    private static void evaluatePulse(List<AlarmRecord> out, Measurement m, AppConfig config) {
        int pulse = m.getPulseRate();
        if (pulse <= 0) return;
        if (pulse < config.getPulseLowBpm()) {
            add(out, m, AlarmRecord.TYPE_PULSE_LOW, 0, pulse, config.getPulseLowBpm(), "次/分",
                    String.format(Locale.US, "脉率 %d 次/分 低于低限 %d 次/分",
                            pulse, config.getPulseLowBpm()));
        } else if (pulse > config.getPulseHighBpm()) {
            add(out, m, AlarmRecord.TYPE_PULSE_HIGH, 0, pulse, config.getPulseHighBpm(), "次/分",
                    String.format(Locale.US, "脉率 %d 次/分 高于高限 %d 次/分",
                            pulse, config.getPulseHighBpm()));
        }
    }

    private static int bloodPressureGrade(int value, int grade1, int grade2, int grade3) {
        if (value >= grade3) return 3;
        if (value >= grade2) return 2;
        if (value >= grade1) return 1;
        return 0;
    }

    private static int sysThreshold(AppConfig c, int grade) {
        if (grade == 3) return c.getSystolicGrade3MinMmHg();
        if (grade == 2) return c.getSystolicGrade2MinMmHg();
        return c.getSystolicGrade1MinMmHg();
    }

    private static int diaThreshold(AppConfig c, int grade) {
        if (grade == 3) return c.getDiastolicGrade3MinMmHg();
        if (grade == 2) return c.getDiastolicGrade2MinMmHg();
        return c.getDiastolicGrade1MinMmHg();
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
