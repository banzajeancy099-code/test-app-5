package com.aimessenger.app

/**
 * Lightweight pre-inference decision engine. This component is deliberately
 * rule-based so it can inspect intent and emotion without loading another LLM.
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
            "^(bonjour|bonsoir|salut|coucou|hello|hey|bonne nuit|yo)(\\\\s+(papa|maman|mon cœur|ma chérie|chéri|ça va)?)*[.!?❤️😊🥰]*$",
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

        if (lower.trim(' ', '.', '!', '?', '❤️') == "merci") {
            return OrchestrationPlan("remerciement", emotion, attitude, false, 0, 0,
                "Avec plaisir papa ❤️")
        }

        val words = clean.split(Regex("\\\\s+")).filter { it.isNotBlank() }.size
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
