package io.pixdroid.feature.chat.voice

/** SpeechRecognizer.ERROR_SERVER_DISCONNECTED: the phone's speech service dropped, and a new session works. */
fun shouldRetryListening(code: Int, retried: Boolean): Boolean = !retried && code == 11
