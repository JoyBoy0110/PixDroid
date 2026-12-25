package io.pixdroid.core.data.local

import android.content.Context
import android.net.Uri
import android.util.Base64
import io.pixdroid.core.domain.model.ImageData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class ImageFileStorage(private val context: Context) {

    private val imageDir = File(context.filesDir, "chat_images").also { it.mkdirs() }

    data class SaveResult(
        val imageData: ImageData,
        val base64: String
    )

    suspend fun saveFromUri(uriString: String): SaveResult = withContext(Dispatchers.IO) {
        val uri = Uri.parse(uriString)
        // Stored and sent as JPEG, as the backend labels it; anything undecodable goes through untouched.
        val picture = Jpeg.from(context, uri)
        val bytes = picture?.bytes ?: context.contentResolver.openInputStream(uri)?.use {
            it.readBytes()
        } ?: error("Cannot read URI: $uriString")

        val file = File(imageDir, "${UUID.randomUUID()}.jpg")
        file.writeBytes(bytes)

        SaveResult(
            imageData = ImageData(file.absolutePath, picture?.width ?: -1, picture?.height ?: -1),
            base64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        )
    }
}
