package io.pixdroid.assistant.actions

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import io.pixdroid.core.data.remote.dto.ToolRequest
import io.pixdroid.core.data.remote.dto.ToolResponse

class ClipboardActionHandler : ActionHandler {
    override val supportedActions = setOf("clipboard_copy", "clipboard_read", "add_note")

    override suspend fun handle(request: ToolRequest, context: Context): ToolResponse {
        return when (request.action) {
            "clipboard_copy" -> handleCopy(request, context)
            "clipboard_read" -> handleRead(request, context)
            "add_note" -> handleAddNote(request, context)
            else -> ToolResponse(request.requestId, false, error = "Unknown clipboard action")
        }
    }

    private fun handleCopy(request: ToolRequest, context: Context): ToolResponse {
        val text = request.stringParam("text")
            ?: return ToolResponse(request.requestId, false, error = "text required")

        return try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("PixDroid", text))
            ToolResponse(request.requestId, true, result = "Copied to clipboard: ${text.take(100)}")
        } catch (e: Exception) {
            ToolResponse(request.requestId, false, error = "Failed to copy: ${e.message}")
        }
    }

    private fun handleRead(request: ToolRequest, context: Context): ToolResponse {
        return try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            if (!clipboard.hasPrimaryClip()) {
                return ToolResponse(request.requestId, true, result = "Clipboard is empty")
            }
            val clip = clipboard.primaryClip
            val text = clip?.getItemAt(0)?.text?.toString() ?: "(non-text content)"
            ToolResponse(request.requestId, true, result = text)
        } catch (e: Exception) {
            ToolResponse(request.requestId, false, error = "Failed to read clipboard: ${e.message}")
        }
    }

    /**
     * Adds a note in the notes app chosen in Preferences (the note is shared to it as text), or,
     * with no app chosen, as a text file in PixDroid's storage folder.
     */
    private fun handleAddNote(request: ToolRequest, context: Context): ToolResponse {
        val text = request.stringParam("text")?.takeIf { it.isNotBlank() }
            ?: return ToolResponse(request.requestId, false, error = "text required")
        val title = request.stringParam("title")?.trim().orEmpty()
        val pkg = io.pixdroid.prefs.PixPrefs.from(context).notesPackage
        val pm = context.packageManager
        if (pkg != null && pm.getLaunchIntentForPackage(pkg) != null) {
            val appName = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
            val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = "text/plain"
                setPackage(pkg)
                putExtra(android.content.Intent.EXTRA_TEXT, text)
                if (title.isNotEmpty()) {
                    putExtra(android.content.Intent.EXTRA_SUBJECT, title)
                    putExtra(android.content.Intent.EXTRA_TITLE, title)
                }
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            return launchActivity(request, context, intent, "Note sent to $appName (it opens there and is saved by the app)")
        }
        return try {
            val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH-mm-ss", java.util.Locale.US).format(java.util.Date())
            val safe = title.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().take(40)
            val name = if (safe.isEmpty()) "$stamp.md" else "$stamp $safe.md"
            val out = io.pixdroid.prefs.PixStorage.openOutput(context, "Notes", name, "text/markdown")
                ?: return ToolResponse(request.requestId, false, error = "Could not open the storage folder for notes")
            out.use { it.write((if (title.isEmpty()) text else "# $title\n\n$text").toByteArray()) }
            ToolResponse(request.requestId, true, result = "Note saved in PixDroid notes: $name")
        } catch (e: Exception) {
            ToolResponse(request.requestId, false, error = "Failed to save the note: ${e.message}")
        }
    }
}
