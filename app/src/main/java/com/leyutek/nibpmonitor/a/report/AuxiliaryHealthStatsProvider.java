package com.leyutek.nibpmonitor.a.report;

import com.leyutek.nibpmonitor.a.calc.AuxiliaryCalculator;
import com.leyutek.nibpmonitor.config.AppConfig;
import com.leyutek.nibpmonitor.data.AlarmRecord;
import com.leyutek.nibpmonitor.data.Measurement;
import com.leyutek.nibpmonitor.report.HealthStats;
import com.leyutek.nibpmonitor.report.HealthStatsProvider;

import java.util.List;

/**
 * 分工 A：报告统计的唯一正式提供方（替换原 MockHealthStatsProvider）。
 *
 * <p>B 的报告组装/UI 只依赖 {@link HealthStatsProvider}；本类同时实现单日和 r5 的区间重载，
 * 直接委托 {@link AuxiliaryCalculator#summarizeHealth}。异常次数/分级/分类均来自 A 的
 * ModuleAAlarmRecorder 生成并经 B 的 HealthRepository.insertSession 落库的同一批
 * {@link AlarmRecord}；均值/极值来自 B 的真实 {@link Measurement} 行，不再使用 Mock/随机数据。</p>
 *
 * <p>B 的报告路径：ReportCoordinator、DailyReportAssembler、RangeReportAssembler 均使用本类；
 * TrendActivity 的区间分析也走同一实现。区间边界由调用方按 B 的日期契约过滤后传入。</p>
 */
public final class AuxiliaryHealthStatsProvider implements HealthStatsProvider {

    @Override
    public HealthStats getStats(long dayStartMillis, List<Measurement> measurements,
                                List<AlarmRecord> alarms, AppConfig configSnapshot) {
        return AuxiliaryCalculator.summarizeHealth(dayStartMillis, dayStartMillis,
                measurements, alarms, configSnapshot);
    }

    @Override
    public HealthStats getStats(long startDayMillis, long endDayMillis,
                                List<Measurement> measurements, List<AlarmRecord> alarms,
                                AppConfig configSnapshot) {
        return AuxiliaryCalculator.summarizeHealth(startDayMillis, endDayMillis,
                measurements, alarms, configSnapshot);
    }
}
