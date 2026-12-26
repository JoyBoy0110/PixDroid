package io.pixdroid.prefs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/** Asks for one line of text, or two when [second] is given. Save is off while a needed field is blank. */
@Composable
internal fun TextDialog(
    title: String,
    label: String,
    initial: String = "",
    second: String? = null,
    allowBlank: Boolean = false,
    max: Int = 60,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
) {
    var a by remember { mutableStateOf(initial) }
    var b by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(a, { a = it.take(max) }, singleLine = true, label = { Text(label) }, modifier = Modifier.fillMaxWidth())
                if (second != null) OutlinedTextField(b, { b = it.take(1200) }, minLines = 3, label = { Text(second) }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(enabled = (allowBlank || a.isNotBlank()) && (second == null || b.isNotBlank()), onClick = {
                onSave(a.trim(), b.trim()); onDismiss()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** A multiple-choice list; every tap applies at once. */
@Composable
internal fun ChecklistDialog(
    title: String,
    options: List<Pair<String, String>>,
    selected: Set<String>,
    onDismiss: () -> Unit,
    onToggle: (String) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                options.forEach { (id, label) ->
                    Row(
                        Modifier.fillMaxWidth().toggleable(value = id in selected, role = Role.Checkbox) { onToggle(id) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = id in selected, onCheckedChange = null, modifier = Modifier.padding(vertical = 12.dp))
                        Text(label, modifier = Modifier.padding(start = 12.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}
