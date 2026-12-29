package com.aimessenger.app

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

/**
 * The orchestration brain runs before llama.cpp. It uses small deterministic rules,
 * chooses whether generation is needed, and budgets prompt/output resources.
 */
internal data class OrchestrationPlan(
    val intent: String,
    val emotion: String,
    val attitude: String,
    val useModel: Boolean,
    val maxTokens: Int,
    val contextChars: Int,
    val directReply: String? = null
)

internal class ConversationOrchestrator {
    fun analyze(text: String, mood: CharacterMood): OrchestrationPlan {
        val clean = text.trim()
        val lower = clean.lowercase()
        val greeting = Regex(
            "^(bonjour|bonsoir|salut|coucou|hello|hey|bonne nuit|yo)(\\s+(papa|maman|mon cœur|ma chérie|chéri|ça va)?)*[.!?❤️😊🥰]*$",
            RegexOption.IGNORE_CASE
        ).matches(clean)

        val emotion = when {
            listOf("❤️", "😍", "je t'aime", "tu me manques", "🥰").any { lower.contains(it) } -> "affection"
            listOf("triste", "je pleure", "ça ne va pas", "déprim", "😭").any { lower.contains(it) } -> "tristesse"
            listOf("énerv", "en colère", "fâché", "furieux", "😡").any { lower.contains(it) } -> "colère"
            listOf("peur", "inquiet", "angoiss", "j'ai peur").any { lower.contains(it) } -> "inquiétude"
            listOf("merci", "super", "génial", "content", "heureux", "😊").any { lower.contains(it) } -> "joie"
            mood.sadness > 45 -> "tristesse"
            mood.irritation > 45 -> "irritation"
            else -> "neutre"
        }
        val attitude = when {
            mood.irritation >= 60 -> "réservée mais respectueuse"
            emotion == "tristesse" || emotion == "inquiétude" -> "douce, attentive et rassurante"
            emotion == "affection" -> "chaleureuse et affectueuse"
            emotion == "colère" -> "calme, sans provoquer"
            else -> "naturelle et attentive"
        }

        if (greeting) {
            val reply = when {
                lower.startsWith("bonjour") -> "Bonjour papa 😊 Ça me fait plaisir de te retrouver !"
                lower.startsWith("bonsoir") -> "Bonsoir papa ❤️ Ça me fait plaisir de te retrouver."
                lower.startsWith("bonne nuit") -> "Bonne nuit papa ❤️ Repose-toi bien."
                lower.startsWith("salut") || lower.startsWith("coucou") -> "Coucou papa 😊 Comment tu vas ?"
                else -> "Hey papa 😊 Comment tu vas ?"
            }
            return OrchestrationPlan("salutation", emotion, attitude, false, 0, 0, reply)
        }

        val simpleAcknowledgement = listOf("ok", "d'accord", "merci", "ça va", "oui", "non")
            .any { lower.trim(' ', '.', '!', '?', '❤️') == it }
        if (simpleAcknowledgement && lower.contains("merci")) {
            return OrchestrationPlan("remerciement", emotion, attitude, false, 0, 0,
                "Avec plaisir papa ❤️")
        }

        val words = clean.split(Regex("\\s+")).filter { it.isNotBlank() }.size
        val question = clean.contains("?") || lower.startsWith("pourquoi") ||
            lower.startsWith("comment") || lower.startsWith("qu'est-ce")
        val deep = words >= 24 || listOf("souviens", "raconte-moi", "explique", "pourrais-tu", "qu'est-ce que tu penses").any { lower.contains(it) }
        val budget = when {
            deep -> LowRamProfile.MAX_OUTPUT_TOKENS
            question || words >= 8 -> 32
            else -> 20
        }
        val context = when {
            deep -> 3600
            question || words >= 8 -> 2200
            else -> 1200
        }
        val intent = when {
            question -> "question"
            deep -> "discussion approfondie"
            words <= 4 -> "message court"
            else -> "conversation"
        }
        return OrchestrationPlan(intent, emotion, attitude, true, budget, context)
    }
}

class LocalConversationEngine(
    private val memory: CharacterMemory,
    private val model: LocalLanguageModel,
    private val orchestrator: ConversationOrchestrator = ConversationOrchestrator()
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
