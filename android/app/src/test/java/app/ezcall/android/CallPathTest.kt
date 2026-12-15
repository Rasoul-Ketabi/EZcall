package app.ezcall.android

import org.junit.Assert.assertEquals
import org.junit.Test

class CallPathTest {
    @Test fun onlyLocalSelectedVpnCountsAndRttIsConvertedFromSeconds() {
        val stats = mutableMapOf<String, Map<String, Any>>(
            "transport" to mapOf("selectedCandidatePairId" to "pair"),
            "pair" to mapOf("localCandidateId" to "a", "remoteCandidateId" to "b", "currentRoundTripTime" to .1529),
            "a" to mapOf("candidateType" to "host"),
            "b" to mapOf("candidateType" to "relay", "vpn" to true),
            "unused" to mapOf("candidateType" to "host", "networkType" to "vpn")
        )
        assertEquals(CallPath.Info("turn", false, 153), CallPath.inspect(stats))
        stats["a"] = mapOf("candidateType" to "srflx", "vpn" to true)
        stats["b"] = mapOf("candidateType" to "host")
        assertEquals(CallPath.Info("direct", true, 153), CallPath.inspect(stats))
        stats["a"] = mapOf("candidateType" to "host", "networkType" to "vpn")
        for (invalid in listOf(Double.NaN, Double.POSITIVE_INFINITY, -0.5)) {
            stats["pair"] = stats.getValue("pair") + ("currentRoundTripTime" to invalid)
            assertEquals(CallPath.Info("direct", true), CallPath.inspect(stats))
        }
        assertEquals(CallPath.Info(), CallPath.inspect(emptyMap()))
    }

    @Test fun onlyClassifyTheSelectedCandidatePair() {
        val stats = mutableMapOf<String, Map<String, Any>>(
            "transport" to mapOf("selectedCandidatePairId" to "chosen"),
            "unused" to mapOf("candidateType" to "relay"),
            "chosen" to mapOf("localCandidateId" to "a", "remoteCandidateId" to "b", "state" to "succeeded"),
            "a" to mapOf("candidateType" to "srflx")
        )
        assertEquals("unknown", CallPath.selected(stats))
        stats["b"] = mapOf("candidateType" to "host")
        assertEquals("direct", CallPath.selected(stats))
        stats["b"] = mapOf("candidateType" to "relay")
        assertEquals("turn", CallPath.selected(stats))
        stats.remove("transport")
        assertEquals("unknown", CallPath.selected(stats))
        stats["chosen"] = stats.getValue("chosen") + ("nominated" to true)
        assertEquals("turn", CallPath.selected(stats))
    }
}
