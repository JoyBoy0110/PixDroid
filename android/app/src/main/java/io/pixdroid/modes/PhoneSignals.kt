package io.pixdroid.modes

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.location.Location
import android.location.LocationManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import io.pixdroid.assistant.PixDroidNotificationListener
import java.time.LocalTime

/** Reads the phone. Each value is read once, and only if a rule asks for it. */
class PhoneSignals(private val context: Context) : Signals {
    override val car: Boolean by lazy {
        val uiMode = context.getSystemService(UiModeManager::class.java)?.currentModeType
        uiMode == Configuration.UI_MODE_TYPE_CAR || androidAutoConnected()
    }

    private val audioDevices: List<AudioDeviceInfo> by lazy {
        context.getSystemService(AudioManager::class.java)?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.toList().orEmpty()
    }

    override val bluetoothDevices: List<String> by lazy {
        audioDevices.filter {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        }.map { it.productName.toString() }.distinct()
    }

    override val headphones: Boolean by lazy {
        audioDevices.any {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
        }
    }

    override val speedKmh: Double? by lazy { readSpeed() }

    /** Running manual routines, plus the text of the notification Samsung shows while a mode is on. */
    override val samsungActive: List<String> by lazy {
        samsungRoutines().filter { it.second }.map { it.first } +
            PixDroidNotificationListener.activeText(SAMSUNG_PACKAGE)
    }

    override val doNotDisturb: Boolean by lazy {
        val filter = context.getSystemService(NotificationManager::class.java)?.currentInterruptionFilter
        filter != null && filter != NotificationManager.INTERRUPTION_FILTER_ALL &&
            filter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
    }

    override val charging: Boolean by lazy {
        context.getSystemService(BatteryManager::class.java)?.isCharging == true
    }

    override val minuteOfDay: Int by lazy { LocalTime.now().let { it.hour * 60 + it.minute } }

    private fun androidAutoConnected(): Boolean = runCatching {
        context.contentResolver.query(
            Uri.parse("content://androidx.car.app.connection"), arrayOf("CarConnectionState"), null, null, null
        )?.use { it.moveToFirst() && it.getInt(0) != 0 }
    }.getOrNull() == true

    /** Routine name to "is running". Empty when Samsung's app is missing or refuses. */
    fun samsungRoutines(): List<Pair<String, Boolean>> = runCatching { querySamsung() }.getOrDefault(emptyList())

    private fun querySamsung(): List<Pair<String, Boolean>> {
        val out = mutableListOf<Pair<String, Boolean>>()
        context.contentResolver.query(Uri.parse(SAMSUNG_ROUTINES), null, null, null, null)?.use { c ->
            val name = c.getColumnIndex("name")
            val running = c.getColumnIndex("is_running")
            while (name >= 0 && c.moveToNext()) {
                val on = running >= 0 && c.getString(running).let { it == "1" || it.equals("true", ignoreCase = true) }
                out += c.getString(name).orEmpty() to on
            }
        }
        return out
    }

    /** One line per signal, for "what does the phone see now?". */
    fun describe(): String = buildString {
        appendLine("Android Auto or car mode: ${yes(car)}")
        appendLine("Bluetooth audio: ${bluetoothDevices.joinToString().ifEmpty { "none" }}")
        appendLine("Speed: ${speedKmh?.let { "${it.toInt()} km/h" } ?: "no recent GPS fix"}")
        appendLine("Samsung: ${samsungReport()}")
        appendLine("Do Not Disturb: ${yes(doNotDisturb)}")
        appendLine("Charging: ${yes(charging)}")
        append("Headphones: ${yes(headphones)}")
    }

    fun samsungReport(): String {
        val routines = runCatching { querySamsung() }
        val note = PixDroidNotificationListener.activeText(SAMSUNG_PACKAGE).joinToString().ifEmpty { "none" }
        val list = routines.fold(
            { r ->
                if (r.isEmpty()) {
                    "no routines reported"
                } else {
                    "${r.size} routines, running: ${r.filter { it.second }.joinToString { it.first }.ifEmpty { "none" }}"
                }
            },
            { "cannot read routines (${it.javaClass.simpleName}: ${it.message.orEmpty().take(300)})" },
        )
        return "$list; mode notification: $note"
    }

    private fun yes(b: Boolean) = if (b) "yes" else "no"

    @SuppressLint("MissingPermission")
    private fun readSpeed(): Double? {
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
        if (fine != PackageManager.PERMISSION_GRANTED) return null
        return runCatching {
            // Ask for a new fix for next time; this answer uses the latest one.
            if (manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                manager.getCurrentLocation(LocationManager.GPS_PROVIDER, null, context.mainExecutor) { _: Location? -> }
            }
            manager.getProviders(true).mapNotNull { manager.getLastKnownLocation(it) }
                .filter { it.hasSpeed() && SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos < MAX_AGE_NANOS }
                .maxByOrNull { it.elapsedRealtimeNanos }
                ?.let { it.speed * 3.6 }
        }.getOrNull()
    }

    companion object {
        const val SAMSUNG_PACKAGE = "com.samsung.android.app.routines"
        private const val SAMSUNG_ROUTINES =
            "content://com.samsung.android.app.routines.externalprovider/routine_list?routine_type=normal&condition_type=manual"
        private const val MAX_AGE_NANOS = 90_000_000_000L
    }
}
