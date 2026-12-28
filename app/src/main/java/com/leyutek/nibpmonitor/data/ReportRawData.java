package com.leyutek.nibpmonitor.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Raw database snapshot for one report day or an inclusive day range. */
public final class ReportRawData {
    private final long dayStartMillis;
    private final long endDayStartMillis;
    private final List<Measurement> measurements;
    private final List<AlarmRecord> alarms;
    private final List<WaveformSummary> waveformSummaries;

    public ReportRawData(long dayStartMillis, List<Measurement> measurements,
                         List<AlarmRecord> alarms, List<WaveformSummary> waveformSummaries) {
        this(dayStartMillis, dayStartMillis, measurements, alarms, waveformSummaries);
    }

    public ReportRawData(long dayStartMillis, long endDayStartMillis,
                         List<Measurement> measurements, List<AlarmRecord> alarms,
                         List<WaveformSummary> waveformSummaries) {
        if (endDayStartMillis < dayStartMillis) {
            throw new IllegalArgumentException("endDayStartMillis < dayStartMillis");
        }
        this.dayStartMillis = dayStartMillis;
        this.endDayStartMillis = endDayStartMillis;
        this.measurements = Collections.unmodifiableList(new ArrayList<Measurement>(measurements));
        this.alarms = Collections.unmodifiableList(new ArrayList<AlarmRecord>(alarms));
        this.waveformSummaries = Collections.unmodifiableList(new ArrayList<WaveformSummary>(waveformSummaries));
    }

    public long getDayStartMillis() { return dayStartMillis; }
    public long getEndDayStartMillis() { return endDayStartMillis; }
    public List<Measurement> getMeasurements() { return measurements; }
    public List<AlarmRecord> getAlarms() { return alarms; }
    public List<WaveformSummary> getWaveformSummaries() { return waveformSummaries; }
}
