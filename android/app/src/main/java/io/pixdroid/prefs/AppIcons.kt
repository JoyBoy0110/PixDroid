package io.pixdroid.prefs

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/** Launcher icon choices. Each id has a matching activity-alias in the manifest (IconCyan, IconPink, ...). */
internal data class AppIconChoice(val id: String, val label: String, val paletteId: String, val accessoryId: String)

internal val APP_ICONS = listOf(
    AppIconChoice("cyan", "Classic", "cyan", "none"),
    AppIconChoice("pink", "Pink", "pink", "none"),
    AppIconChoice("mint", "Mint", "mint", "none"),
    AppIconChoice("sunset", "Sunset", "sunset", "none"),
    AppIconChoice("violet", "Violet", "violet", "none"),
    AppIconChoice("gold", "Gold", "gold", "none"),
    AppIconChoice("graphite", "Graphite", "graphite", "none"),
    AppIconChoice("cap", "Cap", "cyan", "cap"),
    AppIconChoice("glasses", "Glasses", "cyan", "glasses"),
    AppIconChoice("crown", "Crown", "cyan", "crown"),
)

internal object AppIcons {
    fun aliasName(id: String) = "io.pixdroid.Icon" + id.replaceFirstChar { it.uppercase() }

    fun valid(id: String?) = APP_ICONS.any { it.id == id }

    /** Enables the chosen launcher alias and disables the others. The launcher may take a moment to refresh. */
    fun apply(context: Context, id: String) {
        val choice = if (valid(id)) id else "cyan"
        val pm = context.packageManager
        // Enable the new one first so the app never has no launcher entry.
        pm.setComponentEnabledSetting(
            ComponentName(context.packageName, aliasName(choice)),
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP
        )
        APP_ICONS.filter { it.id != choice }.forEach {
            pm.setComponentEnabledSetting(
                ComponentName(context.packageName, aliasName(it.id)),
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP
            )
        }
    }
}
