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
    /** True once the engine has stopped on its own and will hear nothing more. */
    val failed: Boolean get() = false
    fun start(names: List<String>, onWake: (String) -> Unit)
    fun stop()
}

/** Normalises text for matching: lowercase, letters/digits only. */
internal fun normalize(text: String): String =
    text.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() || it.isWhitespace() }.trim()

/** Spelling-independent form of a word, so "picks" and "pix" compare as the same sound. */
internal fun phonetic(word: String): String {
    var w = normalize(word).replace(" ", "")
    if (w.any { it in '\u0590'..'\u05FF' }) return w // Hebrew is compared as written
    w = w.replace("ph", "f").replace("ck", "k").replace("c", "k").replace("q", "k")
        .replace("ks", "x").replace("kz", "x").replace("ee", "i").replace("ea", "i")
    return w.replace(Regex("(.)\\1+"), "$1")
}

internal fun editDistance(a: String, b: String): Int {
    if (a == b) return 0
    var prev = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        val cur = IntArray(b.length + 1)
        cur[0] = i
        for (j in 1..b.length) {
            cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
        }
        prev = cur
    }
    return prev[b.length]
}

private fun tolerance(len: Int) = if (len <= 7) 1 else 2

/** Does a run of words in [heard] sound like all the words of [name]? */
private fun fuzzyContains(heard: List<String>, name: List<String>): Boolean {
    if (name.isEmpty() || heard.size < name.size) return false
    val target = name.map(::phonetic)
    for (start in 0..heard.size - name.size) {
        val ok = target.indices.all { k ->
            val h = phonetic(heard[start + k]); val n = target[k]
            h.isNotEmpty() && editDistance(h, n) <= tolerance(n.length)
        }
        if (ok) return true
    }
    return false
}

internal fun matchName(text: String, names: List<String>): String? {
    val t = normalize(text)
    if (t.isEmpty()) return null
    val words = t.split(' ').filter { it.isNotEmpty() }
    return names.firstOrNull { n ->
        val nn = normalize(n)
        nn.isNotEmpty() && (t == nn || t.split(' ').contains(nn) || t.contains(nn) || fuzzyContains(words, nn.split(' ')))
    }
}

internal data class HeardWord(val word: String, val conf: Double)

/** Words and confidences from a Vosk final result (needs setWords(true)). */
internal fun parseVoskWords(json: String): List<HeardWord> {
    val arr = JSONObject(json).optJSONArray("result") ?: return emptyList()
    return (0 until arr.length()).map {
        val o = arr.getJSONObject(it)
        HeardWord(o.optString("word"), o.optDouble("conf", 0.0))
    }
}

/**
 * Grammar for the offline wake engine: the names, look-alike decoys and [unk]. With only the
 * real name in the grammar the recogniser maps almost any noise onto it; decoys give that noise
 * somewhere harmless to land. Words missing from the model's vocabulary are ignored by Vosk.
 */
internal fun voskGrammar(names: List<String>): List<String> {
    val real = names.map { normalize(it) }
    val decoys = listOf(
        "hey", "hey pick", "hey picks", "hey pics", "hey pit", "hey big", "hey peaks",
        "hey pie", "hey pig", "hey bix", "hey kicks", "hey tricks", "okay", "hi", "hello"
    )
    return (real + decoys.filter { it !in real }).distinct() + "[unk]"
}

/**
 * Is this finished Vosk phrase really the wake name? The name's words must appear in order,
 * each with high confidence, and the microphone must have heard real sound (not hiss). Words that sound
 * the same count: the small model writes "pix" as "peaks" or "pics".
 */
internal fun voskAccept(
    words: List<HeardWord>,
    names: List<String>,
    peakLevel: Int,
    minConf: Double = 0.8,
    minLevel: Int = 1500,
): String? {
    if (peakLevel < minLevel) return null
    val spoken = words.filter { it.word != "[unk]" }
    return names.firstOrNull { n ->
        val target = normalize(n).split(' ').filter { it.isNotEmpty() }
        target.isNotEmpty() && spoken.size == target.size &&
            target.indices.all { phonetic(spoken[it].word) == phonetic(target[it]) && spoken[it].conf >= minConf }
    }
}

/**
 * Fully offline engine: Vosk with a tiny grammar made of the wake names, so it only ever
 * has to decide "is this one of my names or something else". Needs a downloaded model.
 */
class VoskWakeEngine(private val modelDir: File) : WakeEngine {
    @Volatile private var running = false
    private var thread: Thread? = null
    @Volatile override var failed = false
        private set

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
            val model = model(modelDir)
            val grammar = JSONArray(voskGrammar(names)).toString()
            val rec = Recognizer(model, sampleRate.toFloat(), grammar)
            rec.setWords(true) // per-word confidence, used to reject noise
            val buf = ShortArray(2048)
            var peak = 0
            try {
                record.startRecording()
                while (running) {
                    val n = record.read(buf, 0, buf.size)
                    check(n >= 0) { "microphone read failed ($n)" } // looping on an error spins the CPU
                    if (n == 0) continue
                    for (i in 0 until n) peak = maxOf(peak, kotlin.math.abs(buf[i].toInt()))
                    // Only a finished phrase counts. Partial results flip to the wake name on
                    // any noise, which is what woke the overlay when nobody spoke.
                    if (!rec.acceptWaveForm(buf, n)) continue
                    val level = peak
                    peak = 0
                    val words = parseVoskWords(rec.result)
                    val hit = voskAccept(words, names, level)
                    if (hit != null) {
                        running = false
                        onWake(hit)
                    } else if (words.any { it.word != "[unk]" }) {
                        io.pixdroid.AppLog.add(
                            "wake",
                            "ignored: ${words.joinToString(" ") { "${it.word}:${"%.2f".format(it.conf)}" }} level=$level"
                        )
                    }
                }
            } finally {
                runCatching { record.stop() }
                record.release()
                rec.close()
            }
          } catch (t: Throwable) {
              // A bad model or a busy microphone must never crash the app.
              io.pixdroid.AppLog.add("wake", "offline engine failed: ${t.javaClass.simpleName}: ${t.message}")
              running = false
              failed = true
          }
        }.also { it.name = "pix-wake-vosk"; it.start() }
    }

    override fun stop() {
        running = false
        thread?.join(1500)
        thread = null
    }

    /** The model takes a second or so to load, so it is kept between listening sessions. */
    companion object {
        private var cached: Pair<String, Model>? = null

        @Synchronized private fun model(dir: File): Model =
            cached?.takeIf { it.first == dir.absolutePath }?.second ?: run {
                cached?.second?.close()
                Model(dir.absolutePath).also { cached = dir.absolutePath to it }
            }

        /** Safe while a recognizer is running: Vosk counts references to the model. */
        @Synchronized fun releaseModel() {
            cached?.second?.close()
            cached = null
        }
    }
}

/**
 * Android SpeechRecognizer engine. Uses the on-device recogniser when available
 * (offline once the language pack is installed) and otherwise Google's service.
 */
class SpeechWakeEngine(private val context: Context) : WakeEngine {
    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private val earcon = io.pixdroid.feature.chat.voice.EarconMuter(context)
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
            io.pixdroid.feature.chat.voice.phoneRecognizer(context)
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
            override fun onError(error: Int) {
                // NO_MATCH (7) and SPEECH_TIMEOUT (6) are normal silence; anything else is worth seeing.
                if (error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                    val now = System.currentTimeMillis()
                    if (now - lastLog > 1500) { lastLog = now; io.pixdroid.AppLog.add("wake", "recognizer error code $error") }
                }
                val base = when (error) {
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 1500L
                    // 11 = the speech service dropped us: reconnecting at once only repeats the beep and mic click.
                    11, SpeechRecognizer.ERROR_SERVER, SpeechRecognizer.ERROR_NETWORK -> 4000L
                    else -> 400L
                }
                val hard = error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                if (hard) failStreak = (failStreak + 1).coerceAtMost(4) else failStreak = 0
                // 4 s, 8 s, 16 s, 32 s, 60 s: the mic stays quiet while the service is down.
                restart(if (hard && base >= 4000L) (base shl (failStreak - 1)).coerceAtMost(60_000L) else base)
            }
            override fun onReadyForSpeech(params: Bundle?) { earcon.muteBriefly(300) }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { earcon.muteBriefly(700) }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val hebrew = names.any { n -> n.any { it in '֐'..'׿' } }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            // Longer sessions mean fewer restarts (each restart opens the mic again).
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 6000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 6000L)
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE,
                if (hebrew) "he-IL" else Locale.getDefault().toLanguageTag()
            )
        }
        earcon.muteBriefly()
        r.startListening(intent)
    }

    private var lastLog = 0L

    /** Errors in a row without hearing anything: each one doubles the pause so a broken service cannot spam the mic. */
    private var failStreak = 0

    private fun check(b: Bundle?) {
        val texts = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return
        if (texts.any { it.isNotBlank() }) failStreak = 0
        for (t in texts) {
            val hit = matchName(t, names) ?: continue
            running = false
            callback?.invoke(hit)
            return
        }
        // Show what the recognizer actually heard, so a name it keeps mishearing can be spotted in Debug.
        val now = System.currentTimeMillis()
        val first = texts.firstOrNull { it.isNotBlank() }
        if (first != null && now - lastLog > 1500) {
            lastLog = now
            io.pixdroid.AppLog.add("wake", "heard ${first.split(' ').size} word(s), no match for $names")
        }
    }

    private fun restart(delayMs: Long = 400) {
        if (running) main.postDelayed({ begin() }, delayMs)
    }

    override fun stop() {
        running = false
        main.post {
            earcon.unmute()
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
