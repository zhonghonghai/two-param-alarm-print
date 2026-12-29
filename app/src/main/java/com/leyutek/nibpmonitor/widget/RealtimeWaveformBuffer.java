package com.leyutek.nibpmonitor.widget;

/**
 * Android-free rolling sample buffer for the live main-screen waveform.
 * Samples are recorded only from the real pollers; invalid readings are kept
 * as NaN so the renderer breaks the line instead of inventing a value.
 */
public final class RealtimeWaveformBuffer {
    public static final long WINDOW_MS = 60_000L;
    private static final int CAPACITY = 160;

    public static final class Series {
        private final long[] times = new long[CAPACITY];
        private final float[] values = new float[CAPACITY];
        private int size;

        void add(long timeMs, float value) {
            if (size == CAPACITY) {
                System.arraycopy(times, 1, times, 0, CAPACITY - 1);
                System.arraycopy(values, 1, values, 0, CAPACITY - 1);
                size--;
            }
            times[size] = timeMs;
            values[size] = value;
            size++;
        }

        void prune(long cutoffExclusive) {
            int drop = 0;
            while (drop < size && times[drop] < cutoffExclusive) drop++;
            if (drop == 0) return;
            int remain = size - drop;
            if (remain > 0) {
                System.arraycopy(times, drop, times, 0, remain);
                System.arraycopy(values, drop, values, 0, remain);
            }
            size = remain;
        }

        public void clear() {
            size = 0;
        }

        public int size() {
            return size;
        }

        public long timeAt(int index) {
            return times[index];
        }

        public float valueAt(int index) {
            return values[index];
        }

        public boolean hasValidValue() {
            for (int i = 0; i < size; i++) {
                if (!Float.isNaN(values[i])) return true;
            }
            return false;
        }
    }

    private final Series temp1 = new Series();
    private final Series temp2 = new Series();
    private final Series pulse = new Series();
    private final Series cuff = new Series();
    private long latestTimeMs;

    public void addTemperature(long timeMs, float t1, float t2) {
        temp1.add(timeMs, t1);
        temp2.add(timeMs, t2);
        touch(timeMs);
    }

    public void addPulse(long timeMs, float value) {
        pulse.add(timeMs, value);
        touch(timeMs);
    }

    public void addCuff(long timeMs, float value) {
        cuff.add(timeMs, value);
        touch(timeMs);
    }

    /** A new NIBP run starts a fresh cuff/pulse window; temperature history stays. */
    public void resetNibp() {
        pulse.clear();
        cuff.clear();
    }

    public void clear() {
        temp1.clear();
        temp2.clear();
        pulse.clear();
        cuff.clear();
        latestTimeMs = 0L;
    }

    private void touch(long timeMs) {
        if (timeMs > latestTimeMs) latestTimeMs = timeMs;
        long cutoff = latestTimeMs - WINDOW_MS;
        if (cutoff <= 0L) return;
        temp1.prune(cutoff);
        temp2.prune(cutoff);
        pulse.prune(cutoff);
        cuff.prune(cutoff);
    }

    public Series getTemp1() { return temp1; }
    public Series getTemp2() { return temp2; }
    public Series getPulse() { return pulse; }
    public Series getCuff() { return cuff; }
    public long getLatestTimeMs() { return latestTimeMs; }
}
