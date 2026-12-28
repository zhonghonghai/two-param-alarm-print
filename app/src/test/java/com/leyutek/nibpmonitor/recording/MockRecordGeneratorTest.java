package com.leyutek.nibpmonitor.recording;

import com.leyutek.nibpmonitor.config.AppConfig;
import com.leyutek.nibpmonitor.config.ConfigDefaults;
import com.leyutek.nibpmonitor.data.AlarmRecord;
import com.leyutek.nibpmonitor.data.Measurement;
import com.leyutek.nibpmonitor.data.MeasurementBundle;
import com.leyutek.nibpmonitor.data.WaveformSample;
import com.leyutek.nibpmonitor.util.DateRanges;

import org.junit.Test;

import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class MockRecordGeneratorTest {
    private static final long NOW = DateRanges.fromPickerDate(2026, Calendar.DECEMBER, 27)
            + 16L * 3600_000L + 30L * 60_000L;
    private static final long TODAY = DateRanges.startOfDay(NOW);

    @Test
    public void generatesThreeCompletePastDaysMarkedAsSimulation() {
        List<MeasurementBundle> bundles = MockRecordGenerator.generate(NOW,
                ConfigDefaults.create());
        assertEquals(MockRecordGenerator.TOTAL_RECORDS, bundles.size());
        Map<Long, Integer> perDay = new HashMap<Long, Integer>();
        int alarmTotal = 0;
        int waveformTotal = 0;
        Set<Long> abnormalMeasurements = new HashSet<Long>();
        Set<String> types = new HashSet<String>();
        for (int i = 0; i < bundles.size(); i++) {
            MeasurementBundle bundle = bundles.get(i);
            Measurement m = bundle.getMeasurement();
            assertEquals(0L, m.getId());
            assertEquals(MockRecordGenerator.PATIENT_ID, m.getPatientId());
            assertTrue(m.isSimulated());
            assertTrue(m.hasNibp());
            assertEquals(NOW, m.getCreatedAt());
            long day = DateRanges.startOfDay(m.getMeasuredAt());
            Integer count = perDay.get(day);
            perDay.put(day, count == null ? 1 : count + 1);
            alarmTotal += bundle.getAlarms().size();
            waveformTotal += bundle.getWaveforms().size();
            if (!bundle.getAlarms().isEmpty()) abnormalMeasurements.add(m.getMeasuredAt());
            for (AlarmRecord alarm : bundle.getAlarms()) {
                assertEquals(0L, alarm.getMeasurementId());
                assertEquals(MockRecordGenerator.PATIENT_ID, alarm.getPatientId());
                assertEquals(m.getMeasuredAt(), alarm.getAlarmAt());
                types.add(alarm.getAlarmType());
            }
            for (WaveformSample sample : bundle.getWaveforms()) {
                assertEquals(0L, sample.getMeasurementId());
                assertTrue(sample.getOffsetMs() >= 0L);
            }
        }
        assertEquals(3, perDay.size());
        assertEquals(Integer.valueOf(6), perDay.get(DateRanges.addDays(TODAY, -3)));
        assertEquals(Integer.valueOf(6), perDay.get(DateRanges.addDays(TODAY, -2)));
        assertEquals(Integer.valueOf(6), perDay.get(DateRanges.addDays(TODAY, -1)));
        assertEquals(28, alarmTotal);
        assertEquals(12, abnormalMeasurements.size());
        assertEquals(21 * 18, countChannel(bundles, WaveformSample.CHANNEL_CUFF));
        assertEquals(13 * 18, countChannel(bundles, WaveformSample.CHANNEL_TEMP1));
        assertEquals(13 * 17, countChannel(bundles, WaveformSample.CHANNEL_TEMP2));
        assertEquals(833, waveformTotal);
        assertTrue(types.contains(AlarmRecord.TYPE_TEMP_HIGH));
        assertTrue(types.contains(AlarmRecord.TYPE_SYS_GRADE1));
        assertTrue(types.contains(AlarmRecord.TYPE_SYS_GRADE2));
        assertTrue(types.contains(AlarmRecord.TYPE_SYS_GRADE3));
        assertTrue(types.contains(AlarmRecord.TYPE_DIA_GRADE3));
        assertTrue(types.contains(AlarmRecord.TYPE_PULSE_LOW));
        assertTrue(types.contains(AlarmRecord.TYPE_PULSE_HIGH));
        assertFalse(types.contains(AlarmRecord.TYPE_TEMP_LOW));
    }

    @Test
    public void boundsAreChronologicalPastCompleteDaysAndNeverTodayOrFuture() {
        List<MeasurementBundle> bundles = MockRecordGenerator.generate(NOW,
                ConfigDefaults.create());
        long previous = Long.MIN_VALUE;
        for (MeasurementBundle bundle : bundles) {
            long at = bundle.getMeasurement().getMeasuredAt();
            assertTrue(at > previous);
            assertTrue(at < TODAY);
            previous = at;
        }
        long first = bundles.get(0).getMeasurement().getMeasuredAt();
        long last = bundles.get(bundles.size() - 1).getMeasurement().getMeasuredAt();
        assertEquals("2026-12-24 08:10:00", DateRanges.formatDateTime(first));
        assertEquals("2026-12-26 19:30:00", DateRanges.formatDateTime(last));
    }

    @Test
    public void waveformShapeProvidesReplayForCuffAndBothTemperatureChannels() {
        MeasurementBundle bundle = MockRecordGenerator.generate(NOW,
                ConfigDefaults.create()).get(0);
        List<WaveformSample> waves = bundle.getWaveforms();
        int cuffCount = 0;
        int temp1Count = 0;
        int temp2Count = 0;
        double maxCuff = 0.0;
        for (WaveformSample sample : waves) {
            if (WaveformSample.CHANNEL_CUFF.equals(sample.getChannel())) {
                cuffCount++;
                maxCuff = Math.max(maxCuff, sample.getValue());
                assertEquals((cuffCount - 1) * 2000L, sample.getOffsetMs());
            } else if (WaveformSample.CHANNEL_TEMP1.equals(sample.getChannel())) {
                assertEquals(temp1Count * 5000L, sample.getOffsetMs());
                assertEquals(temp1Count, sample.getSampleIndex());
                temp1Count++;
            } else if (WaveformSample.CHANNEL_TEMP2.equals(sample.getChannel())) {
                assertEquals(temp2Count * 5000L, sample.getOffsetMs());
                assertEquals(temp2Count, sample.getSampleIndex());
                temp2Count++;
            }
        }
        assertEquals(21, cuffCount);
        assertEquals(13, temp1Count);
        assertEquals(13, temp2Count);
        assertTrue(maxCuff >= 180.0);
        assertEquals(60_000L, waves.get(waves.size() - 1).getOffsetMs());
    }

    @Test
    public void alarmsFollowProvidedConfigSnapshotInsteadOfHardCodedDefaults() {
        AppConfig relaxed = ConfigDefaults.create().toBuilder()
                .temperatureLowC(1.0).temperatureHighC(50.0)
                .systolicGrade1MinMmHg(300).systolicGrade2MinMmHg(350)
                .systolicGrade3MinMmHg(400)
                .diastolicGrade1MinMmHg(300).diastolicGrade2MinMmHg(350)
                .diastolicGrade3MinMmHg(400)
                .pulseLowBpm(10).pulseHighBpm(300).build();
        for (MeasurementBundle bundle : MockRecordGenerator.generate(NOW, relaxed)) {
            assertTrue(bundle.getAlarms().isEmpty());
        }
    }

    private static int countChannel(List<MeasurementBundle> bundles, String channel) {
        int count = 0;
        for (MeasurementBundle bundle : bundles) {
            for (WaveformSample sample : bundle.getWaveforms()) {
                if (channel.equals(sample.getChannel())) count++;
            }
        }
        return count;
    }
}
