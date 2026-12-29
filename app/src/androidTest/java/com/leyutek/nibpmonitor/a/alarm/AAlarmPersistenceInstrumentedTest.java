package com.leyutek.nibpmonitor.a.alarm;

import android.content.Context;
import android.support.test.InstrumentationRegistry;
import android.support.test.runner.AndroidJUnit4;

import com.leyutek.nibpmonitor.config.AppConfig;
import com.leyutek.nibpmonitor.config.ConfigDefaults;
import com.leyutek.nibpmonitor.config.ConfigManager;
import com.leyutek.nibpmonitor.data.AlarmDao;
import com.leyutek.nibpmonitor.data.AlarmRecord;
import com.leyutek.nibpmonitor.data.AppDatabase;
import com.leyutek.nibpmonitor.data.HealthRepository;
import com.leyutek.nibpmonitor.data.Measurement;
import com.leyutek.nibpmonitor.data.MeasurementDao;
import com.leyutek.nibpmonitor.recording.MeasurementRecorder;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * A 的真实 SQLite 落地链路：ModuleAAlarmRecorder 只输出 AlarmRecord，
 * 由 B 的 HealthRepository.insertSession 在同一事务里回填 measurementId/patientId，
 * 并用新的数据库连接（模拟进程重启）再次读取。
 */
@RunWith(AndroidJUnit4.class)
public class AAlarmPersistenceInstrumentedTest {
    private Context context;
    private HealthRepository repository;
    private long savedMeasurementId;
    private final String patientId = "A-TEST-" + System.nanoTime();

    @Before
    public void setUp() {
        context = InstrumentationRegistry.getTargetContext();
        repository = HealthRepository.getInstance(context);
        savedMeasurementId = 0L;
    }

    @After
    public void tearDown() throws Exception {
        if (savedMeasurementId > 0L) {
            final CountDownLatch done = new CountDownLatch(1);
            repository.deleteMeasurement(savedMeasurementId, new HealthRepository.Callback<Integer>() {
                @Override public void onSuccess(Integer value) { done.countDown(); }
                @Override public void onError(Throwable error) { done.countDown(); }
            });
            assertTrue("cleanup delete timed out", done.await(10, TimeUnit.SECONDS));
        }
    }

    @Test
    public void aAlarmsAreLinkedToTheInsertedMeasurementAndSurviveAReopen() throws Exception {
        long now = System.currentTimeMillis();
        final Measurement measurement = Measurement.builder()
                .id(0L).patientId(patientId).measuredAt(now).createdAt(now)
                .temp1(38.5f).temp1Lead(true).temp2(35.5f).temp2Lead(true)
                .sys(160).dia(100).map(120).pulseRate(55).hasNibp(true).build();
        List<AlarmRecord> evaluated = new ModuleAAlarmRecorder().evaluate(
                measurement, ConfigDefaults.create());
        assertEquals(5, evaluated.size());
        for (AlarmRecord row : evaluated) {
            assertEquals(0L, row.getMeasurementId());
        }

        final CountDownLatch saved = new CountDownLatch(1);
        final AtomicReference<Long> id = new AtomicReference<Long>();
        final AtomicReference<Throwable> insertError = new AtomicReference<Throwable>();
        repository.insertSession(measurement, evaluated, Collections.emptyList(),
                new HealthRepository.Callback<Long>() {
                    @Override public void onSuccess(Long value) {
                        id.set(value);
                        saved.countDown();
                    }
                    @Override public void onError(Throwable error) {
                        insertError.set(error);
                        saved.countDown();
                    }
                });
        assertTrue("insertSession timed out; callbacks may be on the main thread",
                saved.await(15, TimeUnit.SECONDS));
        assertNull(insertError.get());
        assertNotNull(id.get());
        savedMeasurementId = id.get().longValue();
        assertTrue(savedMeasurementId > 0L);

        List<AlarmRecord> linked = queryAlarms(savedMeasurementId);
        assertEquals(5, linked.size());
        Set<String> types = new HashSet<String>();
        for (AlarmRecord row : linked) {
            assertEquals(savedMeasurementId, row.getMeasurementId());
            assertEquals(patientId, row.getPatientId());
            types.add(row.getAlarmType());
        }
        assertTrue(types.contains(AlarmRecord.TYPE_TEMP_HIGH));
        assertTrue(types.contains(AlarmRecord.TYPE_TEMP_LOW));
        assertTrue(types.contains(AlarmRecord.TYPE_SYS_GRADE2));
        assertTrue(types.contains(AlarmRecord.TYPE_DIA_GRADE2));
        assertTrue(types.contains(AlarmRecord.TYPE_PULSE_LOW));

        // A fresh AppDatabase connection reads the same on-disk rows, i.e. not an in-memory stand-in.
        AppDatabase reopened = new AppDatabase(context);
        try {
            AlarmDao dao = new AlarmDao(reopened);
            List<AlarmRecord> afterReopen = dao.queryByMeasurementId(savedMeasurementId);
            assertEquals(5, afterReopen.size());
            for (AlarmRecord row : afterReopen) {
                assertEquals(savedMeasurementId, row.getMeasurementId());
                assertEquals(patientId, row.getPatientId());
            }
        } finally {
            reopened.close();
        }
    }

    @Test
    public void temperatureOnlyAlertInsertsOneMeasurementWithLinkedTemperatureAlarms()
            throws Exception {
        AppConfig config = ConfigManager.getInstance(context).getConfig();
        float abnormalLow = (float) (config.getTemperatureLowC() - 1.0);
        assertTrue(abnormalLow > 0f);

        final CountDownLatch saved = new CountDownLatch(1);
        final AtomicReference<Long> id = new AtomicReference<Long>();
        final AtomicReference<Throwable> error = new AtomicReference<Throwable>();
        MeasurementRecorder recorder = new MeasurementRecorder(context);
        recorder.setListener(new MeasurementRecorder.Listener() {
            @Override
            public void onMeasurementSaved(long measurementId) {
                id.set(measurementId);
                saved.countDown();
            }

            @Override
            public void onMeasurementSaveFailed(String message) {
                error.set(new IllegalStateException(message));
                saved.countDown();
            }
        });
        recorder.saveTemperatureAlert(abnormalLow, true, abnormalLow, true);
        if (!saved.await(15, TimeUnit.SECONDS)) {
            fail("temperature alert measurement save timed out");
        }
        assertNull(error.get());
        assertNotNull(id.get());
        savedMeasurementId = id.get().longValue();
        assertTrue(savedMeasurementId > 0L);

        List<AlarmRecord> linked = queryAlarms(savedMeasurementId);
        assertEquals(2, linked.size());
        for (AlarmRecord row : linked) {
            assertEquals(savedMeasurementId, row.getMeasurementId());
            assertEquals(AlarmRecord.TYPE_TEMP_LOW, row.getAlarmType());
        }

        AppDatabase reopened = new AppDatabase(context);
        try {
            Measurement stored = new MeasurementDao(reopened).queryById(savedMeasurementId);
            assertNotNull(stored);
            assertFalse(stored.hasNibp());
            assertEquals(abnormalLow, stored.getTemp1(), 0.001f);
            assertEquals(abnormalLow, stored.getTemp2(), 0.001f);
            assertTrue(stored.isTemp1Lead());
            assertTrue(stored.isTemp2Lead());
        } finally {
            reopened.close();
        }
    }

    private List<AlarmRecord> queryAlarms(long measurementId) throws Exception {
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicReference<List<AlarmRecord>> result =
                new AtomicReference<List<AlarmRecord>>();
        final AtomicReference<Throwable> error = new AtomicReference<Throwable>();
        repository.queryAlarmsByMeasurementId(measurementId,
                new HealthRepository.Callback<List<AlarmRecord>>() {
                    @Override public void onSuccess(List<AlarmRecord> value) {
                        result.set(value);
                        done.countDown();
                    }
                    @Override public void onError(Throwable throwable) {
                        error.set(throwable);
                        done.countDown();
                    }
                });
        if (!done.await(15, TimeUnit.SECONDS)) {
            fail("queryAlarmsByMeasurementId timed out");
        }
        assertNull(error.get());
        return result.get();
    }
}
