package io.pixdroid.feature.chat

import android.content.Context
import androidx.core.content.edit

/** What the user wants to be called. Local copy so the chat can greet without a backend round trip. */
object UserProfile {
    private const val PREFS = "pix_profile"

    fun callName(context: Context): String =
        try { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("call_name", "").orEmpty() }
        catch (_: Exception) { "" }

    fun setCallName(context: Context, name: String) {
        try { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString("call_name", name.trim()) } }
        catch (_: Exception) {}
    }
}

enum class DayPart { MORNING, AFTERNOON, EVENING, NIGHT }

fun dayPartOf(hour: Int): DayPart = when (hour) {
    in 5..11 -> DayPart.MORNING
    in 12..16 -> DayPart.AFTERNOON
    in 17..21 -> DayPart.EVENING
    else -> DayPart.NIGHT
}

/** Show the "welcome back" bubble when the newest message is older than this. */
const val WELCOME_BACK_GAP_MS = 6 * 60 * 60 * 1000L

/** True when the chat was quiet for a while and the user has not written anything since opening it. */
fun shouldWelcomeBack(newestTimestamp: Long?, openedAt: Long): Boolean =
    newestTimestamp != null && newestTimestamp > 0 && newestTimestamp < openedAt - WELCOME_BACK_GAP_MS

/** An account the user picked from the ones signed in on the phone. */
data class LinkedAccount(val name: String, val type: String) {
    val provider: String get() = accountProvider(type)
    val label: String get() = "$provider: $name"
}

fun accountProvider(type: String): String = when {
    type == "com.google" || type.startsWith("com.google.") -> "Google"
    type.contains("microsoft", true) || type.contains("outlook", true) || type.contains("exchange", true) -> "Microsoft"
    type == "com.osp.app.signin" || type.contains("samsung", true) -> "Samsung"
    type.contains("yahoo", true) -> "Yahoo"
    else -> type.substringAfterLast('.').replaceFirstChar { it.uppercase() }.ifEmpty { "Account" }
}

fun parseAccounts(raw: String?): List<LinkedAccount> = raw.orEmpty().lines().mapNotNull {
    val i = it.indexOf('|'); if (i <= 0) null else LinkedAccount(it.substring(0, i), it.substring(i + 1))
}

fun serializeAccounts(list: List<LinkedAccount>): String = list.joinToString("\n") { "${it.name}|${it.type}" }

fun UserProfile.accounts(context: Context): List<LinkedAccount> =
    try { parseAccounts(context.getSharedPreferences("pix_profile", Context.MODE_PRIVATE).getString("accounts", null)) }
    catch (_: Exception) { emptyList() }

fun UserProfile.setAccounts(context: Context, list: List<LinkedAccount>) {
    try { context.getSharedPreferences("pix_profile", Context.MODE_PRIVATE).edit { putString("accounts", serializeAccounts(list.distinct())) } }
    catch (_: Exception) {}
}
