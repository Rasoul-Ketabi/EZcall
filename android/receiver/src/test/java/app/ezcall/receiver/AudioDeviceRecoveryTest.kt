package app.ezcall.receiver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AudioDeviceRecoveryTest {
    @Test fun transientRouteLossReopensOnlyWhileActive() {
        var attempts = 0
        runAudioDevice({ true }, {}) {
            if (++attempts == 1) throw AudioDeviceLost("speaker")
        }
        assertEquals(2, attempts)
        var active = true
        runAudioDevice({ active }, { active = false }) {
            attempts++
            throw AudioDeviceLost("ended")
        }
        assertEquals(3, attempts)
    }

    @Test fun persistentLossIsBoundedAndOtherErrorsPropagate() {
        var attempts = 0
        assertThrows(AudioDeviceLost::class.java) {
            runAudioDevice({ true }, {}) { attempts++; throw AudioDeviceLost("lost") }
        }
        assertEquals(3, attempts)
        assertThrows(SecurityException::class.java) {
            runAudioDevice({ true }, {}) { attempts++; throw SecurityException() }
        }
        assertEquals(4, attempts)
    }
}
