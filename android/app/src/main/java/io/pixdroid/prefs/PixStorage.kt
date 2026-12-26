package io.pixdroid.prefs

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.OutputStream

/**
 * Writes user-visible files (wake-up voice samples, memory exports) into the folder the user
 * picked in Preferences (a Storage Access Framework tree). Falls back to the app's own
 * external files directory when no folder is chosen.
 */
object PixStorage {

    /** Human-readable description of where files go. */
    fun describe(context: Context): String {
        val uri = PixPrefs.from(context).storageTreeUri ?: return fallbackDir(context).absolutePath
        return DocumentFile.fromTreeUri(context, Uri.parse(uri))?.name?.let { "$it (chosen folder)" } ?: uri
    }

    private fun fallbackDir(context: Context): File =
        File(context.getExternalFilesDir(null) ?: context.filesDir, "PixDroid").apply { mkdirs() }

    /** Opens an output stream for [fileName] inside [subDir] of the storage location. */
    fun openOutput(context: Context, subDir: String, fileName: String, mime: String): OutputStream? {
        val treeUri = PixPrefs.from(context).storageTreeUri
        if (treeUri != null) {
            val root = DocumentFile.fromTreeUri(context, Uri.parse(treeUri))
            if (root != null && root.canWrite()) {
                val dir = root.findFile(subDir)?.takeIf { it.isDirectory } ?: root.createDirectory(subDir)
                val existing = dir?.findFile(fileName)
                val file = existing ?: dir?.createFile(mime, fileName)
                val out = file?.uri?.let { context.contentResolver.openOutputStream(it, "wt") }
                if (out != null) return out
            }
        }
        val dir = File(fallbackDir(context), subDir).apply { mkdirs() }
        return File(dir, fileName).outputStream()
    }

    /** One saved file, wherever it is. */
    class Stored(val name: String, val read: () -> ByteArray, val delete: () -> Boolean)

    /** Files in [subDir], both in the chosen folder and in the app folder used before one was picked. */
    fun files(context: Context, subDir: String): List<Stored> {
        val tree = PixPrefs.from(context).storageTreeUri
            ?.let { DocumentFile.fromTreeUri(context, Uri.parse(it))?.findFile(subDir) }
            ?.listFiles()?.mapNotNull { file ->
                val name = file.name ?: return@mapNotNull null
                Stored(name, { context.contentResolver.openInputStream(file.uri)!!.use { it.readBytes() } }, { file.delete() })
            }.orEmpty()
        val own = File(fallbackDir(context), subDir).listFiles().orEmpty()
            .map { Stored(it.name, { it.readBytes() }, { it.delete() }) }
        return tree + own
    }
}
