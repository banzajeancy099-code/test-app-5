package com.aimessenger.app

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

data class ConversationReply(val text: String, val mood: CharacterMood,
                             val modelGenerated: Boolean)

class LocalConversationEngine(
    private val memory: CharacterMemory,
    private val model: LocalLanguageModel
) {
    suspend fun sendUserMessage(contactId: String, text: String,
                                mood: CharacterMood): ConversationReply {
        require(text.isNotBlank()) { "Le message ne peut pas être vide." }
        val context = memory.buildContext(contactId, text)
        memory.record(contactId, text.trim(), true)
        val prompt = """
            Tu es un personnage fictif dans une messagerie hors ligne.
            Réponds en français naturel, selon ta personnalité et les souvenirs fournis.
            N'affirme jamais être une vraie personne humaine.
            Ne prétends pas effectuer un appel ou une action réseau réelle.
            ÉTAT: affection=${mood.affection}, irritation=${mood.irritation},
            tristesse=${mood.sadness}, énergie=${mood.energy}.
            $context
            NOUVEAU MESSAGE: ${text.trim()}
            Réponds uniquement avec le message.
        """.trimIndent()
        val generated = model.isModelReady()
        val reply = if (generated) model.generate(prompt, maxTokens = LowRamProfile.MAX_OUTPUT_TOKENS).trim()
            .ifBlank { fallback(text, mood) } else fallback(text, mood)
        memory.record(contactId, reply, false)
        return ConversationReply(reply, updateMood(mood, text), generated)
    }

    private fun updateMood(old: CharacterMood, message: String): CharacterMood {
        val lower = message.lowercase()
        val positive = listOf("merci", "je t'aime", "désolé", "pardon", "❤️", "😊")
            .any { lower.contains(it) }
        val negative = listOf("tais-toi", "laisse-moi", "je m'en fiche", "idiote")
            .any { lower.contains(it) }
        return old.copy(
            affection = (old.affection + if (positive) 4 else 0).coerceIn(0, 100),
            irritation = (old.irritation + if (negative) 12 else -2).coerceIn(0, 100),
            sadness = (old.sadness + if (negative) 3 else 0).coerceIn(0, 100),
            energy = (old.energy - 1).coerceIn(0, 100)
        )
    }

    private fun fallback(text: String, mood: CharacterMood): String = when {
        mood.irritation > 35 -> "Mouais... je ne suis pas encore convaincue 😒"
        text.contains("bonjour", true) || text.contains("coucou", true) ->
            "Coucou 😊 Ça me fait plaisir de te lire !"
        text.contains("comment ça va", true) -> "Ça va plutôt bien, merci. Et toi ?"
        text.contains("désolé", true) || text.contains("pardon", true) ->
            "Merci de me le dire. On peut en parler tranquillement ❤️"
        else -> "Je t'écoute 😊 Raconte-moi un peu plus."
    }
}

/** Honest placeholder until a local GGUF model and JNI runtime are integrated. */
class ModelNotInstalled : LocalLanguageModel {
    override suspend fun generate(prompt: String, maxTokens: Int): String =
        "Le modèle IA local n'est pas encore installé."
    override fun isModelReady(): Boolean = false
}
