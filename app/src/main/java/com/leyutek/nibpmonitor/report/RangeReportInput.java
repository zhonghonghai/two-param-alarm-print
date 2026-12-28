package com.leyutek.nibpmonitor.report;

import com.leyutek.nibpmonitor.config.AppConfig;
import com.leyutek.nibpmonitor.data.AlarmRecord;
import com.leyutek.nibpmonitor.data.Measurement;
import com.leyutek.nibpmonitor.data.WaveformSummary;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Immutable raw input for a single-day or multi-day range report. */
public final class RangeReportInput {
    private final long startDayMillis;
    private final long endDayMillis;
    private final List<Measurement> measurements;
    private final List<AlarmRecord> alarms;
    private final List<WaveformSummary> waveformSummaries;
    private final AppConfig configSnapshot;
    private final long generatedAtMillis;

    public RangeReportInput(long startDayMillis, long endDayMillis,
                            List<Measurement> measurements, List<AlarmRecord> alarms,
                            List<WaveformSummary> waveformSummaries,
                            AppConfig configSnapshot, long generatedAtMillis) {
        this.startDayMillis = startDayMillis;
        this.endDayMillis = endDayMillis;
        this.measurements = Collections.unmodifiableList(
                new ArrayList<Measurement>(measurements));
        this.alarms = Collections.unmodifiableList(new ArrayList<AlarmRecord>(alarms));
        this.waveformSummaries = Collections.unmodifiableList(
                new ArrayList<WaveformSummary>(waveformSummaries));
        this.configSnapshot = configSnapshot;
        this.generatedAtMillis = generatedAtMillis;
    }

    public long getStartDayMillis() { return startDayMillis; }
    public long getEndDayMillis() { return endDayMillis; }
    public List<Measurement> getMeasurements() { return measurements; }
    public List<AlarmRecord> getAlarms() { return alarms; }
    public List<WaveformSummary> getWaveformSummaries() { return waveformSummaries; }
    public AppConfig getConfigSnapshot() { return configSnapshot; }
    public long getGeneratedAtMillis() { return generatedAtMillis; }
}
