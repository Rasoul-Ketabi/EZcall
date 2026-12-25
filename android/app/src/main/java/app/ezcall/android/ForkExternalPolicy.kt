package app.ezcall.android

import android.content.Context

/** Explicit opt-in for internet rendezvous and external VoIP wake; local BLE/Wi-Fi are independent. */
internal object ForkExternalPolicy {
    private const val KEY = "allow_internet_and_push"
    private fun prefs(context: Context) = context.getSharedPreferences("fork_external", Context.MODE_PRIVATE)
    fun allowed(context: Context) = prefs(context).getBoolean(KEY, false)
    fun set(context: Context, enabled: Boolean) { prefs(context).edit().putBoolean(KEY, enabled).apply() }
}
