package io.pixdroid.brief

import android.Manifest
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
        GlassCard(b.scheduleTitle) {
            when {
                !b.calendarAllowed -> {
                    Text("Allow calendar access to see your events here.", color = TextSecondary)
                    OutlinedButton(onClick = { calPermission.launch(Manifest.permission.READ_CALENDAR) }) { Text("Allow calendar") }
                }
                b.events.isEmpty() -> Text("Nothing planned. Enjoy the free time.", color = TextSecondary)
                else -> b.events.forEach { e ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(e.time, color = NeonCyan, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(64.dp))
                        Text(e.title, color = TextPrimary, modifier = Modifier.weight(1f))
                    }
                }
            }
            Source("Calendar")
        }
        }

        // Alarm and reminders
        if ("alarm" in b.cards) b.alarm?.let { (time, day) ->
            Intro(if (b.part == Part.NIGHT || b.part == Part.EVENING) "You've set an alarm for the morning." else "Your next alarm.")
            GlassCard("Next alarm") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(time, color = TextPrimary, fontSize = 30.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text(day, color = TextSecondary)
                }
                Source("Clock")
            }
        }
        if ("reminders" in b.cards && b.reminders.isNotEmpty()) {
            Intro("A few reminders are coming up.")
            GlassCard("Reminders") {
                b.reminders.forEach { (text, whenText) ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(text, color = TextPrimary, modifier = Modifier.weight(1f))
                        Text(whenText, color = TextSecondary)
                    }
                }
                Source("PixDroid reminders")
            }
        }

        // Notifications
        if ("notifications" in b.cards && b.notificationCount > 0) {
            Intro("Here's what you may have missed.")
            GlassCard("Notifications") {
                Text("${b.notificationCount} in the last 12 hours", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                Text(b.notifications, color = TextSecondary)
                Source("Notification access")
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

        // The AI recap, written by the daily review
        if ("recap" in b.cards) {
        Intro("Here's PixDroid's recap.")
        GlassCard("Recap") {
            val lines = b.recap?.let { reportLines(it) }.orEmpty()
            if (lines.isEmpty()) Text("No recap yet. Ask for one and it shows up here.", color = TextSecondary)
            lines.forEach { l ->
                Text(
                    l.text, color = if (l.heading) TextPrimary else TextSecondary,
                    fontWeight = if (l.heading || l.hero) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.padding(top = if (l.heading) 6.dp else 0.dp),
                )
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    b.recapAt?.let { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it)) } ?: "",
                    color = TextTertiary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = {
                    scope.launch {
                        val sent = ws.send(WsIncoming(content = "", type = "daily_review"))
                        status = if (sent) "Writing a new recap… it appears here in a moment." else "Not connected to the backend yet."
                    }
                }) { Text("New recap") }
            }
            status?.let { Text(it, color = TextSecondary, style = MaterialTheme.typography.bodySmall) }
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
private fun Source(name: String) {
    Text(name, color = TextTertiary, style = MaterialTheme.typography.labelSmall)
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
    GlassCard {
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
