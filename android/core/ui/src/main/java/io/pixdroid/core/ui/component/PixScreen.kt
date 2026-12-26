package io.pixdroid.core.ui.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Alignment
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.shadow
import io.pixdroid.core.ui.theme.DeepBlack
import io.pixdroid.core.ui.theme.DesignStyle
import io.pixdroid.core.ui.theme.LocalDesignStyle
import io.pixdroid.core.ui.theme.LocalPixPalette
import io.pixdroid.core.ui.theme.AccentPink
import io.pixdroid.core.ui.theme.ElectricPurple
import io.pixdroid.core.ui.theme.GlassBorder
import io.pixdroid.core.ui.theme.GlassWhite
import io.pixdroid.core.ui.theme.GradientCyan
import io.pixdroid.core.ui.theme.GradientPurple
import io.pixdroid.core.ui.theme.NeonCyan
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextSecondary
import com.composables.icons.lucide.R as LucideR

/** Full-screen scaffold with PixDroid's ambient background and a back button. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PixScreen(
    title: String,
    onBack: () -> Unit,
    actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
    bigTitle: Boolean = false,
    wash: Color? = null,
    header: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val style = LocalDesignStyle.current
    val accent = GradientCyan
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DeepBlack)
            .pixBackdrop(style, accent)
            .then(if (wash == null) Modifier else Modifier.pixWash(style, wash))
    ) {
        if (style == DesignStyle.CLASSIC || style == DesignStyle.GLASS) AuroraBackground()
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    title = {},
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                painterResource(LucideR.drawable.lucide_ic_arrow_left),
                                contentDescription = null,
                                tint = TextSecondary,
                            )
                        }
                    },
                    actions = actions,
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                )
            },
        ) { padding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        header()
                        // One UI style: a big left-aligned title under a quiet back arrow.
                        Text(
                            title, color = TextPrimary, fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = 6.dp, top = 4.dp, bottom = 10.dp),
                        )
                        content()
                    }
                }
            }
        }
    }
}

/** Backdrop of a style: the classic corner glows, vivid colour pools for liquid glass, nothing for the flat styles. */
fun Modifier.pixBackdrop(style: DesignStyle, accent: Color): Modifier = when (style) {
    DesignStyle.CLASSIC -> this.drawBehind {
        drawCircle(
            Brush.radialGradient(
                listOf(accent.copy(alpha = 0.08f), Color.Transparent),
                center = Offset(size.width * 0.15f, size.height * 0.08f), radius = size.width * 0.8f,
            )
        )
        drawCircle(
            Brush.radialGradient(
                listOf(GradientPurple.copy(alpha = 0.08f), Color.Transparent),
                center = Offset(size.width * 0.9f, size.height * 0.95f), radius = size.width * 0.7f,
            )
        )
    }
    DesignStyle.GLASS -> this.drawBehind {
        // Colour pools behind the panes: that is what gives glass something to refract.
        fun pool(c: Color, x: Float, y: Float, r: Float, a: Float) = drawCircle(
            Brush.radialGradient(listOf(c.copy(alpha = a), Color.Transparent), center = Offset(size.width * x, size.height * y), radius = size.width * r),
            radius = size.width * r, center = Offset(size.width * x, size.height * y),
        )
        pool(accent, 0.10f, 0.08f, 0.85f, 0.38f)
        pool(ElectricPurple, 0.95f, 0.38f, 0.75f, 0.34f)
        pool(AccentPink, 0.20f, 0.92f, 0.80f, 0.30f)
    }
    else -> this
}

/** A colour wash (the time of day) in the manner of each style. Minimal stays plain. */
private fun Modifier.pixWash(style: DesignStyle, c: Color): Modifier = when (style) {
    DesignStyle.CLASSIC -> this.drawBehind {
        val r = size.width * 1.4f
        drawRect(Brush.radialGradient(listOf(c.copy(alpha = 0.55f), Color.Transparent), center = Offset(size.width * 0.15f, 0f), radius = r))
    }
    DesignStyle.REFINED -> this.background(c.copy(alpha = 0.20f))
    DesignStyle.GLASS -> this.background(Brush.verticalGradient(listOf(c.copy(alpha = 0.75f), c.copy(alpha = 0.25f), Color.Transparent)))
    DesignStyle.MINIMAL -> this
}

/** Card used to group related settings. Looks different in each design style. */
@Composable
fun GlassCard(
    title: String? = null,
    modifier: Modifier = Modifier,
    flush: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val style = LocalDesignStyle.current
    val palette = LocalPixPalette.current
    val gap = if (flush) 0.dp else 10.dp
    val inside = if (flush) Modifier else Modifier.padding(horizontal = 20.dp, vertical = 18.dp)
    when (style) {
        DesignStyle.CLASSIC -> Surface(
            shape = RoundedCornerShape(24.dp),
            color = palette.card,
            modifier = modifier.fillMaxWidth(),
        ) {
            Column(if (flush) Modifier else Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(gap)) {
                if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, color = NeonCyan)
                content()
            }
        }
        DesignStyle.REFINED -> Surface(
            shape = RoundedCornerShape(28.dp),
            color = palette.card,
            modifier = modifier.fillMaxWidth(),
        ) {
            Column(inside, verticalArrangement = Arrangement.spacedBy(gap)) {
                if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                content()
            }
        }
        DesignStyle.GLASS -> {
            val shape = RoundedCornerShape(28.dp)
            val rim = Brush.linearGradient(listOf(palette.glassBorder, palette.glassBorder.copy(alpha = 0.10f), palette.glassBorder.copy(alpha = 0.45f)))
            val sheen = Brush.verticalGradient(listOf(Color.White.copy(alpha = if (palette.dark) 0.16f else 0.55f), Color.Transparent))
            Box(
                modifier
                    .fillMaxWidth()
                    .shadow(18.dp, shape, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.25f))
                    .background(palette.glass, shape)
                    .background(sheen, shape)
                    .border(BorderStroke(1.dp, rim), shape)
            ) {
                Column(inside, verticalArrangement = Arrangement.spacedBy(gap)) {
                    if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    content()
                }
            }
        }
        DesignStyle.MINIMAL -> Column(
            modifier.fillMaxWidth().padding(vertical = if (flush) 0.dp else 10.dp),
            verticalArrangement = Arrangement.spacedBy(if (flush) 0.dp else 8.dp),
        ) {
            if (title != null) Text(title, style = MaterialTheme.typography.titleSmall, color = NeonCyan, fontWeight = FontWeight.SemiBold)
            content()
            androidx.compose.material3.HorizontalDivider(color = palette.glassBorder, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

/**
 * A floating panel (the assistant overlay's answer card and control row). It floats over other apps, so every
 * style keeps a mostly opaque body; only the finish differs.
 */
@Composable
fun Modifier.pixPanel(shape: androidx.compose.ui.graphics.Shape): Modifier {
    val style = LocalDesignStyle.current
    val p = LocalPixPalette.current
    return when (style) {
        DesignStyle.CLASSIC -> this.background(if (p.dark) Color(0xF2141428) else Color(0xF5FFFFFF), shape)
        DesignStyle.REFINED -> this.background(if (p.dark) Color(0xFA1D1E25) else Color(0xFAFFFFFF), shape)
        DesignStyle.GLASS -> this
            .shadow(16.dp, shape, ambientColor = Color.Black.copy(alpha = 0.3f), spotColor = Color.Black.copy(alpha = 0.3f))
            .background(if (p.dark) Color(0xD01B1C3A) else Color(0xD0FFFFFF), shape)
            .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = if (p.dark) 0.18f else 0.6f), Color.Transparent)), shape)
            .border(BorderStroke(1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = 0.7f), Color.White.copy(alpha = 0.12f), Color.White.copy(alpha = 0.45f)))), shape)
        DesignStyle.MINIMAL -> this
            .background(if (p.dark) Color(0xFF0E0E0E) else Color(0xFFF5F5F7), shape)
            .border(BorderStroke(0.5.dp, p.glassBorder), shape)
    }
}

/** A group of settings rows on one card, with an optional small label above it. */
@Composable
fun SettingsGroup(label: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (label != null) Text(label, color = TextSecondary, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 8.dp))
        GlassCard(flush = true, content = content)
    }
}

/** Icon block, title, one quiet line, and a chevron. The whole row is the button. */
@Composable
fun SettingsRow(icon: Int, block: Color, title: String, subtitle: String, divider: Boolean = false, onClick: () -> Unit) {
    if (divider) HorizontalDivider(Modifier.padding(start = 70.dp), color = LocalPixPalette.current.line)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(40.dp).background(block, RoundedCornerShape(11.dp)), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), contentDescription = null, tint = Color(0xFF0B1030), modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp)
        }
        Icon(painterResource(LucideR.drawable.lucide_ic_chevron_right), contentDescription = null, tint = TextSecondary, modifier = Modifier.size(20.dp))
    }
}

/** One-of-a-few choice as a segmented switch. [options] are value to label. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PixSegmented(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    val palette = LocalPixPalette.current
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, (value, label) ->
            SegmentedButton(
                selected = selected == value,
                onClick = { onSelect(value) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = palette.accent, activeContentColor = palette.onAccent,
                    inactiveContainerColor = palette.fill, inactiveContentColor = TextPrimary,
                    activeBorderColor = Color.Transparent, inactiveBorderColor = Color.Transparent,
                ),
                icon = {},
            ) { Text(label, fontSize = 13.sp, textAlign = TextAlign.Center, maxLines = 2) }
        }
    }
}

/** A settings line without an icon: title, one quiet line, and whatever sits at the end. */
@Composable
fun PlainRow(
    title: String,
    subtitle: String? = null,
    divider: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    end: @Composable () -> Unit = {
        if (onClick != null) Icon(painterResource(LucideR.drawable.lucide_ic_chevron_right), contentDescription = null, tint = TextSecondary, modifier = Modifier.size(20.dp))
    },
) {
    if (divider) HorizontalDivider(Modifier.padding(start = 18.dp), color = LocalPixPalette.current.line)
    Row(
        modifier.fillMaxWidth().then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick))
            .heightIn(min = 60.dp).padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            if (!subtitle.isNullOrEmpty()) Text(subtitle, color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp)
        }
        end()
    }
}

/** A settings line with a switch; the whole line toggles it. */
@Composable
fun SwitchRow(title: String, subtitle: String? = null, checked: Boolean, divider: Boolean = true, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    PlainRow(
        title, subtitle, divider,
        modifier = Modifier.toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        end = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
    )
}

/** A one-of-a-few choice inside a settings group. */
@Composable
fun ChoiceRow(label: String, options: List<Pair<String, String>>, selected: String, divider: Boolean = true, onSelect: (String) -> Unit) {
    if (divider) HorizontalDivider(Modifier.padding(start = 18.dp), color = LocalPixPalette.current.line)
    Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp))
        PixSegmented(options, selected, onSelect)
    }
}
