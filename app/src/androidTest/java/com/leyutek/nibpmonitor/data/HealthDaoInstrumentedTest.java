package com.leyutek.nibpmonitor.data;

import android.content.Context;
import android.support.test.InstrumentationRegistry;
import android.support.test.runner.AndroidJUnit4;

import com.leyutek.nibpmonitor.util.DateRanges;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public class HealthDaoInstrumentedTest {
    private static final String TEST_DB = "nibpmonitor_dao_test.db";

    private Context context;
    private AppDatabase database;
    private MeasurementDao measurementDao;
    private AlarmDao alarmDao;
    private WaveformDao waveformDao;
    private long dayStart;

    @Before
    public void setUp() {
        context = InstrumentationRegistry.getTargetContext();
        context.deleteDatabase(TEST_DB);
        database = new AppDatabase(context, TEST_DB);
        measurementDao = new MeasurementDao(database);
        alarmDao = new AlarmDao(database);
        waveformDao = new WaveformDao(database);
        dayStart = DateRanges.fromPickerDate(2026, 11, 27);
    }

    @After
    public void tearDown() {
        if (database != null) database.close();
        context.deleteDatabase(TEST_DB);
    }

    @Test
    public void measurementCrudRangeDayOrderingAndCount() {
        Measurement noon = measurement(dayStart + 12L * 3600_000L, 120, 80, 93, 70, true);
        Measurement morning = measurement(dayStart + 8L * 3600_000L, 130, 84, 99, 75, true);
        Measurement nextDay = measurement(dayStart + 25L * 3600_000L, 118, 76, 90, 68, true);

        long noonId = measurementDao.insert(noon);
        long morningId = measurementDao.insert(morning);
        long nextDayId = measurementDao.insert(nextDay);
        assertTrue(noonId > 0 && morningId > 0 && nextDayId > 0);
        assertEquals(3L, measurementDao.count());

        Measurement read = measurementDao.queryById(noonId);
        assertNotNull(read);
        assertNull(read.getPatientId());
        assertEquals(noon.getMeasuredAt(), read.getMeasuredAt());
        assertEquals(noon.getTemp1(), read.getTemp1(), 0.001f);
        assertEquals(noon.getTemp2(), read.getTemp2(), 0.001f);
        assertTrue(read.isTemp1Lead());
        assertFalse(read.isTemp2Lead());
        assertEquals(120, read.getSys());
        assertEquals(80, read.getDia());
        assertEquals(93, read.getMap());
        assertEquals(70, read.getPulseRate());
        assertTrue(read.hasNibp());
        assertEquals(noon.getCreatedAt(), read.getCreatedAt());

        List<Measurement> sameDay = measurementDao.queryByDay(dayStart);
        assertEquals(2, sameDay.size());
        assertEquals(noonId, sameDay.get(0).getId());
        assertEquals(morningId, sameDay.get(1).getId());
        assertEquals(1, measurementDao.queryByRange(dayStart + 9L * 3600_000L,
                dayStart + 13L * 3600_000L).size());
        assertEquals(3, measurementDao.queryAll().size());
        assertEquals(nextDayId, measurementDao.queryAll().get(0).getId());

        Measurement changed = read.toBuilder().patientId("P-001").temp1(37.7f)
                .sys(126).dia(82).map(96).pulseRate(72).temp1Lead(false).build();
        assertEquals(1, measurementDao.update(changed));
        Measurement updated = measurementDao.queryById(noonId);
        assertNotNull(updated);
        assertEquals("P-001", updated.getPatientId());
        assertEquals(37.7f, updated.getTemp1(), 0.001f);
        assertFalse(updated.isTemp1Lead());
        assertEquals(126, updated.getSys());
        assertEquals(72, updated.getPulseRate());

        assertEquals(1, measurementDao.delete(noonId));
        assertNull(measurementDao.queryById(noonId));
        assertEquals(2L, measurementDao.count());
    }

    @Test
    public void alarmCrudQueryByMeasurementAndCascadeDelete() {
        long measurementId = measurementDao.insert(measurement(dayStart + 3_600_000L, 185, 105, 130, 55, true));
        AlarmRecord temp = alarm(measurementId, AlarmRecord.TYPE_TEMP_HIGH, 38.0, 37.3, "°C",
                dayStart + 3_600_000L);
        long alarmId = alarmDao.insert(temp);
        assertTrue(alarmId > 0);
        assertEquals(1L, alarmDao.count());
        assertEquals(1L, alarmDao.countByMeasurementId(measurementId));
        assertEquals(1, alarmDao.queryByMeasurementId(measurementId).size());
        assertEquals(1, alarmDao.queryByDay(dayStart).size());
        assertEquals(1, alarmDao.queryByRange(dayStart, DateRanges.endExclusive(dayStart)).size());

        AlarmRecord read = alarmDao.queryById(alarmId);
        assertNotNull(read);
        assertEquals(AlarmRecord.TYPE_TEMP_HIGH, read.getAlarmType());
        assertEquals(38.0, read.getParamValue(), 0.001);
        assertEquals(37.3, read.getThresholdValue(), 0.001);
        assertFalse(read.isAcknowledged());

        AlarmRecord acknowledged = read.toBuilder().acknowledged(true).grade(2).build();
        assertEquals(1, alarmDao.update(acknowledged));
        assertTrue(alarmDao.queryById(alarmId).isAcknowledged());
        assertEquals(2, alarmDao.queryById(alarmId).getGrade());

        assertEquals(1, measurementDao.delete(measurementId));
        assertNull(alarmDao.queryById(alarmId));
        assertEquals(0L, alarmDao.count());
    }

    @Test
    public void waveformBatchCrudOrderingAndSummary() {
        long measurementId = measurementDao.insert(measurement(dayStart + 7_200_000L, 120, 80, 93, 70, true));
        List<WaveformSample> samples = new ArrayList<WaveformSample>(Arrays.asList(
                waveform(measurementId, WaveformSample.CHANNEL_CUFF, 1, 500L, 18.0),
                waveform(measurementId, WaveformSample.CHANNEL_TEMP2, 0, 500L, 36.5),
                waveform(measurementId, WaveformSample.CHANNEL_CUFF, 0, 0L, 12.0),
                waveform(measurementId, WaveformSample.CHANNEL_TEMP1, 1, 1_500L, 36.6),
                waveform(measurementId, WaveformSample.CHANNEL_TEMP1, 0, 500L, 36.5)
        ));
        assertEquals(5, waveformDao.insertBatch(samples));
        assertEquals(5L, waveformDao.count());
        assertEquals(5L, waveformDao.countByMeasurementId(measurementId));

        List<WaveformSample> all = waveformDao.queryByMeasurementId(measurementId);
        assertEquals(5, all.size());
        assertEquals(WaveformSample.CHANNEL_TEMP1, all.get(0).getChannel());
        assertEquals(0, all.get(0).getSampleIndex());
        assertEquals(WaveformSample.CHANNEL_TEMP2, all.get(2).getChannel());
        assertEquals(WaveformSample.CHANNEL_CUFF, all.get(3).getChannel());
        assertEquals(0, all.get(3).getSampleIndex());
        assertEquals(1, all.get(4).getSampleIndex());

        List<WaveformSample> cuff = waveformDao.queryByMeasurementAndChannel(
                measurementId, WaveformSample.CHANNEL_CUFF);
        assertEquals(2, cuff.size());
        assertEquals(12.0, cuff.get(0).getValue(), 0.001);
        assertEquals(18.0, cuff.get(1).getValue(), 0.001);

        WaveformSummary summary = waveformDao.summarizeByMeasurementId(measurementId);
        assertEquals(measurementId, summary.getMeasurementId());
        assertEquals(2, summary.getCuffCount());
        assertEquals(2, summary.getTemp1Count());
        assertEquals(1, summary.getTemp2Count());
        assertEquals(1_500L, summary.getDurationMs());
        assertEquals(5, summary.getTotalCount());

        WaveformSample first = waveformDao.queryById(all.get(0).getId());
        assertNotNull(first);
        assertEquals(1, waveformDao.update(first.toBuilder().value(36.7).build()));
        assertEquals(36.7, waveformDao.queryById(first.getId()).getValue(), 0.001);
        assertEquals(1, waveformDao.delete(first.getId()));
        assertEquals(4L, waveformDao.count());
    }

    @Test
    public void missingRowsAreAbsentAndInvalidIdsReportZeroChangedRows() {
        assertNull(measurementDao.queryById(9999L));
        assertNull(alarmDao.queryById(9999L));
        assertNull(waveformDao.queryById(9999L));
        assertEquals(0, measurementDao.delete(9999L));
        assertEquals(0, alarmDao.delete(9999L));
        assertEquals(0, waveformDao.delete(9999L));
        assertTrue(measurementDao.queryAll().isEmpty());
    }

    @Test
    public void rangeQueryIncludesLastMillisecondOfEndDayAndExcludesNextMidnight() {
        long endExclusive = DateRanges.endExclusive(dayStart);
        long firstId = measurementDao.insert(
                measurement(dayStart, 120, 80, 93, 70, true));
        long lastId = measurementDao.insert(
                measurement(endExclusive - 1L, 122, 82, 95, 72, true));
        measurementDao.insert(measurement(endExclusive, 124, 84, 97, 74, true));

        List<Measurement> rows = measurementDao.queryByRange(dayStart, endExclusive);
        assertEquals(2, rows.size());
        assertEquals(lastId, rows.get(0).getId());
        assertEquals(firstId, rows.get(1).getId());
        for (Measurement row : rows) {
            assertTrue(row.getMeasuredAt() >= dayStart);
            assertTrue(row.getMeasuredAt() < endExclusive);
        }
    }

    private static Measurement measurement(long measuredAt, int sys, int dia, int map,
                                          int pulse, boolean hasNibp) {
        return Measurement.builder()
                .measuredAt(measuredAt)
                .createdAt(measuredAt + 1L)
                .patientId(null)
                .temp1(36.6f)
                .temp2(36.4f)
                .temp1Lead(true)
                .temp2Lead(false)
                .sys(sys)
                .dia(dia)
                .map(map)
                .pulseRate(pulse)
                .hasNibp(hasNibp)
                .build();
    }

    private static AlarmRecord alarm(long measurementId, String type, double value,
                                     double threshold, String unit, long at) {
        return AlarmRecord.builder()
                .measurementId(measurementId)
                .patientId(null)
                .alarmType(type)
                .grade(1)
                .paramValue(value)
                .thresholdValue(threshold)
                .unit(unit)
                .message("测试报警")
                .alarmAt(at)
                .acknowledged(false)
                .build();
    }

    private static WaveformSample waveform(long measurementId, String channel, int index,
                                           long offset, double value) {
        return WaveformSample.builder()
                .measurementId(measurementId)
                .channel(channel)
                .sampleIndex(index)
                .offsetMs(offset)
                .value(value)
                .build();
    }
}
