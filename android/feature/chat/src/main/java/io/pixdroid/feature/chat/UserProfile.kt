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
