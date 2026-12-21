package app.ezcall.android

import java.net.Inet4Address
import java.net.InetAddress
import org.junit.Assert.*
import org.junit.Test

class VpnShareTest {
    private fun ip(text: String) = InetAddress.getByName(text) as Inet4Address

    @Test fun onlyHttpsConnectAndNoPayloadConsumption() {
        val input = "CONNECT www.example.com:443 HTTP/1.1\r\nHost: www.example.com:443\r\n\r\nTLS".byteInputStream()
        assertEquals("www.example.com", connectHost(input))
        assertEquals("TLS", input.reader().readText())
        for (invalid in listOf("GET / HTTP/1.1", "CONNECT a.local:443 HTTP/1.1",
            "CONNECT a.b:80 HTTP/1.1", "CONNECT user@a.b:443 HTTP/1.1",
            "CONNECT a.b:443 HTTP/1.1\r\nX: " + "x".repeat(8192))) {
            assertNull(connectHost("$invalid\r\n\r\n".byteInputStream()))
        }
        assertNull(connectHost("CONNECT example.com:443 HTTP/1.1\r\n".byteInputStream()))
    }

    @Test fun refuseInternalAndSpecialDestinations() {
        for (address in listOf("127.0.0.1", "0.0.0.0", "10.0.0.1", "192.168.10.1",
            "169.254.169.254", "100.64.0.1", "172.20.4.3", "224.0.0.1", "255.255.255.255", "::1")) {
            assertFalse(publicDestination(InetAddress.getByName(address)))
        }
        assertTrue(publicDestination(ip("1.1.1.1")))
    }

    @Test fun onlyAnotherDeviceOnTheSameSubnet() {
        val local = ip("192.168.44.1")
        assertTrue(sameSubnet(local, ip("192.168.44.126"), 25))
        assertFalse(sameSubnet(local, ip("192.168.44.127"), 25))
        assertFalse(sameSubnet(local, ip("192.168.44.0"), 25))
        assertFalse(sameSubnet(ip("203.0.113.1"), ip("203.0.113.2"), 24))
        assertTrue(sameSubnet(local, ip("192.168.44.2"), 30))
        assertFalse(sameSubnet(local, ip("192.168.44.3"), 30))
        assertFalse(sameSubnet(local, ip("192.168.44.128"), 25))
        assertFalse(sameSubnet(local, local, 24))
        assertFalse(sameSubnet(local, ip("192.168.1.7"), 24))
    }
}
