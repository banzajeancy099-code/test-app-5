package com.aimessenger.app

import java.text.Normalizer
import java.util.Locale
import java.util.UUID

/** Full transcript on disk + durable per-character memories + selective historical recall. */
class CharacterMemory(private val dao: MemoryDao) {
    suspend fun record(contactId: String, text: String, fromUser: Boolean, timestamp: Long = System.currentTimeMillis()): StoredMessage {
        val row = StoredMessage(UUID.randomUUID().toString(), contactId, text, fromUser, timestamp)
        dao.insertMessage(row)
        dao.indexMessage(row.id)
        if (fromUser) {
            learnVocabulary(contactId, text)
            extractMemories(contactId, row)
        }
        return row
    }

    suspend fun fullHistory(contactId: String): List<StoredMessage> = dao.getFullTranscript(contactId)
    suspend fun recentHistory(contactId: String, limit: Int = 100): List<StoredMessage> =
        dao.getHistoryPage(contactId, limit.coerceIn(1, 200)).asReversed()
    suspend fun longTermMemoryCount(contactId: String): Int = dao.longTermMemoryCount(contactId)

    /**
     * Incrementally learns vocabulary for one character. Only a tiny batch of
     * normalized tokens is held at once; the indexed lexicon remains on disk.
     */
    suspend fun learnArchivedMessage(contactId: String, text: String) = learnVocabulary(contactId, text)

    private suspend fun learnVocabulary(contactId: String, text: String) {
        val stop = setOf("avec", "dans", "pour", "mais", "donc", "alors", "comme", "plus", "moins",
            "être", "avoir", "faire", "que", "qui", "quoi", "dont", "est", "suis", "sont", "été",
            "les", "des", "une", "aux", "sur", "par", "pas", "mon", "ton", "son", "mes", "tes",
            "ses", "nous", "vous", "ils", "elles", "elle", "moi", "toi", "lui", "leur", "ceci",
            "cela", "cette", "tout", "tous", "très", "bien", "aussi", "encore", "quand", "comment")
        val tokens = text.lowercase(Locale.ROOT)
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .asSequence().map { normalize(it) }
            .filter { it.length >= 3 && it !in stop }
            .distinct().take(32).toList()
        val now = System.currentTimeMillis()
        // Small sequential writes avoid retaining a large token collection or transaction.
        for (token in tokens) {
            dao.learnLexiconToken(contactId, token, text.replace(Regex("\\s+"), " ").take(120), now)
        }
    }

    /** Latest explicit statement revises an active memory while preserving its old version. */
    suspend fun remember(contactId: String, category: String, content: String, keywords: String = "",
                         sourceMessageId: String? = null, importance: Int = 3, confidence: Float = 1f) {
        require(category.isNotBlank() && content.isNotBlank())
        val normalizedKey = normalize(keywords)
        val now = System.currentTimeMillis()
        val previous = if (normalizedKey.isNotBlank())
            dao.activeMemoriesInCategory(contactId, category).firstOrNull { normalize(it.keywords) == normalizedKey }
        else null
        if (previous != null && normalize(previous.content) == normalize(content)) return
        if (previous != null) dao.supersedeMemory(contactId, previous.id, now)
        dao.saveLongTermMemory(LongTermMemory(
            id = UUID.randomUUID().toString(), contactId = contactId, category = category.trim().take(60),
            content = content.trim().take(2000), keywords = keywords.trim().take(500),
            sourceMessageId = sourceMessageId, importance = importance.coerceIn(1, 5),
            confidence = confidence.coerceIn(0f, 1f), createdAt = now, updatedAt = now,
            supersedesId = previous?.id
        ))
    }

    /** Conservative extraction: only explicit first-person preferences and self-introduction. */
    private suspend fun extractMemories(contactId: String, message: StoredMessage) {
        val raw = message.body.trim()
        val rules = listOf(
            Pair(Regex("(?iu)j'aime\\s+(?!pas\\s|plus\\s)(?:bien\\s+)?([^,;.!?\\n]{2,100})"), Pair("préférence", 4)),
            Pair(Regex("(?iu)je\\s+n'aime\\s+(?:pas|plus)\\s+([^,;.!?\\n]{2,100})"), Pair("préférence", 4)),
            Pair(Regex("(?iu)je\\s+préfère\\s+([^,;.!?\\n]{2,100})"), Pair("préférence", 4)),
            Pair(Regex("(?iu)je\\s+m'appelle\\s+([\\p{L}][\\p{L}'-]{1,50})"), Pair("identité_prénom", 5))
        )
        for ((regex, meta) in rules) {
            val match = regex.find(raw) ?: continue
            val value = match.groupValues[1].trim().trimEnd('.', '!', '?', ',')
            if (value.length !in 2..100) continue
            val key = if (meta.first.startsWith("préférence"))
                value.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N} ]"), "").take(80)
            else "prénom"
            remember(contactId, meta.first, raw, key, message.id, meta.second, 0.88f)
        }
    }

    private fun normalize(value: String): String =
        Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "").replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    suspend fun buildContext(contactId: String, currentUserMessage: String,
        recentLimit: Int = LowRamProfile.RECENT_MESSAGES,
        relevantLimit: Int = LowRamProfile.RELEVANT_OLD_MESSAGES,
        maxChars: Int = LowRamProfile.MAX_PROMPT_CHARS): String {
        val profile = dao.getProfile(contactId)
        val facts = dao.getImportantFacts(contactId, LowRamProfile.IMPORTANT_FACTS)
        val vocabulary = dao.getCharacterVocabulary(contactId, 24)
        val terms = currentUserMessage.lowercase(Locale.ROOT)
            .split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 3 }.distinct().take(8)

        val memories = LinkedHashMap<String, LongTermMemory>()
        for (term in terms) dao.searchLongTermMemories(contactId, term, 8).forEach { memories[it.id] = it }
        dao.getCoreMemories(contactId, 24).forEach { memories.putIfAbsent(it.id, it) }
        val selected = memories.values.sortedWith(
            compareByDescending<LongTermMemory> { it.importance }.thenByDescending { it.updatedAt }).take(30)
        if (selected.isNotEmpty()) dao.markMemoriesAccessed(contactId, selected.map { it.id })

        val oldMessages = LinkedHashMap<String, StoredMessage>()
        if (terms.isNotEmpty()) {
            val matchQuery = terms.joinToString(" OR ") { "\"" + it + "\"" }
            try {
                dao.searchMessagesFullText(contactId, matchQuery, 30).forEach { oldMessages[it.id] = it }
            } catch (_: Exception) {
                for (term in terms) dao.searchMessages(contactId, term, 6).forEach { oldMessages[it.id] = it }
            }
        }
        val recent = dao.getRecentMessages(contactId, recentLimit.coerceIn(1, 30))
        val recentIds = recent.mapTo(HashSet()) { it.id }
        val relevant = oldMessages.values.filterNot { it.id in recentIds }
            .sortedByDescending { it.timestamp }.take(relevantLimit.coerceIn(0, 20))

        fun render(m: StoredMessage): String {
            val who = if (m.fromUser) "Utilisateur" else (profile?.displayName ?: "Personnage")
            return "[" + who + " | " + m.timestamp + "] " + m.body.replace(Regex("\\s+"), " ").take(900)
        }
        val identity = buildString {
            appendLine("IDENTITÉ: " + (profile?.displayName ?: "Personnage"))
            appendLine("PERSONNALITÉ: " + (profile?.personality.orEmpty()))
            appendLine("RELATION: " + (profile?.relationshipNotes.orEmpty()))
            if (vocabulary.isNotEmpty()) appendLine("VOCABULAIRE HABITUEL DU PERSONNAGE: " + vocabulary.joinToString(", ") { it.token })
        }
        val durable = buildString {
            facts.forEach { appendLine("FAIT ÉPINGLÉ: " + it.fact) }
            selected.forEach {
                appendLine("SOUVENIR ACTUEL [" + it.category + "; importance " + it.importance +
                    "; confiance " + it.confidence + "]: " + it.content)
            }
            appendLine("Les versions remplacées restent archivées et ne sont plus nécessairement actuelles.")
        }
        val old = relevant.sortedBy { it.timestamp }.joinToString("\n") { render(it) }
        val latest = recent.asReversed().joinToString("\n") { render(it) }
        val fixed = (identity + durable).take(maxChars)
        val remaining = (maxChars - fixed.length).coerceAtLeast(0)
        val dialogue = listOf(old, latest).filter { it.isNotBlank() }.joinToString("\n")
        return if (remaining == 0) fixed else fixed + "\n" + dialogue.take(remaining)
    }

    suspend fun saveProfile(profile: CharacterProfile) = dao.saveProfile(profile)
    suspend fun pinMemory(contactId: String, fact: String, sourceMessageId: String? = null, importance: Int = 3) {
        if (fact.isBlank()) return
        dao.saveFact(MemoryFact(UUID.randomUUID().toString(), contactId, fact.trim().take(1000),
            sourceMessageId, importance.coerceIn(1, 5)))
    }
    suspend fun totalMessages(contactId: String): Int = dao.messageCount(contactId)
}
