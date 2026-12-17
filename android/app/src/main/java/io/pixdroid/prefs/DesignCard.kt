package io.pixdroid.prefs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.pixdroid.core.ui.component.GlassCard
import io.pixdroid.core.ui.theme.DesignStyle
import io.pixdroid.core.ui.theme.LocalPixPalette
import io.pixdroid.core.ui.theme.NeonCyan
import io.pixdroid.core.ui.theme.PixPalette
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextSecondary

/** Choose the overall look of the app, each shown as a small live preview. */
@Composable
fun DesignCard(prefs: PixPrefs) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var chosen by remember { mutableStateOf(DesignStyle.fromId(prefs.designStyle)) }
    GlassCard("Design") {
        Text("Pick how PixDroid looks. It applies to every screen and to the chat.", color = TextSecondary)
        DesignStyle.entries.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { st ->
                    StyleTile(st, selected = chosen == st, modifier = Modifier.weight(1f)) {
                        chosen = st; prefs.designStyle = st.id
                        io.pixdroid.widget.refreshWidgets(context)
                    }
                }
            }
        }
    }
}

@Composable
private fun StyleTile(style: DesignStyle, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val cur = LocalPixPalette.current
    val p = remember(cur.dark, cur.accent, style) { PixPalette.of(cur.dark, cur.accent, style) }
    val accent = NeonCyan
    Column(modifier.clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // A tiny mock screen drawn with the style's own colours.
        Box(
            Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(18.dp))
                .background(p.background)
                .border(if (selected) 2.dp else 0.5.dp, if (selected) accent else TextSecondary.copy(alpha = 0.3f), RoundedCornerShape(18.dp))
        ) {
            if (style == DesignStyle.GLASS) {
                Box(Modifier.fillMaxWidth().height(96.dp).background(Brush.linearGradient(listOf(Color(0x6622D3EE), Color(0x66A855F7), Color(0x66EC4899)))))
            }
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.width(34.dp).height(7.dp).clip(RoundedCornerShape(4.dp)).background(p.textPrimary.copy(alpha = 0.85f)))
                repeat(2) {
                    val card = Modifier.fillMaxWidth().height(22.dp)
                    when (style) {
                        DesignStyle.MINIMAL -> Box(card.border(0.dp, Color.Transparent).background(Color.Transparent)) {
                            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(1.dp).background(p.glassBorder))
                            Box(Modifier.align(Alignment.CenterStart).width(48.dp).height(5.dp).clip(RoundedCornerShape(3.dp)).background(accent))
                        }
                        DesignStyle.GLASS -> Box(card.clip(RoundedCornerShape(11.dp)).background(Color.White.copy(alpha = 0.22f)).border(1.dp, Color.White.copy(alpha = 0.55f), RoundedCornerShape(11.dp)))
                        DesignStyle.REFINED -> Box(card.clip(RoundedCornerShape(14.dp)).background(p.card)) {
                            Box(Modifier.padding(5.dp).width(12.dp).height(12.dp).clip(RoundedCornerShape(4.dp)).background(accent))
                        }
                        DesignStyle.CLASSIC -> Box(card.clip(RoundedCornerShape(8.dp)).background(p.glass).border(0.5.dp, p.glassBorder, RoundedCornerShape(8.dp)))
                    }
                }
            }
        }
        Text(style.label, color = TextPrimary, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
        Text(style.blurb, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
    }
}
