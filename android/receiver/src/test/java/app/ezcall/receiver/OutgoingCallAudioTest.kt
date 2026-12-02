package app.ezcall.receiver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OutgoingCallAudioTest {
    @Test
    fun requiresTwoWayAudioAndReceiverMicrophone() {
        for (mode in listOf("none", "listen", "unknown")) {
            assertEquals(R.string.r_dial_two_way_needed, ReceiverService.requiredCallAudio(mode, micAllowed = true))
            assertEquals(R.string.r_dial_two_way_needed, ReceiverService.requiredCallAudio(mode, micAllowed = false))
        }
        assertEquals(R.string.r_dial_microphone_needed, ReceiverService.requiredCallAudio("two_way", micAllowed = false))
        assertNull(ReceiverService.requiredCallAudio("two_way", micAllowed = true))
    }
}
