package io.pixdroid.prefs

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.pixdroid.core.ui.component.GlassCard
import io.pixdroid.core.ui.component.PixScreen
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextSecondary
import io.pixdroid.core.ui.theme.TextTertiary
import io.pixdroid.feature.chat.FeedbackEntry
import io.pixdroid.feature.chat.FeedbackLog
import io.pixdroid.feature.chat.HandOff
import java.text.DateFormat
import java.util.Date

/** Every answer you rated, plus one tap to turn them into a single summary prompt. */
@Composable
fun RatingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var entries by remember { mutableStateOf(FeedbackLog.load(context).sortedByDescending { it.time }) }
    var includeGood by remember { mutableStateOf(false) }
    var onlyBad by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    val bad = entries.count { it.rating < 0 }
    val good = entries.count { it.rating > 0 }
    val shown = if (onlyBad) entries.filter { it.rating < 0 } else entries

    PixScreen(title = "Ratings", onBack = onBack) {
        GlassCard("Summary prompt") {
            Text("$bad bad, $good good", color = TextPrimary)
            Text("Build one prompt from all your 👎 ratings and send it to Claude to get the recurring problems and fixes.",
                color = TextSecondary, style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = includeGood, onClick = { includeGood = !includeGood }, label = { Text("Include 👍") })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = bad > 0, onClick = {
                    HandOff.share(context, FeedbackLog.buildSummaryPrompt(entries, includeGood))
                }) { Text("Send to Claude") }
                OutlinedButton(enabled = bad > 0, onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("PixDroid ratings", FeedbackLog.buildSummaryPrompt(entries, includeGood)))
                    message = "Copied."
                }) { Text("Copy") }
            }
            message?.let { Text(it, color = TextSecondary) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !onlyBad, onClick = { onlyBad = false }, label = { Text("All") })
            FilterChip(selected = onlyBad, onClick = { onlyBad = true }, label = { Text("Bad only") })
            OutlinedButton(enabled = entries.isNotEmpty(), onClick = {
                FeedbackLog.clear(context); entries = emptyList()
            }) { Text("Clear all") }
        }
        if (shown.isEmpty()) {
            Text("Nothing rated yet. Tap 👍 or 👎 under an answer in the chat.", color = TextTertiary)
        }
        shown.forEach { e -> RatingRow(e, fmt) { id -> FeedbackLog.remove(context, id); entries = entries.filterNot { it.id == id } } }
    }
}

@Composable
private fun RatingRow(e: FeedbackEntry, fmt: DateFormat, onDelete: (String) -> Unit) {
    GlassCard(if (e.rating < 0) "👎 ${e.reason.ifBlank { "Not specified" }}" else "👍 Good") {
        Text(fmt.format(Date(e.time)), color = TextTertiary, style = MaterialTheme.typography.labelSmall)
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (e.question.isNotBlank()) Text("You: ${e.question.take(200)}", color = TextPrimary)
            Text("Pix: ${e.answer.take(300)}", color = TextSecondary)
            if (e.note.isNotBlank()) Text("Note: ${e.note.take(200)}", color = TextSecondary)
        }
        OutlinedButton(onClick = { onDelete(e.id) }) { Text("Remove") }
    }
}
