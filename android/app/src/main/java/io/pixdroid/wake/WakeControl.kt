package io.pixdroid.wake

/** Process-wide switch used to hand the microphone to a sample recording. */
object WakeControl {
    @Volatile
    var paused: Boolean = false
}
