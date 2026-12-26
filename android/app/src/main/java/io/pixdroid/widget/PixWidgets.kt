package io.pixdroid.widget

import kotlinx.coroutines.flow.first
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import io.pixdroid.AppLog
import io.pixdroid.R
import io.pixdroid.assistant.AssistantActivity
import io.pixdroid.assistant.AssistantService
import io.pixdroid.core.data.local.dao.MessageDao
import io.pixdroid.core.data.remote.WebSocketClient
import io.pixdroid.core.data.remote.dto.WsIncoming
import io.pixdroid.core.domain.model.Conversation
import io.pixdroid.core.ui.component.MascotAccessory
import io.pixdroid.core.ui.component.MascotBody
import io.pixdroid.core.ui.component.MascotStyle
import io.pixdroid.core.ui.component.PixMood
import io.pixdroid.core.ui.component.renderMascotBitmap
import io.pixdroid.prefs.PixPrefs
import kotlinx.coroutines.runBlocking
import org.koin.core.context.GlobalContext
import java.text.DateFormat
import java.util.Date

internal fun mascotFor(context: Context, mood: PixMood = PixMood.Happy, px: Int = 144): android.graphics.Bitmap {
    val p = PixPrefs.from(context)
    return renderMascotBitmap(MascotStyle(p.mascotPalette, MascotAccessory.fromId(p.mascotAccessory), MascotBody.fromId(p.mascotBody)), mood, px)
}

private fun pi(context: Context, code: Int, intent: Intent) =
    PendingIntent.getActivity(context, code, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

/** 4x1: the mini pixel character and a chat line. Tap the line to type, the mic to talk. */
class PixChatWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { manager.updateAppWidget(it, build(context)) }
    }

    companion object {
        fun build(context: Context): RemoteViews {
            val v = RemoteViews(context.packageName, R.layout.widget_chat)
            val sk = skinOf(context)
            v.applySkin(sk)
            v.setInt(R.id.widget_line, "setBackgroundResource", sk.pillRes)
            v.setTextColor(R.id.widget_line, sk.textSoft)
            v.setInt(R.id.widget_mic, "setColorFilter", sk.accent)
            v.setImageViewBitmap(R.id.widget_mascot, mascotFor(context))
            fun open(listen: Boolean, code: Int) = pi(
                context, code,
                Intent(context, AssistantActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(AssistantService.EXTRA_LISTEN, listen)
            )
            v.setOnClickPendingIntent(R.id.widget_mascot, open(false, 1))
            v.setOnClickPendingIntent(R.id.widget_line, open(false, 2))
            v.setOnClickPendingIntent(R.id.widget_mic, open(true, 3))
            return v
        }

        fun updateAll(context: Context) {
            val m = AppWidgetManager.getInstance(context)
            m.getAppWidgetIds(ComponentName(context, PixChatWidget::class.java)).forEach { m.updateAppWidget(it, build(context)) }
        }
    }
}

/** Big and resizable: the latest daily brief, with a refresh button that asks for a new one. */
class PixDailyWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { manager.updateAppWidget(it, build(context, null)) }
        manager.notifyAppWidgetViewDataChanged(ids, R.id.widget_list)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_REFRESH) {
            val pending = goAsync()
            val m = AppWidgetManager.getInstance(context)
            val ids = m.getAppWidgetIds(ComponentName(context, PixDailyWidget::class.java))
            ids.forEach { m.partiallyUpdateAppWidget(it, RemoteViews(context.packageName, R.layout.widget_daily).apply { setTextViewText(R.id.widget_status, "Updating…") }) }
            Thread {
                var sent = true
                try {
                    val latest = runBlocking {
                        io.pixdroid.brief.latestBrief(GlobalContext.get().get<MessageDao>().getRecentMessages(Conversation.DAILY_REVIEW_ID, io.pixdroid.brief.BRIEF_SEARCH).first())
                    }
                    val stale = latest == null || System.currentTimeMillis() - latest.timestamp > 12 * 3600_000L
                    if (stale) sent = runBlocking { GlobalContext.get().get<WebSocketClient>().send(WsIncoming(content = "", type = "daily_review")) }
                    runBlocking { io.pixdroid.brief.BriefRepository.load(context, forceWeather = true) }
                    updateAll(context)
                } catch (t: Throwable) { AppLog.add("widget", "refresh failed: ${t.message}"); sent = false }
                if (!sent) ids.forEach { m.partiallyUpdateAppWidget(it, RemoteViews(context.packageName, R.layout.widget_daily).apply { setTextViewText(R.id.widget_status, "Not connected. Open PixDroid.") }) }
                pending.finish()
            }.start()
            return
        }
        super.onReceive(context, intent)
    }

    companion object {
        const val ACTION_REFRESH = "io.pixdroid.widget.REFRESH_DAILY"
        const val EXTRA_OPEN_REVIEW = "open_daily_review"
        const val EXTRA_OPEN_BRIEF = "open_brief"

        fun build(context: Context, status: String?): RemoteViews {
            val v = RemoteViews(context.packageName, R.layout.widget_daily)
            val sk = skinOf(context)
            v.applySkin(sk)
            v.setTextColor(R.id.widget_title, sk.text)
            v.setTextColor(R.id.widget_status, sk.textSoft)
            v.setTextColor(R.id.widget_empty, sk.textSoft)
            v.setInt(R.id.widget_refresh, "setColorFilter", sk.accent)
            v.setImageViewBitmap(R.id.widget_mascot, mascotFor(context, PixMood.Happy, 96))
            v.setTextViewText(R.id.widget_title, io.pixdroid.brief.greetingFor(io.pixdroid.brief.partOf(java.time.LocalTime.now().hour)))
            v.setTextViewText(
                R.id.widget_status,
                status ?: "Updated " + java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(Date())
            )
            val open = pi(
                context, 10,
                Intent(context, io.pixdroid.MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(EXTRA_OPEN_BRIEF, true)
            )
            v.setOnClickPendingIntent(R.id.widget_header, open)
            v.setPendingIntentTemplate(R.id.widget_list, PendingIntent.getActivity(
                context, 11,
                Intent(context, io.pixdroid.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            ))
            v.setOnClickPendingIntent(
                R.id.widget_refresh,
                PendingIntent.getBroadcast(
                    context, 12, Intent(context, PixDailyWidget::class.java).setAction(ACTION_REFRESH),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
            v.setRemoteAdapter(R.id.widget_list, Intent(context, PixDailyWidgetService::class.java))
            v.setEmptyView(R.id.widget_list, R.id.widget_empty)
            return v
        }

        /** Redraws every daily widget (called when a new review lands or the character changes). */
        fun updateAll(context: Context) {
            GlanceWidget.updateAll(context)
            val m = AppWidgetManager.getInstance(context)
            val ids = m.getAppWidgetIds(ComponentName(context, PixDailyWidget::class.java))
            if (ids.isEmpty()) return
            ids.forEach { m.updateAppWidget(it, build(context, null)) }
            m.notifyAppWidgetViewDataChanged(ids, R.id.widget_list)
        }
    }
}

class PixDailyWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = Factory(applicationContext)

    private class Factory(val context: Context) : RemoteViewsFactory {
        private val COLUMNS = listOf(R.id.widget_col0, R.id.widget_col1, R.id.widget_col2, R.id.widget_col3, R.id.widget_col4, R.id.widget_col5)
        private var lines: List<ReportLine> = emptyList()

        override fun onCreate() {}
        override fun onDataSetChanged() {
            lines = try {
                briefLines(runBlocking { io.pixdroid.brief.BriefRepository.load(context) }).drop(1)
            } catch (t: Throwable) { AppLog.add("widget", "read failed: ${t.message}"); emptyList() }
        }
        override fun onDestroy() {}
        override fun getCount() = lines.size
        override fun getViewAt(position: Int): RemoteViews {
            val l = lines.getOrNull(position) ?: return RemoteViews(context.packageName, R.layout.widget_daily_row)
            val next = lines.getOrNull(position + 1)
            val endOfCard = next == null || next.heading || next.hero
            val layout = when {
                l.columns.isNotEmpty() -> R.layout.widget_daily_hours
                l.hero -> R.layout.widget_daily_hero
                l.heading -> R.layout.widget_daily_head
                endOfCard -> R.layout.widget_daily_row_end
                else -> R.layout.widget_daily_row
            }
            val v = RemoteViews(context.packageName, layout)
            val sk = skinOf(context)
            // Every section is a card in the chosen style, like the Brief page.
            if (!l.hero) {
                if (android.os.Build.VERSION.SDK_INT >= 31) {
                    v.setColorStateList(R.id.widget_row_card, "setBackgroundTintList", android.content.res.ColorStateList.valueOf(sk.card))
                } else v.setInt(R.id.widget_row_card, "setBackgroundColor", sk.card)
            }
            if (l.columns.isNotEmpty()) {
                COLUMNS.forEachIndexed { i, col ->
                    v.setTextViewText(col, l.columns.getOrNull(i).orEmpty())
                    v.setTextColor(col, sk.text)
                }
                v.setOnClickFillInIntent(R.id.widget_row_card, Intent().putExtra(PixDailyWidget.EXTRA_OPEN_BRIEF, true))
                return v
            }
            val id = R.id.widget_row_text
            v.setTextViewText(id, l.text)
            v.setTextColor(id, when {
                l.hero -> sk.textSoft
                l.heading && sk.dark -> sk.accent
                else -> sk.text
            })
            v.setOnClickFillInIntent(id, Intent().putExtra(PixDailyWidget.EXTRA_OPEN_BRIEF, true))
            return v
        }
        override fun getLoadingView(): RemoteViews? = null
        override fun getViewTypeCount() = 5
        override fun getItemId(position: Int) = position.toLong()
        override fun hasStableIds() = true
    }
}

/** Redraws every PixDroid widget (after a theme, design or character change). */
fun refreshWidgets(context: Context) {
    PixChatWidget.updateAll(context)
    PixDailyWidget.updateAll(context)
}
