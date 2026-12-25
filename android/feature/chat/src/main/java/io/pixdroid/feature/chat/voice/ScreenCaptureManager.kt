package io.pixdroid.feature.chat.voice

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import io.pixdroid.core.domain.model.ImageAttachment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

class ScreenCaptureManager(
    private val screenshotSource: ScreenshotSource,
    private val context: Context,
    private val setOverlayVisibility: (Boolean) -> Unit
) {

    val isAvailable: Boolean get() = screenshotSource.isAvailable

    suspend fun captureFrame(): ImageAttachment? {
        if (!screenshotSource.isAvailable) return null
        return try {
            withContext(Dispatchers.Main) {
                setOverlayVisibility(false)
            }
            delay(150)
            val bitmap = screenshotSource.takeScreenshot() ?: return null
            withContext(Dispatchers.IO) {
                try {
                    val imagesDir = File(context.cacheDir, "images").apply { mkdirs() }
                    val file = File(imagesDir, "screen_cap_${System.currentTimeMillis()}.jpg")
                    // Only looked at, never tapped, so a smaller picture is enough.
                    val f = minOf(1f, MAX_EDGE.toFloat() / maxOf(bitmap.width, bitmap.height))
                    val small = if (f < 1f) Bitmap.createScaledBitmap(bitmap, (bitmap.width * f).toInt(), (bitmap.height * f).toInt(), true) else bitmap
                    file.outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 80, it) }
                    bitmap.recycle()

                    val uri = androidx.core.content.FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        file
                    )
                    ImageAttachment(uri = uri.toString())
                } catch (e: Exception) {
                    bitmap.recycle()
                    throw e
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to capture screen frame", e)
            null
        } finally {
            withContext(Dispatchers.Main) {
                setOverlayVisibility(true)
            }
        }
    }

    companion object {
        private const val TAG = "ScreenCaptureManager"
        private const val MAX_EDGE = 1600
    }
}
