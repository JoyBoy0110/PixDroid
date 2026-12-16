package io.pixdroid.assistant.actions

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.accessibility.AccessibilityNodeInfo
import io.pixdroid.assistant.DeviceController
import io.pixdroid.feature.chat.UserProfile
import io.pixdroid.feature.chat.accounts
import kotlinx.coroutines.delay
import java.util.Locale

/** Sends an email through the mail app that is signed in on the phone: fills the compose screen, then presses Send. */
object EmailSender {
    enum class Outcome { SENT, OPENED_ONLY, NEEDS_ACCESSIBILITY }

    private const val GMAIL = "com.google.android.gm"
    private const val OUTLOOK = "com.microsoft.office.outlook"
    private val SEND_WORDS = listOf("send", "שלח", "enviar", "envoyer", "senden", "отправить", "إرسال")

    /** Which mail app to use: the account the user named, else their first linked Google, then Microsoft account. */
    fun packageFor(context: Context, account: String?): String? {
        val linked = UserProfile.accounts(context)
        val wanted = account?.trim().orEmpty()
        val provider = when {
            wanted.isEmpty() -> (linked.firstOrNull { it.provider == "Google" } ?: linked.firstOrNull { it.provider == "Microsoft" })?.provider
            wanted.contains('@') -> linked.firstOrNull { it.name.equals(wanted, true) }?.provider
            else -> wanted.replaceFirstChar { it.uppercase() }
        }
        val pm = context.packageManager
        val pkg = when (provider) { "Google" -> GMAIL; "Microsoft" -> OUTLOOK; else -> null }
        return pkg?.takeIf { pm.getLaunchIntentForPackage(it) != null }
    }

    suspend fun send(
        context: Context, controller: DeviceController,
        to: String, subject: String?, body: String?, account: String?
    ): Outcome {
        if (!controller.isAvailable) return Outcome.NEEDS_ACCESSIBILITY
        val pkg = packageFor(context, account)
        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("mailto:$to")
            subject?.let { putExtra(Intent.EXTRA_SUBJECT, it) }
            body?.let { putExtra(Intent.EXTRA_TEXT, it) }
            pkg?.let { setPackage(it) }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        if (!controller.isAvailable) return Outcome.NEEDS_ACCESSIBILITY
        val packages = setOf(GMAIL, OUTLOOK).let { if (pkg != null) setOf(pkg) else it }
        repeat(20) {
            delay(400)
            val root = controller.getRootNode()
            if (root != null) {
                val button = findSend(root, packages)
                if (button != null) {
                    var n: AccessibilityNodeInfo? = button
                    while (n != null && !n.isClickable) n = n.parent
                    if (n?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) {
                        delay(600)
                        return Outcome.SENT
                    }
                }
            }
        }
        return Outcome.OPENED_ONLY
    }

    private fun findSend(root: AccessibilityNodeInfo, packages: Set<String>): AccessibilityNodeInfo? {
        if (root.packageName?.toString() !in packages) return null
        root.findAccessibilityNodeInfosByViewId("$GMAIL:id/send").firstOrNull()?.let { return it }
        val stack = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }
        while (stack.isNotEmpty()) {
            val n = stack.removeLast()
            val d = n.contentDescription?.toString()?.trim()?.lowercase(Locale.ROOT)
            if (n.isClickable && d != null && SEND_WORDS.any { d == it }) return n
            for (i in 0 until n.childCount) n.getChild(i)?.let(stack::add)
        }
        return null
    }
}
