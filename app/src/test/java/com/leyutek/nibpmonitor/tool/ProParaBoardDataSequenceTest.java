package com.leyutek.nibpmonitor.tool;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** A 对 C 解析器的唯一改动验证：只增加帧序号，不改 T1/T2 解包值和导联判定。 */
public class ProParaBoardDataSequenceTest {

    @Test
    public void incrementsOnlyForEachTemperatureFrameAndKeepsDecodedValues() {
        ProParaBoardData data = new ProParaBoardData();
        assertEquals(0L, data.getTempDataSequence());

        // lead bits 0/0 mean both leads connected; 36.5°C = 365 = 0x016D, 37.2°C = 372 = 0x0174.
        data.proAllPara(new int[]{PackUnpack.MODULE_TEMP, PackUnpack.DAT_TEMP_DATA,
                0x00, 0x01, 0x6D, 0x01, 0x74});
        assertEquals(1L, data.getTempDataSequence());
        assertEquals(36.5f, data.getTemp1(), 0.001f);
        assertEquals(37.2f, data.getTemp2(), 0.001f);
        assertTrue(data.getTemp1Lead());
        assertTrue(data.getTemp2Lead());

        data.proAllPara(new int[]{PackUnpack.MODULE_TEMP, PackUnpack.DAT_TEMP_DATA,
                0x03, 0x01, 0x47, 0x01, 0x75}); // both leads off; 32.7 / 37.3°C.
        assertEquals(2L, data.getTempDataSequence());
        assertEquals(32.7f, data.getTemp1(), 0.001f);
        assertEquals(37.3f, data.getTemp2(), 0.001f);
        assertEquals(false, data.getTemp1Lead());
        assertEquals(false, data.getTemp2Lead());
    }
}
