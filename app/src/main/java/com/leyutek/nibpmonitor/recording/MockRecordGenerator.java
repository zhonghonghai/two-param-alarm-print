package com.leyutek.nibpmonitor.recording;

import com.leyutek.nibpmonitor.a.alarm.ModuleAAlarmRecorder;
import com.leyutek.nibpmonitor.config.AppConfig;
import com.leyutek.nibpmonitor.data.AlarmRecord;
import com.leyutek.nibpmonitor.data.Measurement;
import com.leyutek.nibpmonitor.data.MeasurementBundle;
import com.leyutek.nibpmonitor.data.WaveformSample;
import com.leyutek.nibpmonitor.util.DateRanges;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * Explicitly user-triggered demo data generator for the history empty state.
 * It writes nothing itself and is never called by measurement/startup logic.
 * The history button confirms the action, then stores these clearly marked
 * (patientId = SIM-DEMO) records through HealthRepository in one transaction.
 */
public final class MockRecordGenerator {
    public static final String PATIENT_ID = Measurement.SIMULATED_PATIENT_ID;
    public static final int DAY_COUNT = 3;
    public static final int RECORDS_PER_DAY = 6;
    public static final int TOTAL_RECORDS = DAY_COUNT * RECORDS_PER_DAY;
    private static final int[][] TIMES = {
            {8, 10}, {10, 0}, {11, 40}, {14, 5}, {16, 20}, {19, 30}
    };

    private MockRecordGenerator() {
    }

    /**
     * Generates recent complete local days (today-3 .. today-1), never future
     * times. All alarms are evaluated with the provided ConfigManager snapshot.
     */
    public static List<MeasurementBundle> generate(long nowMillis, AppConfig config) {
        if (config == null) throw new IllegalArgumentException("config == null");
        // 分工 A：显式模拟数据与真实测量共用同一个正式分级/报警评估器。
        ModuleAAlarmRecorder alarmRecorder = new ModuleAAlarmRecorder();
        List<MeasurementBundle> result = new ArrayList<MeasurementBundle>();
        long today = DateRanges.startOfDay(nowMillis);
        for (int dayIndex = 0; dayIndex < DAY_COUNT; dayIndex++) {
            long dayStart = DateRanges.addDays(today, dayIndex - DAY_COUNT);
            for (int slot = 0; slot < RECORDS_PER_DAY; slot++) {
                int[] time = TIMES[slot];
                long measuredAt = atLocalTime(dayStart, time[0], time[1]);
                int sys;
                int dia;
                int pulse;
                float temp1;
                float temp2;
                boolean temp2Lead = true;
                switch (slot) {
                    case 0:
                        sys = 122; dia = 78; pulse = 68; temp1 = 36.4f; temp2 = 36.3f;
                        break;
                    case 1:
                        sys = 134; dia = 86; pulse = 76; temp1 = 36.6f; temp2 = 36.5f;
                        break;
                    case 2:
                        sys = 148; dia = 92; pulse = 84; temp1 = 36.7f; temp2 = 36.6f;
                        break;
                    case 3:
                        sys = 162; dia = 102; pulse = 96; temp1 = 37.6f; temp2 = 36.7f;
                        break;
                    case 4:
                        sys = 128; dia = 82; pulse = 56; temp1 = 36.5f; temp2 = 36.5f;
                        temp2Lead = dayIndex != 1;
                        break;
                    default:
                        if (dayIndex == 0) {
                            sys = 175; dia = 108; pulse = 102;
                            temp1 = 36.3f; temp2 = 36.4f;
                        } else if (dayIndex == 1) {
                            sys = 184; dia = 112; pulse = 104;
                            temp1 = 37.9f; temp2 = 37.5f;
                        } else {
                            sys = 142; dia = 94; pulse = 88;
                            temp1 = 36.2f; temp2 = 36.1f;
                        }
                        break;
                }
                int meanPressure = (int) Math.round((sys + 2.0 * dia) / 3.0);
                Measurement measurement = Measurement.builder()
                        .patientId(PATIENT_ID)
                        .measuredAt(measuredAt)
                        .createdAt(nowMillis)
                        .temp1(temp1).temp1Lead(true)
                        .temp2(temp2).temp2Lead(temp2Lead)
                        .sys(sys).dia(dia).map(meanPressure).pulseRate(pulse)
                        .hasNibp(true)
                        .build();
                List<AlarmRecord> alarms = alarmRecorder.evaluate(measurement, config);
                List<WaveformSample> waveforms = buildWaveforms(measurement);
                result.add(new MeasurementBundle(measurement, alarms, waveforms));
            }
        }
        return result;
    }

    private static List<WaveformSample> buildWaveforms(Measurement m) {
        List<WaveformSample> samples = new ArrayList<WaveformSample>();
        int peak = Math.max(180, m.getSys() + 20);
        for (int i = 0; i <= 20; i++) {
            double phase = i / 20.0;
            double pressure = phase <= 0.4
                    ? peak * (phase / 0.4)
                    : peak * (1.0 - (phase - 0.4) / 0.6);
            samples.add(sample(WaveformSample.CHANNEL_CUFF, i, i * 2000L,
                    Math.round(Math.max(0.0, pressure))));
        }
        for (int i = 0; i <= 12; i++) {
            double value = m.getTemp1() + 0.10 * Math.sin(i / 2.1);
            samples.add(sample(WaveformSample.CHANNEL_TEMP1, i, i * 5000L, round2(value)));
        }
        if (m.isTemp2Lead()) {
            for (int i = 0; i <= 12; i++) {
                double value = m.getTemp2() + 0.08 * Math.cos(i / 2.0);
                samples.add(sample(WaveformSample.CHANNEL_TEMP2, i, i * 5000L, round2(value)));
            }
        }
        return samples;
    }

    private static WaveformSample sample(String channel, int index, long offsetMs, double value) {
        return WaveformSample.builder()
                .measurementId(0L)
                .channel(channel)
                .sampleIndex(index)
                .offsetMs(offsetMs)
                .value(value)
                .build();
    }

    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private static long atLocalTime(long dayStart, int hour, int minute) {
        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(dayStart);
        calendar.set(Calendar.HOUR_OF_DAY, hour);
        calendar.set(Calendar.MINUTE, minute);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);
        return calendar.getTimeInMillis();
    }
}
