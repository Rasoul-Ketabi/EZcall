package app.ezcall.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SmsSendReceiptsTest {
    @Test fun lookupDistinguishesSuccessFailureAndMissingReceipt() {
        val receipts = SmsSendReceipts()
        receipts.record("original", null)
        receipts.record("other", "failed")
        assertEquals(SmsSendReceipts.Receipt(null), receipts["original"])
        assertEquals(SmsSendReceipts.Receipt("failed"), receipts["other"])
        assertNull(receipts["never-submitted"])
    }
}
