package com.leyutek.nibpmonitor.report;

import com.leyutek.nibpmonitor.config.AppConfig;
import com.leyutek.nibpmonitor.config.ConfigDefaults;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class HealthEvaluatorTest {
    private static final long DAY = 1_800_000_000_000L;
    private final HealthEvaluator evaluator = new HealthEvaluator();
    private final AppConfig defaults = ConfigDefaults.create();

    @Test
    public void noAbnormalEntriesIsNormalWithAdvice() {
        HealthAssessment assessment = evaluator.evaluate(stats(2, 0, 0, 0, 0, 0, 0, 0, 0, 0),
                defaults);
        assertEquals(HealthAssessment.Level.NORMAL, assessment.getLevel());
        assertEquals("正常", assessment.getLevel().getLabel());
        assertTrue(assessment.getConclusion().contains("未发现"));
        assertTrue(assessment.getAdvice().length() > 0);
        assertFalse(assessment.getReasons().isEmpty());
    }

    @Test
    public void lowerGradeOrSingleVitalAlarmNeedsAttention() {
        HealthAssessment gradeOne = evaluator.evaluate(stats(1, 1, 1, 0, 0, 0, 0, 0, 0, 0),
                defaults);
        assertEquals(HealthAssessment.Level.ATTENTION, gradeOne.getLevel());
        assertEquals("需关注", gradeOne.getLevel().getLabel());

        HealthAssessment temperature = evaluator.evaluate(stats(1, 1, 0, 0, 0, 0, 0, 0, 1, 0),
                defaults);
        assertEquals(HealthAssessment.Level.ATTENTION, temperature.getLevel());
        HealthAssessment pulse = evaluator.evaluate(stats(1, 1, 0, 0, 0, 0, 0, 0, 0, 1),
                defaults);
        assertEquals(HealthAssessment.Level.ATTENTION, pulse.getLevel());
    }

    @Test
    public void anyGradeThreeBloodPressureAlarmNeedsRetest() {
        HealthAssessment sys = evaluator.evaluate(stats(1, 1, 0, 0, 1, 0, 0, 0, 0, 0), defaults);
        assertEquals(HealthAssessment.Level.RETEST, sys.getLevel());
        assertEquals("建议复测", sys.getLevel().getLabel());
        assertTrue(sys.getConclusion().contains("3 级"));
        assertTrue(sys.getAdvice().length() > 0);

        HealthAssessment dia = evaluator.evaluate(stats(1, 1, 0, 0, 0, 0, 0, 1, 0, 0), defaults);
        assertEquals(HealthAssessment.Level.RETEST, dia.getLevel());
    }

    @Test
    public void repeatedEventsUseCurrentConfigConsecutiveThreshold() {
        HealthStats threeEvents = stats(1, 3, 3, 0, 0, 0, 0, 0, 0, 0);
        assertEquals(HealthAssessment.Level.RETEST, evaluator.evaluate(threeEvents, defaults).getLevel());

        AppConfig lenient = defaults.toBuilder().consecutiveAbnormalCount(5).build();
        assertEquals(HealthAssessment.Level.ATTENTION,
                evaluator.evaluate(threeEvents, lenient).getLevel());
        HealthStats fiveEvents = stats(1, 5, 5, 0, 0, 0, 0, 0, 0, 0);
        assertEquals(HealthAssessment.Level.RETEST,
                evaluator.evaluate(fiveEvents, lenient).getLevel());
    }

    @Test
    public void rangeStatsUseRangeWordingAndTheSameEvaluationRules() {
        HealthStats range = HealthStats.builder(DAY)
                .periodEndMillis(DAY + 2L * 86_400_000L)
                .measurementCount(2).abnormalEventCount(1)
                .systolicGrade1Count(1).bloodPressureAbnormalCount(1)
                .abnormalMeasurementCount(1).build();
        HealthAssessment assessment = evaluator.evaluate(range, defaults);
        assertEquals(HealthAssessment.Level.ATTENTION, assessment.getLevel());
        assertTrue(assessment.getConclusion().startsWith("所选区间共记录 2 次测量"));
        assertFalse(assessment.getConclusion().contains("当日共记录"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void dayWithoutMeasurementsCannotBeAssessed() {
        evaluator.evaluate(stats(0, 0, 0, 0, 0, 0, 0, 0, 0, 0), defaults);
    }

    private static HealthStats stats(int count, int abnormal, int sys1, int sys2, int sys3,
                                     int dia1, int dia2, int dia3, int temp, int pulse) {
        return HealthStats.builder(DAY)
                .measurementCount(count)
                .abnormalEventCount(abnormal)
                .systolicGrade1Count(sys1).systolicGrade2Count(sys2).systolicGrade3Count(sys3)
                .diastolicGrade1Count(dia1).diastolicGrade2Count(dia2).diastolicGrade3Count(dia3)
                .bloodPressureAbnormalCount(sys1 + sys2 + sys3 + dia1 + dia2 + dia3)
                .temperatureAbnormalCount(temp).pulseAbnormalCount(pulse)
                .build();
    }
}
