package app.ezcall.receiver

import android.annotation.SuppressLint
import android.content.Context
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.FileNotFoundException
import java.security.MessageDigest

internal const val DEVICE_CONTACT_PREFIX = "device:"
internal const val DEVICE_CONTACT_LIMIT = 5_000

internal class DeviceContactsStore(context: Context) {
    private val file = AtomicFile(context.noBackupFilesDir.resolve("device-contacts.json"))

    private fun load(): List<ReceivedContact> = try {
        JSONArray(file.readFully().toString(Charsets.UTF_8)).read(DEVICE_CONTACT_LIMIT, JSONObject::contact)
    } catch (error: FileNotFoundException) {
        if (file.baseFile.exists()) throw error
        emptyList()
    }

    fun loadOrEmpty() = runCatching { load() }.getOrDefault(emptyList())

    fun importContacts(selected: List<ReceivedContact>): List<ReceivedContact> {
        val updated = (selected + load()).distinctBy { it.id }
        require(updated.size <= DEVICE_CONTACT_LIMIT)
        save(updated)
        return updated
    }

    fun remove(id: String): List<ReceivedContact> {
        val updated = load().filterNot { it.id == id }
        save(updated)
        return updated
    }

    private fun save(contacts: List<ReceivedContact>) {
        val bytes = JSONArray(contacts.map {
            JSONObject().put("id", it.id).put("name", it.name).put("numbers", JSONArray(it.numbers))
        }).toString().toByteArray()
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
    }
}

@SuppressLint("MissingPermission")
internal fun Context.devicePhoneContacts(): List<ReceivedContact> {
    val columns = arrayOf(Phone.LOOKUP_KEY, Phone.DISPLAY_NAME_PRIMARY, Phone.NUMBER)
    val entries = linkedMapOf<String, Pair<String, MutableSet<String>>>()
    checkNotNull(contentResolver.query(Phone.CONTENT_URI, columns, null, null, null)).use { cursor ->
        while (cursor.moveToNext()) {
            val key = cursor.getString(0)?.takeIf(String::isNotBlank) ?: continue
            val number = cursor.getString(2)?.trim()?.take(128)?.takeIf(String::isNotBlank) ?: continue
            if (key !in entries && entries.size == DEVICE_CONTACT_LIMIT) continue
            val entry = entries.getOrPut(key) { cursor.getString(1).orEmpty().take(256) to linkedSetOf() }
            if (entry.second.size < 32) entry.second.add(number)
        }
    }
    val digest = MessageDigest.getInstance("SHA-256")
    return entries.map { (key, entry) ->
        val id = DEVICE_CONTACT_PREFIX + digest.digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
        ReceivedContact(id, entry.first, entry.second.toList())
    }
}
