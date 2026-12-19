package io.pixdroid.assistant

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import java.io.ByteArrayOutputStream

/** Turns a picture the person picked or shared into a small JPEG data URL a vision model can read. */
object ImageData {
    private const val MAX_EDGE = 1600

    /** The scale (a power of two) that brings the longer edge close to [MAX_EDGE] when decoding. */
    internal fun sampleSize(width: Int, height: Int): Int {
        var s = 1
        while (maxOf(width, height) / (s * 2) >= MAX_EDGE) s *= 2
        return s
    }

    fun toDataUrl(context: Context, uri: Uri): String? {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return null
        if (bounds.outWidth <= 0) return null
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight) }
        var bmp = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        val longest = maxOf(bmp.width, bmp.height)
        if (longest > MAX_EDGE) {
            val f = MAX_EDGE.toFloat() / longest
            bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * f).toInt(), (bmp.height * f).toInt(), true)
        }
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
        return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }
}
