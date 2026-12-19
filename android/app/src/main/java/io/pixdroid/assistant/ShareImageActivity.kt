package io.pixdroid.assistant

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * "Share → PixDroid" for pictures and files (PDF, Word, text, calendar invites): reads the event in it and adds it to the calendar.
 * Has no screen of its own; the result is a toast and the usual calendar notification.
 */
class ShareImageActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri: Uri? = if (android.os.Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
        val app = applicationContext
        if (uri == null) { finish(); return }
        Toast.makeText(app, "PixDroid is reading it…", Toast.LENGTH_SHORT).show()
        val note = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        // The picture is read before this screen closes, then the work carries on in the app's own scope.
        scope.launch {
            val result = MailEvents.fromFile(app, uri, note)
            launchToast(app, result)
        }
        finish()
    }

    private fun launchToast(app: android.content.Context, text: String) {
        android.os.Handler(app.mainLooper).post { Toast.makeText(app, text.replaceFirstChar { it.uppercase() }, Toast.LENGTH_LONG).show() }
    }

    companion object { private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO) }
}
