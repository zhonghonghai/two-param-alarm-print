package com.leyutek.nibpmonitor.a.calc;

import com.leyutek.nibpmonitor.a.model.MeasurementRecord;
import com.leyutek.nibpmonitor.config.AppConfig;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * 分工 A：辅助计算模块（公共计算能力中心）。
 *
 * <p>纯 Java、无状态、无业务依赖：不引用任何 Android / 蓝牙 / 数据库 / 配置存储类。
 * 实时观察、报警、B 的周期统计和报告都调用本类，保证全项目只有一套计算口径。</p>
 *
 * <p>阈值全部来自 C 的配置快照 {@link AppConfig}（经 ConfigManager 读取后传入）；
 * 本类不持久化配置、不提供配置 UI，也不再保存任何阈值默认值。
 * 只使用 AppConfig 实际提供的字段：体温低/高限、血压 1/2/3 级起算线。
 * 不自行增加体温危急线、血压低限或正常上限。</p>
 */
public final class AuxiliaryCalculator {

    /** 可接受的体温量程（℃）；超出此范围视为无效读数，不参与展示判读、统计或报警。 */
    public static final double MIN_VALID_TEMPERATURE_C = 25.0;
    public static final double MAX_VALID_TEMPERATURE_C = 45.0;

    private AuxiliaryCalculator() {
        // 工具类，禁止实例化。
    }

    // ---------------------------------------------------------------------
    // 有效性
    // ---------------------------------------------------------------------

    public static boolean isValidTemperature(double temperatureCelsius) {
        return !Double.isNaN(temperatureCelsius)
                && !Double.isInfinite(temperatureCelsius)
                && temperatureCelsius >= MIN_VALID_TEMPERATURE_C
                && temperatureCelsius <= MAX_VALID_TEMPERATURE_C;
    }

    /** SYS、DIA 均为正，且 SYS ≥ DIA 才作为有效的血压结果。 */
    public static boolean isValidBloodPressure(int systolicMmHg, int diastolicMmHg) {
        return systolicMmHg > 0 && diastolicMmHg > 0 && systolicMmHg >= diastolicMmHg;
    }

    // ---------------------------------------------------------------------
    // 单次测量衍生计算
    // ---------------------------------------------------------------------

    /**
     * 计算脉压 PP 与平均动脉压估算值。
     *
     * <p>PP = SYS − DIA；MAP估 = DIA + 1/3 ×（SYS − DIA）。
     * 输入无效时返回空，不返回伪造的 0。</p>
     */
    public static Optional<DerivedMetrics> deriveBloodPressureMetrics(int systolicMmHg, int diastolicMmHg) {
        if (!isValidBloodPressure(systolicMmHg, diastolicMmHg)) {
            return Optional.empty();
        }
        int pulsePressure = systolicMmHg - diastolicMmHg;
        double mapEstimate = diastolicMmHg + (systolicMmHg - diastolicMmHg) / 3.0;
        return Optional.of(new DerivedMetrics(pulsePressure, mapEstimate));
    }

    /**
     * 选定显示 / 统计使用的 MAP：有效的设备值优先，否则回退到公式估算值（四舍五入到整数）。
     *
     * @param deviceMapMmHg   设备结果包直接给出的 MAP；0 或负数表示缺失/无效
     * @param mapEstimateMmHg 公式估算的 MAP 原值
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
    // 自动分级判读（阈值全部来自 AppConfig）
    // ---------------------------------------------------------------------

    /**
     * 体温自动判读：低于 AppConfig 体温低限 → 偏低；高于高限 → 偏高；其余为正常。
     *
     * <p>AppConfig 未定义体温危急阈值，因此温度判读不产生 CRITICAL 档；
     * 危重档仅由血压 3 级规则输出。边界值等于低限/高限时落在正常侧。</p>
     */
    public static GradeResult gradeTemperature(double temperatureCelsius, AppConfig config) {
        Objects.requireNonNull(config, "config");
        if (!isValidTemperature(temperatureCelsius)) {
            throw new IllegalArgumentException("无效体温值: " + temperatureCelsius);
        }
        if (temperatureCelsius < config.getTemperatureLowC()) {
            return new GradeResult(GradeLevel.LOW, "TEMP_LOW", "体温偏低");
        }
        if (temperatureCelsius > config.getTemperatureHighC()) {
            return new GradeResult(GradeLevel.HIGH, "TEMP_HIGH", "体温偏高");
        }
        return new GradeResult(GradeLevel.NORMAL, "TEMP_NORMAL", "体温正常");
    }

    /**
     * 血压自动判读：SYS、DIA 分别对照 AppConfig 的 1/2/3 级起算值，取更严重的一档。
     *
     * <p>只要 SYS 或 DIA 任一达到更高一级阈值，就按该级输出。达到 3 级阈值时等级为
     * CRITICAL（标签“高血压3级（危重）”）；1、2 级为 HIGH。未达到 1 级起算值即“正常”。
     * AppConfig 未提供血压低限或正常高值边界，本类不自行补写这些阈值。</p>
     */
    public static GradeResult gradeBloodPressure(int systolicMmHg, int diastolicMmHg, AppConfig config) {
        Objects.requireNonNull(config, "config");
        if (!isValidBloodPressure(systolicMmHg, diastolicMmHg)) {
            throw new IllegalArgumentException("无效血压值: " + systolicMmHg + "/" + diastolicMmHg);
        }
        if (systolicMmHg >= config.getSystolicGrade3MinMmHg()
                || diastolicMmHg >= config.getDiastolicGrade3MinMmHg()) {
            return new GradeResult(GradeLevel.CRITICAL, "BP_GRADE_3", "高血压3级（危重）");
        }
        if (systolicMmHg >= config.getSystolicGrade2MinMmHg()
                || diastolicMmHg >= config.getDiastolicGrade2MinMmHg()) {
            return new GradeResult(GradeLevel.HIGH, "BP_GRADE_2", "高血压2级");
        }
        if (systolicMmHg >= config.getSystolicGrade1MinMmHg()
                || diastolicMmHg >= config.getDiastolicGrade1MinMmHg()) {
            return new GradeResult(GradeLevel.HIGH, "BP_GRADE_1", "高血压1级");
        }
        return new GradeResult(GradeLevel.NORMAL, "BP_NORMAL", "血压正常");
    }

    // ---------------------------------------------------------------------
    // 基础周期统计（单时间段 / 批量）
    // ---------------------------------------------------------------------

    /** 对全部记录做基础统计（等价于全时间窗）。 */
    public static PeriodStatistics summarize(List<MeasurementRecord> records, AppConfig config) {
        return summarize(records, Long.MIN_VALUE, Long.MAX_VALUE, config);
    }

    /**
     * 对 [fromInclusiveMs, toExclusiveMs) 时间窗内的记录做基础周期统计。
     *
     * <p>缺失/无效的指标不参与该指标的均值、极值、超阈值次数；同一条记录中其他
     * 有效指标仍可统计。无任何有效值时返回 count=0、mean/min/max 为 NaN 的空统计。</p>
     */
    public static PeriodStatistics summarize(List<MeasurementRecord> records,
                                              long fromInclusiveMs,
                                              long toExclusiveMs,
                                              AppConfig config) {
        Objects.requireNonNull(records, "records");
        Objects.requireNonNull(config, "config");
        if (fromInclusiveMs > toExclusiveMs) {
            throw new IllegalArgumentException("统计时间窗无效: " + fromInclusiveMs + " > " + toExclusiveMs);
        }

        Accumulator temperature = new Accumulator();
        Accumulator systolic = new Accumulator();
        Accumulator diastolic = new Accumulator();
        Accumulator map = new Accumulator();
        Accumulator pulsePressure = new Accumulator();

        int recordCount = 0;
        int tempOver = 0;
        int sysOver = 0;
        int diaOver = 0;
        int abnormalRecords = 0;

        for (MeasurementRecord record : records) {
            if (record == null) {
                continue;
            }
            if (record.measuredAtMs < fromInclusiveMs || record.measuredAtMs >= toExclusiveMs) {
                continue;
            }
            recordCount++;
            boolean recordAbnormal = false;

            // 体温（T1 主口径）：null / 无效值直接跳过该指标。
            if (record.temperatureCelsius != null
                    && isValidTemperature(record.temperatureCelsius)) {
                double t = record.temperatureCelsius;
                temperature.add(t);
                GradeResult grade = gradeTemperature(t, config);
                if (grade.level.isAlarmLevel()) {
                    tempOver++;
                    recordAbnormal = true;
                }
            }

            // 血压：SYS、DIA 同时有效才算一条有效血压结果。
            if (record.systolicMmHg != null && record.diastolicMmHg != null
                    && isValidBloodPressure(record.systolicMmHg, record.diastolicMmHg)) {
                int sys = record.systolicMmHg;
                int dia = record.diastolicMmHg;
                DerivedMetrics metrics = deriveBloodPressureMetrics(sys, dia).get();
                systolic.add(sys);
                diastolic.add(dia);
                pulsePressure.add(metrics.pulsePressureMmHg);

                int selectedMap;
                if (record.meanArterialPressureMmHg != null && record.meanArterialPressureMmHg > 0) {
                    selectedMap = record.meanArterialPressureMmHg;
                } else {
                    selectedMap = metrics.roundedMapEstimateMmHg();
                }
                map.add(selectedMap);

                GradeResult grade = gradeBloodPressure(sys, dia, config);
                if (grade.level.isAlarmLevel()) {
                    recordAbnormal = true;
                }
                if (sys >= config.getSystolicGrade1MinMmHg()) {
                    sysOver++;
                }
                if (dia >= config.getDiastolicGrade1MinMmHg()) {
                    diaOver++;
                }
            }

            if (recordAbnormal) {
                abnormalRecords++;
            }
        }

        return new PeriodStatistics(
                recordCount,
                temperature.snapshot(),
                systolic.snapshot(),
                diastolic.snapshot(),
                map.snapshot(),
                pulsePressure.snapshot(),
                tempOver,
                sysOver,
                diaOver,
                abnormalRecords);
    }

    /**
     * 批量周期统计：对多组记录逐组调用同一 summarize 实现，输出顺序与输入一致。
     * 适合 B 的日/周等分组统计或批量自测；不修改输入。
     */
    public static List<PeriodStatistics> summarizeBatch(List<? extends List<MeasurementRecord>> groups,
                                                        AppConfig config) {
        Objects.requireNonNull(groups, "groups");
        List<PeriodStatistics> result = new ArrayList<PeriodStatistics>(groups.size());
        for (List<MeasurementRecord> group : groups) {
            if (group == null) {
                throw new IllegalArgumentException("批量统计的分组不能为 null");
            }
            result.add(summarize(group, config));
        }
        return result;
    }

    private static final class Accumulator {
        private int count;
        private double sum;
        private double min = Double.POSITIVE_INFINITY;
        private double max = Double.NEGATIVE_INFINITY;

        void add(double value) {
            count++;
            sum += value;
            if (value < min) {
                min = value;
            }
            if (value > max) {
                max = value;
            }
        }

        BasicStats snapshot() {
            return BasicStats.of(count, sum, min, max);
        }
    }
}
