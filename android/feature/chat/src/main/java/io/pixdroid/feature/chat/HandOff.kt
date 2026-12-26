package io.pixdroid.feature.chat

import android.content.Context
import android.content.Intent
import io.pixdroid.core.domain.model.ChatMessage
import io.pixdroid.core.domain.model.MessageSender
import io.pixdroid.feature.chat.component.splitCalendarCard
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * "Ask Claude" hand-off: packages what PixDroid was doing so a stronger assistant can take over.
 * It contains only the recent conversation text, never keys or settings.
 */
object HandOff {
    private const val CLAUDE_PACKAGE = "com.anthropic.claude"
    private const val MAX_PER_MESSAGE = 600
    private const val MAX_MESSAGES = 8

    private fun at(time: Long) = SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date(time))

    /** A reply as the chat shows it: the calendar data is counted, not pasted. */
    private fun readable(content: String): String {
        val (text, events) = splitCalendarCard(content)
        return if (events.isEmpty()) text else "$text [calendar card: ${events.size} events]"
    }

    /** [messages] is newest first, as the chat list holds it. */
    fun buildText(reason: String, messages: List<ChatMessage>): String {
        val recent = messages.take(MAX_MESSAGES).reversed()
        val lastUser = messages.firstOrNull { it.sender == MessageSender.USER }?.content.orEmpty()
        return buildString {
            appendLine("My phone assistant (PixDroid) got stuck and I need your help.")
            appendLine("Why: $reason")
            if (lastUser.isNotBlank()) {
                appendLine()
                appendLine("What I asked it:")
                appendLine(lastUser.take(MAX_PER_MESSAGE))
            }
            appendLine()
            appendLine("Recent conversation (oldest first):")
            recent.forEach { m ->
                val who = if (m.sender == MessageSender.USER) "Me" else "PixDroid"
                appendLine("$who: ${readable(m.content).take(MAX_PER_MESSAGE)}")
            }
            appendLine()
            append("Please tell me the answer or what to try next. If a tool failed, explain why and how to fix it.")
        }
    }

    private const val MAX_DEBUG = 30_000
    private const val REPORT_MESSAGES = 6

    /** Report for a badly rated answer. [messages] is newest first; [answer] is the rated message. */
    fun buildFeedbackText(
        reason: String, note: String, answer: ChatMessage, messages: List<ChatMessage>,
        debugLog: String? = null, version: String = ""
    ): String {
        val idx = messages.indexOfFirst { it.id == answer.id }
        val question = if (idx >= 0) messages.drop(idx + 1).firstOrNull { it.sender == MessageSender.USER }?.content.orEmpty() else ""
        val earlier = if (idx >= 0) messages.drop(idx + 1).take(REPORT_MESSAGES).reversed() else emptyList()
        val log = debugLog.orEmpty()
        return buildString {
            appendLine("I rated an answer from my phone assistant (PixDroid) as BAD.")
            if (version.isNotBlank()) appendLine("App version: $version")
            ReportCheck.models(log).takeIf { it.isNotEmpty() }?.let { appendLine("Models asked: ${it.joinToString(", ")}") }
            appendLine("Problem: $reason")
            if (note.isNotBlank()) appendLine("My note: ${note.take(MAX_PER_MESSAGE)}")
            appendLine()
            if (earlier.size > 1) {
                appendLine("Conversation before the answer (oldest first):")
                earlier.forEach { m ->
                    val who = if (m.sender == MessageSender.USER) "Me" else "PixDroid"
                    appendLine("$who (${at(m.timestamp)}): ${readable(m.content).take(MAX_PER_MESSAGE)}")
                }
                appendLine()
            }
            appendLine("What I asked:")
            appendLine(question.take(MAX_PER_MESSAGE))
            appendLine()
            appendLine("What it answered:")
            appendLine(readable(answer.content).take(MAX_PER_MESSAGE * 2))
            appendLine()
            section("Latest requests, the overlay included (the rated answer may not be the failed one)", ReportCheck.requests(log))
            section("Problems found automatically (all recorded turns)", ReportCheck.problems(log))
            section("Changes made on the phone", ReportCheck.changes(log))
            if (answer.thoughts.isNotEmpty()) {
                appendLine("Thought process (what the assistant did, in order${if (answer.thinkingMs > 0) ", %.1f s total".format(answer.thinkingMs / 1000f) else ""}):")
                answer.thoughts.forEachIndexed { i, t -> appendLine("${i + 1}. $t") }
                appendLine()
            }
            if (log.isNotBlank()) {
                appendLine("Debug log:")
                appendLine(ReportCheck.trim(log, MAX_DEBUG))
                appendLine()
            } else {
                appendLine("No debug log was attached, so hidden failures could not be checked.")
                appendLine()
            }
            append(ReportCheck.FIXER_ASK)
        }
    }

    private fun StringBuilder.section(title: String, lines: List<String>) {
        if (lines.isEmpty()) return
        appendLine("$title:")
        lines.forEach { appendLine("- $it") }
        appendLine()
    }

    /** Opens the Claude app if installed, otherwise the system share sheet. */
    fun share(context: Context, text: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        val claude = Intent(send).setPackage(CLAUDE_PACKAGE)
        val intent = if (claude.resolveActivity(context.packageManager) != null) {
            claude
        } else {
            Intent.createChooser(send, null)
        }
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
