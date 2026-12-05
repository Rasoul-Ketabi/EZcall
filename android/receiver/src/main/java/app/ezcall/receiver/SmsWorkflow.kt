package app.ezcall.receiver

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

internal data class SmsLocal(
    val read: Map<String, Boolean> = emptyMap(),
    val pending: Set<String> = emptySet(),
    val deleted: Set<String> = emptySet(),
    val starred: Set<String> = emptySet(),
    val muted: Set<String> = emptySet(),
    val blocked: Set<String> = emptySet(),
    val folders: Map<String, String> = emptyMap(),
    val mirrorRead: Boolean = false,
    val pinned: Set<String> = emptySet(),
    val archived: Set<String> = emptySet(),
) {
    fun unread(sms: ReceivedSms) = sms.direction == "in" && !(read[sms.id] ?: sms.read ?: true)

    fun deleting(ids: Set<String>) = copy(read = read - ids, pending = pending - ids,
        deleted = deleted + ids, starred = starred - ids)

    fun encode() = JSONObject().put("read", JSONObject(read)).put("pending", JSONArray(pending))
        .put("deleted", JSONArray(deleted)).put("starred", JSONArray(starred))
        .put("muted", JSONArray(muted)).put("blocked", JSONArray(blocked))
        .put("folders", JSONObject(folders)).put("mirrorRead", mirrorRead)
        .put("pinned", JSONArray(pinned)).put("archived", JSONArray(archived))

    companion object {
        fun decode(json: JSONObject?): SmsLocal {
            if (json == null) return SmsLocal()
            fun set(key: String) = json.optJSONArray(key)?.let { values ->
                (0 until values.length()).mapNotNull { values.opt(it) as? String }.toSet()
            }.orEmpty()
            fun <T> map(key: String, cast: (Any?) -> T?): Map<String, T> {
                val objectValue = json.optJSONObject(key) ?: return emptyMap()
                return objectValue.keys().asSequence().mapNotNull { id -> cast(objectValue.opt(id))?.let { id to it } }.toMap()
            }
            return SmsLocal(map("read") { it as? Boolean }, set("pending"), set("deleted"), set("starred"),
                set("muted"), set("blocked"), map("folders") { it as? String }, json.optBoolean("mirrorRead"),
                set("pinned"), set("archived"))
        }
    }
}

internal fun matchingSms(messages: List<ReceivedSms>, name: String, query: String): ReceivedSms? =
    messages.firstOrNull { it.body.contains(query, ignoreCase = true) }
        ?: messages.firstOrNull { name.contains(query, ignoreCase = true) || it.address.matchesReceiverNumber(query) }

internal fun ReceiverData.newSyncedSmsAlerts(previous: ReceiverData, rows: Collection<ReceivedSms>, now: Long): List<ReceivedSms> {
    if (!previous.smsImportComplete || rows.isEmpty()) return emptyList()
    val known = previous.messages.mapTo(mutableSetOf()) { it.id }
    val fresh = rows.filter { it.direction == "in" && it.date in (now - 180_000)..(now + 60_000) && it.id !in known }
        .mapTo(mutableSetOf()) { it.id }
    return messages.filter { it.id in fresh && it.read != true && smsLocal.unread(it) }
}

internal data class ScheduledMessage(val id: String, val at: Long, val address: String, val state: String)

internal fun smsCode(text: String): String? {
    if (!Regex("code|passcode|otp|verification|کد|رمز|رمزعبور|تحقق", RegexOption.IGNORE_CASE).containsMatchIn(text)) return null
    return Regex("(?<![\\p{L}\\p{Nd}])([\\p{Nd}]{4,8})(?![\\p{L}\\p{Nd}])").findAll(text)
        .map { normalizedNumber(it.groupValues[1]) }.distinct().toList().singleOrNull()
}

internal fun Context.copySms(text: String, sensitive: Boolean = false) {
    val clip = ClipData.newPlainText(getString(R.string.r_messages), text)
    if (sensitive) clip.description.extras = android.os.PersistableBundle().apply {
        putBoolean("android.content.extra.IS_SENSITIVE", true)
    }
    getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
}


internal class SmsNotificationAction : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: android.content.Intent) {
        val id = intent.getStringExtra("id") ?: return
        val service = ReceiverService.current
        val state = ReceiverState
        if (!app.ezcall.android.PairKey(context).exists()) return
        val data = if (service != null) state.data else ReceiverVault(context).load()
        val sms = data.messages.firstOrNull { it.id == id && it.direction == "in" } ?: return
        if (conversationKey(sms.address, data.country) in data.smsLocal.blocked) return
        when (intent.action) {
            READ -> {
                if (service != null) service.markSms(setOf(id), read = true)
                else if (context.changeSmsLocal { it.copy(read = it.read + (id to true),
                        pending = if (it.mirrorRead) it.pending + id else it.pending) }) {
                    context.getSystemService(android.app.NotificationManager::class.java).cancel("sms:$id", 22)
                }
            }
            REPLY -> {
                val text = androidx.core.app.RemoteInput.getResultsFromIntent(intent)?.getCharSequence(TEXT)?.toString() ?: return
                if (service?.sendSms(sms.address, text) == true) service.markSms(setOf(id), read = true)
                else android.widget.Toast.makeText(context, R.string.sms_reply_unavailable, android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    companion object {
        const val READ = "app.ezcall.receiver.SMS_READ"
        const val REPLY = "app.ezcall.receiver.SMS_REPLY"
        const val TEXT = "smsReply"
    }
}

internal fun Context.changeSmsLocal(transform: (SmsLocal) -> SmsLocal): Boolean {
    ReceiverService.current?.let { return it.editSmsLocal(transform) }
    if (!app.ezcall.android.PairKey(this).exists()) return false
    val vault = ReceiverVault(this)
    val data = vault.load()
    val updated = transform(data.smsLocal)
    val deleted = updated.deleted - data.smsLocal.deleted
    val changed = data.copy(smsLocal = updated, messages = data.messages.filterNot { it.id in deleted })
    if (!runCatching { vault.save(changed) }.isSuccess) return false
    ReceiverState.data = changed
    ReceiverState.changed()
    return true
}

internal fun Context.markSmsLocal(ids: Set<String>, read: Boolean, manual: Boolean = true) {
    if (manual && !ReceiverState.data.smsLocal.mirrorRead) {
        android.widget.Toast.makeText(this, R.string.sms_read_local, android.widget.Toast.LENGTH_LONG).show()
    }
    ReceiverService.current?.let { it.markSms(ids, read, manual); return }
    val data = ReceiverState.data
    val changes = data.messages.filter { it.id in ids && it.direction == "in" &&
        (manual || data.smsLocal.unread(it) == read) }.associate { it.id to read }
    if (changes.isEmpty()) return
    changeSmsLocal { it.copy(read = it.read + changes, pending = if (it.mirrorRead) it.pending + changes.keys else it.pending) }
}
