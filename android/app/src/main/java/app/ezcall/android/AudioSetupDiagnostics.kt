package app.ezcall.android

import android.content.Context
import android.os.Build
import java.net.SocketTimeoutException

/** Snapshot only the allowlisted component fields. No raw diagnostics, pairing codes, keys or ports. */
internal object AudioSetupDiagnostics {
    private const val TTL = 24 * 60 * 60 * 1000L
    private fun prefs(context: Context) = context.getSharedPreferences("audio_setup_diagnostics", Context.MODE_PRIVATE)
    private fun scope() = "${AudioBridge.VERSION}|${Build.FINGERPRINT}"

    enum class Failure {
        PORT_NOT_FOUND, CONNECT_FAILED, IDENTITY_UNVERIFIED, TIMEOUT, PERMISSION_DENIED, COMPONENT_NOT_READY, OTHER
    }

    fun classify(error: Throwable) = when (error) {
        is LocalAdb.PortNotFound -> Failure.PORT_NOT_FOUND
        is LocalAdb.ConnectFailed -> Failure.CONNECT_FAILED
        is AdbIdentity.Unverified -> Failure.IDENTITY_UNVERIFIED
        is SocketTimeoutException -> Failure.TIMEOUT
        is SecurityException -> Failure.PERMISSION_DENIED
        is CallAudio.Setup.ComponentNotReady -> Failure.COMPONENT_NOT_READY
        else -> Failure.OTHER
    }

    fun wirelessAttempt(context: Context, error: Throwable?) {
        runCatching {
            prefs(context).edit().putString("failure", error?.let { classify(it).name })
                .putString("failure_scope", scope()).putLong("failure_time", System.currentTimeMillis()).apply()
        }
    }

    fun remember(context: Context, method: CallAudio.Setup.Method, diagnostics: String?) {
        val fields = AudioDiagnostics.component(diagnostics) ?: return
        if (fields["bridge"] != AudioBridge.VERSION || method != CallAudio.Setup.method(context)) return
        val encoded = fields.entries.joinToString(" ") { "${it.key}=${it.value}" }
        prefs(context).edit().putString("component", encoded).putString("scope", scope())
            .putString("method", method.name).putLong("time", System.currentTimeMillis()).apply()
    }

    fun fresh(age: Long, sameScope: Boolean) = sameScope && age in 0 until TTL

    fun collect(context: Context, diagnostics: String?): Map<String, Any> = buildMap {
        val method = CallAudio.Setup.method(context)
        val current = AudioDiagnostics.component(diagnostics)
        put("state", when {
            current != null -> "live"
            diagnostics != null -> "invalid"
            method == null -> "unconfigured"
            else -> "unreachable"
        })
        val saved = prefs(context)
        val now = System.currentTimeMillis()
        val age = now - saved.getLong("time", 0)
        if (current == null && method != null && saved.getString("method", null) == method.name &&
            fresh(age, saved.getString("scope", null) == scope())) {
            val line = saved.getString("component", null)
            AudioDiagnostics.component(AudioDiagnostics.COMPONENT_PREFIX + line)?.let {
                put("last_component", it)
                put("age_minutes", age / 60_000)
            }
        }
        val failure = Failure.entries.find { it.name == saved.getString("failure", null) }
        if (failure != null && fresh(now - saved.getLong("failure_time", 0),
                saved.getString("failure_scope", null) == scope())) put("last_wireless_error", failure.name.lowercase())
        if (method == CallAudio.Setup.Method.WIRELESS || "last_wireless_error" in this) {
            LocalAdb.wirelessEnabled(context)?.let { put("wireless_enabled", it) }
            put("wireless_paired", WirelessPairing.isPaired(context))
        }
    }
}
