package com.leyutek.nibpmonitor.widget;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RealtimeWaveformBufferTest {
    @Test
    public void nanSamplesRemainAsVisibleLineGapsInsteadOfBeingInvented() {
        RealtimeWaveformBuffer buffer = new RealtimeWaveformBuffer();
        buffer.addTemperature(1_000L, 36.5f, Float.NaN);
        buffer.addTemperature(2_000L, Float.NaN, 36.8f);
        buffer.addPulse(1_000L, 70f);
        buffer.addPulse(1_500L, Float.NaN);
        buffer.addPulse(2_000L, 72f);

        RealtimeWaveformBuffer.Series t1 = buffer.getTemp1();
        RealtimeWaveformBuffer.Series t2 = buffer.getTemp2();
        assertEquals(2, t1.size());
        assertEquals(36.5f, t1.valueAt(0), 0.001f);
        assertTrue(Float.isNaN(t1.valueAt(1)));
        assertTrue(Float.isNaN(t2.valueAt(0)));
        assertEquals(36.8f, t2.valueAt(1), 0.001f);
        assertTrue(t1.hasValidValue());
        assertTrue(t2.hasValidValue());
        assertEquals(3, buffer.getPulse().size());
        assertTrue(Float.isNaN(buffer.getPulse().valueAt(1)));
        assertEquals(72f, buffer.getPulse().valueAt(2), 0.001f);
        assertFalse(buffer.getCuff().hasValidValue());
    }

    @Test
    public void rollingWindowIsSixtySecondsAndOldSamplesArePruned() {
        RealtimeWaveformBuffer buffer = new RealtimeWaveformBuffer();
        buffer.addTemperature(1_000L, 36.5f, 36.6f);
        buffer.addPulse(1_000L, 70f);
        buffer.addCuff(1_000L, 120f);
        buffer.addTemperature(60_000L, 36.7f, 36.6f);
        assertEquals(2, buffer.getTemp1().size());
        assertEquals(1_000L, buffer.getTemp1().timeAt(0));

        buffer.addTemperature(61_001L, 36.8f, 36.7f);
        assertEquals(2, buffer.getTemp1().size());
        assertEquals(60_000L, buffer.getTemp1().timeAt(0));
        assertEquals(61_001L, buffer.getTemp1().timeAt(1));
        assertEquals(0, buffer.getPulse().size());
        assertEquals(0, buffer.getCuff().size());
        assertEquals(61_001L, buffer.getLatestTimeMs());
    }

    @Test
    public void newNibpMeasurementClearsOnlyNibpSeriesAndCapacityStaysBounded() {
        RealtimeWaveformBuffer buffer = new RealtimeWaveformBuffer();
        buffer.addTemperature(100L, 36.5f, 36.5f);
        buffer.addPulse(100L, 70f);
        buffer.addCuff(100L, 110f);
        buffer.resetNibp();
        assertEquals(1, buffer.getTemp1().size());
        assertEquals(0, buffer.getPulse().size());
        assertEquals(0, buffer.getCuff().size());
        assertEquals(100L, buffer.getLatestTimeMs());

        for (int i = 0; i < 200; i++) {
            buffer.addPulse(100L + i * 100L, 60f + i);
        }
        assertEquals(160, buffer.getPulse().size());
        assertEquals(60f + 199f, buffer.getPulse().valueAt(159), 0.001f);
        buffer.clear();
        assertEquals(0, buffer.getTemp1().size());
        assertEquals(0, buffer.getPulse().size());
        assertEquals(0L, buffer.getLatestTimeMs());
    }
}
