package io.pixdroid.feature.chat.component

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import io.pixdroid.core.ui.theme.DesignStyle
import io.pixdroid.core.ui.theme.PixPalette
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class EventCardFillTest {
    @Test
    fun `event card text is readable in every style`() {
        for (style in DesignStyle.entries) for (dark in listOf(true, false)) for (past in listOf(true, false)) {
            val p = PixPalette.of(dark, Color(0xFF00D4FF), style)
            val fill = eventCardFill(p.card, past).compositeOver(p.background).luminance()
            val text = p.textPrimary.luminance()
            val ratio = (maxOf(fill, text) + 0.05f) / (minOf(fill, text) + 0.05f)
            assertTrue(ratio >= 4.5f, "$style dark=$dark past=$past: $ratio")
        }
    }
}
