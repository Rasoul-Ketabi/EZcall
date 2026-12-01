package app.ezcall.android

import android.content.Context
import org.json.JSONObject
import java.util.UUID

internal data class ReceiverDevice(val id: String, val name: String?, val connected: Boolean, val paused: Boolean)

internal class PairedReceivers(context: Context) {
    private val preferences = context.getSharedPreferences("pair", Context.MODE_PRIVATE)
    private val keys = PairKey(context)

    data class Record(val id: String, val name: String?, val legacy: Boolean, val paused: Boolean, val encrypted: String)

    fun records(): List<Record> {
        val old = preferences.getString("secret", null)
        if (old != null) {
            val migrated = Record(UUID.randomUUID().toString(), null, legacy = true, paused = false, old)
            check(preferences.edit().putString(PREFIX + migrated.id, encode(migrated))
                .remove("secret").remove("next").remove("relayEnabled").commit())
        }
        return preferences.all.mapNotNull { (key, value) ->
            if (!key.startsWith(PREFIX)) return@mapNotNull null
            val stored = JSONObject(value as String)
            Record(key.removePrefix(PREFIX), stored.optString("name").takeIf(String::isNotBlank),
                stored.getBoolean("legacy"), stored.optBoolean("paused"), stored.getString("key"))
        }.sortedBy { it.id }
    }

    fun credentials(): List<Pair<Record, ByteArray>> =
        records().filterNot { it.paused }.mapNotNull { record ->
            runCatching { keys.decrypt(record.encrypted) }.getOrNull()?.let { record to it }
        }

    fun save(record: Record?, id: String, name: String?, legacy: Boolean, secret: ByteArray?) {
        val encrypted = if (secret == null) checkNotNull(record).encrypted else keys.encrypt(secret)
        update(Record(id, name ?: record?.name, legacy, paused = false, encrypted))
    }

    fun pause(id: String, paused: Boolean) {
        records().firstOrNull { it.id == id }?.let { update(it.copy(paused = paused)) }
    }

    fun forget(id: String) {
        check(preferences.edit().remove(PREFIX + id).commit())
    }

    private fun update(record: Record) {
        check(preferences.edit().putString(PREFIX + record.id, encode(record)).commit())
    }

    private fun encode(record: Record) = JSONObject().put("name", record.name).put("legacy", record.legacy)
        .put("paused", record.paused).put("key", record.encrypted).toString()

    companion object {
        const val LIMIT = 8
        private const val PREFIX = "receiver."
        fun exists(context: Context): Boolean {
            val preferences = context.getSharedPreferences("pair", Context.MODE_PRIVATE)
            return preferences.contains("secret") || preferences.all.keys.any { it.startsWith(PREFIX) }
        }
    }
}
