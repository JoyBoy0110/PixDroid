package io.pixdroid.prefs

import android.accounts.AccountManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import com.google.android.gms.auth.api.identity.Identity
import io.pixdroid.backend.config.ConfigApiClient
import io.pixdroid.core.ui.component.GlassCard
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextSecondary
import io.pixdroid.google.GoogleAccount
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.koin.compose.koinInject

private val ALL = listOf("gmail", "drive_read", "drive_write")

private fun labelOf(service: String) = when (service) {
    "gmail" -> "Gmail: read and send"
    "drive_read" -> "Drive: find and read files"
    else -> "Drive: save new files"
}

/** The real Google connection: Google's own dialog once, then a switch per service. */
@Composable
fun GoogleCard() {
    val context = LocalContext.current
    val api: ConfigApiClient = koinInject()
    val scope = rememberCoroutineScope()
    val prefs = remember { PixPrefs.from(context) }
    var account by remember { mutableStateOf(prefs.googleAccount) }
    var on by remember { mutableStateOf(emptySet<String>()) }
    var status by remember { mutableStateOf("") }
    // The services waiting for Google's dialog, comma separated, so they survive a screen rotation.
    var pending by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(Unit) {
        runCatching {
            val mail = api.getEmail()["google"]?.jsonPrimitive?.booleanOrNull == true
            val drive = api.getConfig()["google"]?.jsonObject
            fun flag(k: String) = drive?.get(k)?.jsonPrimitive?.booleanOrNull == true
            on = setOfNotNull("gmail".takeIf { mail }, "drive_read".takeIf { flag("drive_read") }, "drive_write".takeIf { flag("drive_write") })
        }.onFailure { status = "The assistant is still starting." }
    }

    suspend fun save(next: Set<String>) {
        val email = account.orEmpty()
        val mail = "gmail" in next
        if (mail != "gmail" in on) {
            val before = api.getEmail()["username"]?.jsonPrimitive?.content.orEmpty()
            api.saveEmail(
                JsonObject(mapOf("google" to JsonPrimitive(mail), "username" to JsonPrimitive(if (mail) email else "")))
            )
            // Mail ids of another mailbox mean nothing here: start watching from now.
            if (mail && !before.equals(email, ignoreCase = true)) prefs.mailLastUid = 0
        }
        // Last, because saving the config restarts the backend.
        api.saveConfig(
            JsonObject(
                mapOf(
                    "google" to JsonObject(
                        mapOf("drive_read" to JsonPrimitive("drive_read" in next), "drive_write" to JsonPrimitive("drive_write" in next))
                    )
                )
            )
        )
        on = next
    }

    fun apply(next: Set<String>) {
        status = "Saving…"
        scope.launch {
            status = runCatching { save(next) }.fold({ "Saved." }, { "Could not save: ${it.message}" })
        }
    }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val services = pending.split(",").filter { it.isNotEmpty() }
        pending = ""
        // A refusal by Google also comes back as "cancelled"; its reason is in the data.
        runCatching { Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(result.data) }
            .onSuccess { apply(on + services) }
            .onFailure { status = "Google did not allow it: ${it.message}" }
    }

    fun turnOn(services: List<String>) {
        val email = account ?: return
        status = "Asking Google…"
        GoogleAccount.authorize(context, email, services)
            .addOnSuccessListener { r ->
                val intent = r.pendingIntent
                if (r.hasResolution() && intent != null) {
                    pending = services.joinToString(",")
                    consent.launch(IntentSenderRequest.Builder(intent.intentSender).build())
                } else apply(on + services)
            }
            .addOnFailureListener { status = "Google did not allow it: ${it.message}" }
    }

    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val email = result.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME) ?: return@rememberLauncherForActivityResult
        account = email
        prefs.googleAccount = email
        on = emptySet()
        turnOn(ALL)
    }

    GlassCard("Google") {
        val email = account
        if (email == null) {
            Text("Sign in once with Google so the assistant can use your Gmail and Drive. No password to type.", color = TextPrimary)
            Button(onClick = {
                chooser.launch(AccountManager.newChooseAccountIntent(null, null, arrayOf("com.google"), null, null, null, null))
            }) { Text("Connect Google") }
        } else {
            Text("Connected: $email", color = TextPrimary)
            ALL.forEach { service ->
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text(labelOf(service), color = TextPrimary)
                    Switch(checked = service in on, onCheckedChange = { if (it) turnOn(listOf(service)) else apply(on - service) })
                }
            }
            Text("Calendar and contacts already sync with Google through your phone.", color = TextSecondary)
            OutlinedButton(onClick = {
                status = "Disconnecting…"
                scope.launch {
                    status = runCatching { save(emptySet()) }.fold({
                        GoogleAccount.revoke(context, email)
                        prefs.googleAccount = null
                        account = null
                        "Disconnected."
                    }, { "Could not disconnect: ${it.message}" })
                }
            }) { Text("Disconnect") }
        }
        if (status.isNotEmpty()) Text(status, color = TextSecondary)
    }
}
