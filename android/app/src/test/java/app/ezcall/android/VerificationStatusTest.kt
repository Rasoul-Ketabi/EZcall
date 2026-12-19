package app.ezcall.android

import java.security.KeyStoreException
import org.junit.Assert.assertEquals
import org.junit.Test

class VerificationStatusTest {
    @Test fun distinguishesTransportFromProofRejectionAndLocalFailure() {
        assertEquals(VerificationStatus.VERIFIED, VerificationStatus.check { "v2.test" })
        assertEquals(VerificationStatus.SERVICE, VerificationStatus.check { "invalid" })
        assertEquals(VerificationStatus.DEVICE, VerificationStatus.check { throw KeyStoreException() })
        assertEquals(VerificationStatus.NETWORK, VerificationStatus.check {
            throw VerificationFailure(VerificationStatus.NETWORK)
        })
        assertEquals(VerificationStatus.REJECTED, VerificationStatus.http(true, 403))
        assertEquals(VerificationStatus.SERVICE, VerificationStatus.http(false, 403))
        assertEquals(VerificationStatus.EXPIRED, VerificationStatus.http(true, 401))
        assertEquals(VerificationStatus.LIMITED, VerificationStatus.http(true, 429))
        assertEquals(VerificationStatus.SERVICE, VerificationStatus.http(true, 503))
    }

    @Test fun challengeCanRecoverFromAnUnavailableGatewayButRespectsRateLimits() {
        val hosts = listOf("primary", "backup", "last")
        val calls = mutableListOf<String>()
        assertEquals("backup", requestChallenge(hosts) {
            calls.add(it)
            if (it == "primary") throw VerificationFailure(VerificationStatus.SERVICE, retryChallenge = true)
            it
        })
        assertEquals(hosts.take(2), calls)
        calls.clear()
        assertEquals(VerificationStatus.LIMITED, VerificationStatus.check {
            requestChallenge(hosts) {
                calls.add(it)
                throw VerificationFailure(VerificationStatus.LIMITED)
            }
        })
        assertEquals(hosts.take(1), calls)
    }
}
