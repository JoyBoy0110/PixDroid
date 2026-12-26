package io.pixdroid.feature.chat.assistant

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class LocalCommandsTest {
    private val open = LocalCommands.Command.OpenChat

    @Test
    fun understandsOpenChatInEnglish() {
        for (t in listOf("open chat", "Open the chat", "open your chat", "open chat app", "please open the chat", "pics open the chat")) {
            assertEquals(open, LocalCommands.parse(t), t)
        }
    }

    @Test
    fun understandsWhatTheRecognizerActuallyHeard() {
        // From the debug log: the same two words came out as chest, chit and chip.
        for (t in listOf("open your chest", "open your chit", "pics open the chip", "open chit")) {
            assertEquals(open, LocalCommands.parse(t), t)
        }
    }

    @Test
    fun understandsHebrew() {
        for (t in listOf("פתח צ'אט", "תפתח את הצאט", "פתח את הצ׳אט", "פיקס פתח צאט")) {
            assertEquals(open, LocalCommands.parse(t), t)
        }
    }

    @Test
    fun understandsClose() {
        for (t in listOf("close yourself", "Close yourself.", "pix close", "please go away", "can you close yourself now", "תסגור את עצמך", "פיקס סגור")) {
            assertEquals(LocalCommands.Command.Close, LocalCommands.parse(t), t)
        }
        for (t in listOf("close YouTube", "close the door", "how do I close a tab", "close the app", "תסגור את הטלוויזיה")) {
            assertNull(LocalCommands.parse(t), t)
        }
    }

    @Test
    fun leavesEverythingElseToTheModel() {
        for (t in listOf("", "open YouTube", "what is chat gpt", "open chat history with Dan", "chat with me about the weather", "open the door", "send a chat message to mom")) {
            assertNull(LocalCommands.parse(t), t)
        }
    }
}
