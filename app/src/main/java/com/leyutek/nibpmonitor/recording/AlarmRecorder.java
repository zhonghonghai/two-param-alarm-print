package com.leyutek.nibpmonitor.recording;

import com.leyutek.nibpmonitor.config.AppConfig;
import com.leyutek.nibpmonitor.data.AlarmRecord;
import com.leyutek.nibpmonitor.data.Measurement;

import java.util.List;

/**
 * Replacement seam for alarm/classification output. The current implementation
 * is a threshold placeholder; module A can provide its real grading evaluator
 * without changing MeasurementRecorder, the database or the report UI.
 */
public interface AlarmRecorder {
    /**
     * Returns the alarm rows for one measurement. Implementations must not
     * persist rows themselves; MeasurementRecorder links and stores the result
     * atomically. A non-null list (possibly empty) is required.
     */
    List<AlarmRecord> evaluate(Measurement measurement, AppConfig configSnapshot);
}
