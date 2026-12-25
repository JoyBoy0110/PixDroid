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
    /** File writes, in order and off the caller's (often the main) thread. */
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "pix-log").apply { isDaemon = true } }
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)
    @Volatile private var file: File? = null
    @Volatile var enabled: Boolean = true

    fun init(context: Context) {
        val dir = context.filesDir
        file = File(dir, "app-events.log")
        val crash = File(dir, "last-crash.txt")
        history = File(dir, "crash-history.txt")
        // Reload the trail that led up to a crash, so the events before it are not lost with the process.
        runCatching {
            file?.takeIf { it.exists() }?.readLines()?.takeLast(120)?.forEach { lines.addLast(it) }
        }
        // Keep the crash until the user clears it, so it can be copied from the debug screen later.
        if (crash.exists()) {
            val text = "${fmt.format(Date())} thread/stack:\n" + crash.readText().take(5000)
            runCatching { history?.appendText(text + "\n\n") }
            add("crash", "Previous run crashed (see top of the Debug log)")
            crash.delete()
        }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            val trace = "thread=${t.name}\n" + e.stackTraceToString().take(6000)
            runCatching { crash.writeText(trace) }
            // Also leave a line in the trail right now: it is read back after the restart.
            runCatching { file?.appendText("${fmt.format(Date())} CRASH   ${e.javaClass.simpleName}: ${e.message}\n") }
            previous?.uncaughtException(t, e)
        }
    }

    @Volatile private var history: File? = null

    /** Stack traces of recent crashes (newest last), or empty. */
    fun crashes(): String = runCatching { history?.takeIf { it.exists() }?.readText()?.takeLast(6000).orEmpty() }.getOrDefault("")

    /** Records a handled problem with its stack trace, so it shows in the debug log instead of vanishing. */
    fun error(kind: String, e: Throwable) = add(kind, "${e.javaClass.simpleName}: ${e.message}\n" + e.stackTraceToString().take(1500))

    @Synchronized
    fun add(kind: String, message: String) {
        if (!enabled) return
        val line = "${fmt.format(Date())} ${kind.padEnd(7)} $message"
        lines.addLast(line)
        while (lines.size > MAX) lines.removeFirst()
        file?.let { f ->
            val recent = lines.toList()
            writer.execute {
                runCatching {
                    if (f.length() > 128_000) f.writeText(recent.joinToString("\n") + "\n")
                    else f.appendText(line + "\n")
                }
            }
        }
        android.util.Log.i("PixApp", line)
    }

    @Synchronized
    fun text(): String = if (lines.isEmpty()) "(no app events yet)" else lines.joinToString("\n")

    @Synchronized
    fun clear() { lines.clear(); writer.execute { runCatching { file?.writeText(""); history?.delete() } } }
}
