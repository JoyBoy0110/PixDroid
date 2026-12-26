package io.pixdroid.feature.chat

/** Reads the debug log for bug reports, so failures nobody noticed are listed too. No model calls. */
object ReportCheck {
    /** Closing instruction of every report. Names no skills on purpose: the fixer may have different ones later. */
    const val FIXER_ASK = "Investigate every problem listed here, not only the one I noticed, and find each root cause " +
        "and which part it is in (Go backend, Android app or prompt). Check the skills you have available and use " +
        "whichever fit the problem and the code. Suggest the fixes before changing code, and add a regression test for each."

    // App lines carry a date ("MM-dd "); backend lines and app lines stored by older versions do not.
    private val LINE = Regex("""^((?:\d\d-\d\d )?\d\d:\d\d:\d\d)\.\d+ (\S+) +(.*)$""")
    private val CHANGE = Regex("""action:((?:create|add|update|delete|send|move)\w*)""")
    private val ID = Regex("""(?:event_id:|\(ID: )(\d+)""")
    private const val MAX_PROBLEMS = 25

    private fun isProblem(kind: String, msg: String) = when (kind) {
        "error", "slow", "stop", "finish", "CRASH", "crash" -> true
        "tool" -> "-> error=true" in msg
        "wake" -> "failed" in msg
        "model" -> !msg.startsWith("switched") && !msg.startsWith("answered")
        else -> "failed" in msg
    }

    /** Drops the app events recorded before the last app update: an older version's failures may be fixed. */
    private fun sinceUpdate(log: String): List<String> {
        val lines = log.lines()
        val app = lines.indexOf("App events:")
        val update = lines.indexOfLast { "MY_PACKAGE_REPLACED" in it }
        return if (app < 0 || update <= app) lines else lines.subList(0, app) + lines.subList(update, lines.size)
    }

    /** One line per distinct problem, with how often it happened. */
    fun problems(log: String): List<String> {
        val found = LinkedHashMap<String, Pair<String, Int>>()
        for (line in sinceUpdate(log)) {
            val (time, kind, msg) = LINE.find(line)?.destructured ?: continue
            if (!isProblem(kind, msg)) continue
            val key = kind + msg.replace(Regex("\\d+"), "#")
            val old = found[key]
            found[key] = (old?.first ?: "$time $kind: ${msg.take(200)}") to (old?.second ?: 0) + 1
        }
        return found.values.map { (text, n) -> if (n > 1) "$text (x$n)" else text }.takeLast(MAX_PROBLEMS)
    }

    /** The last few things asked anywhere, the side-button overlay included, which the chat does not show. */
    fun requests(log: String, count: Int = 5): List<String> = log.lineSequence().mapNotNull { line ->
        val (time, kind, msg) = LINE.find(line)?.destructured ?: return@mapNotNull null
        if (kind != "turn") null else "$time \"${msg.substringAfter("user=\"", "").removeSuffix("\"").take(120)}\""
    }.toList().takeLast(count)

    /** What each turn changed on the phone, flagging turns that removed more than they made. */
    fun changes(log: String): List<String> {
        val out = mutableListOf<String>()
        var title = "(earlier turn)"
        val done = LinkedHashMap<String, MutableList<String>>()
        fun flush() {
            if (done.isEmpty()) return
            val parts = done.entries.joinToString(", ") { (action, ids) ->
                val known = ids.filter { it.isNotEmpty() }
                "$action x${ids.size}" + if (known.isEmpty()) "" else " (ID ${known.joinToString(" ")})"
            }
            val removed = done.filterKeys { it.startsWith("delete") }.values.sumOf { it.size }
            val made = done.filterKeys { it.startsWith("create") || it.startsWith("add") }.values.sumOf { it.size }
            val warn = if (made in 1 until removed) " <- CHECK: ${removed - made} more removed than created" else ""
            out += "$title: $parts$warn"
            done.clear()
        }
        for (line in log.lineSequence()) {
            val (time, kind, msg) = LINE.find(line)?.destructured ?: continue
            if (kind == "turn") {
                flush()
                title = "$time \"${msg.substringAfter("user=\"", "").removeSuffix("\"").take(80)}\""
            } else if (kind == "tool" && "-> error=false" in msg) {
                val action = CHANGE.find(msg)?.groupValues?.get(1) ?: continue
                done.getOrPut(action) { mutableListOf() }.add(ID.find(msg)?.groupValues?.get(1).orEmpty())
            }
        }
        flush()
        return out
    }

    /** Every model that was asked, including the ones swapped to. */
    fun models(log: String): List<String> =
        Regex("""(?: offer +iter=\d+ model=|; trying )(\S+)""").findAll(log).map { it.groupValues[1] }.distinct().toList()

    /**
     * Fits the log into [max] characters without cutting a turn in half: wake-word noise is counted
     * instead of listed, the oldest turns go first, and crash traces always stay.
     */
    fun trim(log: String, max: Int): String {
        val crashEnd = log.indexOf("=== END CRASHES ===").let { if (it < 0) 0 else it + "=== END CRASHES ===".length }
        val crash = log.substring(0, crashEnd)
        var noise = 0
        val kept = log.substring(crashEnd).lines().filterNot { l ->
            (LINE.find(l)?.groupValues?.get(2) == "wake" && "failed" !in l).also { if (it) noise++ }
        }.joinToString("\n")
        val appStart = kept.indexOf("App events:").let { if (it < 0) kept.length else it }
        var backend = kept.substring(0, appStart)
        val app = kept.substring(appStart).takeLast(max / 4)
        val room = (max - app.length).coerceAtLeast(0)
        if (backend.length > room) {
            val turns = Regex("""(?m)^\d\d:\d\d:\d\d\.\d+ turn """).findAll(backend).map { it.range.first }.toList()
            val from = turns.firstOrNull { backend.length - it <= room } ?: turns.lastOrNull()
            // shortcut: a single turn longer than the budget keeps its start and end, not its middle.
            backend = from?.let { backend.substring(it) } ?: backend.takeLast(room)
            if (backend.length > room) backend = backend.take(room / 2) + "\n[... middle of the turn left out ...]\n" + backend.takeLast(room / 2)
            backend = "[older turns left out]\n$backend"
        }
        val note = if (noise > 0) "\n($noise wake-word lines left out)" else ""
        return (if (crash.isEmpty()) "" else "$crash\n") + backend + app + note
    }
}
