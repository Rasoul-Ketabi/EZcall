package app.ezcall.android

import org.junit.Assert.*
import org.junit.Test

class CallOwnershipTest {
    @Test fun onlyOwnerCanReleaseAndCallsAreIndependent() {
        val calls = CallOwnership()
        assertNull(calls.receiver("active"))
        assertTrue(calls.claim("active", "receiver-a"))
        assertTrue(calls.claim("active", "receiver-a"))
        assertFalse(calls.claim("active", "receiver-b"))
        assertFalse(calls.release("active", "receiver-b"))
        assertTrue(calls.claim("waiting", "receiver-b"))
        assertTrue(calls.release("active", "receiver-a"))
        assertTrue(calls.claim("active", "receiver-b"))
        calls.end("active")
        assertNull(calls.receiver("active"))
        assertEquals("receiver-b", calls.receiver("waiting"))
    }
}
