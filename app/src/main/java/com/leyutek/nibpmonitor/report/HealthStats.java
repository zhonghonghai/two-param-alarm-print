package com.leyutek.nibpmonitor.report;

/**
 * Immutable single-day/range health-statistics contract model. Nullable averages,
 * extremes and temperature metrics mean "no valid sample of that kind".
 *
 * <p>Count definitions used by the report:
 * <ul>
 *   <li>measurementCount: all measurement rows for the day.</li>
 *   <li>abnormalEventCount: alarm rows for the day (a measurement can yield
 *       more than one alarm).</li>
 *   <li>abnormalMeasurementCount: measurements with at least one alarm row.</li>
 *   <li>systolicGradeXCount / diastolicGradeXCount: alarm entries of that
 *       blood-pressure grade; the grades are not cumulative.</li>
 *   <li>temperature/pulse/bloodPressureAbnormalCount: alarm entries grouped by
 *       parameter family.</li>
 *   <li>temperatureSampleCount: valid warmed-lead samples across both channels;
 *       the temperature average/min/max are computed over those samples.</li>
 * </ul>
 */
public final class HealthStats {
    private final long dayStartMillis;
    private final long periodEndMillis;
    private final int measurementCount;
    private final int validBloodPressureCount;
    private final int abnormalEventCount;
    private final int abnormalMeasurementCount;
    private final int systolicGrade1Count;
    private final int systolicGrade2Count;
    private final int systolicGrade3Count;
    private final int diastolicGrade1Count;
    private final int diastolicGrade2Count;
    private final int diastolicGrade3Count;
    private final int bloodPressureAbnormalCount;
    private final int temperatureAbnormalCount;
    private final int pulseAbnormalCount;
    private final int temperatureSampleCount;
    private final Double averageSystolic;
    private final Integer maxSystolic;
    private final Integer minSystolic;
    private final Double averageDiastolic;
    private final Integer maxDiastolic;
    private final Integer minDiastolic;
    private final Double averagePulseRate;
    private final Integer maxPulseRate;
    private final Integer minPulseRate;
    private final Double averageTemperatureC;
    private final Double maxTemperatureC;
    private final Double minTemperatureC;

    private HealthStats(Builder b) {
        this.dayStartMillis = b.dayStartMillis;
        this.periodEndMillis = b.periodEndMillis;
        this.measurementCount = b.measurementCount;
        this.validBloodPressureCount = b.validBloodPressureCount;
        this.abnormalEventCount = b.abnormalEventCount;
        this.abnormalMeasurementCount = b.abnormalMeasurementCount;
        this.systolicGrade1Count = b.systolicGrade1Count;
        this.systolicGrade2Count = b.systolicGrade2Count;
        this.systolicGrade3Count = b.systolicGrade3Count;
        this.diastolicGrade1Count = b.diastolicGrade1Count;
        this.diastolicGrade2Count = b.diastolicGrade2Count;
        this.diastolicGrade3Count = b.diastolicGrade3Count;
        this.bloodPressureAbnormalCount = b.bloodPressureAbnormalCount;
        this.temperatureAbnormalCount = b.temperatureAbnormalCount;
        this.pulseAbnormalCount = b.pulseAbnormalCount;
        this.temperatureSampleCount = b.temperatureSampleCount;
        this.averageSystolic = b.averageSystolic;
        this.maxSystolic = b.maxSystolic;
        this.minSystolic = b.minSystolic;
        this.averageDiastolic = b.averageDiastolic;
        this.maxDiastolic = b.maxDiastolic;
        this.minDiastolic = b.minDiastolic;
        this.averagePulseRate = b.averagePulseRate;
        this.maxPulseRate = b.maxPulseRate;
        this.minPulseRate = b.minPulseRate;
        this.averageTemperatureC = b.averageTemperatureC;
        this.maxTemperatureC = b.maxTemperatureC;
        this.minTemperatureC = b.minTemperatureC;
    }

    public static Builder builder(long dayStartMillis) {
        return new Builder(dayStartMillis);
    }

    public long getDayStartMillis() { return dayStartMillis; }
    /** Inclusive local-midnight end day of the statistics period. */
    public long getPeriodEndMillis() { return periodEndMillis; }
    public boolean isMultiDayPeriod() { return periodEndMillis > dayStartMillis; }
    public int getMeasurementCount() { return measurementCount; }
    public int getValidBloodPressureCount() { return validBloodPressureCount; }
    public int getAbnormalEventCount() { return abnormalEventCount; }
    public int getAbnormalMeasurementCount() { return abnormalMeasurementCount; }
    public int getSystolicGrade1Count() { return systolicGrade1Count; }
    public int getSystolicGrade2Count() { return systolicGrade2Count; }
    public int getSystolicGrade3Count() { return systolicGrade3Count; }
    public int getDiastolicGrade1Count() { return diastolicGrade1Count; }
    public int getDiastolicGrade2Count() { return diastolicGrade2Count; }
    public int getDiastolicGrade3Count() { return diastolicGrade3Count; }
    public int getBloodPressureAbnormalCount() { return bloodPressureAbnormalCount; }
    public int getTemperatureAbnormalCount() { return temperatureAbnormalCount; }
    public int getPulseAbnormalCount() { return pulseAbnormalCount; }
    public int getTemperatureSampleCount() { return temperatureSampleCount; }
    public Double getAverageSystolic() { return averageSystolic; }
    public Integer getMaxSystolic() { return maxSystolic; }
    public Integer getMinSystolic() { return minSystolic; }
    public Double getAverageDiastolic() { return averageDiastolic; }
    public Integer getMaxDiastolic() { return maxDiastolic; }
    public Integer getMinDiastolic() { return minDiastolic; }
    public Double getAveragePulseRate() { return averagePulseRate; }
    public Integer getMaxPulseRate() { return maxPulseRate; }
    public Integer getMinPulseRate() { return minPulseRate; }
    public Double getAverageTemperatureC() { return averageTemperatureC; }
    public Double getMaxTemperatureC() { return maxTemperatureC; }
    public Double getMinTemperatureC() { return minTemperatureC; }

    public int getSystolicGradeCount(int grade) {
        if (grade == 1) return systolicGrade1Count;
        if (grade == 2) return systolicGrade2Count;
        if (grade == 3) return systolicGrade3Count;
        return 0;
    }

    public int getDiastolicGradeCount(int grade) {
        if (grade == 1) return diastolicGrade1Count;
        if (grade == 2) return diastolicGrade2Count;
        if (grade == 3) return diastolicGrade3Count;
        return 0;
    }

    public static final class Builder {
        private final long dayStartMillis;
        private long periodEndMillis;
        private int measurementCount;
        private int validBloodPressureCount;
        private int abnormalEventCount;
        private int abnormalMeasurementCount;
        private int systolicGrade1Count;
        private int systolicGrade2Count;
        private int systolicGrade3Count;
        private int diastolicGrade1Count;
        private int diastolicGrade2Count;
        private int diastolicGrade3Count;
        private int bloodPressureAbnormalCount;
        private int temperatureAbnormalCount;
        private int pulseAbnormalCount;
        private int temperatureSampleCount;
        private Double averageSystolic;
        private Integer maxSystolic;
        private Integer minSystolic;
        private Double averageDiastolic;
        private Integer maxDiastolic;
        private Integer minDiastolic;
        private Double averagePulseRate;
        private Integer maxPulseRate;
        private Integer minPulseRate;
        private Double averageTemperatureC;
        private Double maxTemperatureC;
        private Double minTemperatureC;

        private Builder(long dayStartMillis) {
            this.dayStartMillis = dayStartMillis;
            this.periodEndMillis = dayStartMillis;
        }

        public Builder periodEndMillis(long value) { this.periodEndMillis = value; return this; }
        public Builder measurementCount(int value) { this.measurementCount = value; return this; }
        public Builder validBloodPressureCount(int value) { this.validBloodPressureCount = value; return this; }
        public Builder abnormalEventCount(int value) { this.abnormalEventCount = value; return this; }
        public Builder abnormalMeasurementCount(int value) { this.abnormalMeasurementCount = value; return this; }
        public Builder systolicGrade1Count(int value) { this.systolicGrade1Count = value; return this; }
        public Builder systolicGrade2Count(int value) { this.systolicGrade2Count = value; return this; }
        public Builder systolicGrade3Count(int value) { this.systolicGrade3Count = value; return this; }
        public Builder diastolicGrade1Count(int value) { this.diastolicGrade1Count = value; return this; }
        public Builder diastolicGrade2Count(int value) { this.diastolicGrade2Count = value; return this; }
        public Builder diastolicGrade3Count(int value) { this.diastolicGrade3Count = value; return this; }
        public Builder bloodPressureAbnormalCount(int value) { this.bloodPressureAbnormalCount = value; return this; }
        public Builder temperatureAbnormalCount(int value) { this.temperatureAbnormalCount = value; return this; }
        public Builder pulseAbnormalCount(int value) { this.pulseAbnormalCount = value; return this; }
        public Builder temperatureSampleCount(int value) { this.temperatureSampleCount = value; return this; }
        public Builder averageSystolic(Double value) { this.averageSystolic = value; return this; }
        public Builder maxSystolic(Integer value) { this.maxSystolic = value; return this; }
        public Builder minSystolic(Integer value) { this.minSystolic = value; return this; }
        public Builder averageDiastolic(Double value) { this.averageDiastolic = value; return this; }
        public Builder maxDiastolic(Integer value) { this.maxDiastolic = value; return this; }
        public Builder minDiastolic(Integer value) { this.minDiastolic = value; return this; }
        public Builder averagePulseRate(Double value) { this.averagePulseRate = value; return this; }
        public Builder maxPulseRate(Integer value) { this.maxPulseRate = value; return this; }
        public Builder minPulseRate(Integer value) { this.minPulseRate = value; return this; }
        public Builder averageTemperatureC(Double value) { this.averageTemperatureC = value; return this; }
        public Builder maxTemperatureC(Double value) { this.maxTemperatureC = value; return this; }
        public Builder minTemperatureC(Double value) { this.minTemperatureC = value; return this; }

        public HealthStats build() {
            return new HealthStats(this);
        }
    }
}
