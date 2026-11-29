package app.abrain.voice

import org.junit.Assert.*
import org.junit.Test

class CallInputLevelTest {
    @Test fun silenceAndNoiseFloorStayStill() {
        assertEquals(0f, callInputLevel(shortArrayOf(0, 0), 2), 0f)
        assertEquals(0f, callInputLevel(shortArrayOf(100, -100), 2), 0f)
        assertEquals(0f, callInputLevel(shortArrayOf(), 0), 0f)
    }
    @Test fun measuresOnlyValidSamplesAndClampsPeaks() {
        assertEquals(0f, callInputLevel(shortArrayOf(0, 0, 32767), 2), 0f)
        assertTrue(callInputLevel(shortArrayOf(3000, -3000), 2) > .5f)
        assertEquals(1f, callInputLevel(shortArrayOf(Short.MIN_VALUE, Short.MAX_VALUE), 2), 0f)
    }
}
