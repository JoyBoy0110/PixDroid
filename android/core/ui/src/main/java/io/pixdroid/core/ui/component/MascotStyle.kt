package io.pixdroid.core.ui.component

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/** Body colours of the pixel character. Ids are stored in preferences, so never rename them. */
data class MascotPalette(val id: String, val name: String, val top: Color, val bottom: Color, val depth: Color, val glow: Color)

/** Body shapes. [face] is the visor's top and [head] the top of the head, both on the 100x100 grid. Ids are stored in preferences. */
enum class MascotBody(val id: String, val label: String, val face: Float, val head: Float) {
    Pix("pix", "Pix", 38f, 14f), Neko("neko", "Neko", 41f, 14f), Orbit("orbit", "Orbit", 38f, 13f),
    Sprout("sprout", "Sprout", 45f, 28f), Nimbus("nimbus", "Nimbus", 44f, 14f), Bolt("bolt", "Bolt", 38f, 17f),
    Helmet("helmet", "Helmet", 42f, 12f), Visor("visor", "Visor", 38f, 28f), Lifted("lifted", "Lifted", 52f, 22f);

    companion object {
        fun fromId(id: String?): MascotBody = entries.firstOrNull { it.id == id } ?: Pix
    }
}

enum class MascotAccessory(val id: String, val label: String) {
    None("none", "None"), Cap("cap", "Cap"), Glasses("glasses", "Glasses"), Antenna("antenna", "Antenna"),
    Headphones("headphones", "Headphones"), Crown("crown", "Crown"), Bow("bow", "Bow");

    companion object {
        fun fromId(id: String?): MascotAccessory = entries.firstOrNull { it.id == id } ?: None
    }
}

val MASCOT_PALETTES = listOf(
    MascotPalette("cyan", "Cyan", Color(0xFF86EBFF), Color(0xFF00BDEB), Color(0xFF0086B8), Color(0xFF22D3EE)),
    MascotPalette("pink", "Pink", Color(0xFFFFC2E0), Color(0xFFFF4FA3), Color(0xFFC2347A), Color(0xFFFF6BB5)),
    MascotPalette("mint", "Mint", Color(0xFFC2FFE0), Color(0xFF2FE0A0), Color(0xFF1B9E72), Color(0xFF34E5A8)),
    MascotPalette("sunset", "Sunset", Color(0xFFFFD9A0), Color(0xFFFF7A45), Color(0xFFC24E1F), Color(0xFFFF8A5B)),
    MascotPalette("violet", "Violet", Color(0xFFD9C2FF), Color(0xFF8B5CFF), Color(0xFF5B35C2), Color(0xFF9F7BFF)),
    MascotPalette("gold", "Gold", Color(0xFFFFF3A8), Color(0xFFFFC21F), Color(0xFFC28F00), Color(0xFFFFD34D)),
    MascotPalette("graphite", "Graphite", Color(0xFFE3E8F1), Color(0xFF8590A5), Color(0xFF4A5263), Color(0xFFA7B2C7)),
    MascotPalette("white", "White", Color(0xFFFFFFFF), Color(0xFFC9D6F5), Color(0xFF8C9CC9), Color(0xFFDDE6FF)),
)

fun mascotPalette(id: String?): MascotPalette = MASCOT_PALETTES.firstOrNull { it.id == id } ?: MASCOT_PALETTES[0]

data class MascotStyle(
    val paletteId: String = "cyan",
    val accessory: MascotAccessory = MascotAccessory.None,
    val body: MascotBody = MascotBody.Pix,
) {
    val palette: MascotPalette get() = mascotPalette(paletteId)
}

/** The character the user picked. Every PixMascot reads this unless given a style explicitly. */
object MascotStyleStore {
    var current by mutableStateOf(MascotStyle())
}
