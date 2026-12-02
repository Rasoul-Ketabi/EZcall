package app.ezcall.receiver

internal data class RemoteCallControl(val owner: String, val hold: Boolean, val take: Boolean,
                                      val incoming: Boolean) {
    val owned get() = owner == "receiver"
}

internal fun ReceivedCall.acceptsAudio() = state in setOf("active", "dialing") &&
    controlOffered != false && control?.owned != false

internal fun Iterable<ReceivedCall>.foregroundCall(): ReceivedCall? = minByOrNull {
    when {
        it.state == "ringing" -> 0
        it.control?.owned == true && it.state == "active" -> 1
        it.control?.owned == true && it.state == "dialing" -> 2
        it.control?.owned == true && it.state == "held" -> 3
        it.control?.take == true -> 4
        else -> 5
    }
}?.takeIf { it.state == "ringing" || it.control?.owned == true || it.control?.take == true }
