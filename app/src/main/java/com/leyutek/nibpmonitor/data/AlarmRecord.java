package com.leyutek.nibpmonitor.data;

/**
 * One alarm/exception row linked to a measurement.
 *
 * <p>{@link #TYPE_TEMP_HIGH} ... {@link #TYPE_PULSE_LOW} are the stable type
 * codes used by the placeholder threshold recorder. Module A can keep these
 * codes or provide its own evaluator through AlarmRecorder.
 */
public final class AlarmRecord {
    public static final String TYPE_TEMP_HIGH = "temp_high";
    public static final String TYPE_TEMP_LOW = "temp_low";
    public static final String TYPE_SYS_GRADE1 = "sys_grade1";
    public static final String TYPE_SYS_GRADE2 = "sys_grade2";
    public static final String TYPE_SYS_GRADE3 = "sys_grade3";
    public static final String TYPE_DIA_GRADE1 = "dia_grade1";
    public static final String TYPE_DIA_GRADE2 = "dia_grade2";
    public static final String TYPE_DIA_GRADE3 = "dia_grade3";
    public static final String TYPE_PULSE_HIGH = "pulse_high";
    public static final String TYPE_PULSE_LOW = "pulse_low";

    private final long id;
    private final long measurementId;
    private final String patientId;
    private final String alarmType;
    private final int grade;
    private final double paramValue;
    private final double thresholdValue;
    private final String unit;
    private final String message;
    private final long alarmAt;
    private final boolean acknowledged;

    private AlarmRecord(Builder b) {
        this.id = b.id;
        this.measurementId = b.measurementId;
        this.patientId = b.patientId;
        this.alarmType = b.alarmType;
        this.grade = b.grade;
        this.paramValue = b.paramValue;
        this.thresholdValue = b.thresholdValue;
        this.unit = b.unit;
        this.message = b.message;
        this.alarmAt = b.alarmAt;
        this.acknowledged = b.acknowledged;
    }

    public static Builder builder() {
        return new Builder();
    }

    public Builder toBuilder() {
        return new Builder(this);
    }

    public long getId() { return id; }
    public long getMeasurementId() { return measurementId; }
    public String getPatientId() { return patientId; }
    public String getAlarmType() { return alarmType; }
    public int getGrade() { return grade; }
    public double getParamValue() { return paramValue; }
    public double getThresholdValue() { return thresholdValue; }
    public String getUnit() { return unit; }
    public String getMessage() { return message; }
    public long getAlarmAt() { return alarmAt; }
    public boolean isAcknowledged() { return acknowledged; }

    @Override
    public String toString() {
        return "AlarmRecord{" +
                "id=" + id +
                ", measurementId=" + measurementId +
                ", patientId='" + patientId + '\'' +
                ", alarmType='" + alarmType + '\'' +
                ", grade=" + grade +
                ", paramValue=" + paramValue +
                ", thresholdValue=" + thresholdValue +
                ", unit='" + unit + '\'' +
                ", message='" + message + '\'' +
                ", alarmAt=" + alarmAt +
                ", acknowledged=" + acknowledged +
                '}';
    }

    public static final class Builder {
        private long id;
        private long measurementId;
        private String patientId;
        private String alarmType;
        private int grade;
        private double paramValue;
        private double thresholdValue;
        private String unit;
        private String message;
        private long alarmAt;
        private boolean acknowledged;

        private Builder() {
        }

        private Builder(AlarmRecord source) {
            this.id = source.id;
            this.measurementId = source.measurementId;
            this.patientId = source.patientId;
            this.alarmType = source.alarmType;
            this.grade = source.grade;
            this.paramValue = source.paramValue;
            this.thresholdValue = source.thresholdValue;
            this.unit = source.unit;
            this.message = source.message;
            this.alarmAt = source.alarmAt;
            this.acknowledged = source.acknowledged;
        }

        public Builder id(long value) { this.id = value; return this; }
        public Builder measurementId(long value) { this.measurementId = value; return this; }
        public Builder patientId(String value) { this.patientId = value; return this; }
        public Builder alarmType(String value) { this.alarmType = value; return this; }
        public Builder grade(int value) { this.grade = value; return this; }
        public Builder paramValue(double value) { this.paramValue = value; return this; }
        public Builder thresholdValue(double value) { this.thresholdValue = value; return this; }
        public Builder unit(String value) { this.unit = value; return this; }
        public Builder message(String value) { this.message = value; return this; }
        public Builder alarmAt(long value) { this.alarmAt = value; return this; }
        public Builder acknowledged(boolean value) { this.acknowledged = value; return this; }

        public AlarmRecord build() {
            return new AlarmRecord(this);
        }
    }
}
