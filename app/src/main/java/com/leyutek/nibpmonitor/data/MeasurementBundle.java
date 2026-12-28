package com.leyutek.nibpmonitor.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** One measurement plus its alarms and waveform samples, ready for one transaction. */
public final class MeasurementBundle {
    private final Measurement measurement;
    private final List<AlarmRecord> alarms;
    private final List<WaveformSample> waveforms;

    public MeasurementBundle(Measurement measurement, List<AlarmRecord> alarms,
                             List<WaveformSample> waveforms) {
        if (measurement == null) throw new IllegalArgumentException("measurement == null");
        this.measurement = measurement;
        this.alarms = Collections.unmodifiableList(new ArrayList<AlarmRecord>(alarms));
        this.waveforms = Collections.unmodifiableList(
                new ArrayList<WaveformSample>(waveforms));
    }

    public Measurement getMeasurement() { return measurement; }
    public List<AlarmRecord> getAlarms() { return alarms; }
    public List<WaveformSample> getWaveforms() { return waveforms; }
}
