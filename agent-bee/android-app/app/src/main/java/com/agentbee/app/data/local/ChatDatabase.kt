package com.agentbee.app.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val engineMode: String // "LOCAL" or "ONLINE"
)

@Entity(
    tableName = "messages",
    foreignKeys = [
        ForeignKey(
            entity = ConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["conversationId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("conversationId")]
)
data class MessageEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val role: String, // "user", "assistant", "tool"
    val content: String,
    val timestamp: Long,
    val engineTag: String
)

@Entity(tableName = "installed_assets")
data class InstalledAssetEntity(
    @PrimaryKey val id: String,
    val name: String,
    val category: String, // "LLM_GGUF", "STT_WHISPER", "TTS_PIPER"
    val filePath: String,
    val companionPath: String? = null,
    val sizeBytes: Long,
    val sha256: String,
    val ramEstimateMb: Int,
    val architecture: String,
    val isActive: Boolean = false,
    val installedAt: Long
)

@Entity(tableName = "user_memory")
data class UserMemoryEntity(
    @PrimaryKey val id: String,
    val category: String, // "LIKE", "DISLIKE", "BEHAVIOR", "PREFERENCE", "FACT"
    val content: String,
    val reinforcements: Int = 1,
    val createdAt: Long,
    val lastObservedAt: Long
)

@Dao
interface ChatDao {
    @Query("SELECT * FROM conversations ORDER BY updatedAt DESC")
    fun observeConversations(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations WHERE title LIKE '%' || :query || '%' ORDER BY updatedAt DESC")
    fun searchConversations(query: String): Flow<List<ConversationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConversation(conversation: ConversationEntity)

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteConversation(id: String)

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY timestamp ASC")
    fun observeMessages(conversationId: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY timestamp ASC")
    suspend fun getMessagesOnce(conversationId: String): List<MessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: MessageEntity)

    @Query("DELETE FROM messages WHERE id = :messageId")
    suspend fun deleteMessage(messageId: String)
}

@Dao
interface InstalledAssetDao {
    @Query("SELECT * FROM installed_assets ORDER BY installedAt DESC")
    fun observeAllAssets(): Flow<List<InstalledAssetEntity>>

    @Query("SELECT * FROM installed_assets WHERE category = :category ORDER BY installedAt DESC")
    fun observeByCategory(category: String): Flow<List<InstalledAssetEntity>>

    @Query("SELECT * FROM installed_assets WHERE id = :id LIMIT 1")
    suspend fun getAssetById(id: String): InstalledAssetEntity?

    @Query("SELECT * FROM installed_assets WHERE category = :category AND isActive = 1 LIMIT 1")
    suspend fun getActiveByCategory(category: String): InstalledAssetEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAsset(asset: InstalledAssetEntity)

    @Query("UPDATE installed_assets SET isActive = (id = :activeId) WHERE category = :category")
    suspend fun setActiveAsset(category: String, activeId: String)

    @Query("UPDATE installed_assets SET isActive = 0 WHERE category = :category")
    suspend fun deactivateCategory(category: String)

    @Query("DELETE FROM installed_assets WHERE id = :id")
    suspend fun deleteAsset(id: String)
}

@Dao
interface UserMemoryDao {
    @Query("SELECT * FROM user_memory ORDER BY reinforcements DESC, lastObservedAt DESC")
    fun observeMemories(): Flow<List<UserMemoryEntity>>

    @Query("SELECT * FROM user_memory ORDER BY reinforcements DESC, lastObservedAt DESC")
    suspend fun getAllOnce(): List<UserMemoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMemory(memory: UserMemoryEntity)

    @Query("DELETE FROM user_memory WHERE id = :id")
    suspend fun deleteMemory(id: String)

    @Query("DELETE FROM user_memory")
    suspend fun clearAll()
}

@Database(
    entities = [
        ConversationEntity::class,
        MessageEntity::class,
        InstalledAssetEntity::class,
        UserMemoryEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class ChatDatabase : RoomDatabase() {
    abstract fun chatDao(): ChatDao
    abstract fun installedAssetDao(): InstalledAssetDao
    abstract fun userMemoryDao(): UserMemoryDao

    companion object {
        @Volatile
        private var INSTANCE: ChatDatabase? = null

        fun getInstance(context: Context): ChatDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ChatDatabase::class.java,
                    "agent_bee.db"
                ).fallbackToDestructiveMigration().build().also { INSTANCE = it }
            }
        }
    }
}
