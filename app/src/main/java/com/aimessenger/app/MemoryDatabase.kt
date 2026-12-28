package com.aimessenger.app

import android.content.Context
import androidx.room.*

@Entity(tableName = "messages",
    indices = [Index("contactId"), Index("timestamp"), Index(value = ["contactId", "timestamp"])])
data class StoredMessage(
    @PrimaryKey val id: String,
    val contactId: String,
    val body: String,
    val fromUser: Boolean,
    val timestamp: Long,
    val deliveryState: String = "SENT"
)

@Entity(tableName = "character_profiles")
data class CharacterProfile(
    @PrimaryKey val contactId: String,
    val displayName: String,
    val personality: String,
    val relationshipNotes: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "memory_facts",
    indices = [Index("contactId"), Index("importance")])
data class MemoryFact(
    @PrimaryKey val id: String,
    val contactId: String,
    val fact: String,
    val sourceMessageId: String?,
    val importance: Int = 3,
    val createdAt: Long = System.currentTimeMillis()
)

@Dao
interface MemoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: StoredMessage)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessages(messages: List<StoredMessage>)

    @Query("SELECT * FROM messages WHERE contactId = :contactId ORDER BY timestamp ASC")
    suspend fun getFullTranscript(contactId: String): List<StoredMessage>

    @Query("SELECT * FROM messages WHERE contactId = :contactId ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecentMessages(contactId: String, limit: Int): List<StoredMessage>

    @Query("SELECT * FROM messages WHERE contactId = :contactId ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getHistoryPage(contactId: String, limit: Int): List<StoredMessage>

    @Query("""
        SELECT * FROM messages
        WHERE contactId = :contactId AND body LIKE '%' || :term || '%'
        ORDER BY timestamp DESC LIMIT :limit
    """)
    suspend fun searchMessages(contactId: String, term: String, limit: Int): List<StoredMessage>

    @Query("SELECT COUNT(*) FROM messages WHERE contactId = :contactId")
    suspend fun messageCount(contactId: String): Int

    @Query("UPDATE messages SET deliveryState = 'READ' WHERE contactId = :contactId AND fromUser = 0")
    suspend fun markIncomingRead(contactId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveProfile(profile: CharacterProfile)

    @Query("SELECT * FROM character_profiles WHERE contactId = :contactId LIMIT 1")
    suspend fun getProfile(contactId: String): CharacterProfile?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveFact(fact: MemoryFact)

    @Query("""
        SELECT * FROM memory_facts WHERE contactId = :contactId
        ORDER BY importance DESC, createdAt DESC LIMIT :limit
    """)
    suspend fun getImportantFacts(contactId: String, limit: Int): List<MemoryFact>

    @Query("SELECT * FROM memory_facts WHERE contactId = :contactId AND fact LIKE '%' || :term || '%' LIMIT 20")
    suspend fun searchFacts(contactId: String, term: String): List<MemoryFact>

    @Query("DELETE FROM messages WHERE contactId = :contactId")
    suspend fun deleteTranscript(contactId: String)
}

@Database(entities = [StoredMessage::class, CharacterProfile::class, MemoryFact::class],
    version = 1, exportSchema = false)
abstract class AIMemoryDatabase : RoomDatabase() {
    abstract fun memoryDao(): MemoryDao

    companion object {
        @Volatile private var INSTANCE: AIMemoryDatabase? = null
        fun get(context: Context): AIMemoryDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(context.applicationContext,
                    AIMemoryDatabase::class.java, "ai_messenger_private_memory.db")
                    .build().also { INSTANCE = it }
            }
    }
}
