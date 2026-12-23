package io.pixdroid.modes

import android.content.Context
import io.pixdroid.core.data.remote.AssistantModeSource

/** The mode that applies right now. */
object ModeEngine {
    fun active(context: Context): AssistantModeSource.Active? {
        val store = ModeStore(context)
        val mode = ModeEvaluator.pick(store.modes, store.manual, PhoneSignals(context)) ?: return null
        return AssistantModeSource.Active(mode.toWire(), mode.readAloud)
    }

    /** True when something can switch a mode on, so polling is worth it. */
    fun inUse(context: Context): Boolean {
        val store = ModeStore(context)
        return when (store.manual) {
            ModeEvaluator.OFF -> false
            ModeEvaluator.AUTO -> store.modes.any { it.auto }
            else -> true
        }
    }
}
