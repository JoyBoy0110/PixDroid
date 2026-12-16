package io.pixdroid.prefs

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** A release on GitHub that has an installable APK. */
data class UpdateInfo(val version: String, val apkUrl: String, val sizeBytes: Long, val notes: String)

/** Checks GitHub Releases for a newer PixDroid and installs it over the current app, keeping data. */
object Updater {
    private const val LATEST = "https://api.github.com/repos/JoyBoy0110/PixDroid/releases/latest"

    /** True when [latest] is a higher version than [current] ("3.4.1" vs "3.10.0" compares numerically). */
    fun isNewer(current: String, latest: String): Boolean {
        fun parts(v: String) = v.trim().removePrefix("v").split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val a = parts(current); val b = parts(latest)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
            if (x != y) return y > x
        }
        return false
    }

    /** Picks the release's arm64 APK. Returns null when the release has none. */
    fun parseRelease(json: String): UpdateInfo? {
        val o: JsonObject = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return null
        val tag = o["tag_name"]?.jsonPrimitive?.content ?: return null
        val assets: JsonArray = o["assets"]?.jsonArray ?: return null
        val apk = assets.map { it.jsonObject }
            .filter { it["name"]?.jsonPrimitive?.content?.endsWith(".apk") == true }
            .let { l -> l.firstOrNull { it["name"]?.jsonPrimitive?.content?.contains("arm64") == true } ?: l.firstOrNull() }
            ?: return null
        return UpdateInfo(
            version = tag.removePrefix("v"),
            apkUrl = apk["browser_download_url"]?.jsonPrimitive?.content ?: return null,
            sizeBytes = apk["size"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0,
            notes = o["body"]?.jsonPrimitive?.content.orEmpty(),
        )
    }

    fun currentVersion(context: Context): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()

    /** The newest release if it is newer than this install, else null. Throws on network errors. */
    suspend fun check(context: Context): UpdateInfo? = withContext(Dispatchers.IO) {
        val c = URL(LATEST).openConnection() as HttpURLConnection
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.connectTimeout = 10_000; c.readTimeout = 15_000
        try {
            if (c.responseCode != 200) error("GitHub answered ${c.responseCode}")
            val info = parseRelease(c.inputStream.bufferedReader().readText())
            info?.takeIf { isNewer(currentVersion(context), it.version) }
        } finally { c.disconnect() }
    }

    /** Downloads the APK into the cache, reporting 0..1 progress. */
    suspend fun download(context: Context, info: UpdateInfo, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val out = File(dir, "PixDroid-${info.version}.apk")
        val c = URL(info.apkUrl).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 30_000
        try {
            if (c.responseCode != 200) error("Download failed (${c.responseCode})")
            val total = c.contentLengthLong.takeIf { it > 0 } ?: info.sizeBytes
            c.inputStream.use { input ->
                out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024); var done = 0L
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        o.write(buf, 0, n); done += n
                        if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
        } finally { c.disconnect() }
        out
    }

    fun canInstall(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(context: Context) {
        context.startActivity(
            Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /** Hands the APK to Android's installer. Same signing key and a higher version = an update that keeps your data. */
    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
