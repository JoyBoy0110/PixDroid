package io.pixdroid.feature.chat.voice

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn

sealed interface SttResult {
    data class Partial(val text: String) : SttResult
    data class Final(val text: String) : SttResult
    data class Error(val code: Int) : SttResult
    data class RmsChanged(val rms: Float) : SttResult
}

/**
 * The system recognizer plays a short "listening" beep every time it opens the microphone. To keep the
 * assistant seamless we silence the notification and system streams for the moment it starts (and the
 * music stream too when nothing is playing, since some recognizers use it), then restore them.
 */
class EarconMuter(private val context: Context) {
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val muted = mutableListOf<Int>()
    private val handler = Handler(Looper.getMainLooper())
    private val restore = Runnable { unmute() }
    private val prefs get() = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun muteBriefly(ms: Long = 900) {
        val am = audio ?: return
        handler.removeCallbacks(restore)
        val streams = buildList {
            add(AudioManager.STREAM_NOTIFICATION)
            add(AudioManager.STREAM_SYSTEM)
            if (!am.isMusicActive) add(AudioManager.STREAM_MUSIC)
        }
        for (st in streams) {
            if (st in muted) continue
            // Already silent streams must stay as they are, so do not unmute them later.
            if (am.getStreamVolume(st) == 0) continue
            try { am.adjustStreamVolume(st, AudioManager.ADJUST_MUTE, 0); muted += st } catch (_: SecurityException) {}
        }
        // Remember what we muted so a crash cannot leave the phone silent (see recover).
        runCatching { prefs.edit().putString(KEY, muted.joinToString(",")).commit() }
        handler.postDelayed(restore, ms)
    }

    fun unmute() {
        handler.removeCallbacks(restore)
        val am = audio ?: return
        for (st in muted) try { am.adjustStreamVolume(st, AudioManager.ADJUST_UNMUTE, 0) } catch (_: SecurityException) {}
        muted.clear()
        runCatching { prefs.edit().remove(KEY).apply() }
    }

    companion object {
        private const val PREFS = "pix_earcon"
        private const val KEY = "muted"

        /** Call at app start: if the app died while a stream was muted, unmute it now. */
        fun recover(context: Context) {
            val left = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null).orEmpty()
            if (left.isEmpty()) return
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            left.split(',').mapNotNull { it.toIntOrNull() }.forEach { st ->
                try { am?.adjustStreamVolume(st, AudioManager.ADJUST_UNMUTE, 0) } catch (_: SecurityException) {}
            }
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).apply()
        }
    }
}

class SpeechRecognizerWrapper(private val context: Context) {

    fun startListening(): Flow<SttResult> = callbackFlow {
        val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
        val earcon = EarconMuter(context)

        val listener = object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { earcon.muteBriefly(250) }
            override fun onBeginningOfSpeech() {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { earcon.muteBriefly(700) }
            override fun onEvent(eventType: Int, params: Bundle?) {}

            override fun onRmsChanged(rmsdB: Float) {
                trySend(SttResult.RmsChanged(rmsdB))
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val texts = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val text = texts?.firstOrNull() ?: return
                trySend(SttResult.Partial(text))
            }

            override fun onResults(results: Bundle?) {
                val texts = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val text = texts?.firstOrNull().orEmpty()
                trySend(SttResult.Final(text))
                channel.close()
            }

            override fun onError(error: Int) {
                trySend(SttResult.Error(error))
                channel.close()
            }
        }

        recognizer.setRecognitionListener(listener)

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        earcon.muteBriefly()
        recognizer.startListening(intent)

        awaitClose {
            earcon.unmute()
            recognizer.cancel()
            recognizer.destroy()
        }
    }.flowOn(Dispatchers.Main)
}
