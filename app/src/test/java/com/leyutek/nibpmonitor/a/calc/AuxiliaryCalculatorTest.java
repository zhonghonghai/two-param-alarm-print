package com.leyutek.nibpmonitor.a.calc;

import com.leyutek.nibpmonitor.a.model.MeasurementRecord;
import com.leyutek.nibpmonitor.config.AppConfig;
import com.leyutek.nibpmonitor.config.ConfigDefaults;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * 分工 A：辅助计算模块单元测试（纯 JVM）。
 * 阈值来自 C 的 AppConfig 快照，测试不依赖 A 自己的任何默认阈值常量。
 */
public class AuxiliaryCalculatorTest {

    private static final double DELTA = 1e-9;

    private interface Action {
        void run();
    }

    private static void assertIllegalArgument(Action action) {
        try {
            action.run();
            fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }

    private static AppConfig defaults() {
        return ConfigDefaults.create();
    }

    @Test
    public void deriveMetrics_followsFormulaAndRoundsOnlyAtDisplay() {
        DerivedMetrics m1 = AuxiliaryCalculator.deriveBloodPressureMetrics(120, 80).get();
        assertEquals(40, m1.pulsePressureMmHg);
        assertEquals(80 + 40.0 / 3.0, m1.meanArterialPressureEstimateMmHg, DELTA);
        assertEquals(93, m1.roundedMapEstimateMmHg());

        DerivedMetrics m2 = AuxiliaryCalculator.deriveBloodPressureMetrics(130, 85).get();
        assertEquals(45, m2.pulsePressureMmHg);
        assertEquals(100.0, m2.meanArterialPressureEstimateMmHg, DELTA);
        assertEquals(100, m2.roundedMapEstimateMmHg());

        DerivedMetrics m3 = AuxiliaryCalculator.deriveBloodPressureMetrics(140, 90).get();
        assertEquals(50, m3.pulsePressureMmHg);
        assertEquals(106.66666666666667, m3.meanArterialPressureEstimateMmHg, DELTA);
        assertEquals(107, m3.roundedMapEstimateMmHg());
    }

    @Test
    public void deriveMetrics_returnsEmptyForInvalidBloodPressure() {
        assertFalse(AuxiliaryCalculator.deriveBloodPressureMetrics(0, 80).isPresent());
        assertFalse(AuxiliaryCalculator.deriveBloodPressureMetrics(120, 0).isPresent());
        assertFalse(AuxiliaryCalculator.deriveBloodPressureMetrics(80, 120).isPresent());
        assertFalse(AuxiliaryCalculator.deriveBloodPressureMetrics(-120, -80).isPresent());
    }

    @Test
    public void selectMap_prefersValidDeviceMapThenFallsBackToEstimate() {
        MapValue device = AuxiliaryCalculator.selectMap(88, 93.333);
        assertEquals(88, device.valueMmHg);
        assertEquals(MapValue.Source.DEVICE, device.source);
        assertTrue(device.isFromDevice());

        MapValue estimated = AuxiliaryCalculator.selectMap(0, 93.333);
        assertEquals(93, estimated.valueMmHg);
        assertEquals(MapValue.Source.ESTIMATED, estimated.source);
        assertFalse(estimated.isFromDevice());

        MapValue negativeDevice = AuxiliaryCalculator.selectMap(-1, 100.0);
        assertEquals(100, negativeDevice.valueMmHg);
        assertEquals(MapValue.Source.ESTIMATED, negativeDevice.source);

        assertIllegalArgument(new Action() {
            @Override public void run() {
                AuxiliaryCalculator.selectMap(0, Double.NaN);
            }
        });
    }

    @Test
    public void temperatureValidity_rangeAndSpecialValues() {
        assertTrue(AuxiliaryCalculator.isValidTemperature(25.0));
        assertTrue(AuxiliaryCalculator.isValidTemperature(36.5));
        assertTrue(AuxiliaryCalculator.isValidTemperature(45.0));
        assertFalse(AuxiliaryCalculator.isValidTemperature(24.9));
        assertFalse(AuxiliaryCalculator.isValidTemperature(45.1));
        assertFalse(AuxiliaryCalculator.isValidTemperature(Double.NaN));
        assertFalse(AuxiliaryCalculator.isValidTemperature(Double.POSITIVE_INFINITY));
        assertFalse(AuxiliaryCalculator.isValidTemperature(-36.5));
    }

    @Test
    public void bloodPressureValidity_requiresPositiveAndSystolicNotBelowDiastolic() {
        assertTrue(AuxiliaryCalculator.isValidBloodPressure(120, 80));
        assertTrue(AuxiliaryCalculator.isValidBloodPressure(90, 90));
        assertFalse(AuxiliaryCalculator.isValidBloodPressure(0, 80));
        assertFalse(AuxiliaryCalculator.isValidBloodPressure(120, 0));
        assertFalse(AuxiliaryCalculator.isValidBloodPressure(80, 90));
        assertFalse(AuxiliaryCalculator.isValidBloodPressure(-120, -80));
    }

    @Test
    public void gradeTemperature_usesOnlyCTemperatureLowAndHighLimits() {
        final AppConfig c = defaults(); // C 的 demo 暂定值：low=36.0 high=37.3

        GradeResult low = AuxiliaryCalculator.gradeTemperature(35.9, c);
        assertEquals(GradeLevel.LOW, low.level);
        assertEquals("TEMP_LOW", low.code);
        assertEquals("体温偏低", low.label);

        GradeResult atLow = AuxiliaryCalculator.gradeTemperature(36.0, c);
        assertEquals(GradeLevel.NORMAL, atLow.level);
        assertEquals("TEMP_NORMAL", atLow.code);
        assertEquals("体温正常", atLow.label);

        assertEquals(GradeLevel.NORMAL, AuxiliaryCalculator.gradeTemperature(37.3, c).level);

        GradeResult high = AuxiliaryCalculator.gradeTemperature(37.4, c);
        assertEquals(GradeLevel.HIGH, high.level);
        assertEquals("TEMP_HIGH", high.code);
        assertEquals("体温偏高", high.label);

        // AppConfig 没有体温危急阈值：高热值也只能按现有两条线归入偏高，A 不自行造 39.1 危急线。
        GradeResult veryHigh = AuxiliaryCalculator.gradeTemperature(39.5, c);
        assertEquals(GradeLevel.HIGH, veryHigh.level);
        assertEquals("TEMP_HIGH", veryHigh.code);

        assertTrue(low.level.isAlarmLevel());
        assertTrue(high.level.isAlarmLevel());
        assertFalse(atLow.level.isAlarmLevel());

        assertIllegalArgument(new Action() {
            @Override public void run() {
                AuxiliaryCalculator.gradeTemperature(Double.NaN, c);
            }
        });
        assertIllegalArgument(new Action() {
            @Override public void run() {
                AuxiliaryCalculator.gradeTemperature(60.0, c);
            }
        });
    }

    @Test
    public void gradeBloodPressure_usesCGradeThresholdsAndTakesMoreSevereSide() {
        final AppConfig c = defaults(); // C 的 demo 暂定值：140/90、160/100、180/110

        assertBloodPressure(c, 118, 76, GradeLevel.NORMAL, "BP_NORMAL", "血压正常");
        assertBloodPressure(c, 120, 80, GradeLevel.NORMAL, "BP_NORMAL", "血压正常");
        assertBloodPressure(c, 139, 89, GradeLevel.NORMAL, "BP_NORMAL", "血压正常");
        // AppConfig 没有低血压/正常高值字段，因此 A 不额外输出偏低或正常高值档。
        assertBloodPressure(c, 90, 60, GradeLevel.NORMAL, "BP_NORMAL", "血压正常");
        assertBloodPressure(c, 86, 54, GradeLevel.NORMAL, "BP_NORMAL", "血压正常");

        assertBloodPressure(c, 140, 70, GradeLevel.HIGH, "BP_GRADE_1", "高血压1级");
        assertBloodPressure(c, 130, 90, GradeLevel.HIGH, "BP_GRADE_1", "高血压1级");
        assertBloodPressure(c, 159, 99, GradeLevel.HIGH, "BP_GRADE_1", "高血压1级");
        assertBloodPressure(c, 100, 95, GradeLevel.HIGH, "BP_GRADE_1", "高血压1级");

        assertBloodPressure(c, 160, 90, GradeLevel.HIGH, "BP_GRADE_2", "高血压2级");
        assertBloodPressure(c, 150, 100, GradeLevel.HIGH, "BP_GRADE_2", "高血压2级");
        assertBloodPressure(c, 179, 109, GradeLevel.HIGH, "BP_GRADE_2", "高血压2级");
        // SYS=145 只有1级，DIA=105 达2级 → 取更重的2级。
        assertBloodPressure(c, 145, 105, GradeLevel.HIGH, "BP_GRADE_2", "高血压2级");

        assertBloodPressure(c, 180, 90, GradeLevel.CRITICAL, "BP_GRADE_3", "高血压3级（危重）");
        assertBloodPressure(c, 170, 110, GradeLevel.CRITICAL, "BP_GRADE_3", "高血压3级（危重）");
        assertBloodPressure(c, 200, 120, GradeLevel.CRITICAL, "BP_GRADE_3", "高血压3级（危重）");
        assertTrue(AuxiliaryCalculator.gradeBloodPressure(180, 90, c).level.isAlarmLevel());

        assertIllegalArgument(new Action() {
            @Override public void run() {
                AuxiliaryCalculator.gradeBloodPressure(80, 120, c);
            }
        });
        assertIllegalArgument(new Action() {
            @Override public void run() {
                AuxiliaryCalculator.gradeBloodPressure(0, 80, c);
            }
        });
    }

    private static void assertBloodPressure(AppConfig c, int sys, int dia,
                                            GradeLevel expectedLevel, String expectedCode,
                                            String expectedLabel) {
        GradeResult grade = AuxiliaryCalculator.gradeBloodPressure(sys, dia, c);
        assertEquals(sys + "/" + dia + " level", expectedLevel, grade.level);
        assertEquals(sys + "/" + dia + " code", expectedCode, grade.code);
        assertEquals(sys + "/" + dia + " label", expectedLabel, grade.label);
    }

    @Test
    public void gradeFollowsSuppliedCConfigSnapshotNotHardCodedNumbers() {
        AppConfig custom = new AppConfig.Builder()
                .temperatureLowC(35.0)
                .temperatureHighC(38.0)
                .systolicGrade1MinMmHg(150)
                .systolicGrade2MinMmHg(170)
                .systolicGrade3MinMmHg(190)
                .diastolicGrade1MinMmHg(95)
                .diastolicGrade2MinMmHg(105)
                .diastolicGrade3MinMmHg(120)
                .build();

        // 37.5 在 C 默认快照里偏高；自定义快照高限 38.0 时为正常。
        assertEquals(GradeLevel.HIGH, AuxiliaryCalculator.gradeTemperature(37.5, defaults()).level);
        assertEquals(GradeLevel.NORMAL, AuxiliaryCalculator.gradeTemperature(37.5, custom).level);
        assertEquals(GradeLevel.LOW, AuxiliaryCalculator.gradeTemperature(34.9, custom).level);

        // 140/90 在默认快照里是1级；自定义1级线 150/95 时未达到任何异常档 → 正常。
        assertEquals(GradeLevel.HIGH, AuxiliaryCalculator.gradeBloodPressure(140, 90, defaults()).level);
        assertEquals(GradeLevel.NORMAL, AuxiliaryCalculator.gradeBloodPressure(140, 90, custom).level);
        assertEquals(GradeLevel.HIGH, AuxiliaryCalculator.gradeBloodPressure(150, 80, custom).level);
        assertEquals(GradeLevel.CRITICAL, AuxiliaryCalculator.gradeBloodPressure(190, 80, custom).level);
    }

    @Test
    public void summarize_basicStatsThresholdCountsAndMissingValues() {
        AppConfig c = defaults();
        long p = 1L;

        MeasurementRecord a = MeasurementRecord.ofTemperature(p, 100, 36.5);
        MeasurementRecord b = MeasurementRecord.ofTemperature(p, 200, 38.5);
        MeasurementRecord cRec = new MeasurementRecord(p, 300, 35.5, 165, 102, 123);
        // 体温 80 无效被跳过；血压 118/76 有效。MAP 缺失 → 统计回退估算 90。
        MeasurementRecord d = new MeasurementRecord(p, 400, 80.0, 118, 76, null);
        MeasurementRecord e = MeasurementRecord.ofTemperature(p, 500, 34.0);
        MeasurementRecord f = MeasurementRecord.ofTemperature(p, 600, 50.0); // >45 无效
        // 设备 MAP 给 64，而估算为 54+(86-54)/3=64.67→65；统计用传入的选定值64。
        // 注意：C 的 AppConfig 没有血压低限，因此 86/54 在 A 的分级里是“正常”、不报警。
        MeasurementRecord g = MeasurementRecord.ofBloodPressure(p, 700, 86, 54, 64);
        MeasurementRecord outside = MeasurementRecord.ofTemperature(p, 1500, 41.0);

        List<MeasurementRecord> records = Arrays.asList(a, b, cRec, d, e, f, g, outside);
        PeriodStatistics stats = AuxiliaryCalculator.summarize(records, 0, 1000, c);

        assertEquals(7, stats.recordCount);

        // 体温：36.5, 38.5, 35.5, 34.0（d 的 80.0、f 的 50.0 无效）。
        assertEquals(4, stats.temperature.count);
        assertEquals(36.125, stats.temperature.mean, DELTA);
        assertEquals(34.0, stats.temperature.min, DELTA);
        assertEquals(38.5, stats.temperature.max, DELTA);
        assertEquals(3, stats.temperatureOverThresholdCount); // b 高、c/e 低

        // SYS/DIA：165/102、118/76、86/54。
        assertEquals(3, stats.systolic.count);
        assertEquals(123.0, stats.systolic.mean, DELTA);
        assertEquals(86.0, stats.systolic.min, DELTA);
        assertEquals(165.0, stats.systolic.max, DELTA);
        assertEquals(3, stats.diastolic.count);
        assertEquals(232.0 / 3.0, stats.diastolic.mean, DELTA);
        assertEquals(54.0, stats.diastolic.min, DELTA);
        assertEquals(102.0, stats.diastolic.max, DELTA);

        // 脉压：63、42、32。
        assertEquals(3, stats.pulsePressure.count);
        assertEquals(137.0 / 3.0, stats.pulsePressure.mean, DELTA);
        assertEquals(32.0, stats.pulsePressure.min, DELTA);
        assertEquals(63.0, stats.pulsePressure.max, DELTA);

        // MAP：123（设备）、90（估算回退）、64（设备优先），均值 277/3。
        assertEquals(3, stats.meanArterialPressure.count);
        assertEquals(277.0 / 3.0, stats.meanArterialPressure.mean, DELTA);
        assertEquals(64.0, stats.meanArterialPressure.min, DELTA);
        assertEquals(123.0, stats.meanArterialPressure.max, DELTA);

        assertEquals(1, stats.systolicOverThresholdCount); // 只有165达1级起算值
        assertEquals(1, stats.diastolicOverThresholdCount); // 只有102达1级起算值
        // b 体温偏高、c 同时体温偏低+高血压2级（同一条只算一次）、e 体温偏低 → 3 条异常记录。
        assertEquals(3, stats.abnormalMeasurementCount);
    }

    @Test
    public void summarize_timeWindowIsHalfOpenAndEmptyReturnsNaNs() {
        AppConfig c = defaults();
        MeasurementRecord at100 = MeasurementRecord.ofTemperature(1, 100, 36.5);
        MeasurementRecord at300 = MeasurementRecord.ofTemperature(1, 300, 38.0);
        MeasurementRecord at900 = MeasurementRecord.ofTemperature(1, 900, 36.8);
        List<MeasurementRecord> records = Arrays.asList(at100, at300, at900);

        PeriodStatistics window = AuxiliaryCalculator.summarize(records, 100, 300, c);
        assertEquals(1, window.recordCount); // 含 100，不含 300
        assertEquals(1, window.temperature.count);
        assertEquals(36.5, window.temperature.mean, DELTA);

        PeriodStatistics empty = AuxiliaryCalculator.summarize(records, 1000, 2000, c);
        assertEquals(0, empty.recordCount);
        assertEquals(0, empty.temperature.count);
        assertEquals(0, empty.systolic.count);
        assertTrue(empty.temperature.isEmpty());
        assertTrue(Double.isNaN(empty.temperature.mean));
        assertTrue(Double.isNaN(empty.temperature.min));
        assertTrue(Double.isNaN(empty.temperature.max));
        assertTrue(Double.isNaN(empty.meanArterialPressure.mean));
        assertEquals(0, empty.temperatureOverThresholdCount);
        assertEquals(0, empty.abnormalMeasurementCount);

        PeriodStatistics invalidOnly = AuxiliaryCalculator.summarize(
                Collections.singletonList(MeasurementRecord.ofTemperature(1, 1500, Double.NaN)), c);
        assertEquals(1, invalidOnly.recordCount);
        assertEquals(0, invalidOnly.temperature.count);
        assertTrue(Double.isNaN(invalidOnly.temperature.mean));
    }

    @Test
    public void summarizeBatch_usesSameLogicForEachGroupAndKeepsOrder() {
        AppConfig c = defaults();
        List<MeasurementRecord> group1 = Arrays.asList(
                MeasurementRecord.ofTemperature(1, 100, 36.5),
                MeasurementRecord.ofTemperature(1, 200, 37.5));
        List<MeasurementRecord> group2 = Arrays.asList(
                MeasurementRecord.ofBloodPressure(1, 100, 118, 76, 90),
                MeasurementRecord.ofBloodPressure(1, 200, 165, 102, 123),
                MeasurementRecord.ofBloodPressure(1, 300, 86, 54, 64));

        List<PeriodStatistics> batch = AuxiliaryCalculator.summarizeBatch(
                Arrays.asList(group1, group2), c);
        assertEquals(2, batch.size());

        PeriodStatistics first = batch.get(0);
        assertEquals(2, first.recordCount);
        assertEquals(2, first.temperature.count);
        assertEquals(37.0, first.temperature.mean, DELTA);
        assertEquals(36.5, first.temperature.min, DELTA);
        assertEquals(37.5, first.temperature.max, DELTA);
        assertEquals(1, first.temperatureOverThresholdCount);
        assertEquals(1, first.abnormalMeasurementCount);
        assertEquals(0, first.systolic.count);

        PeriodStatistics second = batch.get(1);
        assertEquals(3, second.recordCount);
        assertEquals(0, second.temperature.count);
        assertEquals(3, second.systolic.count);
        assertEquals((118 + 165 + 86) / 3.0, second.systolic.mean, DELTA);
        assertEquals(1, second.abnormalMeasurementCount); // 仅165/102 为高血压2级
        assertEquals(1, second.systolicOverThresholdCount); // 仅165达线
        assertEquals(1, second.diastolicOverThresholdCount); // 仅102达线
        assertEquals((90 + 123 + 64) / 3.0, second.meanArterialPressure.mean, DELTA);

        // 批量结果与逐组单条 summarize 完全一致。
        PeriodStatistics single = AuxiliaryCalculator.summarize(group2, c);
        assertEquals(single.recordCount, second.recordCount);
        assertEquals(single.systolic.mean, second.systolic.mean, DELTA);
        assertEquals(single.abnormalMeasurementCount, second.abnormalMeasurementCount);

        // 批量不修改输入，空组返回空统计。
        assertEquals(3, group2.size());
        List<PeriodStatistics> withEmpty = AuxiliaryCalculator.summarizeBatch(
                Collections.singletonList(Collections.<MeasurementRecord>emptyList()), c);
        assertEquals(1, withEmpty.size());
        assertEquals(0, withEmpty.get(0).recordCount);
        assertTrue(Double.isNaN(withEmpty.get(0).temperature.mean));
    }
}
