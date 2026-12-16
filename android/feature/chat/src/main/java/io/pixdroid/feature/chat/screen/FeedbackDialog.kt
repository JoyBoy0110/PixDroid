package io.pixdroid.feature.chat.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.pixdroid.feature.chat.R

/** Shown after a thumbs-down: pick what went wrong, add a note, and send the report to Claude. */
@Composable
fun FeedbackDialog(
    onDismiss: () -> Unit,
    onSave: (reason: String, note: String) -> Unit,
    onSend: (reason: String, note: String, includeDebug: Boolean) -> Unit,
    debugAvailable: Boolean = false
) {
    val reasons = stringArrayResource(R.array.feedback_reasons)
    var selected by remember { mutableIntStateOf(0) }
    var note by remember { mutableStateOf("") }
    var includeDebug by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = { onSave(reasons[selected], note) },
        title = { Text(stringResource(R.string.feedback_title)) },
        text = {
            Column {
                reasons.forEachIndexed { i, label ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { selected = i }
                    ) {
                        RadioButton(selected = selected == i, onClick = { selected = i })
                        Text(label)
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text(stringResource(R.string.feedback_note)) },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                )
                if (debugAvailable) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { includeDebug = !includeDebug }
                    ) {
                        androidx.compose.material3.Checkbox(checked = includeDebug, onCheckedChange = { includeDebug = it })
                        Text(stringResource(R.string.feedback_include_debug))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSend(reasons[selected], note, debugAvailable && includeDebug) }) { Text(stringResource(R.string.feedback_send)) }
        },
        dismissButton = { TextButton(onClick = { onSave(reasons[selected], note) }) { Text(stringResource(R.string.feedback_skip)) } },
    )
}
