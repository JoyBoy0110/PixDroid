package io.pixdroid.core.domain.model

/** A chat. An empty [title] means untitled; the UI shows a localized "New chat". */
data class Conversation(
    val id: String,
    val title: String,
    val pinned: Boolean,
    val updatedAt: Long
) {
    companion object {
        const val DEFAULT_ID = "default"
        const val DAILY_REVIEW_ID = "daily-review"
        const val MAX_TITLE = 40

        /** Title taken from the first thing the user says. */
        fun titleFrom(text: String): String =
            text.trim().replace(Regex("\\s+"), " ").take(MAX_TITLE)
    }
}
