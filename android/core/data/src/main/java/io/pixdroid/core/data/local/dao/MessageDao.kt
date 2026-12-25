package io.pixdroid.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import io.pixdroid.core.data.local.entity.MessageEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY timestamp DESC LIMIT :limit")
    fun getRecentMessages(conversationId: String, limit: Int): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId AND timestamp < :beforeTimestamp ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getMessagesBefore(conversationId: String, beforeTimestamp: Long, limit: Int): List<MessageEntity>

    /** The newest message the assistant wrote in a chat (the daily brief widget shows it). */
    @Query("SELECT * FROM messages WHERE conversationId = :conversationId AND sender = 'AGENT' AND content NOT LIKE '⚠️%' ORDER BY timestamp DESC LIMIT 1")
    fun latestAgentMessage(conversationId: String): Flow<MessageEntity?>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId AND sender = 'AGENT' AND content NOT LIKE '⚠️%' ORDER BY timestamp DESC LIMIT 1")
    suspend fun latestAgentMessageOnce(conversationId: String): MessageEntity?

    @Query("SELECT * FROM messages")
    suspend fun all(): List<MessageEntity>

    @Query("DELETE FROM messages WHERE id = :id")
    suspend fun deleteById(id: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: MessageEntity)

    @Update
    suspend fun update(message: MessageEntity)

    @Query("DELETE FROM messages WHERE conversationId = :conversationId")
    suspend fun deleteConversation(conversationId: String)

    /** Ids of chats with a message containing [pattern] (a LIKE pattern such as %word%). */
    @Query("SELECT DISTINCT conversationId FROM messages WHERE content LIKE :pattern ESCAPE '\\'")
    suspend fun conversationsMatching(pattern: String): List<String>
}
