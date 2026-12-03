package app.ezcall.android

import org.json.JSONArray
import org.json.JSONObject

internal data class SimLine(val id: Int, val label: String, val calls: Boolean) {
    fun packet() = JSONObject().put("id", id).put("label", label).put("calls", calls)
}

internal data class SimRoutes(
    val lines: List<SimLine>, val callDefault: Int?, val smsDefault: Int?, val configured: Int?
) {
    fun available(calls: Boolean) = lines.filter { !calls || it.calls }
    fun default(calls: Boolean): Int? {
        val choices = available(calls)
        return configured?.takeIf { id -> !calls || choices.any { it.id == id } } ?:
            (if (calls) callDefault else smsDefault) ?: choices.singleOrNull()?.id
    }

    val needsSystemCallSim: Boolean get() = lines.size > 1 && available(true).isEmpty()

    fun packet() = JSONObject().put("lines", JSONArray(lines.map(SimLine::packet)))
        .put("call_default", callDefault).put("sms_default", smsDefault).put("configured", configured)

    companion object {
        fun parse(packet: JSONObject): SimRoutes {
            val rows = packet.optJSONArray("lines")
            val lines = (0 until minOf(rows?.length() ?: 0, 8)).mapNotNull { index ->
                val row = rows?.optJSONObject(index) ?: return@mapNotNull null
                val id = subscriptionID(row.opt("id")) ?: return@mapNotNull null
                val label = (row.opt("label") as? String)?.take(64)?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                SimLine(id, label, row.optBoolean("calls"))
            }.distinctBy(SimLine::id)
            return SimRoutes(lines, subscriptionID(packet.opt("call_default")), subscriptionID(packet.opt("sms_default")),
                subscriptionID(packet.opt("configured")))
        }

        fun subscriptionID(value: Any?) = (value as? Int)?.takeIf { it >= 0 && it < Int.MAX_VALUE }
    }
}
