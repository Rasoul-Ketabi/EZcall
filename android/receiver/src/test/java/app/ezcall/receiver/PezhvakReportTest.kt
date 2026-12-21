package app.ezcall.receiver

import app.ezcall.android.Pezhvak
import org.junit.Assert.*
import org.junit.Test

class PezhvakReportTest {
    @Test fun onlyFreshSpeechAfterConsentAndValidPromptCanLeaveTheReceiver() {
        val invite = PezhvakTurn.Invite
        assertSame(invite, invite.prompt("72", 100))
        assertFalse(invite.permitsAudio(101))
        val pending = PezhvakTurn.Pending
        assertFalse(pending.permitsAudio(101))
        for (invalid in listOf("", "17 ", "۰۷", "00", "01", "99", "123", "ab")) {
            assertSame(pending, pending.prompt(invalid, 100))
        }
        val speech = pending.prompt("72", 100)
        assertSame(speech, speech.prompt("23", 110))
        assertFalse(speech.permitsAudio(99))
        assertTrue(speech.permitsAudio(100))
        assertTrue(speech.permitsAudio(18_099))
        assertFalse(speech.permitsAudio(18_100))
    }

    @Test fun onlyTypedFinalResultsAndOptionalWarningsAreAccepted() {
        assertEquals(listOf(Pezhvak.REPAIRED, Pezhvak.POWER, Pezhvak.ALERTS),
            Pezhvak.read("REPAIRED,POWER,ALERTS"))
        for (invalid in listOf("", "CHECKING", "ALERTS", "READY,MIC", "READY,arbitrary", "READY,")) {
            assertNull(Pezhvak.read(invalid))
        }
    }
}
