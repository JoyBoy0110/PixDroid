package io.pixdroid.core.data.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import java.io.ByteArrayOutputStream

/** Any picture (PNG, HEIC, a huge photo) as an upright JPEG small enough to send to a vision model. */
object Jpeg {
    const val MAX_EDGE = 1600

    class Picture(val bytes: ByteArray, val width: Int, val height: Int)

    fun fit(width: Int, height: Int): Pair<Int, Int> {
        val longest = maxOf(width, height)
        if (longest <= MAX_EDGE) return width to height
        return maxOf(1, width * MAX_EDGE / longest) to maxOf(1, height * MAX_EDGE / longest)
    }

    /** Null when [uri] is not a picture Android can decode. ImageDecoder applies the camera's rotation. */
    fun from(context: Context, uri: Uri): Picture? = runCatching {
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            val (w, h) = fit(info.size.width, info.size.height)
            decoder.setTargetSize(w, h)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 82, out)
        Picture(out.toByteArray(), bitmap.width, bitmap.height).also { bitmap.recycle() }
    }.getOrNull()
}
