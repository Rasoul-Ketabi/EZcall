package app.ezcall.receiver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceiverContactsTest {
    @Test fun findsFormattedNumbersAndKeepsLegacyContactIdentity() {
        val legacy = ReceivedContact("42", "آزمایشی", listOf("+98 (912) 1234567"))
        assertTrue(legacy.matches("آزمایشی"))
        assertTrue(legacy.matches("۹۱۲ ۱۲۳"))
        assertFalse(legacy.matches("wrong"))
        assertEquals("42", legacy.favoriteKey)
        val upgraded = legacy.copy(contactKey = "stable", revision = "first")
        assertEquals(upgraded.favoriteKey, upgraded.copy(name = "New name", revision = "second").favoriteKey)
        assertEquals(setOf("stable"), retainContactFavorites(listOf(legacy), listOf(upgraded), setOf("42")))
        assertTrue(retainContactFavorites(listOf(legacy), listOf(upgraded.copy(name = "A different contact")),
            setOf("42")).isEmpty())
    }
}
