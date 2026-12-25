package io.pixdroid.brief

import android.Manifest
import androidx.compose.foundation.Image
import androidx.compose.material3.FilledTonalButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asImageBitmap
import io.pixdroid.core.ui.theme.DesignStyle
import io.pixdroid.core.ui.theme.LocalDesignStyle
import io.pixdroid.core.ui.theme.LocalPixPalette
import io.pixdroid.widget.mascotFor
import androidx.compose.foundation.layout.widthIn
import android.content.Intent
import android.provider.AlarmClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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
    val style = LocalDesignStyle.current
    val part = b?.part ?: partOf(java.time.LocalTime.now().hour)
    val tint = Color(tintFor(part))
    val palette = LocalPixPalette.current
    // Minimal has no wash, so the time of day shows in its accents instead.
    CompositionLocalProvider(LocalPixPalette provides if (style == DesignStyle.MINIMAL) palette.copy(accent = tint) else palette) {
    PixScreen(
        title = greetingFor(part),
        onBack = onBack,
        bigTitle = true,
        wash = tint,
        header = {
            val mascot = remember { mascotFor(context).asImageBitmap() }
            Image(mascot, contentDescription = null, modifier = Modifier.padding(start = 6.dp).size(48.dp))
        },
        actions = {
            TextButton(onClick = { force = true; tick++ }) { Text("Refresh", color = NeonCyan) }
        },
    ) {
        if (b == null) {
            Text("Gathering your day…", color = TextSecondary)
            return@PixScreen
        }
        Text(b.summary(), color = TextPrimary, fontSize = 16.sp, modifier = Modifier.padding(start = 6.dp, bottom = 4.dp))

        // At night the alarm and tomorrow matter most.
        val order = if (b.part == Part.NIGHT) listOf("alarm", "schedule", "weather", "reminders", "notifications", "recap", "quick")
        else BRIEF_CARDS.map { it.first }
        order.filter { it in b.cards }.forEach { card ->
            when (card) {
                "weather" -> {
                    b.weather?.let { WeatherCard(it, b.weatherParts, b.now) }
                    b.weatherNote?.let { note ->
                        GlassCard(if (b.weather == null) "Weather" else null) {
                            Text(note, color = TextPrimary)
                            if (b.weather == null && note.startsWith("Allow")) {
                                OutlinedButton(onClick = {
                                    locPermission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
                                }) { Text("Allow location") }
                            }
                        }
                    }
                }
                "schedule" -> GlassCard(b.scheduleTitle) {
                    when {
                        !b.calendarAllowed -> {
                            Text("Allow calendar access to see your events here.", color = TextSecondary)
                            OutlinedButton(onClick = { calPermission.launch(Manifest.permission.READ_CALENDAR) }) { Text("Allow calendar") }
                        }
                        b.events.isEmpty() -> Text("Nothing planned. Enjoy the free time.", color = TextSecondary)
                        else -> b.events.forEach { e -> TimeRow(e.time, e.title) }
                    }
                }
                "alarm" -> b.alarm?.let { (time, day) ->
                    GlassCard("Next alarm") {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(time, color = TextPrimary, fontSize = 44.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                            Text(day, color = TextSecondary, fontSize = 15.sp)
                        }
                        b.alarmFrom?.let { from ->
                            Text("Set by ${from.app}", color = TextSecondary, fontSize = 15.sp)
                            context.packageManager.getLaunchIntentForPackage(from.packageName)?.let { open ->
                                OutlinedButton(onClick = { runCatching { context.startActivity(open) } }) { Text("Open ${from.app}") }
                            }
                        }
                    }
                }
                "reminders" -> if (b.reminders.isNotEmpty()) GlassCard("Reminders") {
                    b.reminders.forEach { (text, whenText) -> TimeRow(whenText, text) }
                }
                "notifications" -> if (b.notificationCount > 0) GlassCard("Notifications") {
                    Text("${b.notificationCount} in the last 12 hours", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Medium)
                    Text(b.notifications, color = TextSecondary, fontSize = 15.sp)
                }
                "quick" -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                    FilledTonalButton(onClick = {
                        context.startActivity(Intent(context, AssistantActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(AssistantService.EXTRA_LISTEN, false))
                    }) { Text("Ask Pix") }
                    FilledTonalButton(onClick = {
                        runCatching { context.startActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }) { Text("Set alarm") }
                    FilledTonalButton(onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("content://com.android.calendar/time/${System.currentTimeMillis()}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }) { Text("Calendar") }
                }
                "recap" -> GlassCard("Recap") {
                    val lines = b.recap?.let { reportLines(it) }.orEmpty()
                    if (lines.isEmpty()) Text("No recap yet. Ask for one and it shows up here.", color = TextSecondary)
                    lines.forEach { l ->
                        Text(
                            l.text, color = if (l.heading || l.hero) TextPrimary else TextSecondary,
                            fontWeight = if (l.heading || l.hero) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.padding(top = if (l.heading) 6.dp else 0.dp),
                        )
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            b.recapAt?.let { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it)) } ?: "",
                            color = TextTertiary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = {
                            scope.launch {
                                val sent = ws.send(WsIncoming(content = "", type = "daily_review"))
                                status = if (sent) "Writing a new recap… it appears here in a moment." else "Not connected to the backend yet."
                            }
                        }) { Text("New recap", color = NeonCyan) }
                    }
                    status?.let { Text(it, color = TextSecondary, style = MaterialTheme.typography.bodySmall) }
                }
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
}

@Composable
private fun WeatherCard(w: WeatherBrief, parts: Set<String>, now: java.time.LocalDateTime) {
    GlassCard("Weather · ${w.place}") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(skyFor(w.code, w.day).emoji, fontSize = 44.sp)
            Text("${w.temp}°", color = TextPrimary, fontSize = 40.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 12.dp).weight(1f))
            Column(horizontalAlignment = Alignment.End) {
                Text(skyFor(w.code, w.day).text, color = TextPrimary, fontSize = 14.sp)
                Text("↑${w.hi}° / ↓${w.lo}°", color = TextSecondary, fontSize = 13.sp)
                if ("feels" in parts) w.details.feels?.let { Text("Feels like $it°", color = TextSecondary, fontSize = 13.sp) }
            }
        }
        WeatherParts(w, parts, now)
        Text(if ("moon" in parts || "aqi" in parts || "pollen" in parts) "Open-Meteo · MET Norway" else "Open-Meteo", color = TextTertiary, fontSize = 10.sp)
    }
}

/** A time or label, then the text. */
@Composable
private fun TimeRow(chip: String, text: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(chip, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.widthIn(min = 56.dp))
        Text(text, color = TextPrimary, fontSize = 15.sp, modifier = Modifier.weight(1f))
    }
}
