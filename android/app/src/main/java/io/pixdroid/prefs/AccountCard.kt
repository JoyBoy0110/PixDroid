package io.pixdroid.prefs

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import io.pixdroid.backend.config.ConfigApiClient
import io.pixdroid.core.ui.component.GlassCard
import io.pixdroid.core.ui.theme.TextSecondary
import io.pixdroid.feature.chat.UserProfile
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.koin.compose.koinInject

/** What the assistant should call you. Used in greetings and in the assistant's instructions. */
@Composable
fun CallNameField() {
    val context = LocalContext.current
    val api: ConfigApiClient = koinInject()
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(UserProfile.callName(context)) }
    var status by remember { mutableStateOf("") }

    OutlinedTextField(
        name, { name = it; status = "" }, Modifier.fillMaxWidth(),
        label = { Text("What should the assistant call you?") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words)
    )
    if (name.trim() != UserProfile.callName(context)) {
        Button(onClick = {
            UserProfile.setCallName(context, name)
            scope.launch {
                status = runCatching { api.saveConfig(JsonObject(mapOf("user_name" to JsonPrimitive(name.trim())))) }
                    .fold({ "Saved." }, { "Saved on this phone. The assistant will learn it when its backend is running." })
            }
        }) { Text("Save name") }
    }
    if (status.isNotEmpty()) Text(status, color = TextSecondary)
}

@Composable
fun AccountCard() {
    GlassCard("You") { CallNameField() }
}
