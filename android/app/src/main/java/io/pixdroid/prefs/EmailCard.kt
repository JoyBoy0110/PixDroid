package io.pixdroid.prefs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import io.pixdroid.backend.config.ConfigApiClient
import io.pixdroid.core.ui.component.GlassCard
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextSecondary
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.koin.compose.koinInject

private data class MailProvider(val label: String, val host: String, val port: Int, val hint: String)

private val MAIL_PROVIDERS = listOf(
    MailProvider("Gmail", "smtp.gmail.com", 587, "Turn on 2-step verification, then create an App password at myaccount.google.com/apppasswords and paste it here."),
    MailProvider("Outlook", "smtp-mail.outlook.com", 587, "Use your Outlook password, or an app password if you use 2-step verification."),
    MailProvider("Yahoo", "smtp.mail.yahoo.com", 587, "Create an app password in Yahoo Account Security."),
    MailProvider("Other", "", 587, "Your provider's SMTP server and port (587 or 465)."),
)

/** Where send_email sends from: the user's own mail account. The password stays on the phone and in the backend, never in the chat. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun EmailCard() {
    val api: ConfigApiClient = koinInject()
    val scope = rememberCoroutineScope()
    var provider by remember { mutableStateOf(MAIL_PROVIDERS[0]) }
    var host by remember { mutableStateOf(MAIL_PROVIDERS[0].host) }
    var port by remember { mutableStateOf("587") }
    var address by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var configured by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        runCatching { api.getEmail() }.onSuccess { o ->
            configured = o["configured"]?.jsonPrimitive?.booleanOrNull == true
            address = o["username"]?.jsonPrimitive?.content.orEmpty()
            val h = o["host"]?.jsonPrimitive?.content.orEmpty()
            if (h.isNotEmpty()) {
                host = h
                port = (o["port"]?.jsonPrimitive?.intOrNull ?: 587).toString()
                provider = MAIL_PROVIDERS.firstOrNull { it.host == h } ?: MAIL_PROVIDERS.last()
            }
        }
    }

    fun body() = JsonObject(
        mapOf(
            "host" to JsonPrimitive(host.trim()),
            "port" to JsonPrimitive(port.toIntOrNull() ?: 587),
            "username" to JsonPrimitive(address.trim()),
            "password" to JsonPrimitive(password),
            "from" to JsonPrimitive(""),
        )
    )

    GlassCard("Email (send and read for me)") {
        Text(
            "Lets PixDroid send email from your own account (\"send an email to…\") and read your recent inbox (\"go through my mails, what is important?\", \"add my appointments to the calendar\"). Reading is read-only and needs IMAP switched on in your mail settings. " +
                if (configured) "A mail account is set up." else "Not set up yet.",
            color = TextPrimary
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MAIL_PROVIDERS.forEach { p ->
                FilterChip(selected = provider == p, onClick = {
                    provider = p; if (p.host.isNotEmpty()) host = p.host; port = p.port.toString()
                }, label = { Text(p.label) })
            }
        }
        Text(provider.hint, color = TextSecondary)
        OutlinedTextField(address, { address = it }, Modifier.fillMaxWidth(), label = { Text("Your email address") }, singleLine = true)
        OutlinedTextField(
            password, { password = it }, Modifier.fillMaxWidth(),
            label = { Text(if (configured) "App password (leave blank to keep the saved one)" else "App password") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        )
        if (provider.label == "Other") {
            OutlinedTextField(host, { host = it }, Modifier.fillMaxWidth(), label = { Text("SMTP server") }, singleLine = true)
            OutlinedTextField(port, { port = it.filter(Char::isDigit).take(5) }, Modifier.fillMaxWidth(), label = { Text("Port") }, singleLine = true)
        }
        if (status.isNotEmpty()) Text(status, color = TextSecondary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !busy && address.isNotBlank() && host.isNotBlank() && (password.isNotBlank() || configured), onClick = {
                busy = true; status = "Saving…"
                scope.launch {
                    runCatching { api.saveEmail(body()) }
                        .onSuccess { configured = it["configured"]?.jsonPrimitive?.booleanOrNull == true; password = ""; status = "Saved." }
                        .onFailure { status = "Could not save: ${it.message}" }
                    busy = false
                }
            }) { Text("Save") }
            OutlinedButton(enabled = !busy && configured, onClick = {
                busy = true; status = "Sending a test to $address…"
                scope.launch {
                    runCatching { api.testEmail("") }
                        .onSuccess { status = "Test sent. Check your inbox." }
                        .onFailure { status = "Test failed: ${it.message}" }
                    busy = false
                }
            }) { Text("Send me a test") }
        }
    }
}
