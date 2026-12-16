package app.ezcall.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class NativeOpusTest {
    @Test fun nativeEncoderAndDecoderRoundTrip() {
        assumeTrue(NativeCallOpus.available)
        val encoder = NativeCallOpus.openEncoderOrNull(96)
        assertNotNull(encoder)
        val decoder = NativeCallOpus.Decoder.openOrNull()
        assertNotNull(decoder)
        val pcm = ByteArray(Opus.FRAME_BYTES)
        for (index in 0 until Opus.FRAME_SAMPLES) {
            val value = (sin(2 * PI * 440 * index / Opus.SAMPLE_RATE) * 8_000).toInt()
            pcm[index * 2] = value.toByte()
            pcm[index * 2 + 1] = (value shr 8).toByte()
        }
        try {
            val packets = encoder!!.encode(pcm)
            assertTrue(packets.isNotEmpty())
            assertTrue(packets.all { it.isNotEmpty() && it.size <= 96 })
            val decoded = decoder!!.decode(packets.first())
            assertNotNull(decoded)
            assertEquals(Opus.FRAME_BYTES, decoded!!.size)
            assertTrue(decoded.any { it.toInt() != 0 })
        } finally {
            encoder?.release()
            decoder?.release()
        }
    }
}
