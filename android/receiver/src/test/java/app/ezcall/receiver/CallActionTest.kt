package app.ezcall.receiver

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallActionTest {
    @Test fun dialingConfirmsTheOutgoingRequestButNotAnAnswerOrHangup() {
        assertTrue(CallAction("test", "call_dial", 0).accepts("test", "dialing"))
        assertFalse(CallAction("test", "call_answer", 0).accepts("test", "dialing"))
        assertFalse(CallAction("test", "call_end", 0).accepts("test", "dialing"))
    }

    @Test fun activeUpdatesConfirmAnswerButDoNotConfirmHangupForTheSameCall() {
        val answer = CallAction("test", "call_answer", 0)
        val end = CallAction("test", "call_end", 10_000)

        assertTrue(answer.accepts("test", "active"))
        assertFalse(end.accepts("test", "active"))
        assertFalse(end.accepts("other", "ended"))
        assertTrue(end.accepts("test", "ended"))
    }
}
