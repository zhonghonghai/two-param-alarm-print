package com.leyutek.nibpmonitor.report;

import com.leyutek.nibpmonitor.config.AppConfig;
import com.leyutek.nibpmonitor.data.AlarmRecord;
import com.leyutek.nibpmonitor.data.Measurement;

import java.util.List;
import java.util.HashSet;
import java.util.Set;

/**
 * DEMO statistics provider used in parallel with the not-yet-delivered
 * auxiliary calculation module. It deterministically derives plausible,
 * self-consistent values from the supplied rows, so a demo report never shows
 * unrelated synthetic numbers. Replacing this class with the real
 * HealthStatsProvider implementation requires no report UI or PDF changes.
 */
public final class MockHealthStatsProvider implements HealthStatsProvider {
    @Override
    public HealthStats getStats(long dayStartMillis, List<Measurement> measurements,
                                List<AlarmRecord> alarms, AppConfig configSnapshot) {
        return getStats(dayStartMillis, dayStartMillis, measurements, alarms, configSnapshot);
    }

    @Override
    public HealthStats getStats(long startDayMillis, long endDayMillis,
                                List<Measurement> measurements,
                                List<AlarmRecord> alarms, AppConfig configSnapshot) {
        if (endDayMillis < startDayMillis) {
            throw new IllegalArgumentException("endDayMillis < startDayMillis");
        }
        if (measurements == null) throw new IllegalArgumentException("measurements == null");
        if (alarms == null) throw new IllegalArgumentException("alarms == null");
        if (configSnapshot == null) throw new IllegalArgumentException("configSnapshot == null");

        int validBp = 0;
        long sumSys = 0L;
        long sumDia = 0L;
        long sumPulse = 0L;
        int minSys = Integer.MAX_VALUE;
        int maxSys = Integer.MIN_VALUE;
        int minDia = Integer.MAX_VALUE;
        int maxDia = Integer.MIN_VALUE;
        int minPulse = Integer.MAX_VALUE;
        int maxPulse = Integer.MIN_VALUE;

        int tempSamples = 0;
        double sumTemp = 0.0;
        double minTemp = Double.MAX_VALUE;
        double maxTemp = -Double.MAX_VALUE;

        for (Measurement m : measurements) {
            if (isValidBp(m)) {
                validBp++;
                sumSys += m.getSys();
                sumDia += m.getDia();
                sumPulse += m.getPulseRate();
                minSys = Math.min(minSys, m.getSys());
                maxSys = Math.max(maxSys, m.getSys());
                minDia = Math.min(minDia, m.getDia());
                maxDia = Math.max(maxDia, m.getDia());
                minPulse = Math.min(minPulse, m.getPulseRate());
                maxPulse = Math.max(maxPulse, m.getPulseRate());
            }
            if (m.isTemp1Lead() && isValidTemperature(m.getTemp1())) {
                tempSamples++;
                sumTemp += m.getTemp1();
                minTemp = Math.min(minTemp, m.getTemp1());
                maxTemp = Math.max(maxTemp, m.getTemp1());
            }
            if (m.isTemp2Lead() && isValidTemperature(m.getTemp2())) {
                tempSamples++;
                sumTemp += m.getTemp2();
                minTemp = Math.min(minTemp, m.getTemp2());
                maxTemp = Math.max(maxTemp, m.getTemp2());
            }
        }

        int sys1 = 0, sys2 = 0, sys3 = 0;
        int dia1 = 0, dia2 = 0, dia3 = 0;
        int bpAbnormal = 0, tempAbnormal = 0, pulseAbnormal = 0;
        Set<Long> abnormalMeasurements = new HashSet<Long>();
        for (AlarmRecord alarm : alarms) {
            abnormalMeasurements.add(alarm.getMeasurementId());
            String type = alarm.getAlarmType();
            if (AlarmRecord.TYPE_TEMP_HIGH.equals(type) || AlarmRecord.TYPE_TEMP_LOW.equals(type)) {
                tempAbnormal++;
            } else if (AlarmRecord.TYPE_PULSE_HIGH.equals(type)
                    || AlarmRecord.TYPE_PULSE_LOW.equals(type)) {
                pulseAbnormal++;
            } else if (AlarmRecord.TYPE_SYS_GRADE1.equals(type)) {
                sys1++; bpAbnormal++;
            } else if (AlarmRecord.TYPE_SYS_GRADE2.equals(type)) {
                sys2++; bpAbnormal++;
            } else if (AlarmRecord.TYPE_SYS_GRADE3.equals(type)) {
                sys3++; bpAbnormal++;
            } else if (AlarmRecord.TYPE_DIA_GRADE1.equals(type)) {
                dia1++; bpAbnormal++;
            } else if (AlarmRecord.TYPE_DIA_GRADE2.equals(type)) {
                dia2++; bpAbnormal++;
            } else if (AlarmRecord.TYPE_DIA_GRADE3.equals(type)) {
                dia3++; bpAbnormal++;
            }
        }

        HealthStats.Builder b = HealthStats.builder(startDayMillis)
                .periodEndMillis(endDayMillis)
                .measurementCount(measurements.size())
                .validBloodPressureCount(validBp)
                .abnormalEventCount(alarms.size())
                .abnormalMeasurementCount(abnormalMeasurements.size())
                .systolicGrade1Count(sys1).systolicGrade2Count(sys2).systolicGrade3Count(sys3)
                .diastolicGrade1Count(dia1).diastolicGrade2Count(dia2).diastolicGrade3Count(dia3)
                .bloodPressureAbnormalCount(bpAbnormal)
                .temperatureAbnormalCount(tempAbnormal)
                .pulseAbnormalCount(pulseAbnormal)
                .temperatureSampleCount(tempSamples);
        if (validBp > 0) {
            b.averageSystolic((double) sumSys / validBp)
                    .minSystolic(minSys).maxSystolic(maxSys)
                    .averageDiastolic((double) sumDia / validBp)
                    .minDiastolic(minDia).maxDiastolic(maxDia)
                    .averagePulseRate((double) sumPulse / validBp)
                    .minPulseRate(minPulse).maxPulseRate(maxPulse)
                    .validBloodPressureCount(validBp);
        }
        if (tempSamples > 0) {
            b.averageTemperatureC(sumTemp / tempSamples)
                    .minTemperatureC(minTemp).maxTemperatureC(maxTemp);
        }
        return b.build();
    }

    private static boolean isValidBp(Measurement m) {
        return m.hasNibp() && m.getSys() > 0 && m.getDia() > 0
                && m.getSys() > m.getDia() && m.getPulseRate() > 0;
    }

    private static boolean isValidTemperature(float value) {
        return !Float.isNaN(value) && !Float.isInfinite(value) && value > 0f && value < 500f;
    }
}
