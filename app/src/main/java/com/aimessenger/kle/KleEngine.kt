package com.aimessenger.kle

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.text.Normalizer
import java.util.Locale

data class KleToken(val value:String,val normalized:String,val language:String,val frequency:Long,val characterId:String?)
data class KleConcept(val label:String,val score:Double)
data class KleAnalysis(val normalizedText:String,val tokens:List<KleToken>,val concepts:List<KleConcept>,val detectedIntent:String,val languageHint:String)
data class KleReplyDraft(val text:String,val confidence:Double,val source:String)
data class KleLimits(val maxTokensPerMessage:Int=64,val maxRecallEntries:Int=24,val maxConcepts:Int=12)

/** Persistent offline lexical engine. The entire vocabulary is never loaded into RAM. */
class KleEngine(context:Context,private val limits:KleLimits=KleLimits()):AutoCloseable {
    private val db=KleDatabase(context)
    private val tokenRegex=Regex("[\\p{L}\\p{N}]+(?:['’][\\p{L}]+)?")
    private val french=setOf("bonjour","salut","merci","avec","pour","comment","pourquoi","suis","nous")
    private val english=setOf("hello","thanks","please","with","what","why","are","you")

    fun learn(text:String,characterId:String?=null,source:String="conversation"):Int {
        require(text.isNotBlank())
        val tokens=tokenRegex.findAll(text.lowercase(Locale.ROOT)).map{normalize(it.value)}.filter{it.length>=2}.distinct().take(limits.maxTokensPerMessage).toList()
        if(tokens.isEmpty())return 0
        val lang=language(tokens);val now=System.currentTimeMillis();val owner=characterId.orEmpty()
        db.writableDatabase.beginTransaction()
        try {
            tokens.forEach { word ->
                val v=ContentValues().apply { put("word",word);put("language",lang);put("owner",owner);put("frequency",1);put("updated",now) }
                val inserted=db.writableDatabase.insertWithOnConflict("lexicon",null,v,SQLiteDatabase.CONFLICT_IGNORE)
                if(inserted == -1L) {
                    db.writableDatabase.execSQL("UPDATE lexicon SET frequency=frequency+1,updated=? WHERE word=? AND language=? AND owner=?",arrayOf(now,word,lang,owner))
                }
            }
            tokens.zipWithNext().take(32).forEach{(a,b)->
                val link=ContentValues().apply{put("source",a);put("target",b);put("language",lang);put("owner",owner);put("weight",0.1);put("updated",now)}
                val inserted=db.writableDatabase.insertWithOnConflict("links",null,link,SQLiteDatabase.CONFLICT_IGNORE)
                if(inserted == -1L) {
                    db.writableDatabase.execSQL("UPDATE links SET weight=MIN(1.0,weight+0.02),updated=? WHERE source=? AND target=? AND language=? AND owner=?",arrayOf(now,a,b,lang,owner))
                }
            }
            val event=ContentValues().apply{put("owner",owner);put("source",source.take(40));put("learned",now);put("tokens",tokens.size)}
            db.writableDatabase.insert("events",null,event)
            db.writableDatabase.setTransactionSuccessful()
        } finally { db.writableDatabase.endTransaction() }
        return tokens.size
    }

    fun analyze(text:String,characterId:String?=null):KleAnalysis {
        val words=tokenRegex.findAll(text.lowercase(Locale.ROOT)).map{normalize(it.value)}.filter{it.length>=2}.distinct().take(limits.maxTokensPerMessage).toList()
        val lang=language(words);val owner=characterId.orEmpty()
        val known=ArrayList<KleToken>();val links=ArrayList<KleConcept>()
        if(words.isNotEmpty()) {
            val marks=words.joinToString(","){"?"}
            val args=words.toMutableList().apply{add(lang);add(owner);add(owner);add(limits.maxRecallEntries.toString())}.toTypedArray()
            val sql="SELECT word,language,frequency,owner FROM lexicon WHERE word IN ($marks) AND language IN (?,'und') AND owner IN ('',?) ORDER BY CASE WHEN owner=? THEN 0 ELSE 1 END,frequency DESC LIMIT ?"
            db.readableDatabase.rawQuery(sql,args).use{c->while(c.moveToNext())known+=KleToken(c.getString(0),c.getString(0),c.getString(1),c.getLong(2),c.getString(3).ifEmpty{null})}
            val linkArgs=words.toMutableList().apply{add(lang);add(owner);add(owner);add(limits.maxConcepts.toString())}.toTypedArray()
            db.readableDatabase.rawQuery("SELECT target,weight FROM links WHERE source IN ($marks) AND language=? AND owner IN ('',?) ORDER BY CASE WHEN owner=? THEN 0 ELSE 1 END,weight DESC LIMIT ?",linkArgs).use{c->while(c.moveToNext())links+=KleConcept(c.getString(0),c.getDouble(1))}
        }
        val tokens=words.map{w->known.firstOrNull{it.normalized==w}?:KleToken(w,w,lang,0,characterId)}
        return KleAnalysis(normalize(text),tokens,links.distinctBy{it.label},intent(text),lang)
    }

    fun draftSimpleReply(a:KleAnalysis):KleReplyDraft?=when(a.detectedIntent){
        "greeting"->KleReplyDraft(if(a.languageHint=="en")"Hello! I'm glad to hear from you." else "Coucou ! Ça me fait plaisir de te lire.",0.62,"kle_rule:greeting")
        "gratitude"->KleReplyDraft(if(a.languageHint=="en")"You're welcome." else "Avec plaisir.",0.58,"kle_rule:gratitude")
        else->null
    }

    fun vocabularyStats(characterId:String?=null):Pair<Long,Long>{
        val owner=characterId.orEmpty()
        fun count(table:String)=db.readableDatabase.rawQuery("SELECT COUNT(*) FROM $table WHERE owner IN ('',?)",arrayOf(owner)).use{if(it.moveToFirst())it.getLong(0)else 0L}
        return count("lexicon") to count("links")
    }
    private fun normalize(s:String)=Normalizer.normalize(s.lowercase(Locale.ROOT).replace('’','\\''),Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"),"").trim()
    private fun language(t:List<String>):String{val f=t.count{it in french};val e=t.count{it in english};return when{f>e&&f>0->"fr";e>f&&e>0->"en";else->"und"}}
    private fun intent(s:String):String{val v=normalize(s);return when{
        v.matches(Regex("^(bonjour|salut|coucou|hello|hi)( .*)?$"))->"greeting"
        v.contains("merci")||v.startsWith("thanks")->"gratitude"
        s.contains("?")||v.startsWith("pourquoi")||v.startsWith("comment")->"question"
        v.startsWith("je m'appelle")||v.startsWith("mon nom est")->"self_introduction"
        v.startsWith("j'aime")||v.startsWith("je prefere")->"preference"
        else->"statement"
    }}
    override fun close()=db.close()
}

private class KleDatabase(context:Context):SQLiteOpenHelper(context.applicationContext,"kle_language_engine.db",null,1){
    override fun onCreate(db:SQLiteDatabase){
        db.execSQL("CREATE TABLE lexicon(id INTEGER PRIMARY KEY,word TEXT NOT NULL,language TEXT NOT NULL,owner TEXT NOT NULL,frequency INTEGER NOT NULL,updated INTEGER NOT NULL,UNIQUE(word,language,owner))")
        db.execSQL("CREATE INDEX lexicon_search ON lexicon(language,word)")
        db.execSQL("CREATE INDEX lexicon_owner ON lexicon(owner,frequency DESC)")
        db.execSQL("CREATE TABLE links(source TEXT NOT NULL,target TEXT NOT NULL,language TEXT NOT NULL,owner TEXT NOT NULL,weight REAL NOT NULL,updated INTEGER NOT NULL,PRIMARY KEY(source,target,language,owner))")
        db.execSQL("CREATE INDEX links_search ON links(owner,source,weight DESC)")
        db.execSQL("CREATE TABLE events(id INTEGER PRIMARY KEY,owner TEXT NOT NULL,source TEXT NOT NULL,learned INTEGER NOT NULL,tokens INTEGER NOT NULL)")
    }
    override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int){ /* future migrations must be additive */ }
}
