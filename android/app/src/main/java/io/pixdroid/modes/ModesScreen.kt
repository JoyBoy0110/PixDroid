package io.pixdroid.modes

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.pixdroid.core.data.remote.AssistantModeSource
import io.pixdroid.core.ui.component.GlassCard
import io.pixdroid.core.ui.component.PixScreen
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextSecondary
import io.pixdroid.prefs.TOOL_CATEGORIES
import java.util.UUID

private val LABELS = mapOf(
    ConditionType.CAR to "Android Auto / car mode",
    ConditionType.BLUETOOTH to "Bluetooth device",
    ConditionType.SPEED_ABOVE to "Faster than",
    ConditionType.SPEED_BELOW to "Slower than",
    ConditionType.SAMSUNG to "Samsung mode or routine",
    ConditionType.DND to "Do Not Disturb",
    ConditionType.CHARGING to "Charging",
    ConditionType.HEADPHONES to "Headphones",
    ConditionType.TIME to "Time window",
)

private val VALUE_HINTS = mapOf(
    ConditionType.BLUETOOTH to "Part of the device name",
    ConditionType.SPEED_ABOVE to "km/h",
    ConditionType.SPEED_BELOW to "km/h",
    ConditionType.SAMSUNG to "Name of the mode or routine",
    ConditionType.TIME to "22:00-06:30",
)

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ModesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember { ModeStore(context) }
    var modes by remember { mutableStateOf(store.modes) }
    var manual by remember { mutableStateOf(store.manual) }
    var open by remember { mutableStateOf<String?>(null) }
    var seen by remember { mutableStateOf<String?>(null) }
    var samsungNames by remember { mutableStateOf<List<String>>(emptyList()) }
    val location = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    fun save(updated: List<Mode>) {
        modes = updated
        store.modes = updated
        ModeShortcuts.publish(context)
        AssistantModeSource.refresh()
    }

    fun update(mode: Mode) = save(modes.map { if (it.id == mode.id) mode else it })

    fun choose(value: String) {
        manual = value
        store.manual = value
        AssistantModeSource.refresh()
    }

    PixScreen(title = "Assistant modes", onBack = onBack) {
        GlassCard("Mode now") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(manual == ModeEvaluator.AUTO, { choose(ModeEvaluator.AUTO) }, { Text("Automatic") })
                FilterChip(manual == ModeEvaluator.OFF, { choose(ModeEvaluator.OFF) }, { Text("No mode") })
                modes.forEach { m -> FilterChip(manual == m.id, { choose(m.id) }, { Text(m.name) }) }
            }
            OutlinedButton(onClick = {
                val phone = PhoneSignals(context)
                val picked = ModeEvaluator.pick(modes, manual, phone)?.name ?: "no mode"
                seen = "${phone.describe()}\nActive: $picked"
            }) { Text("What does the phone see now?") }
            seen?.let { Text(it, color = TextSecondary, style = MaterialTheme.typography.bodySmall) }
        }

        modes.forEach { mode ->
            GlassCard(mode.name) {
                SwitchRow("Switch on automatically", mode.auto) { on ->
                    if (on && mode.rule.anyGroup.plus(mode.rule.conditions).any { it.type.name.startsWith("SPEED") }) {
                        location.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                    }
                    update(mode.copy(auto = on))
                }
                TextButton(onClick = {
                    open = if (open == mode.id) null else mode.id
                    if (samsungNames.isEmpty()) samsungNames = PhoneSignals(context).samsungRoutines().map { it.first }
                }) { Text(if (open == mode.id) "Close" else "Edit") }
                if (open == mode.id) {
                    OutlinedTextField(
                        mode.name, { update(mode.copy(name = it)) },
                        label = { Text("Name") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    )
                    Text("Turns on when", color = TextPrimary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(mode.rule.matchAll, { update(mode.copy(rule = mode.rule.copy(matchAll = true))) }, { Text("All of these") })
                        FilterChip(!mode.rule.matchAll, { update(mode.copy(rule = mode.rule.copy(matchAll = false))) }, { Text("Any of these") })
                    }
                    ConditionList(mode.rule.conditions, samsungNames) { update(mode.copy(rule = mode.rule.copy(conditions = it))) }
                    Text("Plus at least one of this group (optional)", color = TextPrimary)
                    ConditionList(mode.rule.anyGroup, samsungNames) { update(mode.copy(rule = mode.rule.copy(anyGroup = it))) }

                    Text("What changes", color = TextPrimary)
                    SwitchRow("Read replies aloud", mode.readAloud) { update(mode.copy(readAloud = it)) }
                    SwitchRow("I can't look at the screen", mode.screenFree) { update(mode.copy(screenFree = it)) }
                    OutlinedTextField(
                        mode.tone, { update(mode.copy(tone = it)) },
                        label = { Text("Tone and expertise") }, modifier = Modifier.fillMaxWidth(), minLines = 2,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("shorter" to "Shorter answers", "" to "Normal", "longer" to "Longer answers").forEach { (v, label) ->
                            FilterChip(mode.length == v, { update(mode.copy(length = v)) }, { Text(label) })
                        }
                    }
                    OutlinedTextField(
                        mode.model, { update(mode.copy(model = it)) },
                        label = { Text("Try this saved model first (optional)") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                    )
                    Text("Switch off in this mode", color = TextPrimary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TOOL_CATEGORIES.forEach { c ->
                            val off = c.key in mode.off
                            FilterChip(off, { update(mode.copy(off = if (off) mode.off - c.key else mode.off + c.key)) }, { Text(c.title) })
                        }
                    }
                    TextButton(onClick = {
                        if (manual == mode.id) choose(ModeEvaluator.AUTO)
                        save(modes.filterNot { it.id == mode.id })
                    }) { Text("Delete this mode") }
                }
            }
        }

        Button(onClick = {
            val mode = Mode(id = UUID.randomUUID().toString(), name = "New mode")
            save(modes + mode)
            open = mode.id
        }) { Text("Add a mode") }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = TextPrimary)
        Switch(checked, onChange)
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ConditionList(items: List<Condition>, samsungNames: List<String>, onChange: (List<Condition>) -> Unit) {
    var adding by remember { mutableStateOf(false) }
    items.forEachIndexed { i, c ->
        fun set(value: String) = onChange(items.mapIndexed { j, old -> if (i == j) old.copy(value = value) else old })
        val hint = VALUE_HINTS[c.type]
        if (hint == null) {
            Text("• ${LABELS.getValue(c.type)}", color = TextPrimary)
        } else {
            OutlinedTextField(
                c.value, ::set,
                label = { Text("${LABELS.getValue(c.type)}: $hint") },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
            )
            if (c.type == ConditionType.SAMSUNG) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    samsungNames.forEach { name -> FilterChip(c.value == name, { set(name) }, { Text(name) }) }
                }
            }
        }
        TextButton(onClick = { onChange(items.filterIndexed { j, _ -> j != i }) }) { Text("Remove") }
    }
    if (adding) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ConditionType.entries.forEach { type ->
                FilterChip(false, { adding = false; onChange(items + Condition(type)) }, { Text(LABELS.getValue(type)) })
            }
        }
    } else {
        OutlinedButton(onClick = { adding = true }) { Text("Add condition") }
    }
}
