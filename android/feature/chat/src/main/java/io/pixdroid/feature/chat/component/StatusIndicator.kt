package io.pixdroid.feature.chat.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.pixdroid.core.ui.theme.NeonCyan
import io.pixdroid.core.ui.theme.TextSecondary

@Composable
fun StatusIndicator(
    label: String?,
    modifier: Modifier = Modifier,
    steps: List<String> = emptyList(),
    /** Shown instead of a plain "Thinking…" so the line keeps changing while it works. */
    thinkingWord: String? = null,
) {
    AnimatedVisibility(
        visible = label != null,
        enter = fadeIn(),
        exit = fadeOut()
    ) {
        androidx.compose.foundation.layout.Column(modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 2.dp,
                color = NeonCyan
            )
            Spacer(modifier = Modifier.width(8.dp))
            val shown = if (thinkingWord != null && label != null && isGenericThinking(label.substringBefore(" · "))) {
                // keep the timer the label already carries ("Thinking… · 4.2s")
                thinkingWord + (label.substringAfter(" · ", "").let { if (it.isEmpty()) "" else " · $it" })
            } else label ?: ""
            Text(
                text = shown,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
        ThoughtProcess(steps = steps, totalMs = 0, live = true)
        }
    }
}
