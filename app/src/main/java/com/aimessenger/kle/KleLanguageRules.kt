package com.aimessenger.kle

import java.text.Normalizer
import java.util.Locale

data class KleGrammarToken(val surface:String,val lemma:String,val position:Int,val role:String)

/** Small transparent rules; deliberately conservative rather than pretending to parse every language. */
internal object KleLanguageRules {
    private val tokenRegex=Regex("[\\p{L}\\p{N}]+(?:['’][\\p{L}]+)?")
    private val french=setOf("bonjour","salut","merci","avec","pour","comment","pourquoi","suis","nous","je","tu","vous","elle","il")
    private val english=setOf("hello","thanks","please","with","what","why","are","you","i","we","they")
    private val pronouns=setOf("je","j","tu","il","elle","on","nous","vous","ils","elles","i","you","he","she","we","they")
    private val determiners=setOf("le","la","les","un","une","des","du","ce","cette","mon","ma","mes","the","a","an","this","that")
    private val prepositions=setOf("à","de","dans","sur","avec","pour","par","chez","sans","en","to","from","in","on","with","for","at")
    private val verbs=setOf("être","etre","avoir","faire","aller","aimer","vouloir","pouvoir","savoir","dire","venir","prendre","is","are","was","be","have","do","go","like","want","can","know","say","come","take")
    private val irregular=mapOf(
        "suis" to "être","es" to "être","est" to "être","sommes" to "être","etes" to "être","sont" to "être",
        "étais" to "être","etait" to "être","ai" to "avoir","as" to "avoir","a" to "avoir","avons" to "avoir","ont" to "avoir",
        "fais" to "faire","fait" to "faire","font" to "faire","vais" to "aller","va" to "aller","vont" to "aller",
        "am" to "be","is" to "be","are" to "be","was" to "be","were" to "be","has" to "have","had" to "have"
    )
    fun normalize(s:String)=Normalizer.normalize(s.lowercase(Locale.ROOT).replace('’','\\''),Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"),"").trim()
    fun tokens(s:String,limit:Int=64)=tokenRegex.findAll(s.lowercase(Locale.ROOT)).map{normalize(it.value)}
        .filter{it.length>=2}.distinct().take(limit.coerceIn(1,256)).toList()
    fun language(t:List<String>):String { val f=t.count{it in french};val e=t.count{it in english};return when{f>e&&f>0->"fr";e>f&&e>0->"en";else->"und"} }
    fun intent(s:String):String { val v=normalize(s);return when{
        v.matches(Regex("^(bonjour|salut|coucou|hello|hi)( .*)?$"))->"greeting"
        v.contains("merci")||v.startsWith("thanks")->"gratitude"
        s.contains("?")||v.startsWith("pourquoi")||v.startsWith("comment")||v.startsWith("why ")||v.startsWith("what ")->"question"
        v.startsWith("je m'appelle")||v.startsWith("mon nom est")->"self_introduction"
        v.startsWith("j'aime")||v.startsWith("je prefere")||v.startsWith("i like")->"preference"
        else->"statement"
    }}
    fun grammar(s:String):List<KleGrammarToken> = tokens(s,96).mapIndexed { index, word ->
        val lemma=irregular[word] ?: when {
            word.endsWith("ent") && word.length>5 -> word.dropLast(3)+"er"
            word.endsWith("ons") && word.length>5 -> word.dropLast(3)+"er"
            else -> word
        }
        val role=when(word){
            in pronouns->"pronoun"
            in determiners->"determiner"
            in prepositions->"preposition"
            in verbs,in irregular.keys->"verb"
            else->"content"
        }
        KleGrammarToken(word,lemma,index,role)
    }
}
