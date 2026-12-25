package io.pixdroid.modes

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.os.Bundle
import android.widget.Toast
import io.pixdroid.R
import io.pixdroid.core.data.remote.AssistantModeSource

/**
 * App shortcuts "turn on <mode>" and "automatic mode". A Samsung routine can open them ("App action"),
 * which tells PixDroid about a mode it is not allowed to read by itself.
 */
object ModeShortcuts {
    const val EXTRA_MODE = "mode"

    fun publish(context: Context) {
        val manager = context.getSystemService(ShortcutManager::class.java) ?: return
        val entries = ModeStore(context).modes.map { it.id to context.getString(R.string.mode_shortcut_on, it.name) } +
            (ModeEvaluator.AUTO to context.getString(R.string.mode_shortcut_auto))
        // Automatic comes last but must survive the launcher's limit.
        val max = manager.maxShortcutCountPerActivity
        val kept = if (entries.size <= max) entries else entries.take(max - 1) + entries.last()
        runCatching {
            manager.dynamicShortcuts = kept.map { (id, label) ->
                ShortcutInfo.Builder(context, "mode_$id")
                    .setShortLabel(label)
                    .setIcon(Icon.createWithResource(context, R.mipmap.ic_launcher))
                    .setIntent(
                        Intent(context, ModeShortcutActivity::class.java)
                            .setAction(Intent.ACTION_VIEW).putExtra(EXTRA_MODE, id)
                    )
                    .build()
            }
        }
    }
}

/** Invisible: applies the choice and closes. */
class ModeShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra(ModeShortcuts.EXTRA_MODE)
        val store = ModeStore(this)
        val label = if (id == ModeEvaluator.AUTO) {
            getString(R.string.mode_shortcut_auto)
        } else {
            store.modes.find { it.id == id }?.let { getString(R.string.mode_shortcut_on, it.name) }
        }
        if (id != null && label != null) {
            store.manual = id
            AssistantModeSource.refresh()
            Toast.makeText(this, label, Toast.LENGTH_SHORT).show()
        }
        finish()
    }
}
