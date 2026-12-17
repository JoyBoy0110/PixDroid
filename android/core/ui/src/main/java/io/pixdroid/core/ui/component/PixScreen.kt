package io.pixdroid.core.ui.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
    content: @Composable ColumnScope.() -> Unit,
) {
    val style = LocalDesignStyle.current
    val large = bigTitle || style == DesignStyle.REFINED || style == DesignStyle.MINIMAL
    val accent = GradientCyan
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DeepBlack)
            .pixBackdrop(style, accent)
    ) {
        if (style == DesignStyle.CLASSIC || style == DesignStyle.GLASS) AuroraBackground()
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    title = { if (!large) Text(title, color = TextPrimary) },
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
                    Column(verticalArrangement = Arrangement.spacedBy(if (large) 14.dp else 12.dp)) {
                        // One UI style: a big left-aligned title under a quiet back arrow.
                        if (large) Text(
                            title, color = TextPrimary, fontSize = 34.sp, fontWeight = FontWeight.SemiBold,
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

/** Card used to group related settings. Looks different in each design style. */
@Composable
fun GlassCard(
    title: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val style = LocalDesignStyle.current
    val palette = LocalPixPalette.current
    when (style) {
        DesignStyle.CLASSIC -> Surface(
            shape = RoundedCornerShape(20.dp),
            color = GlassWhite,
            border = BorderStroke(0.5.dp, GlassBorder),
            modifier = modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, color = NeonCyan)
                content()
            }
        }
        DesignStyle.REFINED -> Surface(
            shape = RoundedCornerShape(28.dp),
            color = palette.card,
            modifier = modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    content()
                }
            }
        }
        DesignStyle.MINIMAL -> Column(
            modifier.fillMaxWidth().padding(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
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
