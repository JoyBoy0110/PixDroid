package io.pixdroid.core.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import io.pixdroid.core.data.local.converter.Converters
import io.pixdroid.core.data.local.dao.ConversationDao
import io.pixdroid.core.data.local.dao.MessageDao
import io.pixdroid.core.data.local.entity.ConversationEntity
import io.pixdroid.core.data.local.entity.MessageEntity

@Database(entities = [MessageEntity::class, ConversationEntity::class], version = 4, exportSchema = false)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun messageDao(): MessageDao
    abstract fun conversationDao(): ConversationDao

    companion object {
        /** Opening a chat reads it by time; without this it scans every message of every chat. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS index_messages_conversationId_timestamp ON messages (conversationId, timestamp)")
            }
        }

        /** Keeps the steps of the work ("Thought process") with each answer. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN thoughts TEXT")
                db.execSQL("ALTER TABLE messages ADD COLUMN thinkingMs INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Adds chats and keeps every existing message in the first chat ("default"). */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN conversationId TEXT NOT NULL DEFAULT 'default'")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS conversations (" +
                        "id TEXT NOT NULL, title TEXT NOT NULL, pinned INTEGER NOT NULL, " +
                        "createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, PRIMARY KEY(id))"
                )
                val now = System.currentTimeMillis()
                db.execSQL(
                    "INSERT INTO conversations (id, title, pinned, createdAt, updatedAt) " +
                        "VALUES ('default', '', 0, $now, COALESCE((SELECT MAX(timestamp) FROM messages), $now))"
                )
            }
        }
    }
}
