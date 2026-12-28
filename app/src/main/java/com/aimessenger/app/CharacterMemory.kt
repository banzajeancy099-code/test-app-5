package com.aimessenger.app

import java.util.Locale
import java.util.UUID

/** Transcript-first memory. Old messages are never automatically deleted. */
class CharacterMemory(private val dao: MemoryDao) {
    suspend fun record(contactId: String, text: String, fromUser: Boolean,
                       timestamp: Long = System.currentTimeMillis()): StoredMessage {
        val row = StoredMessage(UUID.randomUUID().toString(), contactId, text,
            fromUser, timestamp)
        dao.insertMessage(row)
        return row
    }

    suspend fun fullHistory(contactId: String): List<StoredMessage> =
        dao.getFullTranscript(contactId)

    suspend fun buildContext(contactId: String, currentUserMessage: String,
                             recentLimit: Int = 24, relevantLimit: Int = 18): String {
        val profile = dao.getProfile(contactId)
        val facts = dao.getImportantFacts(contactId, 40)
        val terms = currentUserMessage.lowercase(Locale.ROOT)
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 4 }.distinct().take(8)
        val matched = mutableMapOf<String, StoredMessage>()
        for (term in terms) dao.searchMessages(contactId, term, 6)
            .forEach { matched[it.id] = it }
        val recent = dao.getRecentMessages(contactId, recentLimit)
        val relevant = matched.values.filterNot { m -> recent.any { it.id == m.id } }
            .sortedByDescending { it.timestamp }.take(relevantLimit)

        fun render(m: StoredMessage): String {
            val who = if (m.fromUser) "Utilisateur" else profile?.displayName ?: "Personnage"
            return "[$who | ${m.timestamp}] ${m.body}"
        }
        return buildString {
            appendLine("IDENTITÉ: ${profile?.displayName ?: "Personnage"}")
            appendLine("PERSONNALITÉ: ${profile?.personality ?: "À définir"}")
            appendLine("CONTEXTE: ${profile?.relationshipNotes.orEmpty()}")
            appendLine("SOUVENIRS IMPORTANTS")
            if (facts.isEmpty()) appendLine("Aucun fait épinglé.")
            facts.forEach { appendLine("- ${it.fact}") }
            appendLine("ANCIENS ÉCHANGES PERTINENTS")
            relevant.sortedBy { it.timestamp }.forEach { appendLine(render(it)) }
            appendLine("ÉCHANGES RÉCENTS")
            recent.sortedBy { it.timestamp }.forEach { appendLine(render(it)) }
            appendLine("Reste fidèle à cette personnalité et n'invente pas de souvenirs.")
        }
    }

    suspend fun saveProfile(profile: CharacterProfile) = dao.saveProfile(profile)

    suspend fun pinMemory(contactId: String, fact: String,
                          sourceMessageId: String? = null, importance: Int = 3) {
        dao.saveFact(MemoryFact(UUID.randomUUID().toString(), contactId, fact,
            sourceMessageId, importance.coerceIn(1, 5)))
    }

    suspend fun totalMessages(contactId: String): Int = dao.messageCount(contactId)
}
