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
            val sk = skinOf(app)
            val d = app.resources.displayMetrics.density
            fun dp(v: Int) = (v * d).toInt()
            val lines = briefLines(b)
            val body = LinearLayout(app).apply { orientation = LinearLayout.VERTICAL }
            lines.forEach { l ->
                body.addView(TextView(app).apply {
                    text = l.text
                    when {
                        l.hero && l.text == lines.first().text -> { textSize = 26f; typeface = Typeface.DEFAULT_BOLD; setTextColor(sk.text) }
                        l.hero -> { textSize = 15f; setTextColor(sk.textSoft); setPadding(0, 0, 0, dp(6)) }
                        l.heading -> { textSize = 15f; typeface = Typeface.DEFAULT_BOLD; setTextColor(sk.accent); setPadding(0, dp(14), 0, dp(2)) }
                        else -> { textSize = 14f; setTextColor(sk.text) }
                    }
                })
            }
            val card = LinearLayout(app).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(22), dp(22), dp(22), dp(16))
                background = GradientDrawable().apply {
                    cornerRadius = dp(28).toFloat()
                    when (sk.style) {
                        DesignStyle.CLASSIC -> { setColor(if (sk.dark) Color.parseColor("#F2101A2B") else Color.parseColor("#F5FFFFFF")); setStroke(dp(2), sk.accent) }
                        DesignStyle.REFINED -> setColor(if (sk.dark) Color.parseColor("#FA1D1E25") else Color.WHITE)
                        DesignStyle.GLASS -> {
                            colors = if (sk.dark) intArrayOf(Color.parseColor("#F02B2860"), Color.parseColor("#F0161A3B")) else intArrayOf(Color.parseColor("#F5FFFFFF"), Color.parseColor("#F0DCE6FF"))
                            setStroke(dp(1), if (sk.dark) Color.parseColor("#80FFFFFF") else Color.WHITE)
                        }
                        DesignStyle.MINIMAL -> { setColor(if (sk.dark) Color.BLACK else Color.WHITE); setStroke(dp(1), if (sk.dark) Color.parseColor("#33FFFFFF") else Color.parseColor("#22000000")) }
                    }
                }
                addView(ScrollView(app).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
                fun btn(label: String, filled: Boolean, click: () -> Unit) = Button(app).apply {
                    text = label; isAllCaps = false; textSize = 16f
                    setTextColor(if (filled) Color.WHITE else sk.text)
                    background = GradientDrawable().apply {
                        cornerRadius = dp(24).toFloat()
                        if (filled) setColor(sk.accent) else { setColor(Color.TRANSPARENT); setStroke(dp(2), sk.accent) }
                    }
                    setOnClickListener { click() }
                }
                addView(LinearLayout(app).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(14), 0, 0)
                    addView(btn("Close", false) { dismiss(app) }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(8) })
                    addView(btn("Open brief", true) {
                        dismiss(app)
                        app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            .putExtra(PixDailyWidget.EXTRA_OPEN_BRIEF, true))
                    }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(8) })
                })
            }
            val root = FrameLayout(app).apply {
                setBackgroundColor(Color.parseColor("#B3000000"))
                setOnClickListener { dismiss(app) }
                addView(card, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER).apply { setMargins(dp(18), dp(60), dp(18), dp(60)) })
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
