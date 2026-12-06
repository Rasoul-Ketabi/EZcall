package app.ezcall.android

import org.junit.Assert.*
import org.junit.Test

class LegacyExynosAudioTest {
    @Test fun onlyAllowlistedLegacyDeviceAndSdk() {
        assertTrue(supportsLegacyExynosAudio(30, "j7velte"))
        assertTrue(supportsLegacyExynosAudio(31, "J7VELTE"))
        assertTrue(supportsLegacyExynosAudio(32, "j7velte"))
        assertFalse(supportsLegacyExynosAudio(29, "j7velte"))
        assertFalse(supportsLegacyExynosAudio(33, "j7velte"))
        assertFalse(supportsLegacyExynosAudio(30, "j7elte"))
        assertFalse(supportsLegacyExynosAudio(30, null))
        assertTrue(supportsPstnCallAudio(33, "other"))
        assertFalse(supportsPstnCallAudio(30, "other"))
    }
    @Test fun nativeCadenceMatchesOpus() {
        assertEquals(48000, AudioBridge.SAMPLE_RATE)
        assertEquals(960, AudioBridge.FRAME_SAMPLES)
        assertEquals(1920, AudioBridge.FRAME_BYTES)
    }
    @Test fun pcmIsSignedLittleEndian() {
        val samples = shortArrayOf(0, 1, -1, 32767, -32768)
        val bytes = LegacyExynosPcm.encode(samples)
        assertArrayEquals(byteArrayOf(0,0,1,0,-1,-1,-1,127,0,-128), bytes)
        assertArrayEquals(samples, LegacyExynosPcm.decode(bytes))
    }
}
