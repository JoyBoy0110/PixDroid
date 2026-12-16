package io.pixdroid.feature.chat.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.pixdroid.core.ui.component.PixMascot
import io.pixdroid.core.ui.component.PixMood
import io.pixdroid.core.ui.theme.GlassBorder
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextSecondary
import io.pixdroid.feature.chat.R

/** Shown before the first message: the mascot, a greeting and one-tap starter prompts. */
@Composable
fun EmptyChat(onSuggestion: (String) -> Unit, modifier: Modifier = Modifier, callName: String = "") {
    val suggestions = listOf(
        stringResource(R.string.suggest_calendar),
        stringResource(R.string.suggest_notifications),
        stringResource(R.string.suggest_alarm),
        stringResource(R.string.suggest_remember),
        stringResource(R.string.suggest_daily_review),
    )
    Column(
        modifier = modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PixMascot(size = 120.dp, mood = PixMood.Happy)
        Spacer(Modifier.height(8.dp))
        Text(
            greetingText(callName),
            style = MaterialTheme.typography.headlineSmall,
            color = TextPrimary,
            textAlign = TextAlign.Center,
        )
        Text(
            stringResource(R.string.chat_greeting_sub),
            color = TextSecondary,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        suggestions.forEach { text ->
            SuggestionChip(
                onClick = { onSuggestion(text) },
                label = { Text(text, color = TextPrimary) },
                border = SuggestionChipDefaults.suggestionChipBorder(
                    enabled = true, borderColor = GlassBorder
                ),
            )
        }
    }
}
