package io.pixdroid.prefs

import android.accounts.AccountManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import io.pixdroid.feature.chat.LinkedAccount
import io.pixdroid.feature.chat.accounts
import io.pixdroid.feature.chat.setAccounts
import kotlinx.serialization.json.JsonArray
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import io.pixdroid.backend.config.ConfigApiClient
import io.pixdroid.core.ui.component.GlassCard
import io.pixdroid.core.ui.theme.TextSecondary
import io.pixdroid.feature.chat.UserProfile
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.koin.compose.koinInject

/** About you: what the assistant should call you. Used in greetings and in the assistant's instructions. */
@Composable
fun AccountCard() {
    val context = LocalContext.current
    val api: ConfigApiClient = koinInject()
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(UserProfile.callName(context)) }
    var status by remember { mutableStateOf("") }

    GlassCard("About you") {
        OutlinedTextField(
            name, { name = it; status = "" }, Modifier.fillMaxWidth(),
            label = { Text("What should the assistant call you?") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words)
        )
        Button(onClick = {
            UserProfile.setCallName(context, name)
            scope.launch {
                status = runCatching { api.saveConfig(JsonObject(mapOf("user_name" to JsonPrimitive(name.trim())))) }
                    .fold({ "Saved." }, { "Saved on this phone. The assistant will learn it when its backend is running." })
            }
        }) { Text("Save") }
        if (status.isNotEmpty()) Text(status, color = TextSecondary)
    }
}

/** Accounts signed in on the phone (Google, Microsoft, Samsung, …) that the assistant may use through their apps. */
@Composable
fun ConnectedAccountsCard() {
    val context = LocalContext.current
    val api: ConfigApiClient = koinInject()
    val scope = rememberCoroutineScope()
    var accounts by remember { mutableStateOf(io.pixdroid.feature.chat.UserProfile.accounts(context)) }
    var status by remember { mutableStateOf("") }

    fun save(list: List<LinkedAccount>) {
        accounts = list.distinct()
        io.pixdroid.feature.chat.UserProfile.setAccounts(context, accounts)
        scope.launch {
            runCatching {
                api.saveConfig(JsonObject(mapOf("accounts" to JsonArray(accounts.map { JsonPrimitive(it.label) }))))
            }.onFailure { status = "Saved on this phone. The assistant will see it once its backend is running." }
        }
    }

    // Accounts the phone already knows (Google, Microsoft, Samsung, ...). Sign-in and verification stay on the phone's own screens.
    var onPhone by remember { mutableStateOf<List<LinkedAccount>?>(null) }
    fun loadPhoneAccounts() {
        onPhone = runCatching {
            AccountManager.get(context).accounts
                .map { LinkedAccount(it.name, it.type) }
                .filter { it.provider in setOf("Google", "Microsoft", "Samsung", "Yahoo") }
                .distinct()
                .filter { it !in accounts }
        }.getOrDefault(emptyList())
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) loadPhoneAccounts() else status = "Allow account access to list the accounts on this phone, or use Add on phone."
    }
    val adder = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { loadPhoneAccounts() }

    GlassCard("Connected accounts") {
        Text(
            "Link the accounts that are signed in on this phone. The assistant then uses their apps (Gmail, Outlook, Calendar) for you, so there is nothing to type here.",
            color = TextSecondary
        )
        accounts.forEach { a ->
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text(a.label, color = io.pixdroid.core.ui.theme.TextPrimary)
                TextButton(onClick = { save(accounts - a) }) { Text("Remove") }
            }
        }
        onPhone?.let { list ->
            if (list.isEmpty()) Text("No more accounts found on this phone.", color = TextSecondary)
            list.forEach { a ->
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text(a.label, color = io.pixdroid.core.ui.theme.TextPrimary)
                    TextButton(onClick = { save(accounts + a); loadPhoneAccounts() }) { Text("Link") }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.GET_ACCOUNTS)
                    == android.content.pm.PackageManager.PERMISSION_GRANTED) loadPhoneAccounts()
                else permission.launch(android.Manifest.permission.GET_ACCOUNTS)
            }) { Text("Add account") }
            androidx.compose.material3.OutlinedButton(onClick = {
                runCatching {
                    adder.launch(android.content.Intent(android.provider.Settings.ACTION_ADD_ACCOUNT)
                        .putExtra(android.provider.Settings.EXTRA_ACCOUNT_TYPES, arrayOf("com.google", "com.osp.app.signin")))
                }
            }) { Text("New on phone") }
        }
        if (status.isNotEmpty()) Text(status, color = TextSecondary)
    }
}
