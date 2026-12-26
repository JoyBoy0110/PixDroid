package io.pixdroid.prefs

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.android.gms.auth.api.identity.Identity
import io.pixdroid.account.DriveSync
import io.pixdroid.account.UserSpace
import io.pixdroid.backend.api.BackendLifecycle
import io.pixdroid.backend.config.ConfigApiClient
import io.pixdroid.core.data.local.AppDatabase
import io.pixdroid.core.ui.component.GlassCard
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextSecondary
import io.pixdroid.google.GoogleAccount
import io.pixdroid.reminders.ReminderScheduler
import io.pixdroid.reminders.Reminders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.koin.compose.koinInject

private val DRIVE = setOf("drive_read", "drive_write")

/** The services behind a switch name. */
private fun servicesOf(what: String) = if (what == "drive") DRIVE else setOf(what)

/** Restarts the app so it opens another account's space. */
private suspend fun restartApp(context: Context, backend: BackendLifecycle) {
    Reminders.all(context).forEach { ReminderScheduler.cancel(context, it.id) }
    backend.stop()
    // Flush preference writes that are still on their way to disk.
    listOf("pixdroid_prefs", "pix_profile", "pixdroid").forEach { context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().commit() }
    val launcher = context.packageManager.getLaunchIntentForPackage(context.packageName)!!.component
    context.startActivity(Intent.makeRestartActivityTask(launcher))
    Runtime.getRuntime().exit(0)
}

/** Sign in with Google, then what that account lets the assistant do and where its chats are saved. */
@Composable
fun GoogleCard(signInOnly: Boolean = false) {
    val context = LocalContext.current
    val api: ConfigApiClient = koinInject()
    val backend: BackendLifecycle = koinInject()
    val scope = rememberCoroutineScope()
    val prefs = remember { PixPrefs.from(context) }
    val spaces = remember { UserSpace.of(context) }
    var email by remember { mutableStateOf(spaces.email()) }
    var on by remember { mutableStateOf(emptySet<String>()) }
    var status by remember { mutableStateOf("") }
    var keepQuestion by remember { mutableStateOf<String?>(null) }
    var confirmSignOut by remember { mutableStateOf(false) }
    var drive by remember { mutableStateOf(prefs.saveToDrive) }
    var saved by remember { mutableStateOf("") }
    val db: AppDatabase = koinInject()

    fun syncNow() {
        saved = "Saving to Drive…"
        scope.launch {
            saved = runCatching { DriveSync.sync(context, db) }.fold({ "Saved to your Drive." }, { "Not saved: ${it.message}" })
        }
    }
    fun toPhone() {
        saved = "Moving to this phone…"
        scope.launch {
            saved = runCatching { DriveSync.moveToPhone(context, db) }.fold(
                { drive = false; "Moved to this phone and deleted from Drive." },
                { "Still saving to Drive, the move did not finish: ${it.message}" },
            )
        }
    }
    // What is waiting for Google's dialog, so it survives a screen rotation.
    var pending by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(email) {
        if (email == null || signInOnly) return@LaunchedEffect
        runCatching {
            val mail = api.getEmail()["google"]?.jsonPrimitive?.booleanOrNull == true
            val drive = api.getConfig()["google"]?.jsonObject
            fun flag(k: String) = drive?.get(k)?.jsonPrimitive?.booleanOrNull == true
            on = setOfNotNull("gmail".takeIf { mail }, "drive_read".takeIf { flag("drive_read") }, "drive_write".takeIf { flag("drive_write") })
        }.onFailure { status = "The assistant is still starting." }
    }

    fun apply(next: Set<String>) {
        status = "Saving…"
        scope.launch {
            status = runCatching {
                val mail = "gmail" in next
                if (mail != "gmail" in on) {
                    val address = if (mail) email.orEmpty() else ""
                    api.saveEmail(JsonObject(mapOf("google" to JsonPrimitive(mail), "username" to JsonPrimitive(address))))
                    // Mail ids of another mailbox mean nothing here: start watching from now.
                    if (mail) prefs.mailLastUid = 0
                }
                // Last, because saving the config restarts the backend.
                val drive = mapOf("drive_read" to JsonPrimitive("drive_read" in next), "drive_write" to JsonPrimitive("drive_write" in next))
                api.saveConfig(JsonObject(mapOf("google" to JsonObject(drive))))
                on = next
            }.fold({ "Saved." }, { "Could not save: ${it.message}" })
        }
    }

    fun finishSignIn(address: String, keep: Boolean) {
        scope.launch {
            if (spaces.signIn(address, keep)) {
                status = "Opening your account…"
                restartApp(context, backend)
            } else {
                email = spaces.email()
                status = ""
            }
        }
    }

    fun signedIn(token: String) {
        status = "Signing in…"
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { GoogleAccount.whoIs(token) } }
                .onSuccess { address ->
                    when {
                        // On a first start there is nothing to decide about.
                        !prefs.setupShown -> finishSignIn(address, keep = true)
                        spaces.canKeep(address) -> keepQuestion = address
                        else -> finishSignIn(address, keep = false)
                    }
                }
                .onFailure { status = "Could not sign in: ${it.message}" }
        }
    }

    fun granted(what: String) {
        if (what != "appdata") return apply(on + servicesOf(what))
        drive = true
        prefs.saveToDrive = true
        status = ""
        syncNow()
    }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val what = pending
        pending = ""
        // A refusal by Google also comes back as "cancelled"; its reason is in the data.
        runCatching { Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(result.data) }
            .onSuccess { r ->
                if (what == "signin") r.accessToken?.let(::signedIn) ?: run { status = "Google gave no token." }
                else granted(what)
            }
            .onFailure { status = "Google did not allow it: ${it.message}" }
    }

    /** [what] is "signin" or one service to switch on. */
    fun ask(what: String) {
        status = "Asking Google…"
        val signing = what == "signin"
        GoogleAccount.authorize(context, if (signing) null else email, if (signing) listOf("appdata") else servicesOf(what).toList())
            .addOnSuccessListener { r ->
                val intent = r.pendingIntent
                when {
                    r.hasResolution() && intent != null -> {
                        pending = what
                        consent.launch(IntentSenderRequest.Builder(intent.intentSender).build())
                    }
                    signing -> r.accessToken?.let(::signedIn) ?: run { status = "Google gave no token." }
                    else -> granted(what)
                }
            }
            .addOnFailureListener { status = "Google did not allow it: ${it.message}" }
    }

    keepQuestion?.let { address ->
        AlertDialog(
            onDismissRequest = { keepQuestion = null; status = "" },
            title = { Text("Keep the chats on this phone?") },
            text = { Text("Yes: the chats, memory and settings here become $address's. No: $address starts empty, and these stay without an account.") },
            confirmButton = { TextButton(onClick = { keepQuestion = null; finishSignIn(address, true) }) { Text("Yes, keep them") } },
            dismissButton = { TextButton(onClick = { keepQuestion = null; finishSignIn(address, false) }) { Text("No, start empty") } },
        )
    }
    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text("Sign out?") },
            text = { Text("This account's chats, memory and settings are hidden until it signs in again. PixDroid restarts.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmSignOut = false
                    scope.launch { if (spaces.signOut()) restartApp(context, backend) else email = spaces.email() }
                }) { Text("Sign out") }
            },
            dismissButton = { TextButton(onClick = { confirmSignOut = false }) { Text("Cancel") } },
        )
    }

    GlassCard(if (signInOnly) "Google account" else "You") {
        if (!signInOnly) CallNameField()
        val address = email
        if (address == null) {
            Text("Optional. Sign in to keep your own chats and settings, and to save them to your Google Drive if you want.", color = TextPrimary)
            Button(onClick = { ask("signin") }) { Text("Continue with Google") }
        } else {
            Text("Signed in: $address", color = TextPrimary)
            if (!signInOnly) {
                listOf("gmail" to "Gmail: read and send", "drive" to "Drive: find, read and save files").forEach { (what, label) ->
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text(label, color = TextPrimary)
                        Switch(checked = on.any { it in servicesOf(what) }, onCheckedChange = { if (it) ask(what) else apply(on - servicesOf(what)) })
                    }
                }
                Text("Calendar and contacts already sync with Google through your phone.", color = TextSecondary)
            }
            Text("Where chats and recordings are saved", color = TextPrimary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !drive, onClick = { if (drive) toPhone() }, label = { Text("This phone") })
                FilterChip(selected = drive, onClick = { ask("appdata") }, label = { Text("Google Drive") })
            }
            if (drive) {
                Text(
                    "Chats and memory also go to a hidden PixDroid folder in your Drive, and wake-up recordings move there. Chats can quote your mail. " +
                        "Keys, passwords and pictures stay on the phone. Choosing This phone brings everything back and deletes it from Drive.",
                    color = TextSecondary
                )
                OutlinedButton(onClick = { syncNow() }) { Text("Sync now") }
            }
            if (saved.isNotEmpty()) Text(saved, color = TextSecondary)
            if (!signInOnly) OutlinedButton(onClick = { confirmSignOut = true }) { Text("Sign out") }
        }
        if (status.isNotEmpty()) Text(status, color = TextSecondary)
    }
}
