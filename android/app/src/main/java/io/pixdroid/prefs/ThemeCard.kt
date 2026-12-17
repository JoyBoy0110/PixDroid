package io.pixdroid.prefs

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import io.pixdroid.core.ui.component.GlassCard
import io.pixdroid.core.ui.theme.AccentPresets
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextTertiary

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ThemeCard(prefs: PixPrefs) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var mode by remember { mutableStateOf(prefs.themeMode) }
    var accent by remember { mutableStateOf(prefs.themeAccent) }
    var hex by remember { mutableStateOf(if (accent.startsWith("#")) accent else "") }
    val hexColor = AccentPresets.parseHex(hex)

    GlassCard("Theme") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("system" to "System", "light" to "Light", "dark" to "Dark").forEach { (id, label) ->
                FilterChip(selected = mode == id, onClick = { mode = id; prefs.themeMode = id; io.pixdroid.widget.refreshWidgets(context) }, label = { Text(label) })
            }
        }
        Text("Accent colour", color = TextPrimary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            AccentPresets.presets.forEach { (id, color) ->
                Swatch(color = color, selected = accent == id) { accent = id; prefs.themeAccent = id; io.pixdroid.widget.refreshWidgets(context) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                FilterChip(
                    selected = accent == AccentPresets.DYNAMIC,
                    onClick = { accent = AccentPresets.DYNAMIC; prefs.themeAccent = AccentPresets.DYNAMIC },
                    label = { Text("Wallpaper (Material You)") }
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = hex,
                onValueChange = { hex = it.take(7) },
                label = { Text("Custom hex, e.g. #FF8800") },
                singleLine = true,
                isError = hex.isNotEmpty() && hexColor == null,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                enabled = hexColor != null,
                onClick = {
                    val normal = "#" + hex.trim().removePrefix("#").uppercase()
                    accent = normal; prefs.themeAccent = normal
                }
            ) { Text("Use") }
        }
        Text("Light mode deepens very bright accents so text stays readable.", color = TextTertiary,
            style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Swatch(color: androidx.compose.ui.graphics.Color, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(color)
            .border(if (selected) 3.dp else 1.dp, if (selected) TextPrimary else TextTertiary, CircleShape)
            .clickable(onClick = onClick)
    ) {}
}
