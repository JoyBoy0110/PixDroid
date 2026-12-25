package io.pixdroid.core.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "messages", indices = [androidx.room.Index("conversationId", "timestamp")])
data class MessageEntity(
    @PrimaryKey val id: String,
    val content: String,
    val sender: String,
    val imagePathList: String?,
    val timestamp: Long,
    val status: String,
    val messageType: String? = null,
    val conversationId: String = "default",
    /** Steps of the work, one per line. */
    val thoughts: String? = null,
    val thinkingMs: Long = 0
)
