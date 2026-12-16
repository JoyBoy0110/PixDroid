package io.pixdroid.assistant

import android.view.accessibility.AccessibilityNodeInfo

/** Turns an accessibility tree into plain reading-order text. */
object ScreenText {
    const val OWN_APP_MESSAGE =
        "PixDroid itself is on screen, so there is nothing else to read. Ask the user to open the other app first and " +
            "use the voice assistant, or call read_screen with after_seconds=8 and tell them to switch apps now."
    private const val MAX_CHARS = 6000
    private const val MAX_NODES = 600

    /** Joins consecutive duplicate labels and drops blanks; capped so one page cannot flood the model. */
    fun join(parts: List<String>): String {
        val out = ArrayList<String>()
        for (p in parts) {
            val t = p.trim()
            if (t.isEmpty() || out.lastOrNull() == t) continue
            out.add(t)
        }
        val text = out.joinToString("\n")
        return if (text.length > MAX_CHARS) text.take(MAX_CHARS) + "\n[truncated]" else text
    }

    fun collect(root: AccessibilityNodeInfo): String {
        val parts = ArrayList<String>()
        var count = 0
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null || count >= MAX_NODES) return
            count++
            if (n.isVisibleToUser) {
                val t = n.text?.toString()?.takeIf { it.isNotBlank() } ?: n.contentDescription?.toString()
                if (!t.isNullOrBlank()) parts.add(t)
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(root)
        return join(parts)
    }
}
