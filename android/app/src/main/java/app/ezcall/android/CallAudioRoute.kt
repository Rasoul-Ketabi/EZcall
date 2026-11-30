package app.ezcall.android

/** A user choice or guided trial stays fixed. Automatic can try the other route once per call. */
internal data class CallAudioRoute(val callId: String, val normal: Boolean, val canSwitch: Boolean) {
    fun alternate(): CallAudioRoute? = if (canSwitch) copy(normal = !normal, canSwitch = false) else null

    companion object {
        fun initial(callId: String, normalOnly: Boolean, trial: RealCallAudioTest.Mode?) =
            CallAudioRoute(callId, normal = trial != RealCallAudioTest.Mode.REDIRECT, canSwitch = trial == null && !normalOnly)
    }
}
