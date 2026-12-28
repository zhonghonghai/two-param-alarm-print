package com.leyutek.nibpmonitor.data;

/**
 * One completed blood-pressure measurement session (with the temperature
 * snapshot and optional waveform samples that belong to it).
 *
 * <p>The model is immutable. An {@code id} of zero means "not inserted yet".
 * {@code patientId} is nullable by design; the current single-device UI leaves
 * it empty and the column is reserved for a later patient binding flow.
 */
public final class Measurement {
    /** Reserved patient id used only by explicitly generated demo records. */
    public static final String SIMULATED_PATIENT_ID = "SIM-DEMO";
    private final long id;
    private final String patientId;
    private final long measuredAt;
    private final float temp1;
    private final float temp2;
    private final boolean temp1Lead;
    private final boolean temp2Lead;
    private final int sys;
    private final int dia;
    private final int map;
    private final int pulseRate;
    private final boolean hasNibp;
    private final long createdAt;

    private Measurement(Builder b) {
        this.id = b.id;
        this.patientId = b.patientId;
        this.measuredAt = b.measuredAt;
        this.temp1 = b.temp1;
        this.temp2 = b.temp2;
        this.temp1Lead = b.temp1Lead;
        this.temp2Lead = b.temp2Lead;
        this.sys = b.sys;
        this.dia = b.dia;
        this.map = b.map;
        this.pulseRate = b.pulseRate;
        this.hasNibp = b.hasNibp;
        this.createdAt = b.createdAt;
    }

    public static Builder builder() {
        return new Builder();
    }

    public Builder toBuilder() {
        return new Builder(this);
    }

    public long getId() { return id; }
    public String getPatientId() { return patientId; }
    public boolean isSimulated() {
        return SIMULATED_PATIENT_ID.equals(patientId);
    }
    public long getMeasuredAt() { return measuredAt; }
    public float getTemp1() { return temp1; }
    public float getTemp2() { return temp2; }
    public boolean isTemp1Lead() { return temp1Lead; }
    public boolean isTemp2Lead() { return temp2Lead; }
    public int getSys() { return sys; }
    public int getDia() { return dia; }
    public int getMap() { return map; }
    public int getPulseRate() { return pulseRate; }
    public boolean hasNibp() { return hasNibp; }
    public long getCreatedAt() { return createdAt; }

    @Override
    public String toString() {
        return "Measurement{" +
                "id=" + id +
                ", patientId='" + patientId + '\'' +
                ", measuredAt=" + measuredAt +
                ", temp1=" + temp1 +
                ", temp2=" + temp2 +
                ", temp1Lead=" + temp1Lead +
                ", temp2Lead=" + temp2Lead +
                ", sys=" + sys +
                ", dia=" + dia +
                ", map=" + map +
                ", pulseRate=" + pulseRate +
                ", hasNibp=" + hasNibp +
                ", createdAt=" + createdAt +
                '}';
    }

    public static final class Builder {
        private long id;
        private String patientId;
        private long measuredAt;
        private float temp1;
        private float temp2;
        private boolean temp1Lead;
        private boolean temp2Lead;
        private int sys;
        private int dia;
        private int map;
        private int pulseRate;
        private boolean hasNibp;
        private long createdAt;

        private Builder() {
        }

        private Builder(Measurement source) {
            this.id = source.id;
            this.patientId = source.patientId;
            this.measuredAt = source.measuredAt;
            this.temp1 = source.temp1;
            this.temp2 = source.temp2;
            this.temp1Lead = source.temp1Lead;
            this.temp2Lead = source.temp2Lead;
            this.sys = source.sys;
            this.dia = source.dia;
            this.map = source.map;
            this.pulseRate = source.pulseRate;
            this.hasNibp = source.hasNibp;
            this.createdAt = source.createdAt;
        }

        public Builder id(long value) { this.id = value; return this; }
        public Builder patientId(String value) { this.patientId = value; return this; }
        public Builder measuredAt(long value) { this.measuredAt = value; return this; }
        public Builder temp1(float value) { this.temp1 = value; return this; }
        public Builder temp2(float value) { this.temp2 = value; return this; }
        public Builder temp1Lead(boolean value) { this.temp1Lead = value; return this; }
        public Builder temp2Lead(boolean value) { this.temp2Lead = value; return this; }
        public Builder sys(int value) { this.sys = value; return this; }
        public Builder dia(int value) { this.dia = value; return this; }
        public Builder map(int value) { this.map = value; return this; }
        public Builder pulseRate(int value) { this.pulseRate = value; return this; }
        public Builder hasNibp(boolean value) { this.hasNibp = value; return this; }
        public Builder createdAt(long value) { this.createdAt = value; return this; }

        public Measurement build() {
            return new Measurement(this);
        }
    }
}
