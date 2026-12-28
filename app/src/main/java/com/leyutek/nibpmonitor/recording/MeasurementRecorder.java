package com.leyutek.nibpmonitor.recording;

import android.content.Context;
import android.os.SystemClock;

import com.leyutek.nibpmonitor.a.alarm.ModuleAAlarmRecorder;
import com.leyutek.nibpmonitor.config.AppConfig;
import com.leyutek.nibpmonitor.config.ConfigManager;
import com.leyutek.nibpmonitor.data.AlarmRecord;
import com.leyutek.nibpmonitor.data.HealthRepository;
import com.leyutek.nibpmonitor.resource.AppLogger;

import java.util.ArrayList;
import java.util.List;

/**
 * Side-channel observer used by MainActivity. It never changes a live display
 * value: it only collects cuff/temperature samples during a measurement and
 * submits one atomic measurement+alarm+waveform session on completion.
 */
public final class MeasurementRecorder {
    public interface Listener {
        void onMeasurementSaved(long measurementId);
        void onMeasurementSaveFailed(String message);
    }

    private final HealthRepository repository;
    private final ConfigManager configManager;
    private final AppLogger logger;
    private final AlarmRecorder alarmRecorder;
    private final MeasurementSession session = new MeasurementSession();
    private volatile Listener listener;

    public MeasurementRecorder(Context context) {
        if (context == null) throw new IllegalArgumentException("context == null");
        Context app = context.getApplicationContext() == null ? context : context.getApplicationContext();
        this.repository = HealthRepository.getInstance(app);
        this.configManager = ConfigManager.getInstance(app);
        this.logger = AppLogger.getInstance(app);
        // 分工 A：正式分级评估器替换原占位 ThresholdAlarmRecorder；仍按 AlarmRecorder 契约返回结构化 AlarmRecord。
        this.alarmRecorder = new ModuleAAlarmRecorder();
    }

    /** Package-private seam for swapping the alarm evaluator/module A. */
    MeasurementRecorder(HealthRepository repository, ConfigManager configManager,
                        AppLogger logger, AlarmRecorder alarmRecorder) {
        this.repository = repository;
        this.configManager = configManager;
        this.logger = logger;
        this.alarmRecorder = alarmRecorder;
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void startSession() {
        session.start(System.currentTimeMillis(), SystemClock.elapsedRealtime());
    }

    public void recordCuff(int cuffPressure) {
        session.recordCuff(SystemClock.elapsedRealtime(), cuffPressure);
    }

    public void recordTemperatures(float temp1, boolean temp1Lead,
                                   float temp2, boolean temp2Lead) {
        session.recordTemperatures(SystemClock.elapsedRealtime(),
                temp1, temp1Lead, temp2, temp2Lead);
    }

    public boolean isSessionActive() {
        return session.isActive();
    }

    public void cancelSession() {
        session.cancel();
    }

    /**
     * Finishes collection, reads the current ConfigManager snapshot, asks the
     * replaceable AlarmRecorder for placeholder alarms and persists atomically.
     * Temperature/lead fields come from the session-owned recording window;
     * the caller only supplies completed NIBP values.
     */
    public void finishSession(final MeasurementSnapshot snapshot) {
        final MeasurementSession.Result recorded = session.finish(System.currentTimeMillis(), snapshot);
        if (recorded == null) return;

        final List<AlarmRecord> alarms;
        try {
            AppConfig configSnapshot = configManager.getConfig();
            List<AlarmRecord> evaluated = alarmRecorder.evaluate(recorded.getMeasurement(), configSnapshot);
            if (evaluated == null) throw new IllegalStateException("AlarmRecorder returned null");
            alarms = new ArrayList<AlarmRecord>(evaluated);
        } catch (RuntimeException error) {
            logger.error("Recorder", "alarm evaluation failed", error);
            notifyFailed("报警判定失败：" + describe(error));
            return;
        }

        repository.insertSession(recorded.getMeasurement(), alarms, recorded.getWaveforms(),
                new HealthRepository.Callback<Long>() {
                    @Override
                    public void onSuccess(Long measurementId) {
                        logger.info("Recorder", "measurement " + measurementId + " saved; alarms="
                                + alarms.size() + "; waveforms=" + recorded.getWaveforms().size());
                        Listener current = listener;
                        if (current != null && measurementId != null) {
                            current.onMeasurementSaved(measurementId);
                        }
                    }

                    @Override
                    public void onError(Throwable error) {
                        logger.error("Recorder", "measurement session save failed", error);
                        notifyFailed("测量记录保存失败：" + describe(error));
                    }
                });
    }

    private void notifyFailed(String message) {
        Listener current = listener;
        if (current != null) current.onMeasurementSaveFailed(message);
    }

    private static String describe(Throwable error) {
        if (error == null) return "未知错误";
        return error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
    }
}
