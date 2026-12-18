package com.heom.assistant

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class ChatCleanupWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        return try {
            val now = System.currentTimeMillis()
            val cutoff = now - 24L * 60L * 60L * 1000L

            val historyFile = File(
                applicationContext.filesDir,
                "om_pro_chat_history.json"
            )

            if (historyFile.exists()) {
                val oldArray = JSONArray(historyFile.readText())
                val newArray = JSONArray()

                for (i in 0 until oldArray.length()) {
                    val item = oldArray.optJSONObject(i) ?: continue
                    val timestamp = item.optLong("timestamp", 0L)

                    if (timestamp > cutoff && timestamp <= now) {
                        newArray.put(item)
                    }
                }

                historyFile.writeText(newArray.toString())
            }

            val imageDirectory = File(
                applicationContext.cacheDir,
                "shared_images"
            )

            imageDirectory.listFiles()?.forEach { file ->
                if (file.isFile && file.lastModified() <= cutoff) {
                    file.delete()
                }
            }

            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
