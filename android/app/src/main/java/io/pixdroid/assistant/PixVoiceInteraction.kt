package io.pixdroid.assistant

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService

/** Lets PixDroid be chosen as the phone's default digital assistant (side-button long press, swipe from corner). */
class PixInteractionService : VoiceInteractionService()

class PixSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = PixSession(this)
}

/** When the system summons the assistant, open the voice overlay and get out of the way. */
class PixSession(context: Context) : VoiceInteractionSession(context) {
    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        io.pixdroid.AppLog.add("assist", "summoned by the system assistant gesture")
        runCatching {
            context.startActivity(Intent(context, AssistantActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { io.pixdroid.AppLog.add("assist", "could not open the overlay: ${it.message}") }
        hide()
    }
}
