package io.pixdroid.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import io.pixdroid.AppLog
import io.pixdroid.MainActivity
import io.pixdroid.R
import io.pixdroid.brief.Brief
import io.pixdroid.brief.BriefRepository
import io.pixdroid.brief.greetingFor
import io.pixdroid.brief.skyFor
import io.pixdroid.brief.upcoming
import io.pixdroid.core.ui.component.PixMood
import kotlinx.coroutines.runBlocking

/** What "next up" shows: the first timed event ahead, else the alarm, else a reminder. */
internal data class NextUp(val label: String, val big: String, val title: String)

internal fun nextUp(b: Brief): NextUp {
    if ("schedule" in b.cards) b.upcoming().firstOrNull { !it.allDay }?.let { return NextUp(b.scheduleTitle, it.time, it.title) }
    if ("alarm" in b.cards) b.alarm?.let { (time, day) -> return NextUp(day, time, b.alarmFrom?.takeUnless { it.isClock }?.app ?: "Alarm") }
    if ("reminders" in b.cards) b.reminders.firstOrNull()?.let { (text, whenText) -> return NextUp(whenText.substringBeforeLast(' '), whenText.substringAfterLast(' '), text) }
    return NextUp(b.scheduleTitle, "—", "Nothing planned")
}

/** The small widgets: each draws itself from the same brief as the page. */
abstract class GlanceWidget(private val layout: Int) : AppWidgetProvider() {
    protected abstract fun RemoteViews.fill(context: Context, b: Brief, sk: Skin)

    fun update(context: Context, b: Brief) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, javaClass))
        if (ids.isEmpty()) return
        val sk = skinOf(context, b.part)
        val v = RemoteViews(context.packageName, layout)
        v.applySkin(sk)
        listOf(R.id.widget_temp, R.id.widget_next).forEach { v.setTextColor(it, sk.text) }
        listOf(R.id.widget_place, R.id.widget_next_sub).forEach { v.setTextColor(it, sk.textSoft) }
        v.setOnClickPendingIntent(
            R.id.widget_root,
            android.app.PendingIntent.getActivity(
                context, 10,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(PixDailyWidget.EXTRA_OPEN_BRIEF, true),
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        v.fill(context, b, sk)
        ids.forEach { manager.updateAppWidget(it, v) }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        Thread {
            try { update(context, runBlocking { BriefRepository.load(context) }) }
            catch (t: Throwable) { AppLog.add("widget", "update failed: ${t.message}") }
            finally { pending.finish() }
        }.start()
    }

    companion object {
        fun updateAll(context: Context) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app)
            val placed = listOf(PixBriefWidget(), PixWeatherWidget(), PixNextWidget())
                .filter { manager.getAppWidgetIds(ComponentName(app, it.javaClass)).isNotEmpty() }
            if (placed.isEmpty()) return
            // Loading may ask the weather service, so never on the caller's thread.
            Thread {
                try { val b = runBlocking { BriefRepository.load(app) }; placed.forEach { it.update(app, b) } }
                catch (t: Throwable) { AppLog.add("widget", "update failed: ${t.message}") }
            }.start()
        }
    }
}

/** 4x2: greeting, weather and what comes next. */
class PixBriefWidget : GlanceWidget(R.layout.widget_brief) {
    override fun RemoteViews.fill(context: Context, b: Brief, sk: Skin) {
        setImageViewBitmap(R.id.widget_mascot, mascotFor(context, PixMood.Happy, 96))
        setTextViewText(R.id.widget_title, greetingFor(b.part))
        setTextColor(R.id.widget_title, sk.text)
        setInt(R.id.widget_refresh, "setColorFilter", sk.accent)
        setOnClickPendingIntent(
            R.id.widget_refresh,
            android.app.PendingIntent.getBroadcast(
                context, 12, Intent(context, PixDailyWidget::class.java).setAction(PixDailyWidget.ACTION_REFRESH),
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        val w = b.weather?.takeIf { "weather" in b.cards }
        setTextViewText(R.id.widget_temp, w?.let { "${skyFor(it.code, it.day).emoji} ${it.temp}°" } ?: "—")
        setTextViewText(R.id.widget_place, w?.let { "${it.place} · ↑${it.hi}° ↓${it.lo}°" }.orEmpty())
        // The box takes the style's card colour; an image can be tinted on every Android version.
        setInt(R.id.widget_box, "setColorFilter", sk.card or (0xFF shl 24))
        setInt(R.id.widget_box, "setImageAlpha", sk.card ushr 24)
        val n = nextUp(b)
        setTextViewText(R.id.widget_next, "${n.big}  ${n.title}")
        setTextViewText(R.id.widget_next_sub, n.label)
    }
}

/** 2x2: the weather right now. */
class PixWeatherWidget : GlanceWidget(R.layout.widget_small) {
    override fun RemoteViews.fill(context: Context, b: Brief, sk: Skin) {
        val w = b.weather
        setTextViewText(R.id.widget_place, w?.place ?: "Weather")
        setTextViewText(R.id.widget_temp, w?.let { "${skyFor(it.code, it.day).emoji} ${it.temp}°" } ?: "—")
        setTextViewText(R.id.widget_next, w?.let { skyFor(it.code, it.day).text } ?: "No data yet")
        setTextViewText(R.id.widget_next_sub, w?.let { "↑${it.hi}° ↓${it.lo}°" }.orEmpty())
    }
}

/** 2x2: the next event, alarm or reminder. */
class PixNextWidget : GlanceWidget(R.layout.widget_small) {
    override fun RemoteViews.fill(context: Context, b: Brief, sk: Skin) {
        val n = nextUp(b)
        setTextViewText(R.id.widget_place, "Next up")
        setTextViewText(R.id.widget_temp, n.big)
        setTextViewText(R.id.widget_next, n.title)
        setTextViewText(R.id.widget_next_sub, n.label)
    }
}
