package io.pixdroid.widget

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
    return renderMascotBitmap(MascotStyle(p.mascotPalette, MascotAccessory.fromId(p.mascotAccessory)), mood, px)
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

/** Big and resizable: the latest daily review, with a refresh button that asks for a new one. */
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
                val sent = try {
                    runBlocking { GlobalContext.get().get<WebSocketClient>().send(WsIncoming(content = "", type = "daily_review")) }
                } catch (t: Throwable) { AppLog.add("widget", "refresh failed: ${t.message}"); false }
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

        fun build(context: Context, status: String?): RemoteViews {
            val v = RemoteViews(context.packageName, R.layout.widget_daily)
            v.setImageViewBitmap(R.id.widget_mascot, mascotFor(context, PixMood.Happy, 96))
            val latest = try { runBlocking { GlobalContext.get().get<MessageDao>().latestAgentMessageOnce(Conversation.DAILY_REVIEW_ID) } } catch (_: Throwable) { null }
            v.setTextViewText(
                R.id.widget_status,
                status ?: latest?.let { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it.timestamp)) }
                    ?: "No report yet"
            )
            val open = pi(
                context, 10,
                Intent(context, io.pixdroid.MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(EXTRA_OPEN_REVIEW, true)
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
        private var lines: List<ReportLine> = emptyList()

        override fun onCreate() {}
        override fun onDataSetChanged() {
            lines = try {
                runBlocking { GlobalContext.get().get<MessageDao>().latestAgentMessageOnce(Conversation.DAILY_REVIEW_ID) }
                    ?.content?.let { reportLines(it) }.orEmpty()
            } catch (t: Throwable) { AppLog.add("widget", "read failed: ${t.message}"); emptyList() }
        }
        override fun onDestroy() {}
        override fun getCount() = lines.size
        override fun getViewAt(position: Int): RemoteViews {
            val l = lines.getOrNull(position) ?: return RemoteViews(context.packageName, R.layout.widget_daily_row)
            val layout = when {
                l.hero -> R.layout.widget_daily_hero
                l.heading -> R.layout.widget_daily_head
                else -> R.layout.widget_daily_row
            }
            val v = RemoteViews(context.packageName, layout)
            val id = R.id.widget_row_text
            v.setTextViewText(id, l.text)
            if (l.heading && android.os.Build.VERSION.SDK_INT >= 31) {
                // The card title takes the section colour (Now Brief style).
                v.setColorStateList(R.id.widget_row_card, "setBackgroundTintList", android.content.res.ColorStateList.valueOf((l.accent and 0x00FFFFFF) or (0x59 shl 24)))
            }
            if (!l.heading && !l.hero && l.accent != 0) v.setInt(R.id.widget_row_dot, "setBackgroundColor", l.accent)
            v.setOnClickFillInIntent(id, Intent().putExtra(PixDailyWidget.EXTRA_OPEN_REVIEW, true))
            return v
        }
        override fun getLoadingView(): RemoteViews? = null
        override fun getViewTypeCount() = 3
        override fun getItemId(position: Int) = position.toLong()
        override fun hasStableIds() = true
    }
}
