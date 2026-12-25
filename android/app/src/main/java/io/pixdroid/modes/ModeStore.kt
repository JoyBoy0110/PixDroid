package io.pixdroid.modes

import android.content.Context
import androidx.core.content.edit
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** Saved modes and the manual choice. */
class ModeStore(context: Context) {
    private val prefs = context.getSharedPreferences("assistant_modes", Context.MODE_PRIVATE)

    init {
        // Once only, so switching a mode's automatic off again is not undone.
        if (!prefs.getBoolean(KEY_UPGRADED, false)) {
            prefs.edit {
                prefs.getString(KEY_MODES, null)?.let { putString(KEY_MODES, encode(upgradeModes(decode(it)))) }
                putBoolean(KEY_UPGRADED, true)
            }
        }
    }

    var modes: List<Mode>
        get() = decode(prefs.getString(KEY_MODES, null))
        set(value) = prefs.edit { putString(KEY_MODES, encode(value)) }

    var manual: String
        get() = prefs.getString(KEY_MANUAL, null) ?: ModeEvaluator.AUTO
        set(value) = prefs.edit { putString(KEY_MANUAL, value) }

    companion object {
        private const val KEY_MODES = "modes"
        private const val KEY_UPGRADED = "auto_default"
        private const val KEY_MANUAL = "manual"
        private val json = Json { ignoreUnknownKeys = true }
        private val serializer = ListSerializer(Mode.serializer())

        fun encode(modes: List<Mode>): String = json.encodeToString(serializer, modes)

        fun decode(text: String?): List<Mode> =
            text?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() } ?: DEFAULT_MODES
    }
}
