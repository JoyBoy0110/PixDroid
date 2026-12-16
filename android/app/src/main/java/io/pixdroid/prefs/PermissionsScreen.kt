package io.pixdroid.prefs

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.pixdroid.backend.config.ConfigApiClient
import io.pixdroid.core.ui.component.GlassCard
import io.pixdroid.core.ui.component.PixScreen
import io.pixdroid.core.ui.theme.ConnectedGreen
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextSecondary
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** One thing the assistant needs. [granted] is read fresh each time the screen resumes. */
internal data class SetupItem(
    val id: String,
    val title: String,
    val why: String,
    val granted: (Context) -> Boolean,
    /** Runtime permissions to ask for directly; empty when the item opens a settings page instead. */
    val runtime: List<String> = emptyList(),
    val settings: ((Context) -> Intent)? = null,
)

private fun has(c: Context, p: String) = ContextCompat.checkSelfPermission(c, p) == PackageManager.PERMISSION_GRANTED

internal fun setupItems(): List<SetupItem> = buildList {
    add(SetupItem("mic", "Microphone", "Voice mode, wake-up and translation.",
        { has(it, Manifest.permission.RECORD_AUDIO) }, listOf(Manifest.permission.RECORD_AUDIO)))
    add(SetupItem("contacts", "Contacts", "\"Call dad\" needs to find the contact.",
        { has(it, Manifest.permission.READ_CONTACTS) }, listOf(Manifest.permission.READ_CONTACTS)))
    add(SetupItem("phone", "Phone calls", "Place the call after finding the contact.",
        { has(it, Manifest.permission.CALL_PHONE) }, listOf(Manifest.permission.CALL_PHONE)))
    add(SetupItem("calendar", "Calendar", "Read your day and add events.",
        { has(it, Manifest.permission.READ_CALENDAR) && has(it, Manifest.permission.WRITE_CALENDAR) },
        listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)))
    add(SetupItem("location", "Location", "Weather and \"navigate\" use where you are.",
        { has(it, Manifest.permission.ACCESS_FINE_LOCATION) },
        listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)))
    if (Build.VERSION.SDK_INT >= 33) {
        add(SetupItem("post", "Show notifications", "Daily review, calendar confirmations.",
            { has(it, Manifest.permission.POST_NOTIFICATIONS) }, listOf(Manifest.permission.POST_NOTIFICATIONS)))
    }
    add(SetupItem("listener", "Notification access", "Summarize notifications and spot tickets in email.",
        { NotificationManagerCompat.getEnabledListenerPackages(it).contains(it.packageName) },
        settings = { Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }))
    add(SetupItem("overlay", "Display over other apps", "The wake-up overlay (Siri-style) needs this.",
        { Settings.canDrawOverlays(it) },
        settings = { Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:${it.packageName}")) }))
    add(SetupItem("accessibility", "Accessibility service", "Read what is on screen and control other apps.",
        { c ->
            Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                ?.contains(c.packageName) == true
        },
        // Installed from a file? Android blocks the toggle until "Allow restricted settings" is chosen in App info.
        settings = { if (RestrictedSettings.isRestricted(it)) RestrictedSettings.appInfoIntent(it) else Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS) }))
    add(SetupItem("battery", "Run in background", "Set battery to Unrestricted so wake-up and the backend keep running.",
        { (it.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(it.packageName) },
        settings = { Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS) }))
    add(SetupItem("assistant", "Default assistant", "Side-button long press and corner swipe open PixDroid.",
        { c ->
            Build.VERSION.SDK_INT >= 29 &&
                (c.getSystemService(Context.ROLE_SERVICE) as RoleManager).isRoleHeld(RoleManager.ROLE_ASSISTANT)
        },
        settings = { c ->
            val rm = c.getSystemService(Context.ROLE_SERVICE) as? RoleManager
            if (Build.VERSION.SDK_INT >= 29 && rm != null && rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) {
                rm.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT)
            } else {
                Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)
            }
        }))
}

@Composable
fun PermissionsScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    val api: ConfigApiClient = koinInject()
    val scope = rememberCoroutineScope()
    val items = remember { setupItems() }
    var tick by remember { mutableIntStateOf(0) }
    var toolsMessage by remember { mutableStateOf("") }

    // Re-check everything whenever the user comes back from a settings page.
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    val multi = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { tick++ }
    val settingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { tick++ }

    @Suppress("UNUSED_EXPRESSION") tick
    val missing = items.filter { !it.granted(context) }
    val missingRuntime = missing.flatMap { it.runtime }

    PixScreen(title = "Set up PixDroid", onBack = onDone) {
        Text(
            "Grant what you want PixDroid to be able to do. You can skip anything and come back from Preferences.",
            color = TextSecondary, style = MaterialTheme.typography.bodyMedium
        )
        if (missingRuntime.isNotEmpty()) {
            Button(onClick = { multi.launch(missingRuntime.distinct().toTypedArray()) }, modifier = Modifier.fillMaxWidth()) {
                Text("Allow all phone permissions")
            }
        }
        GlassCard("Permissions") {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                items.forEach { item ->
                    val ok = item.granted(context)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text((if (ok) "✓ " else "") + item.title, color = if (ok) ConnectedGreen else TextPrimary)
                            Text(item.why, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                        if (!ok) OutlinedButton(onClick = {
                            when {
                                item.runtime.isNotEmpty() -> multi.launch(item.runtime.toTypedArray())
                                item.settings != null -> runCatching { settingsLauncher.launch(item.settings.invoke(context)) }
                            }
                        }) { Text("Allow") }
                    }
                }
            }
        }
        GlassCard("Abilities") {
            Text(
                "Contacts, calls, notifications and screen reading are off in the assistant until you turn them on. " +
                    "This switches every ability on (you can turn single ones off later in Preferences → Tools).",
                color = TextPrimary
            )
            Button(onClick = {
                scope.launch {
                    toolsMessage = runCatching {
                        for (c in TOOL_CATEGORIES) api.saveConfig(toolPatch(c.key, true))
                        "All abilities are on."
                    }.getOrElse { "Could not reach the backend: ${it.message}" }
                }
            }) { Text("Turn on all abilities") }
            if (toolsMessage.isNotEmpty()) Text(toolsMessage, color = TextSecondary)
        }
        Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
            Text(if (missing.isEmpty()) "All set" else "Continue")
        }
    }
}
