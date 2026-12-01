package app.ezcall.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SmsSendReceiptsTest {
    @Test fun schedulingHasABoundedFutureWindow() {
        val now = 1_800_000_000_000L
        val last = now + 30L * 24 * 60 * 60 * 1_000
        org.junit.Assert.assertFalse(SenderSmsOutbox.validScheduleTime(now + 4_999, now))
        org.junit.Assert.assertTrue(SenderSmsOutbox.validScheduleTime(now + 5_000, now))
        org.junit.Assert.assertTrue(SenderSmsOutbox.validScheduleTime(last, now))
        org.junit.Assert.assertFalse(SenderSmsOutbox.validScheduleTime(last + 1, now))
    }

    @Test fun lookupDistinguishesSuccessFailureAndMissingReceipt() {
        val receipts = SmsSendReceipts()
        receipts.record("original", null)
        receipts.record("other", "failed")
        assertEquals(SmsSendReceipts.Receipt(null), receipts["original"])
        assertEquals(SmsSendReceipts.Receipt("failed"), receipts["other"])
        assertNull(receipts["never-submitted"])
    }
}
