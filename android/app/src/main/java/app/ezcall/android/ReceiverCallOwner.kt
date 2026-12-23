package app.ezcall.android

internal class ReceiverCredential(val id: String, val key: ByteArray, val legacy: Boolean)
internal fun needsBluetoothForLink(enrolling: Boolean, credentials: List<ReceiverCredential>) =
    enrolling || credentials.none { !it.legacy }

internal class ReceiverLink(val id: String, val supportsPingReply: Boolean = false, val supportsSmsTombstones: Boolean = false,
                            val supportsSmsLan: Boolean = false, val supportsCalibration: Boolean = false,
                            val supportsEndReceipt: Boolean = false, val diagnosticRole: String? = null,
                            val persistentCall: Boolean = false, val supportsLanHotspot: Boolean = false) {
    var supportsAudioRetry = false
    var supportsPezhvak = false
    // Repeated requests on this exact authenticated link must not restart audio again.
    private var resumed: String? = null
    private var resumedAt = 0L
    private var retainedAudio = false
    fun acknowledgedResume(id: String, audio: Boolean, now: Long) {
        resumed = id
        retainedAudio = audio
        resumedAt = now
    }

    fun resumeReply(id: String, now: Long): Boolean? =
        retainedAudio.takeIf { resumed == id && now - resumedAt in 0L..12_000L }
    var cocRetryAfter = 0L

    fun audioStateType(retrying: Boolean): String? =
        if (!retrying) "audio_stop" else "audio_retry".takeIf { supportsAudioRetry }
}

internal fun connectionTestTarget(links: List<ReceiverLink>, receiverId: String) =
    links.firstOrNull { it.id == receiverId && it.supportsPingReply }

internal fun selectReceiverCredential(request: ByteArray, saved: List<ReceiverCredential>,
                                      enrollment: ReceiverCredential?, legacyReserved: Boolean): ReceiverCredential? {
    val credential = when (request.size) {
        66 -> saved.firstOrNull { it.legacy } ?: enrollment?.takeUnless { legacyReserved }
            ?.let { ReceiverCredential(it.id, it.key, legacy = true) }
        82, 98 -> (saved + listOfNotNull(enrollment)).singleOrNull { Wire.matchesReceiverHello(it.key, request) }
        else -> null
    }
    return credential?.let { ReceiverCredential(it.id, it.key.copyOf(), it.legacy) }
}

/** Mutated on the relay handler. The receiver ID survives transport reconnects and key rotation. */
internal class ReceiverCallOwner {
    data class Claim(val call: String, val receiver: String)
    var claim: Claim? = null
        private set

    fun owns(call: String, receiver: String) = claim == Claim(call, receiver)

    fun acquire(call: String, receiver: String): Boolean {
        if (claim == null) claim = Claim(call, receiver)
        return owns(call, receiver)
    }

    fun release(call: String) {
        if (claim?.call == call) claim = null
    }
}
