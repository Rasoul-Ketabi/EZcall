package app.ezcall.android

import android.net.LinkProperties
import android.net.Network
import android.net.RouteInfo
import android.os.Build
import com.sun.jna.Library
import com.sun.jna.Native
import org.json.JSONObject
import java.net.Inet4Address
import java.net.Inet6Address

internal fun RouteInfo.usableDefault() = isDefaultRoute &&
    (Build.VERSION.SDK_INT < 33 || type == RouteInfo.RTN_UNICAST)

internal interface VpnGatewayLib : Library {
    fun OpenGateway(handle: Long, local: String, peer: String, dns: String, blocked: String,
                    ipv6: Int, result: ByteArray, length: Int): Int
    fun GatewayAlive(id: Int): Int
    fun GatewayConnected(id: Int): Int
    fun CloseGateway(id: Int)
}

internal class VpnGateway private constructor(private val id: Int, val local: Inet4Address,
                                               val offer: JSONObject, private val routes: VpnRoutes) {
    fun active(properties: LinkProperties?) = properties != null &&
        routes == VpnRoutes.read(properties) && lib.GatewayAlive(id) == 1

    fun close() { lib.CloseGateway(id) }
    fun connected() = lib.GatewayConnected(id) == 1

    companion object {
        private val lib by lazy { Native.load("ezvpn", VpnGatewayLib::class.java) }

        fun open(network: Network, properties: LinkProperties, host: Inet4Address, peer: Inet4Address): VpnGateway {
            val routes = VpnRoutes.read(properties)
            val bytes = ByteArray(4096)
            val id = lib.OpenGateway(network.networkHandle, checkNotNull(host.hostAddress), checkNotNull(peer.hostAddress),
                routes.dns, routes.blocked, if (routes.ipv6) 1 else 0, bytes, bytes.size)
            check(id != 0)
            try {
                val json = JSONObject(bytes.decodeToString(0, bytes.indexOf(0))).put("host", host.hostAddress)
                    .put("ipv6", routes.ipv6)
                return VpnGateway(id, host, json, routes)
            } catch (e: Exception) {
                lib.CloseGateway(id)
                throw e
            } finally { bytes.fill(0) }
        }
    }
}

private data class VpnRoutes(val dns: String, val blocked: String, val ipv6: Boolean) {
    companion object {
        fun read(props: LinkProperties): VpnRoutes {
            val v6 = props.routes.any { it.usableDefault() && it.destination.address is Inet6Address }
            val blocked = if (Build.VERSION.SDK_INT >= 33) props.routes.filter { it.type != RouteInfo.RTN_UNICAST }
                .map { it.destination.toString() }.sorted().joinToString(" ") else ""
            val dns = props.dnsServers.firstOrNull { it is Inet4Address || v6 }?.hostAddress ?: "1.1.1.1"
            return VpnRoutes(dns, blocked, v6)
        }
    }
}
