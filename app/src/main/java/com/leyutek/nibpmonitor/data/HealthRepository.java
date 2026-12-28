package com.leyutek.nibpmonitor.data;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.os.Handler;
import android.os.Looper;

import com.leyutek.nibpmonitor.util.DateRanges;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * Process-wide data gateway. Every database call runs on one named background
 * thread and its result is delivered on the main thread. Failures are never
 * swallowed: SQLite exceptions become {@link Callback#onError(Throwable)}.
 *
 * <p>DAOs are intentionally not exposed here; UI/report code should stay on
 * this asynchronous queue. DAOs themselves are public for instrumentation
 * tests and as the synchronous lower-level CRUD layer.
 */
public final class HealthRepository {
    private static volatile HealthRepository instance;

    private final AppDatabase database;
    private final MeasurementDao measurementDao;
    private final AlarmDao alarmDao;
    private final WaveformDao waveformDao;
    private final ExecutorService executor;
    private final Handler mainHandler;

    private HealthRepository(Context context) {
        this.database = new AppDatabase(context);
        this.measurementDao = new MeasurementDao(database);
        this.alarmDao = new AlarmDao(database);
        this.waveformDao = new WaveformDao(database);
        this.executor = Executors.newSingleThreadExecutor(new ThreadFactory() {
            @Override
            public Thread newThread(Runnable runnable) {
                Thread thread = new Thread(runnable, "nibp-db");
                thread.setDaemon(true);
                return thread;
            }
        });
        this.mainHandler = new Handler(Looper.getMainLooper());
    }

    public static HealthRepository getInstance(Context context) {
        if (context == null) throw new IllegalArgumentException("context == null");
        if (instance == null) {
            synchronized (HealthRepository.class) {
                if (instance == null) {
                    Context app = context.getApplicationContext();
                    instance = new HealthRepository(app == null ? context : app);
                }
            }
        }
        return instance;
    }

    /** Success value is delivered on the main thread; errors are not swallowed. */
    public interface Callback<T> {
        void onSuccess(T value);
        void onError(Throwable error);
    }

    private interface Worker<T> {
        T run() throws Exception;
    }

    private <T> void execute(final Worker<T> work, final Callback<T> callback) {
        if (work == null) throw new IllegalArgumentException("work == null");
        if (callback == null) throw new IllegalArgumentException("callback == null");
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    final T value = work.run();
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            callback.onSuccess(value);
                        }
                    });
                } catch (final Exception error) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            callback.onError(error);
                        }
                    });
                }
            }
        });
    }

    // ---- measurement CRUD -------------------------------------------------

    public void insertMeasurement(final Measurement measurement, Callback<Long> callback) {
        execute(new Worker<Long>() {
            @Override public Long run() { return measurementDao.insert(measurement); }
        }, callback);
    }

    public void insertMeasurements(final List<Measurement> measurements, Callback<Integer> callback) {
        execute(new Worker<Integer>() {
            @Override public Integer run() { return measurementDao.insertBatch(measurements); }
        }, callback);
    }

    public void updateMeasurement(final Measurement measurement, Callback<Integer> callback) {
        execute(new Worker<Integer>() {
            @Override public Integer run() { return measurementDao.update(measurement); }
        }, callback);
    }

    public void deleteMeasurement(final long id, Callback<Integer> callback) {
        execute(new Worker<Integer>() {
            @Override public Integer run() { return measurementDao.delete(id); }
        }, callback);
    }

    public void queryMeasurementById(final long id, Callback<Measurement> callback) {
        execute(new Worker<Measurement>() {
            @Override public Measurement run() { return measurementDao.queryById(id); }
        }, callback);
    }

    public void queryAllMeasurements(Callback<List<Measurement>> callback) {
        execute(new Worker<List<Measurement>>() {
            @Override public List<Measurement> run() { return measurementDao.queryAll(); }
        }, callback);
    }

    public void queryMeasurementsByDay(final long dayStartMillis,
                                       Callback<List<Measurement>> callback) {
        execute(new Worker<List<Measurement>>() {
            @Override public List<Measurement> run() {
                return measurementDao.queryByDay(DateRanges.startOfDay(dayStartMillis));
            }
        }, callback);
    }

    public void queryMeasurementsByRange(final long startInclusive, final long endExclusive,
                                         Callback<List<Measurement>> callback) {
        execute(new Worker<List<Measurement>>() {
            @Override public List<Measurement> run() {
                return measurementDao.queryByRange(startInclusive, endExclusive);
            }
        }, callback);
    }

    public void countMeasurements(Callback<Long> callback) {
        execute(new Worker<Long>() {
            @Override public Long run() { return measurementDao.count(); }
        }, callback);
    }

    // ---- alarm CRUD -------------------------------------------------------

    public void insertAlarm(final AlarmRecord alarm, Callback<Long> callback) {
        execute(new Worker<Long>() {
            @Override public Long run() { return alarmDao.insert(alarm); }
        }, callback);
    }

    public void insertAlarms(final List<AlarmRecord> alarms, Callback<Integer> callback) {
        execute(new Worker<Integer>() {
            @Override public Integer run() { return alarmDao.insertBatch(alarms); }
        }, callback);
    }

    public void updateAlarm(final AlarmRecord alarm, Callback<Integer> callback) {
        execute(new Worker<Integer>() {
            @Override public Integer run() { return alarmDao.update(alarm); }
        }, callback);
    }

    public void deleteAlarm(final long id, Callback<Integer> callback) {
        execute(new Worker<Integer>() {
            @Override public Integer run() { return alarmDao.delete(id); }
        }, callback);
    }

    public void queryAlarmById(final long id, Callback<AlarmRecord> callback) {
        execute(new Worker<AlarmRecord>() {
            @Override public AlarmRecord run() { return alarmDao.queryById(id); }
        }, callback);
    }

    public void queryAllAlarms(Callback<List<AlarmRecord>> callback) {
        execute(new Worker<List<AlarmRecord>>() {
            @Override public List<AlarmRecord> run() { return alarmDao.queryAll(); }
        }, callback);
    }

    public void queryAlarmsByDay(final long dayStartMillis,
                                 Callback<List<AlarmRecord>> callback) {
        execute(new Worker<List<AlarmRecord>>() {
            @Override public List<AlarmRecord> run() {
                return alarmDao.queryByDay(DateRanges.startOfDay(dayStartMillis));
            }
        }, callback);
    }

    public void queryAlarmsByRange(final long startInclusive, final long endExclusive,
                                   Callback<List<AlarmRecord>> callback) {
        execute(new Worker<List<AlarmRecord>>() {
            @Override public List<AlarmRecord> run() {
                return alarmDao.queryByRange(startInclusive, endExclusive);
            }
        }, callback);
    }

    public void queryAlarmsByMeasurementId(final long measurementId,
                                           Callback<List<AlarmRecord>> callback) {
        execute(new Worker<List<AlarmRecord>>() {
            @Override public List<AlarmRecord> run() {
                return alarmDao.queryByMeasurementId(measurementId);
            }
        }, callback);
    }

    public void countAlarms(Callback<Long> callback) {
        execute(new Worker<Long>() {
            @Override public Long run() { return alarmDao.count(); }
        }, callback);
    }

    public void countAlarmsByMeasurementId(final long measurementId, Callback<Long> callback) {
        execute(new Worker<Long>() {
            @Override public Long run() { return alarmDao.countByMeasurementId(measurementId); }
        }, callback);
    }

    // ---- waveform CRUD ----------------------------------------------------

    public void insertWaveform(final WaveformSample sample, Callback<Long> callback) {
        execute(new Worker<Long>() {
            @Override public Long run() { return waveformDao.insert(sample); }
        }, callback);
    }

    public void insertWaveforms(final List<WaveformSample> samples, Callback<Integer> callback) {
        execute(new Worker<Integer>() {
            @Override public Integer run() { return waveformDao.insertBatch(samples); }
        }, callback);
    }

    public void updateWaveform(final WaveformSample sample, Callback<Integer> callback) {
        execute(new Worker<Integer>() {
            @Override public Integer run() { return waveformDao.update(sample); }
        }, callback);
    }

    public void deleteWaveform(final long id, Callback<Integer> callback) {
        execute(new Worker<Integer>() {
            @Override public Integer run() { return waveformDao.delete(id); }
        }, callback);
    }

    public void queryWaveformById(final long id, Callback<WaveformSample> callback) {
        execute(new Worker<WaveformSample>() {
            @Override public WaveformSample run() { return waveformDao.queryById(id); }
        }, callback);
    }

    public void queryAllWaveforms(Callback<List<WaveformSample>> callback) {
        execute(new Worker<List<WaveformSample>>() {
            @Override public List<WaveformSample> run() { return waveformDao.queryAll(); }
        }, callback);
    }

    public void queryWaveformsByMeasurementId(final long measurementId,
                                              Callback<List<WaveformSample>> callback) {
        execute(new Worker<List<WaveformSample>>() {
            @Override public List<WaveformSample> run() {
                return waveformDao.queryByMeasurementId(measurementId);
            }
        }, callback);
    }

    public void queryWaveformsByMeasurementAndChannel(final long measurementId,
                                                      final String channel,
                                                      Callback<List<WaveformSample>> callback) {
        execute(new Worker<List<WaveformSample>>() {
            @Override public List<WaveformSample> run() {
                return waveformDao.queryByMeasurementAndChannel(measurementId, channel);
            }
        }, callback);
    }

    public void countWaveforms(Callback<Long> callback) {
        execute(new Worker<Long>() {
            @Override public Long run() { return waveformDao.count(); }
        }, callback);
    }

    public void summarizeWaveform(final long measurementId, Callback<WaveformSummary> callback) {
        execute(new Worker<WaveformSummary>() {
            @Override public WaveformSummary run() {
                return waveformDao.summarizeByMeasurementId(measurementId);
            }
        }, callback);
    }

    // ---- composed/atomic operations --------------------------------------

    /**
     * Writes one completed session atomically. Alarm and waveform rows are
     * re-linked to the new measurement id inside the same transaction; any
     * insert failure rolls all three tables back and reaches onError.
     */
    public void insertSession(final Measurement measurement,
                              final List<AlarmRecord> alarms,
                              final List<WaveformSample> waveforms,
                              Callback<Long> callback) {
        execute(new Worker<Long>() {
            @Override
            public Long run() {
                SQLiteDatabase db = database.getWritableDatabase();
                db.beginTransaction();
                try {
                    long measurementId = insertBundle(db, measurement, alarms, waveforms);
                    db.setTransactionSuccessful();
                    return measurementId;
                } finally {
                    db.endTransaction();
                }
            }
        }, callback);
    }

    /**
     * Explicit demo-data action used only on an empty history library. The
     * emptiness check and all inserts share one transaction: true means the
     * whole batch committed, false means an existing record blocked it. This
     * prevents repeated taps or a concurrent real measurement from mixing
     * simulated rows into an existing real history.
     */
    public void insertSessionsIfHistoryEmpty(final List<MeasurementBundle> bundles,
                                             Callback<Boolean> callback) {
        execute(new Worker<Boolean>() {
            @Override
            public Boolean run() {
                SQLiteDatabase db = database.getWritableDatabase();
                db.beginTransaction();
                try {
                    if (measurementDao.count(db) != 0L) {
                        db.setTransactionSuccessful();
                        return Boolean.FALSE;
                    }
                    for (MeasurementBundle bundle : bundles) {
                        insertBundle(db, bundle.getMeasurement(),
                                bundle.getAlarms(), bundle.getWaveforms());
                    }
                    db.setTransactionSuccessful();
                    return Boolean.TRUE;
                } finally {
                    db.endTransaction();
                }
            }
        }, callback);
    }

    private long insertBundle(SQLiteDatabase db, Measurement measurement,
                              List<AlarmRecord> alarms, List<WaveformSample> waveforms) {
        long measurementId = measurementDao.insert(db, measurement);
        List<AlarmRecord> linkedAlarms = new ArrayList<AlarmRecord>(alarms.size());
        for (AlarmRecord alarm : alarms) {
            String patientId = alarm.getPatientId() != null
                    ? alarm.getPatientId() : measurement.getPatientId();
            linkedAlarms.add(alarm.toBuilder()
                    .measurementId(measurementId)
                    .patientId(patientId)
                    .build());
        }
        List<WaveformSample> linkedWaveforms = new ArrayList<WaveformSample>(waveforms.size());
        for (WaveformSample sample : waveforms) {
            linkedWaveforms.add(sample.toBuilder()
                    .measurementId(measurementId)
                    .build());
        }
        alarmDao.insertBatch(db, linkedAlarms);
        waveformDao.insertBatch(db, linkedWaveforms);
        return measurementId;
    }

    /** Reads a history day (measurements and alarm rows) on the DB thread. */
    public void loadDayReview(final long dayStartMillis, Callback<DayReviewData> callback) {
        loadRangeReview(dayStartMillis, dayStartMillis, callback);
    }

    /**
     * Reads measurements and alarm rows for inclusive local days [start, end].
     * Query bounds are [start 00:00, end-next-day 00:00). Reversed bounds are
     * normalized here as a defensive convenience; UI auto-swaps before calling.
     */
    public void loadRangeReview(final long startDayInclusive, final long endDayInclusive,
                                Callback<DayReviewData> callback) {
        execute(new Worker<DayReviewData>() {
            @Override public DayReviewData run() {
                long start = DateRanges.startOfDay(startDayInclusive);
                long endDay = DateRanges.startOfDay(endDayInclusive);
                if (endDay < start) {
                    long swap = start;
                    start = endDay;
                    endDay = swap;
                }
                long end = DateRanges.endExclusive(endDay);
                return new DayReviewData(
                        measurementDao.queryByRange(start, end),
                        alarmDao.queryByRange(start, end));
            }
        }, callback);
    }

    /** Reads every history row (all days) on the DB thread. */
    public void loadAllReview(Callback<DayReviewData> callback) {
        execute(new Worker<DayReviewData>() {
            @Override public DayReviewData run() {
                return new DayReviewData(measurementDao.queryAll(), alarmDao.queryAll());
            }
        }, callback);
    }

    /** Absence is a successful result with a null measurement, not an error. */
    public void loadRecordDetail(final long measurementId, Callback<RecordDetailData> callback) {
        execute(new Worker<RecordDetailData>() {
            @Override public RecordDetailData run() {
                Measurement measurement = measurementDao.queryById(measurementId);
                if (measurement == null) {
                    return new RecordDetailData(null,
                            Collections.<AlarmRecord>emptyList(),
                            Collections.<WaveformSample>emptyList());
                }
                return new RecordDetailData(
                        measurement,
                        alarmDao.queryByMeasurementId(measurementId),
                        waveformDao.queryByMeasurementId(measurementId));
            }
        }, callback);
    }

    /** Raw data for one report day; waveform rows are reduced to summaries. */
    public void loadReportRawData(final long dayStartMillis, Callback<ReportRawData> callback) {
        loadRangeReportRawData(dayStartMillis, dayStartMillis, callback);
    }

    /** Raw data for an inclusive day range; waveform rows are reduced to summaries. */
    public void loadRangeReportRawData(final long startDayInclusive,
                                       final long endDayInclusive,
                                       Callback<ReportRawData> callback) {
        execute(new Worker<ReportRawData>() {
            @Override public ReportRawData run() {
                long start = DateRanges.startOfDay(startDayInclusive);
                long endDay = DateRanges.startOfDay(endDayInclusive);
                if (endDay < start) {
                    long swap = start;
                    start = endDay;
                    endDay = swap;
                }
                long end = DateRanges.endExclusive(endDay);
                List<Measurement> measurements = measurementDao.queryByRange(start, end);
                List<AlarmRecord> alarms = alarmDao.queryByRange(start, end);
                List<WaveformSummary> summaries = new ArrayList<WaveformSummary>();
                for (Measurement measurement : measurements) {
                    summaries.add(waveformDao.summarizeByMeasurementId(measurement.getId()));
                }
                return new ReportRawData(start, endDay, measurements, alarms, summaries);
            }
        }, callback);
    }
}
