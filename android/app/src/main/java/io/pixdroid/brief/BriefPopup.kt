package io.pixdroid.brief

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.widget.ImageView
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.pixdroid.AppLog
import io.pixdroid.MainActivity
import io.pixdroid.core.ui.theme.DesignStyle
import io.pixdroid.prefs.PixPrefs
import io.pixdroid.widget.PixDailyWidget
import io.pixdroid.widget.briefLines
import io.pixdroid.widget.skinOf
import io.pixdroid.widget.mascotFor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime

/** True when the pop-up is due: switched on, past the chosen time, and not yet shown today. */
internal fun popupDue(on: Boolean, time: String, lastDay: String, now: java.time.LocalDateTime): Boolean {
    if (!on) return false
    val t = runCatching { LocalTime.parse(time) }.getOrDefault(LocalTime.of(8, 0))
    return now.toLocalTime() >= t && lastDay != now.toLocalDate().toString()
}

/**
 * The daily brief as a pop-up over whatever is on screen, once a day: the first time the phone is
 * unlocked after the chosen hour. After that it lives in the Brief page and the widget.
 */
object BriefPopup {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var view: View? = null
    private var registered = false

    fun register(context: Context) {
        if (registered) return
        registered = true
        val app = context.applicationContext
        app.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { maybeShow(c) }
        }, IntentFilter(Intent.ACTION_USER_PRESENT), Context.RECEIVER_NOT_EXPORTED)
    }

    fun maybeShow(context: Context) {
        val p = PixPrefs.from(context)
        if (!popupDue(p.briefPopupOn, p.briefPopupTime, p.briefPopupDay, java.time.LocalDateTime.now())) return
        show(context, force = false)
    }

    /** [force] shows it now without touching the once-a-day mark (the Developer options test). */
    @SuppressLint("SetTextI18n")
    fun show(context: Context, force: Boolean) {
        val app = context.applicationContext
        if (!Settings.canDrawOverlays(app)) { AppLog.add("brief", "pop-up skipped: no overlay permission"); return }
        if (!force) PixPrefs.from(app).briefPopupDay = LocalDate.now().toString()
        scope.launch {
            val b = BriefRepository.load(app)
            dismiss(app)
            val sk = skinOf(app, b.part)
            val d = app.resources.displayMetrics.density
            fun dp(v: Int) = (v * d).toInt()
            fun label(t: String, size: Float, color: Int, bold: Boolean = false) = TextView(app).apply {
                text = t; textSize = size; setTextColor(color); if (bold) typeface = Typeface.DEFAULT_BOLD
            }
            fun round(fill: Int, radius: Int) = GradientDrawable().apply { setColor(fill); cornerRadius = dp(radius).toFloat() }

            // The greeting and the page's summary head the sheet; each section below is its own card.
            val body = LinearLayout(app).apply { orientation = LinearLayout.VERTICAL }
            var box: LinearLayout? = null
            briefLines(b).filter { !it.hero }.forEach { l ->
                if (l.heading) {
                    box = LinearLayout(app).apply {
                        orientation = LinearLayout.VERTICAL
                        background = round(sk.card, 22)
                        setPadding(dp(16), dp(12), dp(16), dp(12))
                    }
                    body.addView(box, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
                }
                val row: View = if (l.columns.isEmpty()) {
                    label(l.text, if (l.heading) 13f else 14f, if (l.heading && sk.dark) sk.accent else sk.text, l.heading)
                } else LinearLayout(app).apply {
                    l.columns.forEach { addView(label(it, 12f, sk.text).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(0, -2, 1f)) }
                    setPadding(0, dp(4), 0, dp(4))
                }
                (box ?: body).addView(row)
            }

            val head = LinearLayout(app).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(ImageView(app).apply { setImageBitmap(mascotFor(app)) }, LinearLayout.LayoutParams(dp(44), dp(44)))
                addView(LinearLayout(app).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(12), 0, 0, 0)
                    addView(label(greetingFor(b.part), 20f, sk.text, true))
                    addView(label(b.summary(), 13f, sk.textSoft))
                }, LinearLayout.LayoutParams(0, -2, 1f))
            }
            // Cap the scrolling part so the buttons stay on screen.
            val scroll = object : ScrollView(app) {
                override fun onMeasure(w: Int, h: Int) =
                    super.onMeasure(w, MeasureSpec.makeMeasureSpec((resources.displayMetrics.heightPixels * 0.55f).toInt(), MeasureSpec.AT_MOST))
            }.apply { addView(body) }

            fun btn(t: String, fill: Int, textColor: Int, click: () -> Unit) = Button(app).apply {
                text = t; isAllCaps = false; textSize = 15f; setTextColor(textColor)
                background = round(fill, 24)
                setOnClickListener { click() }
            }
            val buttons = LinearLayout(app).apply {
                setPadding(0, dp(12), 0, 0)
                addView(btn("Close", if (sk.dark) 0x24FFFFFF else 0x14000000, sk.text) { dismiss(app) },
                    LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(8) })
                val onAccent = if (android.graphics.Color.luminance(sk.accent) > 0.35f) Color.parseColor("#050510") else Color.WHITE
                addView(btn("Open brief", sk.accent, onAccent) {
                    dismiss(app)
                    app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        .putExtra(PixDailyWidget.EXTRA_OPEN_BRIEF, true))
                }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(8) })
            }

            // The style's surface (kept opaque over other apps) with the time-of-day wash on top.
            val base = GradientDrawable().apply {
                val fill = when (sk.style) {
                    DesignStyle.CLASSIC -> if (sk.dark) "#161A2B" else "#FFFFFF"
                    DesignStyle.REFINED -> if (sk.dark) "#1D1E25" else "#FFFFFF"
                    DesignStyle.GLASS -> if (sk.dark) "#181B40" else "#EEF2FF"
                    DesignStyle.MINIMAL -> if (sk.dark) "#000000" else "#FFFFFF"
                }
                setColor(Color.parseColor(fill))
                cornerRadius = dp(32).toFloat()
                when (sk.style) {
                    DesignStyle.CLASSIC -> setStroke(dp(1), (sk.accent and 0x00FFFFFF) or (0x59 shl 24))
                    DesignStyle.GLASS -> setStroke(dp(1), Color.parseColor("#80FFFFFF"))
                    DesignStyle.MINIMAL -> setStroke(dp(1), if (sk.dark) Color.parseColor("#33FFFFFF") else Color.parseColor("#22000000"))
                    DesignStyle.REFINED -> {}
                }
            }
            val wash = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf((sk.tint and 0x00FFFFFF) or (sk.washAlpha shl 24), sk.tint and 0x00FFFFFF))
                .apply { cornerRadius = dp(32).toFloat() }
            val card = LinearLayout(app).apply {
                orientation = LinearLayout.VERTICAL
                background = LayerDrawable(arrayOf(base, wash))
                setPadding(dp(18), dp(20), dp(18), dp(16))
                isClickable = true // a tap on the sheet must not fall through and close it
                addView(head)
                addView(scroll, LinearLayout.LayoutParams(-1, -2))
                addView(buttons)
            }
            val root = FrameLayout(app).apply {
                setBackgroundColor(Color.parseColor("#80000000"))
                setOnClickListener { dismiss(app) }
                addView(card, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(dp(8), dp(48), dp(8), dp(24)) })
            }
            val lp = WindowManager.LayoutParams(
                -1, -1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT,
            )
            if (Build.VERSION.SDK_INT >= 28) lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            runCatching { app.getSystemService(WindowManager::class.java).addView(root, lp); view = root }
                .onFailure { AppLog.error("brief", it as? Exception ?: Exception(it)) }
            AppLog.add("brief", "pop-up shown (force=$force)")
        }
    }

    fun dismiss(context: Context) {
        view?.let { v -> runCatching { context.getSystemService(WindowManager::class.java).removeView(v) } }
        view = null
    }
}
