package io.pixdroid.assistant.actions

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import android.view.accessibility.AccessibilityNodeInfo
import io.pixdroid.assistant.DeviceController
import kotlinx.coroutines.delay
import java.util.Locale

/** Sends a WhatsApp message: opens the chat with the text filled in, then presses Send through the accessibility service. */
object WhatsAppSender {
    enum class Outcome { SENT, OPENED_ONLY, NOT_INSTALLED }

    private val PACKAGES = listOf("com.whatsapp", "com.whatsapp.w4b")
    private val SEND_WORDS = listOf("send", "שלח", "enviar", "envoyer", "senden", "отправить", "إرسال")

    /** International digits for wa.me: "0501234567" becomes "972501234567" using the phone's country. */
    fun internationalDigits(context: Context, number: String): String {
        val region = (context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager)
            ?.let { it.simCountryIso.ifBlank { it.networkCountryIso } }
            ?.uppercase(Locale.ROOT)?.takeIf { it.length == 2 }
            ?: Locale.getDefault().country.ifBlank { "IL" }
        val e164 = runCatching { PhoneNumberUtils.formatNumberToE164(number, region) }.getOrNull()
        return (e164 ?: number).filter { it.isDigit() }.removePrefix("00")
    }

    fun installedPackage(context: Context): String? =
        PACKAGES.firstOrNull { context.packageManager.getLaunchIntentForPackage(it) != null }

    suspend fun send(context: Context, controller: DeviceController, number: String, message: String): Outcome {
        val pkg = installedPackage(context) ?: return Outcome.NOT_INSTALLED
        val digits = internationalDigits(context, number)
        val uri = Uri.parse("https://wa.me/$digits?text=" + Uri.encode(message))
        context.startActivity(
            Intent(Intent.ACTION_VIEW, uri).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        if (!controller.isAvailable) return Outcome.OPENED_ONLY
        // Wait for the chat to appear, then press its Send button.
        repeat(20) {
            delay(400)
            val root = controller.getRootNode()
            if (root != null && root.packageName?.toString() in PACKAGES) {
                val button = findSend(root)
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

    private fun findSend(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        for (pkg in PACKAGES) {
            root.findAccessibilityNodeInfosByViewId("$pkg:id/send").firstOrNull()?.let { return it }
        }
        // The id can change between versions: fall back to the button's label in the user's language.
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
