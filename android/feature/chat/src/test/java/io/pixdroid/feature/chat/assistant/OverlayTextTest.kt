package io.pixdroid.feature.chat.assistant

import io.pixdroid.core.domain.model.VoicePhase
import io.pixdroid.feature.chat.voice.VoiceModeState
import io.pixdroid.core.ui.component.PixMood
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class OverlayTextTest {
    @Test fun idleShowsNoCard() {
        assertEquals("", overlayText(VoiceModeState(phase = VoicePhase.LISTENING)))
    }

    @Test fun listeningShowsWhatYouSay() {
        assertEquals("call dad", overlayText(VoiceModeState(phase = VoicePhase.LISTENING, recognizedText = "call dad")))
    }

    @Test fun speakingShowsTheReply() {
        assertEquals("Calling dad", overlayText(VoiceModeState(phase = VoicePhase.SPEAKING, responseText = "Calling dad", recognizedText = "call dad")))
    }

    @Test fun errorWinsOverEverything() {
        assertEquals("boom", overlayText(VoiceModeState(phase = VoicePhase.ERROR, responseText = "x", errorMessage = "boom")))
    }

    @Test fun reactionAfterAReply() {
        assertEquals(PixMood.Love, reactionFor("Thank you", "Sure"))
        assertEquals(PixMood.Confused, reactionFor("call", "Which dad? "))
        assertEquals(PixMood.Happy, reactionFor("call dad", "Calling dad."))
    }

    @Test fun moodFollowsPhase() {
        assertEquals(PixMood.Listening, moodFor(VoicePhase.LISTENING))
        assertEquals(PixMood.Thinking, moodFor(VoicePhase.THINKING))
        assertEquals(PixMood.Speaking, moodFor(VoicePhase.SPEAKING))
        assertEquals(PixMood.Sorry, moodFor(VoicePhase.ERROR))
        assertEquals(PixMood.Sleeping, moodFor(VoicePhase.PAUSED))
        assertEquals(PixMood.Idle, moodFor(VoicePhase.IDLE))
    }
}
