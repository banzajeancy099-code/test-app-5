package com.aimessenger.app

import java.util.Locale
import java.util.UUID

/**
 * Persistent-first memory manager.
 * The complete transcript remains in Room; inference receives only a small
 * disk-selected window, never the full conversation.
 */
class CharacterMemory(private val dao: MemoryDao) {
    suspend fun record(contactId: String, text: String, fromUser: Boolean,
                       timestamp: Long = System.currentTimeMillis()): StoredMessage {
        val row = StoredMessage(UUID.randomUUID().toString(), contactId, text,
            fromUser, timestamp)
        dao.insertMessage(row)
        return row
    }

    /** Explicit full export only. Do not use this for inference or normal UI. */
    suspend fun fullHistory(contactId: String): List<StoredMessage> =
        dao.getFullTranscript(contactId)

    /** A bounded page for the visible chat; older messages stay on disk. */
    suspend fun recentHistory(contactId: String, limit: Int = 100): List<StoredMessage> =
        dao.getHistoryPage(contactId, limit.coerceIn(1, 200)).asReversed()

    suspend fun buildContext(contactId: String, currentUserMessage: String,
                             recentLimit: Int = LowRamProfile.RECENT_MESSAGES,
                             relevantLimit: Int = LowRamProfile.RELEVANT_OLD_MESSAGES,
                             maxChars: Int = LowRamProfile.MAX_PROMPT_CHARS): String {
        val profile = dao.getProfile(contactId)
        val facts = dao.getImportantFacts(contactId, LowRamProfile.IMPORTANT_FACTS)
        val terms = currentUserMessage.lowercase(Locale.ROOT)
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 4 }.distinct().take(6)

        // Search a few matching rows on disk instead of materializing the transcript.
        val matched = LinkedHashMap<String, StoredMessage>()
        for (term in terms) {
            dao.searchMessages(contactId, term, 3).forEach { matched[it.id] = it }
        }
        val recent = dao.getRecentMessages(contactId, recentLimit)
        val recentIds = recent.mapTo(HashSet()) { it.id }
        val relevant = matched.values.filterNot { it.id in recentIds }
            .sortedByDescending { it.timestamp }.take(relevantLimit)

        fun render(m: StoredMessage): String {
            val who = if (m.fromUser) "Utilisateur" else profile?.displayName ?: "Personnage"
            return "[$who | ${m.timestamp}] ${m.body.take(700)}"
        }

        val header = buildString {
            appendLine("IDENTITÉ: ${profile?.displayName ?: "Personnage"}")
            appendLine("PERSONNALITÉ: ${profile?.personality?.take(1200) ?: "À définir"}")
            appendLine("CONTEXTE: ${profile?.relationshipNotes?.take(800).orEmpty()}")
            appendLine("SOUVENIRS IMPORTANTS")
            if (facts.isEmpty()) appendLine("Aucun fait épinglé.")
            facts.forEach { appendLine("- ${it.fact.take(300)}") }
            appendLine("ANCIENS ÉCHANGES PERTINENTS")
        }
        val exchanges = buildString {
            relevant.sortedBy { it.timestamp }.forEach { appendLine(render(it)) }
            appendLine("ÉCHANGES RÉCENTS")
            recent.asReversed().forEach { appendLine(render(it)) }
            appendLine("Reste fidèle à cette personnalité et n'invente pas de souvenirs.")
        }
        // Hard character budget limits prompt and the model's context/KV-cache needs.
        return (header + exchanges).take(maxChars)
    }

    suspend fun saveProfile(profile: CharacterProfile) = dao.saveProfile(profile)

    suspend fun pinMemory(contactId: String, fact: String,
                          sourceMessageId: String? = null, importance: Int = 3) {
        if (fact.isBlank()) return
        dao.saveFact(MemoryFact(UUID.randomUUID().toString(), contactId, fact.trim().take(1000),
            sourceMessageId, importance.coerceIn(1, 5)))
    }

    suspend fun totalMessages(contactId: String): Int = dao.messageCount(contactId)
}
