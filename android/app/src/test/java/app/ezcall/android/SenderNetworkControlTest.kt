package app.ezcall.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CompletableFuture

class SenderNetworkControlTest {
    @Test fun confirmsSlowHotspotEvenWhileCallbackIsPending() {
        val callback = CompletableFuture<Int>()
        var time = 0L

        assertTrue(SenderNetworkControl.waitForHotspotStart(callback, { time }, { time += it }) {
            time >= 15_000
        })
        assertEquals(15_000L, time)
        assertFalse(callback.isDone)
    }

    @Test fun reportsRejectionAsSoonAsAndroidReturnsIt() {
        val callback = CompletableFuture<Int>()
        var time = 0L

        assertThrows(IllegalStateException::class.java) {
            SenderNetworkControl.waitForHotspotStart(callback, { time }, {
                time += it
                if (time == 1_000L) callback.complete(5)
            }) { false }
        }
        assertEquals(1_000L, time)
    }

    @Test fun acceptedRequestStillNeedsTheHotspotToTurnOn() {
        var time = 0L
        val callback = CompletableFuture.completedFuture(0)

        assertFalse(SenderNetworkControl.waitForHotspotStart(callback, { time }, { time += it }) { false })
        assertEquals(16_000L, time)
    }
}
