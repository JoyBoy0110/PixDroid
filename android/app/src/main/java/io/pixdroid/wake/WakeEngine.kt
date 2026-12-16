package io.pixdroid.wake

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.zip.ZipInputStream

/** A source of "wake name heard" events. Implementations own their microphone. */
interface WakeEngine {
    fun start(names: List<String>, onWake: (String) -> Unit)
    fun stop()
}

/** Normalises text for matching: lowercase, letters/digits only. */
internal fun normalize(text: String): String =
    text.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() || it.isWhitespace() }.trim()

internal fun matchName(text: String, names: List<String>): String? {
    val t = normalize(text)
    if (t.isEmpty()) return null
    return names.firstOrNull { n ->
        val nn = normalize(n)
        nn.isNotEmpty() && (t == nn || t.split(' ').contains(nn) || t.contains(nn))
    }
}

/**
 * Fully offline engine: Vosk with a tiny grammar made of the wake names, so it only ever
 * has to decide "is this one of my names or something else". Needs a downloaded model.
 */
class VoskWakeEngine(private val modelDir: File) : WakeEngine {
    @Volatile private var running = false
    private var thread: Thread? = null

    @SuppressLint("MissingPermission")
    override fun start(names: List<String>, onWake: (String) -> Unit) {
        running = true
        thread = Thread {
          try {
            val sampleRate = 16000
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            val record = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, sampleRate,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf * 4
            )
            val model = Model(modelDir.absolutePath)
            val grammar = JSONArray(names.map { normalize(it) } + "[unk]").toString()
            val rec = Recognizer(model, sampleRate.toFloat(), grammar)
            val buf = ShortArray(2048)
            try {
                record.startRecording()
                while (running) {
                    val n = record.read(buf, 0, buf.size)
                    if (n <= 0) continue
                    val final = rec.acceptWaveForm(buf, n)
                    val text = if (final) {
                        JSONObject(rec.result).optString("text")
                    } else {
                        JSONObject(rec.partialResult).optString("partial")
                    }
                    matchName(text, names)?.let { hit ->
                        running = false
                        onWake(hit)
                    }
                }
            } finally {
                runCatching { record.stop() }
                record.release()
                rec.close()
                model.close()
            }
          } catch (t: Throwable) {
              // A bad model or a busy microphone must never crash the app.
              io.pixdroid.AppLog.add("wake", "offline engine failed: ${t.javaClass.simpleName}: ${t.message}")
              running = false
          }
        }.also { it.name = "pix-wake-vosk"; it.start() }
    }

    override fun stop() {
        running = false
        thread?.join(1500)
        thread = null
    }
}

/**
 * Android SpeechRecognizer engine. Uses the on-device recogniser when available
 * (offline once the language pack is installed) and otherwise Google's service.
 */
class SpeechWakeEngine(private val context: Context) : WakeEngine {
    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    @Volatile private var running = false
    private var names: List<String> = emptyList()
    private var callback: ((String) -> Unit)? = null

    override fun start(names: List<String>, onWake: (String) -> Unit) {
        this.names = names
        this.callback = onWake
        running = true
        main.post { begin() }
    }

    private fun createRecognizer(): SpeechRecognizer =
        if (Build.VERSION.SDK_INT >= 33 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        } else {
            SpeechRecognizer.createSpeechRecognizer(context)
        }

    private fun begin() {
        if (!running) return
        try { beginUnsafe() } catch (t: Throwable) {
            io.pixdroid.AppLog.add("wake", "phone recognizer failed: ${t.javaClass.simpleName}: ${t.message}")
            restart(3000)
        }
    }

    private fun beginUnsafe() {
        recognizer?.destroy()
        val r = createRecognizer()
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onPartialResults(partialResults: Bundle?) = check(partialResults)
            override fun onResults(results: Bundle?) { check(results); restart() }
            override fun onError(error: Int) = restart(if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 1500 else 300)
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val hebrew = names.any { n -> n.any { it in '֐'..'׿' } }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE,
                if (hebrew) "he-IL" else Locale.getDefault().toLanguageTag()
            )
        }
        r.startListening(intent)
    }

    private fun check(b: Bundle?) {
        val texts = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return
        for (t in texts) {
            val hit = matchName(t, names) ?: continue
            running = false
            callback?.invoke(hit)
            return
        }
    }

    private fun restart(delayMs: Long = 150) {
        if (running) main.postDelayed({ begin() }, delayMs)
    }

    override fun stop() {
        running = false
        main.post {
            recognizer?.destroy()
            recognizer = null
        }
    }
}

/** An offline recognition language the user can download. */
data class OfflineLanguage(val code: String, val label: String, val file: String, val sizeMb: Int) {
    val url: String get() = "https://alphacephei.com/vosk/models/$file"
}

/**
 * Downloads and unpacks small Vosk models on demand. Hebrew is not available from Vosk,
 * so Hebrew wake names use the phone's own speech recognizer instead.
 */
object VoskModelManager {
    val LANGUAGES = listOf(
        OfflineLanguage("en", "English (US)", "vosk-model-small-en-us-0.15.zip", 40),
        OfflineLanguage("fr", "French", "vosk-model-small-fr-0.22.zip", 41),
        OfflineLanguage("de", "German", "vosk-model-small-de-0.15.zip", 45),
        OfflineLanguage("es", "Spanish", "vosk-model-small-es-0.42.zip", 39),
        OfflineLanguage("ru", "Russian", "vosk-model-small-ru-0.22.zip", 45),
        OfflineLanguage("it", "Italian", "vosk-model-small-it-0.22.zip", 48),
        OfflineLanguage("pt", "Portuguese", "vosk-model-small-pt-0.3.zip", 31),
        OfflineLanguage("ja", "Japanese", "vosk-model-small-ja-0.22.zip", 48),
        OfflineLanguage("tr", "Turkish", "vosk-model-small-tr-0.3.zip", 35),
        OfflineLanguage("hi", "Hindi", "vosk-model-small-hi-0.22.zip", 42),
        OfflineLanguage("cn", "Chinese", "vosk-model-small-cn-0.22.zip", 42),
        OfflineLanguage("nl", "Dutch", "vosk-model-small-nl-0.22.zip", 39),
        OfflineLanguage("pl", "Polish", "vosk-model-small-pl-0.22.zip", 50),
        OfflineLanguage("fa", "Persian", "vosk-model-small-fa-0.42.zip", 53),
    )

    fun modelDir(context: Context, code: String = "en"): File = File(context.filesDir, "vosk/model-$code")

    fun isInstalled(context: Context, code: String = "en"): Boolean = File(modelDir(context, code), "am").exists()

    fun delete(context: Context, code: String) {
        modelDir(context, code).deleteRecursively()
    }

    /** Blocking download; call from a background thread. Returns true on success. */
    fun download(context: Context, code: String = "en", onProgress: (Int) -> Unit = {}): Boolean {
        val lang = LANGUAGES.firstOrNull { it.code == code } ?: return false
        return try {
            val target = modelDir(context, code)
            target.deleteRecursively()
            target.mkdirs()
            val conn = URL(lang.url).openConnection() as HttpURLConnection
            conn.connectTimeout = 15000
            conn.readTimeout = 30000
            val total = conn.contentLength.toLong().coerceAtLeast(1)
            var read = 0L
            ZipInputStream(conn.inputStream.buffered()).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    // Strip the single top-level folder inside the archive.
                    val rel = entry.name.substringAfter('/', "")
                    if (rel.isNotEmpty()) {
                        val out = File(target, rel)
                        if (!out.canonicalPath.startsWith(target.canonicalPath)) throw SecurityException("zip path")
                        if (entry.isDirectory) {
                            out.mkdirs()
                        } else {
                            out.parentFile?.mkdirs()
                            out.outputStream().use { o ->
                                val b = ByteArray(16384)
                                while (true) {
                                    val n = zip.read(b)
                                    if (n < 0) break
                                    o.write(b, 0, n)
                                    read += n
                                    onProgress((read * 100 / total).coerceIn(0, 99).toInt())
                                }
                            }
                        }
                    }
                    entry = zip.nextEntry
                }
            }
            onProgress(100)
            isInstalled(context, code)
        } catch (e: Exception) {
            modelDir(context, code).deleteRecursively()
            false
        }
    }
}
