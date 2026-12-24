package io.pixdroid.feature.chat.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import io.pixdroid.core.ui.theme.NeonCyan
import com.composables.icons.lucide.R as LucideR
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.pixdroid.core.ui.component.PixMascot
import io.pixdroid.core.ui.component.PixMood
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
    val icons = listOf(
        LucideR.drawable.lucide_ic_calendar, LucideR.drawable.lucide_ic_bell, LucideR.drawable.lucide_ic_alarm_clock,
        LucideR.drawable.lucide_ic_bookmark, LucideR.drawable.lucide_ic_newspaper,
    )
    // Greeting and ideas sit low, near the thumb.
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.Bottom,
    ) {
        PixMascot(size = 120.dp, mood = PixMood.Happy)
        Spacer(Modifier.height(16.dp))
        Text(greetingText(callName), fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
        Text(stringResource(R.string.chat_greeting_sub), color = TextSecondary)
        Spacer(Modifier.height(12.dp))
        suggestions.forEachIndexed { i, text ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { onSuggestion(text) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Icon(painterResource(icons[i]), contentDescription = null, tint = NeonCyan, modifier = Modifier.size(20.dp))
                Text(text, color = TextPrimary)
            }
        }
    }
}
