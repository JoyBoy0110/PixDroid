package io.pixdroid.assistant.actions

import android.app.SearchManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import androidx.core.app.NotificationManagerCompat
import io.pixdroid.assistant.PixDroidNotificationListener
import io.pixdroid.core.data.remote.dto.ToolRequest
import io.pixdroid.core.data.remote.dto.ToolResponse
import io.pixdroid.prefs.PixPrefs

class MediaActionHandler : ActionHandler {
    override val supportedActions = setOf(
        "media_play_pause", "media_next", "media_previous", "play_music_search", "now_playing"
    )

    override fun requiredPermissions(action: String): List<PermissionRequirement> =
        if (action == "now_playing") listOf(
            PermissionRequirement.Special(
                check = { ctx -> NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName) },
                settingsIntent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
                description = "Notification access (needed to see the playing song)"
            )
        ) else emptyList()

    override suspend fun handle(request: ToolRequest, context: Context): ToolResponse {
        return when (request.action) {
            "media_play_pause" -> dispatchMediaKey(context, request, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, "Play/Pause toggled")
            "media_next" -> dispatchMediaKey(context, request, KeyEvent.KEYCODE_MEDIA_NEXT, "Skipped to next track")
            "media_previous" -> dispatchMediaKey(context, request, KeyEvent.KEYCODE_MEDIA_PREVIOUS, "Skipped to previous track")
            "play_music_search" -> handlePlayMusicSearch(request, context)
            "now_playing" -> handleNowPlaying(request, context)
            else -> ToolResponse(request.requestId, false, error = "Unknown media action")
        }
    }

    private fun dispatchMediaKey(context: Context, request: ToolRequest, keyCode: Int, successMsg: String): ToolResponse {
        return try {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val downEvent = KeyEvent(KeyEvent.ACTION_DOWN, keyCode)
            val upEvent = KeyEvent(KeyEvent.ACTION_UP, keyCode)
            audioManager.dispatchMediaKeyEvent(downEvent)
            audioManager.dispatchMediaKeyEvent(upEvent)
            ToolResponse(request.requestId, true, result = successMsg)
        } catch (e: Exception) {
            ToolResponse(request.requestId, false, error = "Failed to send media key: ${e.message}")
        }
    }

    private fun handleNowPlaying(request: ToolRequest, context: Context): ToolResponse {
        return try {
            val msm = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val sessions = msm.getActiveSessions(ComponentName(context, PixDroidNotificationListener::class.java))
            if (sessions.isEmpty()) {
                return ToolResponse(request.requestId, true, result = "Nothing is playing right now (no active media session).")
            }
            val lines = sessions.mapNotNull { s ->
                val meta = s.metadata ?: return@mapNotNull null
                val title = meta.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
                if (title.isBlank()) return@mapNotNull null
                val artist = (meta.getString(MediaMetadata.METADATA_KEY_ARTIST)
                    ?: meta.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)).orEmpty()
                val album = meta.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty()
                val state = when (s.playbackState?.state) {
                    PlaybackState.STATE_PLAYING -> "playing"
                    PlaybackState.STATE_PAUSED -> "paused"
                    PlaybackState.STATE_BUFFERING -> "buffering"
                    else -> "stopped"
                }
                val app = try {
                    context.packageManager.getApplicationLabel(
                        context.packageManager.getApplicationInfo(s.packageName, 0)
                    ).toString()
                } catch (_: Exception) { s.packageName }
                buildString {
                    append("$state in $app: \"$title\"")
                    if (artist.isNotBlank()) append(" by $artist")
                    if (album.isNotBlank()) append(" (album: $album)")
                } to (s.playbackState?.state == PlaybackState.STATE_PLAYING)
            }
            if (lines.isEmpty()) {
                return ToolResponse(request.requestId, true, result = "A media app is open but it does not report a song title.")
            }
            // Playing sessions first.
            ToolResponse(request.requestId, true, result = lines.sortedByDescending { it.second }.joinToString("\n") { it.first })
        } catch (e: SecurityException) {
            ToolResponse(request.requestId, false, error = "Notification access is required to read the playing song. Enable it for PixDroid in Settings.")
        } catch (e: Exception) {
            ToolResponse(request.requestId, false, error = "Could not read the playing song: ${e.message}")
        }
    }

    private fun handlePlayMusicSearch(request: ToolRequest, context: Context): ToolResponse {
        val query = request.stringParam("query")
            ?: return ToolResponse(request.requestId, false, error = "query required")
        val pkg = PixPrefs.from(context).musicPackage?.takeIf { it.isNotBlank() }
        val pm = context.packageManager

        val search = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
            putExtra(SearchManager.QUERY, query)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (pkg == null) return launchActivity(request, context, search, "Playing music: $query")

        // The user picked a music app: never fall back to another one.
        val withPkg = Intent(search).setPackage(pkg)
        if (withPkg.resolveActivity(pm) != null) {
            return launchActivity(request, context, withPkg, "Playing music: $query")
        }
        // Apps like Apple Music do not accept "play from search"; open their search page instead.
        if (pkg == APPLE_MUSIC) {
            val view = Intent(Intent.ACTION_VIEW, Uri.parse("https://music.apple.com/search?term=" + Uri.encode(query)))
                .setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (view.resolveActivity(pm) != null) {
                return launchActivity(
                    request, context, view,
                    "Opened Apple Music search for \"$query\". Apple Music cannot start playback by itself from outside; tell the user to tap play."
                )
            }
        }
        val launch = pm.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ?: return ToolResponse(request.requestId, false, error = "The preferred music app ($pkg) is not installed.")
        return launchActivity(
            request, context, launch,
            "Opened the preferred music app, but it does not support searching from outside. Tell the user to search for \"$query\" there."
        )
    }

    private companion object {
        const val APPLE_MUSIC = "com.apple.android.music"
    }
}
