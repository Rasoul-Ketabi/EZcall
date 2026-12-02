package app.ezcall.android

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceiverCallOwnerTest {
    @Test fun firstEligibleActionWinsInEitherArrivalOrder() {
        for ((first, second) in listOf("iphone" to "android", "android" to "iphone")) {
            val owner = ReceiverCallOwner()
            assertTrue(owner.acquire("call", first))
            assertFalse(owner.acquire("call", second))
            assertFalse(owner.acquire("other-call", first))
            assertTrue(owner.owns("call", first))
            assertFalse(owner.owns("call", second))
        }
    }

    @Test fun reconnectKeepsOwnershipWithThePairedDeviceUntilTheCallEnds() {
        val owner = ReceiverCallOwner()
        val disconnected = ReceiverLink("first")
        val otherDevice = ReceiverLink("other")
        val reconnected = ReceiverLink("first")
        assertTrue(owner.acquire("call", disconnected.id))
        assertFalse(owner.owns("call", otherDevice.id))
        assertFalse(owner.acquire("call", otherDevice.id))
        assertTrue(owner.owns("call", reconnected.id))
        owner.release("unrelated-call")
        assertTrue(owner.owns("call", reconnected.id))
        owner.release("call")
        assertNull(owner.claim)
        assertTrue(owner.acquire("next-call", otherDevice.id))
    }
}
