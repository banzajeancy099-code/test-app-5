package com.aimessenger.app

import java.util.Locale
import java.util.UUID

/** Keeps the complete transcript on disk and recalls only relevant pieces for inference. */
class CharacterMemory(private val dao: MemoryDao) {
    suspend fun record(contactId: String, text: String, fromUser: Boolean, timestamp: Long = System.currentTimeMillis()): StoredMessage {
        val row = StoredMessage(UUID.randomUUID().toString(), contactId, text, fromUser, timestamp)
        dao.insertMessage(row)
        return row
    }

    suspend fun fullHistory(contactId: String): List<StoredMessage> = dao.getFullTranscript(contactId)
    suspend fun recentHistory(contactId: String, limit: Int = 100): List<StoredMessage> =
        dao.getHistoryPage(contactId, limit.coerceIn(1, 200)).asReversed()

    /** Store an explicit durable memory; entries are never automatically pruned. */
    suspend fun remember(contactId: String, category: String, content: String, keywords: String = "",
                         sourceMessageId: String? = null, importance: Int = 3, confidence: Float = 1f) {
        require(category.isNotBlank() && content.isNotBlank())
        val now = System.currentTimeMillis()
        dao.saveLongTermMemory(LongTermMemory(UUID.randomUUID().toString(), contactId,
            category.trim().take(60), content.trim().take(2000), keywords.trim().take(500),
            sourceMessageId, importance.coerceIn(1, 5), confidence.coerceIn(0f, 1f), now, now))
    }

    suspend fun longTermMemoryCount(contactId: String): Int = dao.longTermMemoryCount(contactId)

    suspend fun buildContext(contactId: String, currentUserMessage: String,
        recentLimit: Int = LowRamProfile.RECENT_MESSAGES,
        relevantLimit: Int = LowRamProfile.RELEVANT_OLD_MESSAGES,
        maxChars: Int = LowRamProfile.MAX_PROMPT_CHARS): String {
        val profile = dao.getProfile(contactId)
        val facts = dao.getImportantFacts(contactId, LowRamProfile.IMPORTANT_FACTS)
        val terms = currentUserMessage.lowercase(Locale.ROOT)
            .split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 3 }.distinct().take(8)

        val memories = LinkedHashMap<String, LongTermMemory>()
        for (term in terms) dao.searchLongTermMemories(contactId, term, 8).forEach { memories[it.id] = it }
        dao.getCoreMemories(contactId, 20).forEach { memories.putIfAbsent(it.id, it) }
        val selectedMemories = memories.values.sortedWith(
            compareByDescending<LongTermMemory> { it.importance }.thenByDescending { it.updatedAt }).take(24)
        if (selectedMemories.isNotEmpty()) dao.markMemoriesAccessed(contactId, selectedMemories.map { it.id })

        val matches = LinkedHashMap<String, StoredMessage>()
        for (term in terms) dao.searchMessages(contactId, term, 4).forEach { matches[it.id] = it }
        val recent = dao.getRecentMessages(contactId, recentLimit.coerceIn(1, 20))
        val recentIds = recent.mapTo(HashSet()) { it.id }
        val relevant = matches.values.filterNot { it.id in recentIds }
            .sortedByDescending { it.timestamp }.take(relevantLimit.coerceIn(0, 12))

        fun clean(value: String) = value.replace(Regex("\\s+"), " ").trim()
        fun render(m: StoredMessage): String {
            val who = if (m.fromUser) "Utilisateur" else profile?.displayName ?: "Personnage"
            return "[$who | ${m.timestamp}] ${clean(m.body)}"
        }

        val identity = buildString {
            appendLine("IDENTITÉ: ${profile?.displayName ?: "Personnage"}")
            appendLine("PERSONNALITÉ: ${profile?.personality.orEmpty()}")
            appendLine("RELATION: ${profile?.relationshipNotes.orEmpty()}")
        }
        val durable = buildString {
            facts.forEach { appendLine("FAIT ÉPINGLÉ: ${it.fact}") }
            selectedMemories.forEach {
                appendLine("SOUVENIR [${it.category}; importance ${it.importance}]: ${it.content}")
            }
        }
        val old = relevant.sortedBy { it.timestamp }.joinToString("\\n") { render(it) }
        val latest = recent.asReversed().joinToString("\\n") { render(it) }
        // Preserve identity and durable memories first; older dialogue yields space first.
        val fixed = (identity + durable).take(maxChars)
        val remaining = (maxChars - fixed.length).coerceAtLeast(0)
        val dialogue = listOf(old, latest).filter { it.isNotBlank() }.joinToString("\\n")
        return if (remaining == 0) fixed else fixed + "\\n" + dialogue.take(remaining)
    }

    suspend fun saveProfile(profile: CharacterProfile) = dao.saveProfile(profile)
    suspend fun pinMemory(contactId: String, fact: String, sourceMessageId: String? = null, importance: Int = 3) {
        if (fact.isBlank()) return
        dao.saveFact(MemoryFact(UUID.randomUUID().toString(), contactId, fact.trim().take(1000),
            sourceMessageId, importance.coerceIn(1, 5)))
    }
    suspend fun totalMessages(contactId: String): Int = dao.messageCount(contactId)
}
