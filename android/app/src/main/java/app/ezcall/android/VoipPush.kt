package app.ezcall.android

import android.os.Build
import android.os.SystemClock
import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

internal object VoipPush {
    private val endpoint = URL("https://ezcall-push.chbkn.dev/v1/ring")
    private val requests = Executors.newFixedThreadPool(2)

    // Takes ownership of the keys and clears each one once its request is done.
    fun ring(id: String, secrets: List<ByteArray>) {
        val started = SystemClock.elapsedRealtime()
        secrets.forEach { secret ->
            runCatching {
                requests.execute {
                    try {
                        if (SystemClock.elapsedRealtime() - started > 10_000) return@execute
                        // Keep the receiver's freshness window even when the user has set the wall clock manually.
                        val at = if (Build.VERSION.SDK_INT >= 33) {
                            runCatching { SystemClock.currentNetworkTimeClock().millis() }.getOrNull()
                        } else null
                        runCatching { ring(id, at ?: System.currentTimeMillis(), secret) }.onFailure {
                            Log.w("EzcallPush", "Unable to request a call wake-up: ${it.javaClass.simpleName}")
                        }
                    } finally {
                        secret.fill(0)
                    }
                }
            }.onFailure { secret.fill(0) }
        }
    }

    private fun ring(id: String, at: Long, secret: ByteArray) {
        val route = mac(secret, "ezcall-voip-route-v1")
        val proof = mac(secret, "ezcall-voip-call-v1\n$id\n$at")
        val body = JSONObject().put("call", id).put("at", at).put("proof", proof).toString().toByteArray()
        val connection = endpoint.openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 3_000
            connection.readTimeout = 9_000
            connection.setRequestProperty("Authorization", "Bearer $route")
            connection.setRequestProperty("Content-Type", "application/json")
            connection.doOutput = true
            connection.setFixedLengthStreamingMode(body.size)
            connection.outputStream.use { it.write(body) }
            Log.i("EzcallPush", "Call wake-up HTTP ${connection.responseCode}")
        } finally {
            connection.disconnect()
        }
    }

    private fun mac(secret: ByteArray, message: String): String = Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(secret, "HmacSHA256"))
        doFinal(message.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }
}
