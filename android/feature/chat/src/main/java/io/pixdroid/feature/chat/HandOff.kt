package io.pixdroid.feature.chat

import android.content.Context
import android.content.Intent
import io.pixdroid.core.domain.model.ChatMessage
import io.pixdroid.core.domain.model.MessageSender

/**
 * "Ask Claude" hand-off: packages what PixDroid was doing so a stronger assistant can take over.
 * It contains only the recent conversation text, never keys or settings.
 */
object HandOff {
    private const val CLAUDE_PACKAGE = "com.anthropic.claude"
    private const val MAX_PER_MESSAGE = 600
    private const val MAX_MESSAGES = 8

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
                appendLine("$who: ${m.content.take(MAX_PER_MESSAGE)}")
            }
            appendLine()
            append("Please tell me the answer or what to try next. If a tool failed, explain why and how to fix it.")
        }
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
