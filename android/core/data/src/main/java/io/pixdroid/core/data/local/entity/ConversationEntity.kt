package io.pixdroid.core.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** One chat. An empty [title] means "untitled" and is named from the first message. */
@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey val id: String,
    val title: String,
    val pinned: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long
)
