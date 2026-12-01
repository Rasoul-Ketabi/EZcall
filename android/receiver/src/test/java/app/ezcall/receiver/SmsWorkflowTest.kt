package app.ezcall.receiver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmsWorkflowTest {
    @Test fun codesRequireContextAndOneUnambiguousNumber() {
        assertEquals("482013", smsCode("Verification code: 482013"))
        assertEquals("482013", smsCode("کد ورود: ۴۸۲۰۱۳"))
        assertNull(smsCode("Order 482013"))
        assertNull(smsCode("Code 482013 or 182401"))
        assertNull(smsCode("Verification code: ABC482013"))
    }

    @Test fun localDeletionSurvivesLegacyAndPagedSync() {
        val old = ReceivedSms("old", "1234567", "old text", 1, "in")
        val kept = old.copy(id = "kept", date = 2)
        val local = SmsLocal(read = mapOf(old.id to false), pending = setOf(old.id), starred = setOf(old.id))
        val afterDeletion = local.deleting(setOf(old.id))
        val data = ReceiverData(messages = listOf(kept), smsLocal = afterDeletion)
        assertEquals(listOf(kept), data.mergeSmsPage(listOf(old), null).messages)
        assertEquals(listOf(kept), data.mergeSmsPage(listOf(old), app.ezcall.android.SmsCursor(1, 2)).messages)
        assertFalse(afterDeletion.pending.contains(old.id))
        assertFalse(afterDeletion.starred.contains(old.id))
    }

    @Test fun providerAndOfflineReadStatesRetainTheirPriority() {
        val sms = ReceivedSms("row", "1234567", "text", 1, "in", row = 10, read = false)
        assertTrue(SmsLocal().unread(sms))
        assertFalse(SmsLocal(read = mapOf(sms.id to true)).unread(sms))
        assertFalse(SmsLocal().unread(sms.copy(read = null)))
    }
}
