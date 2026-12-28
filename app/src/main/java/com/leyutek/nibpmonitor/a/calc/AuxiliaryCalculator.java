package com.leyutek.nibpmonitor.a.calc;

import com.leyutek.nibpmonitor.config.AppConfig;
import com.leyutek.nibpmonitor.data.AlarmRecord;
import com.leyutek.nibpmonitor.data.Measurement;
import com.leyutek.nibpmonitor.report.HealthStats;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * 分工 A：辅助计算模块（公共计算能力中心），纯 Java、无 Android 依赖。
 *
 * <p>整改后直接消费 B 的正式模型：{@link Measurement} 是 B 保存的一次完整测量会话
 * （T1/T2、导联、SYS/DIA/MAP、脉率），{@link AlarmRecord} 是 B 的报警表行。
 * 原来的 A 自带 MeasurementRecord/PeriodStatistics 双口径已删除；报告的唯一统计入口
 * {@link #summarizeHealth} 的输出就是 B 的 {@link HealthStats}。</p>
 *
 * <p>阈值全部来自 C 的 {@link AppConfig}，不复制默认值、不读取 SharedPreferences。
 * 心率、双通道体温都按 AppConfig 现有字段判读，不再忽略 B 已保存/展示的 T2 与脉率。
 * 体温危急、血压低限、正常高值没有 AppConfig 字段，因此不输出对应报警类型。</p>
 */
public final class AuxiliaryCalculator {

    private AuxiliaryCalculator() {
    }

    // ---------------------------------------------------------------------
    // 有效性与单次衍生计算
    // ---------------------------------------------------------------------

    /**
     * 与 B 的统计/占位判定口径一致：导联有效时，体温值需在 (0, 500) 内。
     * （最终展示是否合理仍由设备原始数据保证；这里以报告契约的裸样本有效性为准。）
     */
    public static boolean isValidTemperature(double temperatureCelsius) {
        return !Double.isNaN(temperatureCelsius)
                && !Double.isInfinite(temperatureCelsius)
                && temperatureCelsius > 0.0
                && temperatureCelsius < 500.0;
    }

    /** 与 B 报告契约一致：有效血压结果要求 SYS>DIA>0。 */
    public static boolean isValidBloodPressure(int systolicMmHg, int diastolicMmHg) {
        return systolicMmHg > 0 && diastolicMmHg > 0 && systolicMmHg > diastolicMmHg;
    }

    /** 脉率要求为正数才进入分级。 */
    public static boolean isValidPulse(int pulseBpm) {
        return pulseBpm > 0;
    }

    /** 脉压 PP = SYS − DIA；MAP估 = DIA + 1/3 ×（SYS − DIA）。无效输入返回空。 */
    public static Optional<DerivedMetrics> deriveBloodPressureMetrics(int systolicMmHg, int diastolicMmHg) {
        if (!isValidBloodPressure(systolicMmHg, diastolicMmHg)) {
            return Optional.empty();
        }
        int pulsePressure = systolicMmHg - diastolicMmHg;
        double mapEstimate = diastolicMmHg + (systolicMmHg - diastolicMmHg) / 3.0;
        return Optional.of(new DerivedMetrics(pulsePressure, mapEstimate));
    }

    /**
     * MAP 选定：设备结果包直接给出的有效值优先；缺失/无效时回退公式估算（四舍五入到整数）。
     * 两个值都保留来源，绝不把估算值冒充设备原值。
     */
    public static MapValue selectMap(int deviceMapMmHg, double mapEstimateMmHg) {
        if (deviceMapMmHg > 0) {
            return new MapValue(deviceMapMmHg, MapValue.Source.DEVICE);
        }
        if (Double.isNaN(mapEstimateMmHg) || Double.isInfinite(mapEstimateMmHg) || mapEstimateMmHg <= 0) {
            throw new IllegalArgumentException("设备 MAP 缺失且 MAP 估算值无效，无法选定 MAP");
        }
        return new MapValue((int) Math.round(mapEstimateMmHg), MapValue.Source.ESTIMATED);
    }

    // ---------------------------------------------------------------------
    // 自动分级判读：全部使用 C 的 AppConfig 快照
    // ---------------------------------------------------------------------

    /**
     * 体温判读：低于 temperatureLowC → 偏低；高于 temperatureHighC → 偏高；其余正常。
     * AppConfig 无体温危急阈值，因此温度不产生 CRITICAL。
     */
    public static GradeResult gradeTemperature(double temperatureCelsius, AppConfig config) {
        Objects.requireNonNull(config, "config");
        if (!isValidTemperature(temperatureCelsius)) {
            throw new IllegalArgumentException("无效体温值: " + temperatureCelsius);
        }
        if (temperatureCelsius < config.getTemperatureLowC()) {
            return new GradeResult(GradeLevel.LOW, AlarmRecord.TYPE_TEMP_LOW, "体温偏低");
        }
        if (temperatureCelsius > config.getTemperatureHighC()) {
            return new GradeResult(GradeLevel.HIGH, AlarmRecord.TYPE_TEMP_HIGH, "体温偏高");
        }
        return new GradeResult(GradeLevel.NORMAL, "temp_normal", "体温正常");
    }

    /**
     * 收缩压分级：0=未达线，1/2/3=达到对应起算值。阈值边界包含等于（与 r5 B 的
     * ThresholdAlarmRecorder 及报告契约一致）。返回 0/1/2/3 供报警行独立落库使用。
     */
    public static int systolicGrade(int systolicMmHg, AppConfig config) {
        if (systolicMmHg <= 0) return 0;
        if (systolicMmHg >= config.getSystolicGrade3MinMmHg()) return 3;
        if (systolicMmHg >= config.getSystolicGrade2MinMmHg()) return 2;
        if (systolicMmHg >= config.getSystolicGrade1MinMmHg()) return 1;
        return 0;
    }

    /** 舒张压分级：0=未达线，1/2/3=达到对应起算值。 */
    public static int diastolicGrade(int diastolicMmHg, AppConfig config) {
        if (diastolicMmHg <= 0) return 0;
        if (diastolicMmHg >= config.getDiastolicGrade3MinMmHg()) return 3;
        if (diastolicMmHg >= config.getDiastolicGrade2MinMmHg()) return 2;
        if (diastolicMmHg >= config.getDiastolicGrade1MinMmHg()) return 1;
        return 0;
    }

    public static int systolicThresholdForGrade(int grade, AppConfig config) {
        if (grade == 3) return config.getSystolicGrade3MinMmHg();
        if (grade == 2) return config.getSystolicGrade2MinMmHg();
        return config.getSystolicGrade1MinMmHg();
    }

    public static int diastolicThresholdForGrade(int grade, AppConfig config) {
        if (grade == 3) return config.getDiastolicGrade3MinMmHg();
        if (grade == 2) return config.getDiastolicGrade2MinMmHg();
        return config.getDiastolicGrade1MinMmHg();
    }

    /**
     * 整次血压的实时结论：SYS/DIA 分别按 AppConfig 分级，取更重一档。
     * 1/2级 → HIGH；3级 → CRITICAL（“高血压3级（危重）”）；未达1级 → 正常。
     * 仅用于实时观察显示与连续异常提醒；落库/报告使用按通道拆分后的报警行。
     */
    public static GradeResult gradeBloodPressure(int systolicMmHg, int diastolicMmHg, AppConfig config) {
        Objects.requireNonNull(config, "config");
        if (!isValidBloodPressure(systolicMmHg, diastolicMmHg)) {
            throw new IllegalArgumentException("无效血压值: " + systolicMmHg + "/" + diastolicMmHg);
        }
        int sysGrade = systolicGrade(systolicMmHg, config);
        int diaGrade = diastolicGrade(diastolicMmHg, config);
        int grade = Math.max(sysGrade, diaGrade);
        if (grade == 0) {
            return new GradeResult(GradeLevel.NORMAL, "bp_normal", "血压正常");
        }
        // 与实时提醒的主报通道一致：同级时取 SYS，否则取实际达到更高级别的通道。
        boolean sysDominant = sysGrade >= diaGrade;
        String code;
        if (grade == 3) {
            code = sysDominant ? AlarmRecord.TYPE_SYS_GRADE3 : AlarmRecord.TYPE_DIA_GRADE3;
        } else if (grade == 2) {
            code = sysDominant ? AlarmRecord.TYPE_SYS_GRADE2 : AlarmRecord.TYPE_DIA_GRADE2;
        } else {
            code = sysDominant ? AlarmRecord.TYPE_SYS_GRADE1 : AlarmRecord.TYPE_DIA_GRADE1;
        }
        GradeLevel level = grade == 3 ? GradeLevel.CRITICAL : GradeLevel.HIGH;
        String label = grade == 3 ? "高血压3级（危重）" : grade == 2 ? "高血压2级" : "高血压1级";
        return new GradeResult(level, code, label);
    }

    /**
     * 脉率判读：使用 C 的 AppConfig.pulseLowBpm / pulseHighBpm。
     * 低于低限 → LOW；高于高限 → HIGH；其余正常。与 B 的 pulse_low/pulse_high 对应。
     */
    public static GradeResult gradePulse(int pulseBpm, AppConfig config) {
        Objects.requireNonNull(config, "config");
        if (!isValidPulse(pulseBpm)) {
            throw new IllegalArgumentException("无效脉率: " + pulseBpm);
        }
        if (pulseBpm < config.getPulseLowBpm()) {
            return new GradeResult(GradeLevel.LOW, AlarmRecord.TYPE_PULSE_LOW, "脉搏偏低");
        }
        if (pulseBpm > config.getPulseHighBpm()) {
            return new GradeResult(GradeLevel.HIGH, AlarmRecord.TYPE_PULSE_HIGH, "脉搏偏高");
        }
        return new GradeResult(GradeLevel.NORMAL, "pulse_normal", "脉搏正常");
    }

    // ---------------------------------------------------------------------
    // 报告唯一统计来源：Measurement/AlarmRecord → B 的 HealthStats
    // ---------------------------------------------------------------------

    /**
     * 单日统计（起止日同为 dayStartMillis）。语义与 r5 的 HealthStats 契约一致：
     * <ul>
     *   <li>measurementCount = 输入 Measurement 总行数；</li>
     *   <li>有效血压：hasNibp 且 SYS/DIA/Pulse 有效（与 r5 契约相同）；平均/极值取有效血压行；</li>
     *   <li>体温样本：导联有效且值有效的 T1、T2 都计入（与 r5 保存/报告口径一致）；</li>
     *   <li>异常事件/分级/类别次数：来自 A 实时落库、由 A 计算的同一批 alarm 行；</li>
     *   <li>一次测量多个报警 → abnormalEventCount 多条、abnormalMeasurementCount 仅 1 条。</li>
     * </ul>
     */
    public static HealthStats summarizeHealth(long startDayMillis, long endDayMillis,
                                               List<Measurement> measurements,
                                               List<AlarmRecord> alarms,
                                               AppConfig configSnapshot) {
        if (endDayMillis < startDayMillis) throw new IllegalArgumentException("endDayMillis < startDayMillis");
        if (measurements == null) throw new IllegalArgumentException("measurements == null");
        if (alarms == null) throw new IllegalArgumentException("alarms == null");
        if (configSnapshot == null) throw new IllegalArgumentException("configSnapshot == null");

        int validBp = 0;
        long sumSys = 0L, sumDia = 0L, sumPulse = 0L;
        int minSys = Integer.MAX_VALUE, maxSys = Integer.MIN_VALUE;
        int minDia = Integer.MAX_VALUE, maxDia = Integer.MIN_VALUE;
        int minPulse = Integer.MAX_VALUE, maxPulse = Integer.MIN_VALUE;

        int tempSamples = 0;
        double sumTemp = 0.0;
        double minTemp = Double.MAX_VALUE;
        double maxTemp = -Double.MAX_VALUE;

        for (Measurement m : measurements) {
            if (isValidBpForStats(m)) {
                validBp++;
                sumSys += m.getSys();
                sumDia += m.getDia();
                sumPulse += m.getPulseRate();
                minSys = Math.min(minSys, m.getSys());
                maxSys = Math.max(maxSys, m.getSys());
                minDia = Math.min(minDia, m.getDia());
                maxDia = Math.max(maxDia, m.getDia());
                minPulse = Math.min(minPulse, m.getPulseRate());
                maxPulse = Math.max(maxPulse, m.getPulseRate());
            }
            if (m.isTemp1Lead() && isValidTemperature(m.getTemp1())) {
                tempSamples++;
                sumTemp += m.getTemp1();
                minTemp = Math.min(minTemp, m.getTemp1());
                maxTemp = Math.max(maxTemp, m.getTemp1());
            }
            if (m.isTemp2Lead() && isValidTemperature(m.getTemp2())) {
                tempSamples++;
                sumTemp += m.getTemp2();
                minTemp = Math.min(minTemp, m.getTemp2());
                maxTemp = Math.max(maxTemp, m.getTemp2());
            }
        }

        int sys1 = 0, sys2 = 0, sys3 = 0;
        int dia1 = 0, dia2 = 0, dia3 = 0;
        int bpAbnormal = 0, tempAbnormal = 0, pulseAbnormal = 0;
        Set<Long> abnormalMeasurements = new HashSet<Long>();
        for (AlarmRecord alarm : alarms) {
            abnormalMeasurements.add(alarm.getMeasurementId());
            String type = alarm.getAlarmType();
            if (AlarmRecord.TYPE_TEMP_HIGH.equals(type) || AlarmRecord.TYPE_TEMP_LOW.equals(type)) {
                tempAbnormal++;
            } else if (AlarmRecord.TYPE_PULSE_HIGH.equals(type) || AlarmRecord.TYPE_PULSE_LOW.equals(type)) {
                pulseAbnormal++;
            } else if (AlarmRecord.TYPE_SYS_GRADE1.equals(type)) {
                sys1++; bpAbnormal++;
            } else if (AlarmRecord.TYPE_SYS_GRADE2.equals(type)) {
                sys2++; bpAbnormal++;
            } else if (AlarmRecord.TYPE_SYS_GRADE3.equals(type)) {
                sys3++; bpAbnormal++;
            } else if (AlarmRecord.TYPE_DIA_GRADE1.equals(type)) {
                dia1++; bpAbnormal++;
            } else if (AlarmRecord.TYPE_DIA_GRADE2.equals(type)) {
                dia2++; bpAbnormal++;
            } else if (AlarmRecord.TYPE_DIA_GRADE3.equals(type)) {
                dia3++; bpAbnormal++;
            }
        }

        HealthStats.Builder b = HealthStats.builder(startDayMillis)
                .periodEndMillis(endDayMillis)
                .measurementCount(measurements.size())
                .validBloodPressureCount(validBp)
                .abnormalEventCount(alarms.size())
                .abnormalMeasurementCount(abnormalMeasurements.size())
                .systolicGrade1Count(sys1).systolicGrade2Count(sys2).systolicGrade3Count(sys3)
                .diastolicGrade1Count(dia1).diastolicGrade2Count(dia2).diastolicGrade3Count(dia3)
                .bloodPressureAbnormalCount(bpAbnormal)
                .temperatureAbnormalCount(tempAbnormal)
                .pulseAbnormalCount(pulseAbnormal)
                .temperatureSampleCount(tempSamples);
        if (validBp > 0) {
            b.averageSystolic((double) sumSys / validBp)
                    .minSystolic(minSys).maxSystolic(maxSys)
                    .averageDiastolic((double) sumDia / validBp)
                    .minDiastolic(minDia).maxDiastolic(maxDia)
                    .averagePulseRate((double) sumPulse / validBp)
                    .minPulseRate(minPulse).maxPulseRate(maxPulse)
                    .validBloodPressureCount(validBp);
        }
        if (tempSamples > 0) {
            b.averageTemperatureC(sumTemp / tempSamples)
                    .minTemperatureC(minTemp).maxTemperatureC(maxTemp);
        }
        return b.build();
    }

    private static boolean isValidBpForStats(Measurement m) {
        return m.hasNibp() && m.getSys() > 0 && m.getDia() > 0
                && m.getSys() > m.getDia() && m.getPulseRate() > 0;
    }
}
