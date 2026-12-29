package com.aimessenger.app

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray

/**
 * Very small offline backfill: at most 16 historical user messages per character
 * per run. It never loads or invokes the GGUF model.
 */
class CharacterMemoryMaintenanceWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val prefs = applicationContext.getSharedPreferences("ai_messenger", Context.MODE_PRIVATE)
            val contacts = JSONArray(prefs.getString("contacts", "[]"))
            val dao = AIMemoryDatabase.get(applicationContext).memoryDao()
            val memory = CharacterMemory(dao)

            for (index in 0 until contacts.length()) {
                if (isStopped) return@withContext Result.retry()
                val contactId = contacts.optJSONObject(index)?.optString("id").orEmpty()
                if (contactId.isBlank()) continue

                val cursorKey = "memory_backfill_${contactId}"
                val cursor = prefs.getString(cursorKey, "")?.split("|", limit = 2)
                val afterTimestamp = cursor?.getOrNull(0)?.toLongOrNull() ?: 0L
                val afterId = cursor?.getOrNull(1).orEmpty()
                val batch = dao.getUserMessagesAfter(contactId, afterTimestamp, afterId, 16)

                for (message in batch) {
                    if (isStopped) return@withContext Result.retry()
                    memory.learnArchivedMessage(contactId, message.body)
                    prefs.edit().putString(cursorKey, "${message.timestamp}|${message.id}").apply()
                }
            }
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
