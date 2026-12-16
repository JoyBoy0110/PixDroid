package io.pixdroid

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Small on-device event trail for things the Go backend cannot see (wake word, services) plus the
 * stack trace of the last crash. Shown in Preferences → Debug. Never leaves the phone unless shared.
 */
object AppLog {
    private const val MAX = 300
    private val lines = ArrayDeque<String>()
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    @Volatile private var file: File? = null
    @Volatile var enabled: Boolean = true

    fun init(context: Context) {
        val dir = context.filesDir
        file = File(dir, "app-events.log")
        val crash = File(dir, "last-crash.txt")
        // Carry the previous crash into the trail so it survives the restart.
        if (crash.exists()) {
            add("crash", "Previous run crashed:\n" + crash.readText().take(3000))
            crash.delete()
        }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { crash.writeText("thread=${t.name}\n" + e.stackTraceToString().take(6000)) }
            previous?.uncaughtException(t, e)
        }
    }

    @Synchronized
    fun add(kind: String, message: String) {
        if (!enabled) return
        val line = "${fmt.format(Date())} ${kind.padEnd(7)} $message"
        lines.addLast(line)
        while (lines.size > MAX) lines.removeFirst()
        runCatching {
            file?.let { f ->
                if (f.length() > 128_000) f.writeText(lines.joinToString("\n") + "\n")
                else f.appendText(line + "\n")
            }
        }
        android.util.Log.i("PixApp", line)
    }

    @Synchronized
    fun text(): String = if (lines.isEmpty()) "(no app events yet)" else lines.joinToString("\n")

    @Synchronized
    fun clear() { lines.clear(); runCatching { file?.writeText("") } }
}
