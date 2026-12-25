package io.pixdroid.assistant

import android.content.Context
import android.net.Uri
import android.util.Base64
import io.pixdroid.core.data.local.Jpeg

/** Turns a picture the person picked or shared into a small JPEG data URL a vision model can read. */
object ImageData {
    fun toDataUrl(context: Context, uri: Uri): String? =
        Jpeg.from(context, uri)?.let { "data:image/jpeg;base64," + Base64.encodeToString(it.bytes, Base64.NO_WRAP) }
}
