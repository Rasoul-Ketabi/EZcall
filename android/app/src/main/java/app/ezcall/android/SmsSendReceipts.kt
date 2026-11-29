package app.ezcall.android

internal class SmsSendReceipts {
    data class Receipt(val error: String?)

    private val results = linkedMapOf<String, Receipt>()

    operator fun get(id: String) = results[id]

    fun record(id: String, error: String?) {
        results[id] = Receipt(error)
        if (results.size > 64) results.remove(results.keys.first())
    }
}
