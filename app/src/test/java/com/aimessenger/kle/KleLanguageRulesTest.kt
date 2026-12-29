package com.aimessenger.kle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KleLanguageRulesTest {
    @Test fun normalizesAccentsAndCase() {
        assertEquals("j'aime deja", KleLanguageRules.normalize("J’aime déjà"))
    }
    @Test fun detectsFrenchAndEnglishHints() {
        assertEquals("fr", KleLanguageRules.language(KleLanguageRules.tokens("Bonjour, comment allez-vous ?")))
        assertEquals("en", KleLanguageRules.language(KleLanguageRules.tokens("Hello, what are you doing?")))
    }
    @Test fun detectsBasicIntent() {
        assertEquals("greeting", KleLanguageRules.intent("Bonjour !"))
        assertEquals("question", KleLanguageRules.intent("Pourquoi tu pars ?"))
        assertEquals("preference", KleLanguageRules.intent("J'aime le football"))
    }
    @Test fun producesConservativeGrammarTagsAndLemmas() {
        val result=KleLanguageRules.grammar("Je suis avec mes amis")
        assertEquals("pronoun",result.first().role)
        assertEquals("être",result[1].lemma)
        assertEquals("preposition",result[2].role)
        assertTrue(result.all{it.position>=0})
    }
}
