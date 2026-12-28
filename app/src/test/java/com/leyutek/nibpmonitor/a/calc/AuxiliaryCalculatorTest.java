package com.leyutek.nibpmonitor.a.calc;

import com.leyutek.nibpmonitor.config.AppConfig;
import com.leyutek.nibpmonitor.config.ConfigDefaults;
import com.leyutek.nibpmonitor.data.AlarmRecord;

import org.junit.Test;

import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** 分工 A 辅助计算：衍生公式、有效性、C 配置边界、SYS/DIA 分级及脉搏。 */
public class AuxiliaryCalculatorTest {

    @Test
    public void derivesPulsePressureMapAndSelectsDeviceValueFirst() {
        Optional<DerivedMetrics> derived = AuxiliaryCalculator.deriveBloodPressureMetrics(120, 80);
        assertTrue(derived.isPresent());
        assertEquals(40, derived.get().pulsePressureMmHg);
        assertEquals(93.3333, derived.get().meanArterialPressureEstimateMmHg, 0.0001);
        assertEquals(93, derived.get().roundedMapEstimateMmHg());

        MapValue device = AuxiliaryCalculator.selectMap(95, derived.get().meanArterialPressureEstimateMmHg);
        assertEquals(95, device.valueMmHg);
        assertTrue(device.isFromDevice());

        MapValue estimated = AuxiliaryCalculator.selectMap(0, derived.get().meanArterialPressureEstimateMmHg);
        assertEquals(93, estimated.valueMmHg);
        assertFalse(estimated.isFromDevice());
        assertFalse(AuxiliaryCalculator.deriveBloodPressureMetrics(120, 120).isPresent());
    }

    @Test
    public void validityMatchesTheBReportAndPersistenceContract() {
        assertFalse(AuxiliaryCalculator.isValidTemperature(0.0));
        assertFalse(AuxiliaryCalculator.isValidTemperature(500.0));
        assertFalse(AuxiliaryCalculator.isValidTemperature(Double.NaN));
        assertFalse(AuxiliaryCalculator.isValidTemperature(Double.POSITIVE_INFINITY));
        assertTrue(AuxiliaryCalculator.isValidTemperature(36.5));
        assertTrue(AuxiliaryCalculator.isValidTemperature(499.9));

        assertFalse(AuxiliaryCalculator.isValidBloodPressure(0, 0));
        assertFalse(AuxiliaryCalculator.isValidBloodPressure(120, 120));
        assertTrue(AuxiliaryCalculator.isValidBloodPressure(120, 80));
        assertFalse(AuxiliaryCalculator.isValidPulse(0));
        assertTrue(AuxiliaryCalculator.isValidPulse(60));
    }

    @Test
    public void gradesTemperatureAtCConfigBoundariesWithoutInventingCritical() {
        AppConfig config = ConfigDefaults.create();
        GradeResult low = AuxiliaryCalculator.gradeTemperature(35.9, config);
        assertEquals(GradeLevel.LOW, low.level);
        assertEquals(AlarmRecord.TYPE_TEMP_LOW, low.code);
        GradeResult atLow = AuxiliaryCalculator.gradeTemperature(36.0, config);
        assertEquals(GradeLevel.NORMAL, atLow.level);
        GradeResult atHigh = AuxiliaryCalculator.gradeTemperature(37.3, config);
        assertEquals(GradeLevel.NORMAL, atHigh.level);
        GradeResult high = AuxiliaryCalculator.gradeTemperature(37.4, config);
        assertEquals(GradeLevel.HIGH, high.level);
        assertEquals(AlarmRecord.TYPE_TEMP_HIGH, high.code);

        AppConfig overridden = config.toBuilder().temperatureLowC(35.0).temperatureHighC(38.0).build();
        assertEquals(GradeLevel.NORMAL, AuxiliaryCalculator.gradeTemperature(36.5, overridden).level);
        assertEquals(GradeLevel.HIGH, AuxiliaryCalculator.gradeTemperature(38.1, overridden).level);
    }

    @Test
    public void gradesSystolicAndDiastolicChannelsIndependentlyAtInclusiveBoundaries() {
        AppConfig config = ConfigDefaults.create();
        assertEquals(0, AuxiliaryCalculator.systolicGrade(139, config));
        assertEquals(1, AuxiliaryCalculator.systolicGrade(140, config));
        assertEquals(1, AuxiliaryCalculator.systolicGrade(159, config));
        assertEquals(2, AuxiliaryCalculator.systolicGrade(160, config));
        assertEquals(2, AuxiliaryCalculator.systolicGrade(179, config));
        assertEquals(3, AuxiliaryCalculator.systolicGrade(180, config));
        assertEquals(0, AuxiliaryCalculator.systolicGrade(0, config));

        assertEquals(0, AuxiliaryCalculator.diastolicGrade(89, config));
        assertEquals(1, AuxiliaryCalculator.diastolicGrade(90, config));
        assertEquals(1, AuxiliaryCalculator.diastolicGrade(99, config));
        assertEquals(2, AuxiliaryCalculator.diastolicGrade(100, config));
        assertEquals(2, AuxiliaryCalculator.diastolicGrade(109, config));
        assertEquals(3, AuxiliaryCalculator.diastolicGrade(110, config));

        assertEquals(140, AuxiliaryCalculator.systolicThresholdForGrade(1, config));
        assertEquals(160, AuxiliaryCalculator.systolicThresholdForGrade(2, config));
        assertEquals(180, AuxiliaryCalculator.systolicThresholdForGrade(3, config));
        assertEquals(90, AuxiliaryCalculator.diastolicThresholdForGrade(1, config));
        assertEquals(100, AuxiliaryCalculator.diastolicThresholdForGrade(2, config));
        assertEquals(110, AuxiliaryCalculator.diastolicThresholdForGrade(3, config));
    }

    @Test
    public void overallBloodPressureTakesTheHeavierOfSysAndDia() {
        AppConfig config = ConfigDefaults.create();
        assertEquals(GradeLevel.NORMAL,
                AuxiliaryCalculator.gradeBloodPressure(139, 89, config).level);
        GradeResult grade1 = AuxiliaryCalculator.gradeBloodPressure(140, 89, config);
        assertEquals(GradeLevel.HIGH, grade1.level);
        GradeResult grade2 = AuxiliaryCalculator.gradeBloodPressure(140, 105, config);
        assertEquals(GradeLevel.HIGH, grade2.level);
        GradeResult grade3FromDia = AuxiliaryCalculator.gradeBloodPressure(140, 112, config);
        assertEquals(GradeLevel.CRITICAL, grade3FromDia.level);
        assertTrue(grade3FromDia.label.contains("3级"));
        assertEquals(AlarmRecord.TYPE_DIA_GRADE3, grade3FromDia.code);
        GradeResult grade3FromSys = AuxiliaryCalculator.gradeBloodPressure(185, 105, config);
        assertEquals(GradeLevel.CRITICAL, grade3FromSys.level);
        assertEquals(AlarmRecord.TYPE_SYS_GRADE3, grade3FromSys.code);
    }

    @Test
    public void gradesPulseUsingTheCConfigBounds() {
        AppConfig config = ConfigDefaults.create();
        GradeResult low = AuxiliaryCalculator.gradePulse(59, config);
        assertEquals(GradeLevel.LOW, low.level);
        assertEquals(AlarmRecord.TYPE_PULSE_LOW, low.code);
        assertEquals(GradeLevel.NORMAL, AuxiliaryCalculator.gradePulse(60, config).level);
        assertEquals(GradeLevel.NORMAL, AuxiliaryCalculator.gradePulse(100, config).level);
        GradeResult high = AuxiliaryCalculator.gradePulse(101, config);
        assertEquals(GradeLevel.HIGH, high.level);
        assertEquals(AlarmRecord.TYPE_PULSE_HIGH, high.code);
    }

    @Test
    public void rejectsInvalidInputsInsteadOfProducingNormalResults() {
        expectIllegalArgument(new Runnable() {
            @Override public void run() { AuxiliaryCalculator.gradeTemperature(0.0, ConfigDefaults.create()); }
        });
        expectIllegalArgument(new Runnable() {
            @Override public void run() { AuxiliaryCalculator.gradeBloodPressure(120, 120, ConfigDefaults.create()); }
        });
        expectIllegalArgument(new Runnable() {
            @Override public void run() { AuxiliaryCalculator.gradePulse(0, ConfigDefaults.create()); }
        });
    }

    private static void expectIllegalArgument(Runnable runnable) {
        try {
            runnable.run();
            fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }
}
