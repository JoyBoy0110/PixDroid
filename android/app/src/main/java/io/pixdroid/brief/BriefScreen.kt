package io.pixdroid.brief

import android.Manifest
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.ColumnScope
import android.content.Intent
import android.provider.AlarmClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.pixdroid.assistant.AssistantActivity
import io.pixdroid.assistant.AssistantService
import io.pixdroid.core.data.remote.WebSocketClient
import io.pixdroid.core.data.remote.dto.WsIncoming
import io.pixdroid.core.ui.component.GlassCard
import io.pixdroid.core.ui.component.PixScreen
import io.pixdroid.core.ui.theme.NeonCyan
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextSecondary
import io.pixdroid.core.ui.theme.TextTertiary
import io.pixdroid.widget.reportLines
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import java.text.DateFormat
import java.util.Date

/** The daily brief: a Now Brief style page of cards, each introduced by one short sentence. */
@Composable
fun BriefScreen(onBack: () -> Unit, onOpenSettings: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ws: WebSocketClient = koinInject()
    var brief by remember { mutableStateOf<Brief?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    var force by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(tick) {
        brief = BriefRepository.load(context, forceWeather = force)
        force = false
    }
    val locPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { tick++ }
    val calPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }

    val b = brief
    PixScreen(
        title = b?.let { greetingFor(it.part) } ?: "Brief",
        onBack = onBack,
        bigTitle = true,
        actions = {
            TextButton(onClick = { force = true; tick++ }) { Text("Refresh", color = NeonCyan) }
        },
    ) {
        if (b == null) {
            Text("Gathering your day…", color = TextSecondary)
            return@PixScreen
        }
        Text(subtitleFor(b.part), color = TextPrimary, fontSize = 20.sp, modifier = Modifier.padding(start = 6.dp, bottom = 4.dp))

        // Weather
        if ("weather" in b.cards && b.weather != null) {
            Intro("Here's your weather forecast.")
            WeatherCard(b.weather)
        }
        if ("weather" in b.cards) b.weatherNote?.let { note ->
            Intro(if (b.weather == null) "Weather needs a little help." else "A note on the weather.")
            GlassCard {
                Text(note, color = TextPrimary)
                if (b.weather == null && note.startsWith("Allow")) {
                    OutlinedButton(onClick = {
                        locPermission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
                    }) { Text("Allow location") }
                }
            }
        }

        // Schedule
        if ("schedule" in b.cards) {
        Intro(if (b.events.isEmpty() && b.calendarAllowed) "Your calendar is clear ${b.scheduleTitle.lowercase()}." else "Here's what's on your calendar.")
        ColorCard(SCHEDULE_COLORS, "📅", b.scheduleTitle, "Calendar") {
            when {
                !b.calendarAllowed -> {
                    Text("Allow calendar access to see your events here.", color = Color.White.copy(alpha = 0.9f))
                    PillButton("Allow calendar") { calPermission.launch(Manifest.permission.READ_CALENDAR) }
                }
                b.events.isEmpty() -> Text("Nothing planned. Enjoy the free time.", color = Color.White.copy(alpha = 0.9f), fontSize = 16.sp)
                else -> b.events.forEach { e -> PillRow(e.time, e.title) }
            }
        }
        }

        // Alarm and reminders
        if ("alarm" in b.cards) b.alarm?.let { (time, day) ->
            Intro(if (b.part == Part.NIGHT || b.part == Part.EVENING) "You've set an alarm for the morning." else "Your next alarm.")
            ColorCard(ALARM_COLORS, "⏰", "Next alarm", "Clock") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(time, color = Color.White, fontSize = 44.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Text(day, color = Color.White.copy(alpha = 0.9f), fontSize = 15.sp)
                }
            }
        }
        if ("reminders" in b.cards && b.reminders.isNotEmpty()) {
            Intro("A few reminders are coming up.")
            ColorCard(REMINDER_COLORS, "✅", "Reminders", "PixDroid reminders") {
                b.reminders.forEach { (text, whenText) -> PillRow(whenText, text) }
            }
        }

        // Notifications
        if ("notifications" in b.cards && b.notificationCount > 0) {
            Intro("Here's what you may have missed.")
            ColorCard(NOTIFICATION_COLORS, "🔔", "Notifications", "Notification access") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("${b.notificationCount}", color = Color.White, fontSize = 44.sp, fontWeight = FontWeight.Medium)
                    Text("in the last 12 hours", color = Color.White.copy(alpha = 0.9f), fontSize = 15.sp)
                }
                Text(b.notifications, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
        }

        // Quick actions
        if ("quick" in b.cards) {
        Intro("Do something quick.")
        QuickTiles(
            listOf(
                Tile("Ask\nPixDroid", "✨", 0xFF7C3AED) {
                    context.startActivity(Intent(context, AssistantActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(AssistantService.EXTRA_LISTEN, false))
                },
                Tile("Set an\nalarm", "⏰", 0xFF92400E) {
                    runCatching { context.startActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                },
                Tile("Open\ncalendar", "📅", 0xFF047857) {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("content://com.android.calendar/time/${System.currentTimeMillis()}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                },
            )
        )
        }

        // The AI recap, written by the daily brief
        if ("recap" in b.cards) {
        Intro("Here's PixDroid's recap.")
        ColorCard(RECAP_COLORS, "✨", "Recap", null) {
            val lines = b.recap?.let { reportLines(it) }.orEmpty()
            if (lines.isEmpty()) Text("No recap yet. Ask for one and it shows up here.", color = Color.White.copy(alpha = 0.9f))
            lines.forEach { l ->
                Text(
                    l.text, color = Color.White.copy(alpha = if (l.heading || l.hero) 1f else 0.9f),
                    fontWeight = if (l.heading || l.hero) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.padding(top = if (l.heading) 6.dp else 0.dp),
                )
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    b.recapAt?.let { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it)) } ?: "",
                    color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f),
                )
                PillButton("New recap") {
                    scope.launch {
                        val sent = ws.send(WsIncoming(content = "", type = "daily_review"))
                        status = if (sent) "Writing a new recap… it appears here in a moment." else "Not connected to the backend yet."
                    }
                }
            }
            status?.let { Text(it, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall) }
        }
        }

        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onOpenSettings) { Text("Brief settings", color = TextSecondary) }
        }
        Text(
            "Weather: Open-Meteo. Calendar, alarm, reminders and notifications stay on your phone.",
            color = TextTertiary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 6.dp),
        )
    }
}

@Composable
private fun Intro(text: String) {
    Text(text, color = TextPrimary, fontSize = 17.sp, modifier = Modifier.padding(start = 6.dp, top = 10.dp))
}

@Composable
private fun WeatherCard(w: WeatherBrief) {
    // Day sky in blue, night in violet, like Now Brief.
    val colors = if (w.day) listOf(Color(0xFF3B6FD8), Color(0xFF6C7BE0)) else listOf(Color(0xFF4B4C9E), Color(0xFF8A74C9))
    val shape = RoundedCornerShape(28.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Brush.linearGradient(colors)).padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Current Weather", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(skyFor(w.code, w.day).emoji, fontSize = 44.sp)
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text("${w.temp}°", color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Medium)
                Text("📍 ${w.place}", color = Color.White.copy(alpha = 0.9f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(skyFor(w.code, w.day).text, color = Color.White.copy(alpha = 0.9f), fontSize = 14.sp)
                Text("↑${w.hi}° / ↓${w.lo}°", color = Color.White.copy(alpha = 0.9f), fontSize = 13.sp)
            }
        }
        Column {
            Text("Tomorrow's Outlook", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
            Text(w.outlook, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
        if (w.hours.isNotEmpty()) {
            Text("Precipitation probability", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                w.hours.forEach { h ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(h.label, color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp)
                        Text(skyFor(h.code, h.day).emoji, fontSize = 20.sp)
                        Text("☂ ${h.pop}%", color = Color.White.copy(alpha = 0.9f), fontSize = 11.sp)
                    }
                }
            }
        }
        Text("7-day forecast", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            w.week.take(7).forEach { d ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(d.label, color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp, textAlign = TextAlign.Center)
                    Text(skyFor(d.code).emoji, fontSize = 20.sp)
                    Text("${d.hi}°", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text("${d.lo}°", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                }
            }
        }
        Text("Open-Meteo", color = Color.White.copy(alpha = 0.55f), fontSize = 10.sp)
    }
}

private data class Tile(val label: String, val emoji: String, val color: Long, val onClick: () -> Unit)

@Composable
private fun QuickTiles(tiles: List<Tile>) {
    run {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            tiles.forEach { t ->
                Box(
                    Modifier.weight(1f).height(92.dp).clip(RoundedCornerShape(18.dp))
                        .background(Brush.linearGradient(listOf(Color(t.color), Color(t.color).copy(alpha = 0.7f))))
                        .clickable(onClick = t.onClick).padding(12.dp)
                ) {
                    Text(t.emoji, fontSize = 22.sp, modifier = Modifier.align(Alignment.TopEnd))
                    Text(t.label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.align(Alignment.BottomStart))
                }
            }
        }
    }
}

private val SCHEDULE_COLORS = listOf(Color(0xFF7C3AED), Color(0xFFA78BFA))
private val ALARM_COLORS = listOf(Color(0xFFC2410C), Color(0xFFF59E0B))
private val REMINDER_COLORS = listOf(Color(0xFF15803D), Color(0xFF34D399))
private val NOTIFICATION_COLORS = listOf(Color(0xFFBE185D), Color(0xFFF472B6))
private val RECAP_COLORS = listOf(Color(0xFF3730A3), Color(0xFF6366F1))

/** A coloured gradient card in the style of the weather card: icon + title, white content, small source line. */
@Composable
private fun ColorCard(colors: List<Color>, icon: String, title: String, source: String?, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Brush.linearGradient(colors)).padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(icon, fontSize = 22.sp)
            Text(title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
        }
        content()
        source?.let { Text(it, color = Color.White.copy(alpha = 0.55f), fontSize = 10.sp) }
    }
}

/** A rounded white-tint row: a time or label chip, then the text. */
@Composable
private fun PillRow(chip: String, text: String) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.18f)).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(chip, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.widthIn(min = 56.dp))
        Text(text, color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun PillButton(label: String, onClick: () -> Unit) {
    Box(Modifier.clip(RoundedCornerShape(20.dp)).background(Color.White.copy(alpha = 0.25f)).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 8.dp)) {
        Text(label, color = Color.White, fontWeight = FontWeight.SemiBold)
    }
}
