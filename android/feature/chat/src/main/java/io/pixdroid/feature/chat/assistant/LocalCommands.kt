package io.pixdroid.feature.chat.assistant

/**
 * Commands the overlay handles on the phone itself, before anything is sent to a model.
 * They cost no tokens and keep working with no internet.
 */
object LocalCommands {
    sealed interface Command {
        /** Open the full chat app and close the overlay. */
        data object OpenChat : Command
    }

    // What the speech recognizer really hears when someone says "chat" (seen in the debug log).
    private val chatWordsEn = setOf("chat", "chats", "chatt", "chit", "chip", "chest", "chet", "chap", "chad", "shat", "chatting")
    private val chatWordsHe = setOf("צאט", "הצאט", "צט", "הצט", "צאטים")
    private val openWordsEn = setOf("open", "show", "launch", "start", "go")
    private val openWordsHe = setOf("פתח", "תפתח", "הצג", "תראה", "הראה", "עבור")
    private val fillerEn = setOf("the", "your", "my", "a", "me", "app", "window", "to", "pix", "pics", "hey", "please", "can", "you", "could", "up", "pixdroid", "pixel")
    private val fillerHe = setOf("את", "ל", "לי", "בבקשה", "פיקס", "אפליקציית", "חלון", "ה")

    /** Returns the command the text asks for, or null when it is meant for the model. */
    fun parse(text: String): Command? {
        val cleaned = text.lowercase()
            .replace("'", "").replace("’", "").replace("׳", "").replace("\"", "").replace("״", "")
            .replace(Regex("[.,!?;:]"), " ")
        val words = cleaned.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty() || words.size > 8) return null
        val open = words.indexOfFirst { it in openWordsEn || it in openWordsHe }
        if (open < 0) return null
        val rest = words.drop(open + 1)
        if (rest.isEmpty()) return null
        val chat = rest.indexOfFirst { it in chatWordsEn || it in chatWordsHe }
        if (chat < 0) return null
        // Everything between "open" and "chat" must be harmless filler: "open your chat", "פתח את הצאט".
        val between = rest.subList(0, chat)
        if (between.any { it !in fillerEn && it !in fillerHe }) return null
        // And only filler may follow: "open chat app" yes, "open chat history with Dan" no.
        val after = rest.drop(chat + 1)
        if (after.any { it !in fillerEn && it !in fillerHe }) return null
        return Command.OpenChat
    }
}
