package io.pixdroid.assistant

import android.content.Intent
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

/**
 * Required for Android to accept [PixInteractionService]; without it the assistant service never starts.
 * PixDroid recognises speech with the phone's recognizer (see phoneRecognizer), so this one only refuses.
 */
class PixRecognitionService : RecognitionService() {
    override fun onStartListening(intent: Intent?, listener: Callback) {
        runCatching { listener.error(SpeechRecognizer.ERROR_CLIENT) }
    }

    override fun onStopListening(listener: Callback) {}
    override fun onCancel(listener: Callback) {}
}
