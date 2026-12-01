package app.ezcall.android

import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmsPairingTest {
    @Test fun receiptsWorkWithModernPairingsAndAreRemovedPerReceiver() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val pairings = PairedReceivers(context)
        val queue = SenderSmsOutbox(context)
        val first = UUID.randomUUID().toString()
        val second = UUID.randomUUID().toString()
        val firstReceipt = UUID.randomUUID().toString()
        val secondReceipt = UUID.randomUUID().toString()
        try {
            assertFalse(PairKey(context).exists())
            pairings.save(null, first, "First fixture", false, PairKey.random())
            pairings.save(null, second, "Second fixture", false, PairKey.random())
            assertTrue(queue.reserve(first, firstReceipt))
            assertTrue(queue.reserve(second, secondReceipt))
            assertFalse(queue.reserve(first, firstReceipt))
            queue.complete(secondReceipt, sent = true)

            pairings.forget(first)
            queue.forgetReceiver(first)
            assertNull(queue.receipt(firstReceipt))
            assertEquals("sent", queue.receipt(secondReceipt))
        } finally {
            pairings.forget(first)
            pairings.forget(second)
            queue.forgetReceiver(first)
            queue.forgetReceiver(second)
        }
    }
}
