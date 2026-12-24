package io.pixdroid.prefs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.pixdroid.core.ui.component.GlassCard
import io.pixdroid.core.ui.component.MASCOT_PALETTES
import io.pixdroid.core.ui.component.MascotAccessory
import io.pixdroid.core.ui.component.MascotBody
import io.pixdroid.core.ui.component.MascotStyle
import io.pixdroid.core.ui.component.MascotStyleStore
import io.pixdroid.core.ui.component.PixMascot
import io.pixdroid.core.ui.component.PixMood
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextSecondary

/** Pick the pixel character's body, colour and accessory, and the launcher icon. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun CharacterCard(prefs: PixPrefs) {
    val context = LocalContext.current
    var style by remember { mutableStateOf(MascotStyleStore.current) }
    var icon by remember { mutableStateOf(prefs.appIcon) }
    var note by remember { mutableStateOf("") }

    fun setStyle(s: MascotStyle) {
        style = s
        MascotStyleStore.current = s
        prefs.mascotPalette = s.paletteId
        prefs.mascotAccessory = s.accessory.id
        prefs.mascotBody = s.body.id
        io.pixdroid.widget.PixChatWidget.updateAll(context)
        io.pixdroid.widget.PixDailyWidget.updateAll(context)
    }

    GlassCard("Pixel character") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            PixMascot(size = 110.dp, mood = PixMood.Happy)
        }
        Text("Body", color = TextSecondary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MascotBody.entries.forEach { b ->
                Column(
                    Modifier.clip(RoundedCornerShape(14.dp))
                        .border(if (style.body == b) 2.dp else 0.dp, Color.White, RoundedCornerShape(14.dp))
                        .clickable { setStyle(style.copy(body = b)) }
                        .padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    PixMascot(size = 48.dp, animated = false, style = style.copy(body = b, accessory = MascotAccessory.None))
                    Text(b.label, color = TextPrimary, style = androidx.compose.material3.MaterialTheme.typography.labelSmall)
                }
            }
        }
        Text("Colour", color = TextSecondary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MASCOT_PALETTES.forEach { p ->
                Box(
                    Modifier.size(38.dp).clip(CircleShape)
                        .background(Brush.verticalGradient(listOf(p.top, p.bottom)))
                        .border(if (style.paletteId == p.id) 3.dp else 0.dp, Color.White, CircleShape)
                        .clickable { setStyle(style.copy(paletteId = p.id)) }
                )
            }
        }
        Text("Accessory", color = TextSecondary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MascotAccessory.entries.forEach { a ->
                FilterChip(selected = style.accessory == a, onClick = { setStyle(style.copy(accessory = a)) }, label = { Text(a.label) })
            }
        }
        Text("Shown in chat, on the overlay and everywhere the character appears.", color = TextSecondary)
    }

    GlassCard("App icon") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            APP_ICONS.forEach { choice ->
                Column(
                    Modifier.clip(RoundedCornerShape(14.dp))
                        .border(if (icon == choice.id) 2.dp else 0.dp, Color.White, RoundedCornerShape(14.dp))
                        .clickable {
                            icon = choice.id
                            prefs.appIcon = choice.id
                            runCatching { AppIcons.apply(context, choice.id) }
                                .onSuccess { note = "Icon changed. Your launcher may take a few seconds to show it." }
                                .onFailure { note = "Could not change the icon: ${it.message}" }
                        }
                        .padding(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xFF0B1030)),
                        contentAlignment = Alignment.Center,
                    ) {
                        PixMascot(size = 44.dp, animated = false, style = MascotStyle(choice.paletteId, MascotAccessory.fromId(choice.accessoryId)))
                    }
                    Text(choice.label, color = TextPrimary, style = androidx.compose.material3.MaterialTheme.typography.labelSmall)
                }
            }
        }
        if (note.isNotEmpty()) Text(note, color = TextSecondary)
    }
}
