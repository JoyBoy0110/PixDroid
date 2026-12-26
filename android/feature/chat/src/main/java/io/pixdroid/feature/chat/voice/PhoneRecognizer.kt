package io.pixdroid.feature.chat.voice

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

/**
 * The speech recognizer to use. Choosing PixDroid as the assistant can make its own empty
 * service the phone's default, so that one is never used.
 */
fun phoneRecognizer(context: Context): SpeechRecognizer {
    val default = runCatching { Settings.Secure.getString(context.contentResolver, "voice_recognition_service") }.getOrNull()
    val others = context.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
        .map { "${it.serviceInfo.packageName}/${it.serviceInfo.name}" }
    val pick = pickRecognizer(context.packageName, default, others)?.let { ComponentName.unflattenFromString(it) }
    return if (pick == null) SpeechRecognizer.createSpeechRecognizer(context)
    else SpeechRecognizer.createSpeechRecognizer(context, pick)
}

/** "package/class" of the service to ask for by name, or null when the phone's default will do. */
internal fun pickRecognizer(own: String, default: String?, installed: List<String>): String? {
    if (!default.isNullOrBlank() && default.substringBefore('/') != own) return null
    val others = installed.filter { it.substringBefore('/') != own }
    return others.firstOrNull { it.startsWith("com.google.") } ?: others.firstOrNull()
}
