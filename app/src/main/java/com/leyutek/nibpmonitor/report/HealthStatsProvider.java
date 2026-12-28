package com.leyutek.nibpmonitor.report;

import com.leyutek.nibpmonitor.config.AppConfig;
import com.leyutek.nibpmonitor.data.AlarmRecord;
import com.leyutek.nibpmonitor.data.Measurement;

import java.util.List;

/**
 * Contract between report assembly and the future auxiliary statistics module.
 * The report/PDF code never computes statistics itself: it passes the selected
 * day/range raw rows and consumes the returned immutable HealthStats.
 */
public interface HealthStatsProvider {
    /**
     * @param dayStartMillis local midnight of the report day
     * @param measurements measurements belonging to that day
     * @param alarms alarm rows belonging to those measurements
     * @param configSnapshot thresholds read from ConfigManager
     * @return immutable stats whose dayStartMillis equals {@code dayStartMillis}
     *         and whose measurementCount equals {@code measurements.size()}
     */
    HealthStats getStats(long dayStartMillis, List<Measurement> measurements,
                         List<AlarmRecord> alarms, AppConfig configSnapshot);

    /**
     * Range-aware overload. Both bounds are inclusive local-midnight day starts.
     * The default keeps old single-day providers source-compatible; a provider
     * used for multi-day reports must override this method.
     */
    default HealthStats getStats(long startDayMillis, long endDayMillis,
                                 List<Measurement> measurements,
                                 List<AlarmRecord> alarms, AppConfig configSnapshot) {
        if (startDayMillis == endDayMillis) {
            return getStats(startDayMillis, measurements, alarms, configSnapshot);
        }
        throw new UnsupportedOperationException(
                "this HealthStatsProvider does not implement range statistics");
    }
}
