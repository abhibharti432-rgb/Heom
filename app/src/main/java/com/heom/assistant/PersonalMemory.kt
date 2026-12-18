package com.heom.assistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.StandardCopyOption
import java.nio.file.Files

data class PersonalMemoryItem(
    val key: String,
    val value: String,
    val updatedAt: Long
)

class PersonalMemory(context: Context) {

    private val memoryFile = File(
        context.applicationContext.filesDir,
        "om_pro_personal_memory.json"
    )

    @Synchronized
    fun getAll(): List<PersonalMemoryItem> {
        if (!memoryFile.exists()) return emptyList()

        return try {
            val array = JSONArray(memoryFile.readText())
            val result = mutableListOf<PersonalMemoryItem>()

            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val key = item.optString("key").trim()
                val value = item.optString("value").trim()

                if (key.isNotBlank() && value.isNotBlank()) {
                    result.add(
                        PersonalMemoryItem(
                            key,
                            value,
                            item.optLong("updatedAt", 0L)
                        )
                    )
                }
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun save(key: String, value: String): Boolean {
        val cleanKey = key.trim()
        val cleanValue = value.trim()

        if (cleanKey.isBlank() || cleanValue.isBlank()) return false
        if (cleanKey.length > 100 || cleanValue.length > 1000) return false

        return try {
            val items = getAll().toMutableList()
            val index = items.indexOfFirst {
                it.key.equals(cleanKey, ignoreCase = true)
            }

            val updated = PersonalMemoryItem(
                cleanKey,
                cleanValue,
                System.currentTimeMillis()
            )

            if (index >= 0) {
                items[index] = updated
            } else {
                if (items.size >= 100) return false
                items.add(updated)
            }

            writeItems(items)
        } catch (_: Exception) {
            false
        }
    }

    @Synchronized
    fun delete(key: String): Boolean {
        val items = getAll().toMutableList()
        val removed = items.removeAll {
            it.key.equals(key.trim(), ignoreCase = true)
        }

        return if (removed) writeItems(items) else false
    }

    @Synchronized
    fun clear(): Boolean {
        return try {
            if (memoryFile.exists()) memoryFile.delete()
            else true
        } catch (_: Exception) {
            false
        }
    }

    @Synchronized
    fun buildContext(): String {
        return getAll().joinToString("\n") {
            "${it.key}: ${it.value}"
        }
    }

    private fun writeItems(items: List<PersonalMemoryItem>): Boolean {
        val array = JSONArray()
        items.forEach {
            array.put(JSONObject().apply {
                put("key", it.key)
                put("value", it.value)
                put("updatedAt", it.updatedAt)
            })
        }

        val tempFile = File(memoryFile.parentFile, "om_memory.tmp")
        return try {
            tempFile.writeText(array.toString())
            try {
                Files.move(
                    tempFile.toPath(),
                    memoryFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    tempFile.toPath(),
                    memoryFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
            }
            true
        } catch (_: Exception) {
            tempFile.delete()
            false
        }
    }
}
