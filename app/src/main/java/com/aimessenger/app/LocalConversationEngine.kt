package com.aimessenger.app

import com.aimessenger.kle.KleEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

interface LocalLanguageModel {
    suspend fun generate(prompt: String, maxTokens: Int = 384): String
    fun isModelReady(): Boolean
}

data class CharacterMood(
    val affection: Int = 50,
    val irritation: Int = 0,
    val sadness: Int = 0,
    val energy: Int = 60
)

data class ConversationReply(val text: String, val mood: CharacterMood, val modelGenerated: Boolean)

class LocalConversationEngine(
    private val memory: CharacterMemory,
    private val model: LocalLanguageModel,
    private val orchestrator: ConversationOrchestrator = ConversationOrchestrator(),
    private val kle: KleEngine? = null
) {
    private val moods = ConcurrentHashMap<String, CharacterMood>()

    suspend fun sendUserMessage(
        contactId: String,
        text: String,
        initialMood: CharacterMood = CharacterMood()
    ): ConversationReply {
        require(text.isNotBlank()) { "Le message ne peut pas être vide." }

        // The orchestrator runs first, without loading the GGUF model or retrieving
        // the full conversation archive.
        val currentMood = moods[contactId] ?: initialMood
        val nextMood = updateMood(currentMood, text)
        val plan = orchestrator.analyze(text, nextMood)
        // KLE learns locally under this character ID. A failure never blocks messaging.
        val kleAnalysis = runCatching {
            withContext(Dispatchers.IO) {
                kle?.learn(text.trim(), characterId = contactId, source = "user_message")
                kle?.analyze(text.trim(), characterId = contactId)
            }
        }.getOrNull()
        memory.record(contactId, text.trim(), true)

        var generated = false
        val reply = when {
            plan.directReply != null -> plan.directReply
            !model.isModelReady() -> fallback(text, nextMood)
            else -> {
                try {
                    val context = memory.buildContext(
                        contactId,
                        text,
                        recentLimit = if (plan.contextChars <= 1200) 6 else LowRamProfile.RECENT_MESSAGES,
                        relevantLimit = if (plan.contextChars <= 1200) 2 else LowRamProfile.RELEVANT_OLD_MESSAGES,
                        maxChars = plan.contextChars
                    )
                    val kleHints = kleAnalysis?.let { analysis ->
                        "langue=${analysis.languageHint}; intention=${analysis.detectedIntent}; " +
                            "mots connus=${analysis.tokens.filter { it.frequency > 0 }.take(12).joinToString { it.value }}; " +
                            "associations=${analysis.concepts.take(8).joinToString { it.label }}"
                    } ?: "indisponibles"
                    val prompt = """
                        Tu es le personnage fictif de cette conversation, pas un assistant générique.
                        Incarne fidèlement ton identité, ton tempérament, ton histoire et ta relation avec l'utilisateur.
                        Parle naturellement en français. N'invente jamais un souvenir absent du contexte.
                        Tu peux avoir tes propres goûts et désaccords, sans prétendre être une vraie personne humaine.
                        INTENTION: ${plan.intent}
                        ÉMOTION DÉTECTÉE: ${plan.emotion}
                        ATTITUDE CONSEILLÉE: ${plan.attitude}
                        ÉTAT ÉMOTIONNEL: affection=${nextMood.affection}, irritation=${nextMood.irritation},
                        tristesse=${nextMood.sadness}, énergie=${nextMood.energy}.
                        SIGNAUX DU MOTEUR LEXICAL LOCAL (indices, pas des faits vérifiés):
                        $kleHints
                        MÉMOIRE ET HISTORIQUE:
                        $context
                        MESSAGE ACTUEL:
                        ${text.trim()}
                        Réponds uniquement par le message naturel du personnage.
                    """.trimIndent()
                    model.generate(prompt, maxTokens = plan.maxTokens)
                        .trim().takeIf { it.isNotBlank() }?.also { generated = true }
                        ?: fallback(text, nextMood)
                } catch (_: Exception) {
                    fallback(text, nextMood)
                }
            }
        }

        moods[contactId] = nextMood
        // Learn the character's own phrasing separately under the same character profile.
        runCatching {
            withContext(Dispatchers.IO) {
                kle?.learn(reply, characterId = contactId, source = "character_reply")
            }
        }
        memory.record(contactId, reply, false)
        return ConversationReply(reply, nextMood, generated)
    }

    private fun updateMood(old: CharacterMood, message: String): CharacterMood {
        val lower = message.lowercase()
        val positive = listOf("merci", "je t'aime", "désolé", "pardon", "❤️", "😊", "🥰").any { lower.contains(it) }
        val negative = listOf("tais-toi", "laisse-moi", "je m'en fiche", "idiote", "je suis en colère").any { lower.contains(it) }
        val sadness = listOf("triste", "je pleure", "ça ne va pas", "😭").any { lower.contains(it) }
        return old.copy(
            affection = (old.affection + if (positive) 4 else 0).coerceIn(0, 100),
            irritation = (old.irritation + if (negative) 12 else -2).coerceIn(0, 100),
            sadness = (old.sadness + if (sadness) 10 else if (positive) -2 else 0).coerceIn(0, 100),
            energy = (old.energy - 1).coerceIn(0, 100)
        )
    }

    private fun fallback(text: String, mood: CharacterMood): String = when {
        mood.irritation > 35 -> "Mouais... je ne suis pas encore convaincue 😒"
        text.contains("bonjour", true) || text.contains("coucou", true) -> "Coucou 😊 Ça me fait plaisir de te lire !"
        text.contains("comment ça va", true) -> "Ça va plutôt bien, merci. Et toi ?"
        text.contains("désolé", true) || text.contains("pardon", true) -> "Merci de me le dire. On peut en parler tranquillement ❤️"
        else -> "Je t'écoute 😊 Raconte-moi un peu plus."
    }
}

class ModelNotInstalled : LocalLanguageModel {
    override suspend fun generate(prompt: String, maxTokens: Int): String =
        "Le modèle IA local n'est pas encore installé."
    override fun isModelReady(): Boolean = false
}
