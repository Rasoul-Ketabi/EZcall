package app.ezcall.android

import org.junit.Assert.assertEquals
import org.junit.Test

class SenderSimTest {
    @Test fun legacyCallAccountsRequireAnUnambiguousNumber() {
        val lines = listOf(1 to "+15550100001", 2 to "+15550100002", 3 to "", 4 to "+15550100002")
        val accounts = listOf("+15550100002" to "shared", "+15550100001" to "work", "" to "unknown")
        assertEquals(listOf(1 to "work"), matchLegacySimAccounts(lines, accounts))
        assertEquals(emptyList<Pair<Int, String>>(),
            matchLegacySimAccounts(lines, accounts + ("+15550100001" to "another account")))
    }
}
