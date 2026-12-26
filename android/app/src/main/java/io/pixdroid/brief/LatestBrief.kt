package io.pixdroid.brief

import io.pixdroid.core.data.local.entity.MessageEntity

/** How far back in the Daily review chat to look for the brief. */
const val BRIEF_SEARCH = 100

/**
 * The newest brief in the Daily review chat ([newestFirst]). Answers to questions asked there are not briefs:
 * a brief has section headings, or nobody asked for it just before (scheduled, or from a button).
 */
fun latestBrief(newestFirst: List<MessageEntity>): MessageEntity? = newestFirst.withIndex().firstOrNull { (i, m) ->
    m.sender == "AGENT" && !m.content.startsWith("⚠️") &&
        (m.content.lineSequence().any { it.startsWith("## ") } || newestFirst.getOrNull(i + 1)?.sender != "USER")
}?.value
