package io.pixdroid.assistant.actions

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.accessibility.AccessibilityNodeInfo
import io.pixdroid.AppLog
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
        // Gmail reads subject and body most reliably from the mailto: link itself, so put them there
        // as well as in the extras (some mail apps only look at one of the two).
        val uri = StringBuilder("mailto:").append(Uri.encode(to, "@,"))
        val q = mutableListOf<String>()
        subject?.takeIf { it.isNotBlank() }?.let { q += "subject=" + Uri.encode(it) }
        body?.takeIf { it.isNotBlank() }?.let { q += "body=" + Uri.encode(it) }
        if (q.isNotEmpty()) uri.append('?').append(q.joinToString("&"))
        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse(uri.toString())
            subject?.let { putExtra(Intent.EXTRA_SUBJECT, it) }
            body?.let { putExtra(Intent.EXTRA_TEXT, it) }
            putExtra(Intent.EXTRA_EMAIL, arrayOf(to))
            pkg?.let { setPackage(it) }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        AppLog.add("email", "open compose pkg=${pkg ?: "any"} subjectLen=${subject?.length ?: 0} bodyLen=${body?.length ?: 0}")
        context.startActivity(intent)
        val packages = setOf(GMAIL, OUTLOOK).let { if (pkg != null) setOf(pkg) else it }
        var lastPkg: String? = null
        var relaunched = false
        repeat(40) { attempt ->
            delay(400)
            // Android can silently refuse to start an activity while PixDroid is not on screen. If the mail app has
            // not come up after about 3 s, ask once more.
            if (attempt == 8 && !relaunched && lastPkg !in packages) {
                relaunched = true
                AppLog.add("email", "mail app not on screen after 3 s (screen: ${lastPkg ?: "none"}), opening it again")
                runCatching { context.startActivity(intent) }
            }
            val root = controller.getRootNode()
            val rootPkg = root?.packageName?.toString()
            if (rootPkg != lastPkg) { lastPkg = rootPkg; AppLog.add("email", "screen: ${rootPkg ?: "no root node"}") }
            if (root != null) {
                val button = findSend(root, packages)
                if (button != null) {
                    var n: AccessibilityNodeInfo? = button
                    while (n != null && !n.isClickable) n = n.parent
                    val clicked = n?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                    AppLog.add("email", "send button found (attempt $attempt), click=${clicked}")
                    if (clicked) {
                        delay(600)
                        return Outcome.SENT
                    }
                }
            }
        }
        AppLog.add("email", "gave up: send button not found (last screen ${lastPkg ?: "none"})")
        return Outcome.OPENED_ONLY
    }

    private fun findSend(root: AccessibilityNodeInfo, packages: Set<String>): AccessibilityNodeInfo? {
        if (root.packageName?.toString() !in packages) return null
        for (p in packages) {
            root.findAccessibilityNodeInfosByViewId("$p:id/send").firstOrNull()?.let { return it }
        }
        fun isSend(t: String?): Boolean {
            val d = t?.trim()?.lowercase(Locale.ROOT) ?: return false
            return SEND_WORDS.any { d == it || d.startsWith("$it ") }
        }
        val stack = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }
        while (stack.isNotEmpty()) {
            val n = stack.removeLast()
            if (isSend(n.contentDescription?.toString()) || (n.isClickable && isSend(n.text?.toString()))) return n
            for (i in 0 until n.childCount) n.getChild(i)?.let(stack::add)
        }
        return null
    }
}
