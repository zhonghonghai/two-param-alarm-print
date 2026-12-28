package com.leyutek.nibpmonitor.report;

import com.leyutek.nibpmonitor.config.AppConfig;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Rule-only single-day/range assessment. No diagnosis or disease name is produced.
 *
 * <p>Rules (documented so UI and tests can explain every level):
 * <ol>
 *   <li>RETEST ("建议复测"): any grade-3 systolic/diastolic alarm, OR total
 *       alarm entries at least max(2, config.consecutiveAbnormalCount).</li>
 *   <li>ATTENTION ("需关注"): any lower-grade blood-pressure alarm or any
 *       temperature/pulse alarm that did not reach the RETEST rule.</li>
 *   <li>NORMAL ("正常"): none of the above.</li>
 * </ol>
 */
public final class HealthEvaluator {
    public HealthAssessment evaluate(HealthStats stats, AppConfig config) {
        if (stats == null) throw new IllegalArgumentException("stats == null");
        if (config == null) throw new IllegalArgumentException("config == null");
        if (stats.getMeasurementCount() <= 0) {
            throw new IllegalArgumentException("cannot assess a period without measurements");
        }
        String periodWord = stats.isMultiDayPeriod() ? "所选区间" : "当日";
        int grade3 = stats.getSystolicGrade3Count() + stats.getDiastolicGrade3Count();
        int retestEventThreshold = Math.max(2, config.getConsecutiveAbnormalCount());
        int allAbnormal = stats.getAbnormalEventCount();
        boolean retest = grade3 > 0 || allAbnormal >= retestEventThreshold;
        boolean anyAbnormal = allAbnormal > 0
                || stats.getBloodPressureAbnormalCount() > 0
                || stats.getTemperatureAbnormalCount() > 0
                || stats.getPulseAbnormalCount() > 0
                || stats.getSystolicGradeCount(1) + stats.getSystolicGradeCount(2)
                + stats.getDiastolicGradeCount(1) + stats.getDiastolicGradeCount(2) > 0;

        HealthAssessment.Level level = retest
                ? HealthAssessment.Level.RETEST
                : (anyAbnormal ? HealthAssessment.Level.ATTENTION : HealthAssessment.Level.NORMAL);
        String conclusion;
        String advice;
        if (level == HealthAssessment.Level.RETEST) {
            if (grade3 > 0) {
                conclusion = String.format(Locale.US,
                        "%s共记录 %d 次测量，出现 %d 条 3 级血压报警，建议尽快复测。",
                        periodWord, stats.getMeasurementCount(), grade3);
            } else {
                conclusion = String.format(Locale.US,
                        "%s共记录 %d 次测量，报警/异常事件共 %d 条，达到复测提醒条件（≥%d 条）。",
                        periodWord, stats.getMeasurementCount(), allAbnormal,
                        retestEventThreshold);
            }
            advice = "建议休息后尽快复测；若结果仍异常或伴有不适，请及时咨询专业医务人员。";
        } else if (level == HealthAssessment.Level.ATTENTION) {
            conclusion = String.format(Locale.US,
                    "%s共记录 %d 次测量，发现 %d 条超出当前阈值快照的报警/异常条目。",
                    periodWord, stats.getMeasurementCount(), allAbnormal);
            advice = "请休息后复测并持续观察；若异常持续或伴有不适，请咨询专业医务人员。";
        } else {
            conclusion = String.format(Locale.US,
                    "%s共记录 %d 次测量，未发现超过当前阈值快照的异常条目。",
                    periodWord, stats.getMeasurementCount());
            advice = "继续保持日常监测，按计划复测并记录趋势。";
        }

        List<String> reasons = new ArrayList<String>();
        reasons.add("血压分级报警条目：收缩压 1级 " + stats.getSystolicGrade1Count()
                + " / 2级 " + stats.getSystolicGrade2Count()
                + " / 3级 " + stats.getSystolicGrade3Count()
                + "；舒张压 1级 " + stats.getDiastolicGrade1Count()
                + " / 2级 " + stats.getDiastolicGrade2Count()
                + " / 3级 " + stats.getDiastolicGrade3Count());
        reasons.add("体温异常 " + stats.getTemperatureAbnormalCount()
                + " 条；脉率异常 " + stats.getPulseAbnormalCount()
                + " 条；报警/异常事件合计 " + allAbnormal + " 条");
        reasons.add("复测提醒规则：3 级血压报警，或报警/异常事件 ≥ "
                + retestEventThreshold + " 条");
        return new HealthAssessment(level, conclusion, advice, reasons);
    }
}
