package io.pixdroid.feature.chat.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.pixdroid.core.ui.theme.NeonCyan
import io.pixdroid.core.ui.theme.TextSecondary
import io.pixdroid.core.ui.theme.TextTertiary
import io.pixdroid.feature.chat.R
import kotlinx.coroutines.delay

/** The generic "Thinking…" the backend sends before it knows what it is doing. */
fun isGenericThinking(label: String?): Boolean {
    val l = label?.trim()?.trimEnd('.', '…') ?: return true
    return l.isEmpty() || l.equals("Thinking", ignoreCase = true) || l == "思考中" || l == "考え中"
}

/** A word that changes every couple of seconds while the assistant works (thinking, analyzing, ...). */
@Composable
fun rememberThinkingWord(): String {
    val words = stringArrayResource(R.array.thinking_words)
    var i by remember { mutableIntStateOf(0) }
    LaunchedEffect(words) {
        while (true) {
            delay(2200)
            i = (i + 1) % words.size
        }
    }
    return words[i % words.size]
}

/** One step is marked ✓ when it finished, ✗ when it failed, • otherwise. */
private fun marker(step: String): String = when {
    step.contains("it failed") -> "✗"
    step.contains(": done") || step.startsWith("Writing the answer") -> "✓"
    else -> "•"
}

/**
 * "Thought process" block: a small summary line that opens into the list of steps, like in Claude chat.
 * [live] shows it while the work is still running (no total time yet).
 */
@Composable
fun ThoughtProcess(
    steps: List<String>,
    totalMs: Long,
    modifier: Modifier = Modifier,
    live: Boolean = false,
    initiallyOpen: Boolean = false,
) {
    if (steps.isEmpty()) return
    var open by rememberSaveable(steps.firstOrNull(), live) { mutableStateOf(initiallyOpen) }
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable { open = !open }
                .padding(vertical = 4.dp, horizontal = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val count = if (steps.size == 1) stringResource(R.string.thought_step_one) else stringResource(R.string.thought_steps, steps.size)
            val time = if (totalMs > 0) " · %.1f s".format(totalMs / 1000f) else ""
            Text(
                "${stringResource(R.string.thought_process)} · $count$time",
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary,
            )
            Text(if (open) "⌃" else "⌄", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
        }
        AnimatedVisibility(visible = open, enter = expandVertically(), exit = shrinkVertically()) {
            Row(modifier = Modifier.padding(start = 4.dp, top = 2.dp, bottom = 6.dp)) {
                Spacer(
                    Modifier
                        .width(2.dp)
                        .height((steps.size * 20).dp.coerceAtMost(400.dp))
                        .background(NeonCyan.copy(alpha = 0.35f))
                )
                Column(modifier = Modifier.padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    steps.forEach { step ->
                        Text(
                            "${marker(step)}  $step",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (live) TextSecondary else TextTertiary,
                        )
                    }
                }
            }
        }
    }
}
