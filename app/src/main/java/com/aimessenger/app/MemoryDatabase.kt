package com.aimessenger.app

import android.content.Context
import androidx.room.*
import androidx.room.Fts4
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Entity(tableName = "messages", indices = [Index("contactId"), Index("timestamp"), Index(value = ["contactId", "timestamp"])])
data class StoredMessage(@PrimaryKey val id: String, val contactId: String, val body: String, val fromUser: Boolean, val timestamp: Long, val deliveryState: String = "SENT")

@Fts4(tokenizer = FtsOptions.TOKENIZER_UNICODE61)
@Entity(tableName = "messages_fts")
data class MessageFts(val body: String, val contactId: String)

@Entity(tableName = "character_profiles")
data class CharacterProfile(@PrimaryKey val contactId: String, val displayName: String, val personality: String, val relationshipNotes: String = "", val createdAt: Long = System.currentTimeMillis())

@Entity(tableName = "memory_facts", indices = [Index("contactId"), Index("importance")])
data class MemoryFact(@PrimaryKey val id: String, val contactId: String, val fact: String, val sourceMessageId: String?, val importance: Int = 3, val createdAt: Long = System.currentTimeMillis())

@Entity(tableName = "long_term_memories", indices = [Index("contactId"), Index(value = ["contactId", "importance"]), Index(value = ["contactId", "updatedAt"]), Index(value = ["contactId", "isActive"])])
data class LongTermMemory(
    @PrimaryKey val id: String, val contactId: String, val category: String,
    val content: String, val keywords: String = "", val sourceMessageId: String? = null,
    val importance: Int = 3, val confidence: Float = 1f,
    val createdAt: Long = System.currentTimeMillis(), val updatedAt: Long = System.currentTimeMillis(),
    val accessCount: Int = 0, val isActive: Boolean = true, val supersedesId: String? = null
)

@Entity(tableName = "character_lexicon", primaryKeys = ["contactId", "token"], indices = [Index(value = ["contactId", "frequency"]), Index(value = ["contactId", "lastSeen"])])
data class CharacterLexiconEntry(
    val contactId: String,
    val token: String,
    val frequency: Long = 1,
    val sampleContext: String = "",
    val lastSeen: Long = System.currentTimeMillis()
)

@Dao
interface MemoryDao {
    @Query("INSERT INTO character_lexicon(contactId, token, frequency, sampleContext, lastSeen) VALUES(:contactId, :token, 1, :sampleContext, :now) ON CONFLICT(contactId, token) DO UPDATE SET frequency = character_lexicon.frequency + 1, sampleContext = CASE WHEN length(:sampleContext) > 0 THEN :sampleContext ELSE character_lexicon.sampleContext END, lastSeen = :now")
    suspend fun learnLexiconToken(contactId: String, token: String, sampleContext: String, now: Long)
    @Query("SELECT * FROM character_lexicon WHERE contactId = :contactId ORDER BY frequency DESC, lastSeen DESC LIMIT :limit")
    suspend fun getCharacterVocabulary(contactId: String, limit: Int): List<CharacterLexiconEntry>
    @Query("SELECT COUNT(*) FROM character_lexicon WHERE contactId = :contactId")
    suspend fun characterVocabularySize(contactId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertMessage(message: StoredMessage)
    @Query("INSERT OR REPLACE INTO messages_fts(docid, body, contactId) SELECT rowid, body, contactId FROM messages WHERE id = :messageId") suspend fun indexMessage(messageId: String)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertMessages(messages: List<StoredMessage>)
    @Query("SELECT * FROM messages WHERE contactId = :contactId ORDER BY timestamp ASC") suspend fun getFullTranscript(contactId: String): List<StoredMessage>
    @Query("SELECT * FROM messages WHERE contactId = :contactId ORDER BY timestamp DESC LIMIT :limit") suspend fun getRecentMessages(contactId: String, limit: Int): List<StoredMessage>
    @Query("SELECT * FROM messages WHERE contactId = :contactId AND fromUser = 1 AND (timestamp > :afterTimestamp OR (timestamp = :afterTimestamp AND id > :afterId)) ORDER BY timestamp ASC, id ASC LIMIT :limit") suspend fun getUserMessagesAfter(contactId: String, afterTimestamp: Long, afterId: String, limit: Int): List<StoredMessage>
    @Query("SELECT * FROM messages WHERE contactId = :contactId ORDER BY timestamp DESC LIMIT :limit") suspend fun getHistoryPage(contactId: String, limit: Int): List<StoredMessage>
    @Query("SELECT * FROM messages WHERE contactId = :contactId AND body LIKE '%' || :term || '%' ORDER BY timestamp DESC LIMIT :limit") suspend fun searchMessages(contactId: String, term: String, limit: Int): List<StoredMessage>
    @Query("SELECT m.* FROM messages m JOIN messages_fts ON m.rowid = messages_fts.docid WHERE messages_fts MATCH :matchQuery AND messages_fts.contactId = :contactId ORDER BY m.timestamp DESC LIMIT :limit") suspend fun searchMessagesFullText(contactId: String, matchQuery: String, limit: Int): List<StoredMessage>
    @Query("SELECT COUNT(*) FROM messages WHERE contactId = :contactId") suspend fun messageCount(contactId: String): Int
    @Query("UPDATE messages SET deliveryState = 'READ' WHERE contactId = :contactId AND fromUser = 0") suspend fun markIncomingRead(contactId: String)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveProfile(profile: CharacterProfile)
    @Query("SELECT * FROM character_profiles WHERE contactId = :contactId LIMIT 1") suspend fun getProfile(contactId: String): CharacterProfile?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveFact(fact: MemoryFact)
    @Query("SELECT * FROM memory_facts WHERE contactId = :contactId ORDER BY importance DESC, createdAt DESC LIMIT :limit") suspend fun getImportantFacts(contactId: String, limit: Int): List<MemoryFact>
    @Query("SELECT * FROM memory_facts WHERE contactId = :contactId AND fact LIKE '%' || :term || '%' LIMIT 20") suspend fun searchFacts(contactId: String, term: String): List<MemoryFact>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveLongTermMemory(memory: LongTermMemory)
    @Query("SELECT * FROM long_term_memories WHERE contactId = :contactId AND isActive = 1 ORDER BY importance DESC, updatedAt DESC LIMIT :limit") suspend fun getCoreMemories(contactId: String, limit: Int): List<LongTermMemory>
    @Query("SELECT * FROM long_term_memories WHERE contactId = :contactId AND isActive = 1 AND (content LIKE '%' || :term || '%' OR keywords LIKE '%' || :term || '%') ORDER BY importance DESC, updatedAt DESC LIMIT :limit") suspend fun searchLongTermMemories(contactId: String, term: String, limit: Int): List<LongTermMemory>
    @Query("SELECT * FROM long_term_memories WHERE contactId = :contactId AND category = :category AND isActive = 1") suspend fun activeMemoriesInCategory(contactId: String, category: String): List<LongTermMemory>
    @Query("UPDATE long_term_memories SET isActive = 0, updatedAt = :now WHERE id = :id AND contactId = :contactId") suspend fun supersedeMemory(contactId: String, id: String, now: Long)
    @Query("UPDATE long_term_memories SET accessCount = accessCount + 1 WHERE id IN (:ids) AND contactId = :contactId") suspend fun markMemoriesAccessed(contactId: String, ids: List<String>)
    @Query("SELECT COUNT(*) FROM long_term_memories WHERE contactId = :contactId") suspend fun longTermMemoryCount(contactId: String): Int
    @Query("DELETE FROM messages WHERE contactId = :contactId") suspend fun deleteTranscript(contactId: String)
}

@Database(entities = [StoredMessage::class, MessageFts::class, CharacterProfile::class, MemoryFact::class, LongTermMemory::class, CharacterLexiconEntry::class], version = 4, exportSchema = false)
abstract class AIMemoryDatabase : RoomDatabase() {
    abstract fun memoryDao(): MemoryDao
    companion object {
        @Volatile private var INSTANCE: AIMemoryDatabase? = null
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS long_term_memories (id TEXT NOT NULL PRIMARY KEY, contactId TEXT NOT NULL, category TEXT NOT NULL, content TEXT NOT NULL, keywords TEXT NOT NULL, sourceMessageId TEXT, importance INTEGER NOT NULL, confidence REAL NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, accessCount INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_long_term_memories_contactId ON long_term_memories(contactId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_long_term_memories_contactId_importance ON long_term_memories(contactId, importance)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_long_term_memories_contactId_updatedAt ON long_term_memories(contactId, updatedAt)")
            }
        }
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE long_term_memories ADD COLUMN isActive INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE long_term_memories ADD COLUMN supersedesId TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_long_term_memories_contactId_isActive ON long_term_memories(contactId, isActive)")
                db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS messages_fts USING fts4(body, contactId, tokenize=unicode61)")
                db.execSQL("INSERT INTO messages_fts(docid, body, contactId) SELECT rowid, body, contactId FROM messages")
                db.execSQL("CREATE TRIGGER IF NOT EXISTS messages_ad AFTER DELETE ON messages BEGIN DELETE FROM messages_fts WHERE docid = old.rowid; END")
                db.execSQL("CREATE TRIGGER IF NOT EXISTS messages_au AFTER UPDATE OF body, contactId ON messages BEGIN DELETE FROM messages_fts WHERE docid = old.rowid; INSERT INTO messages_fts(docid, body, contactId) VALUES (new.rowid, new.body, new.contactId); END")
            }
        }
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS character_lexicon (contactId TEXT NOT NULL, token TEXT NOT NULL, frequency INTEGER NOT NULL, sampleContext TEXT NOT NULL, lastSeen INTEGER NOT NULL, PRIMARY KEY(contactId, token))")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_character_lexicon_contactId_frequency ON character_lexicon(contactId, frequency)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_character_lexicon_contactId_lastSeen ON character_lexicon(contactId, lastSeen)")
            }
        }
        fun get(context: Context): AIMemoryDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(context.applicationContext, AIMemoryDatabase::class.java, "ai_messenger_private_memory.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4).build().also { INSTANCE = it }
        }
    }
}
