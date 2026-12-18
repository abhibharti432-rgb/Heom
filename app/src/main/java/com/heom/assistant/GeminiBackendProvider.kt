package com.heom.assistant

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class GeminiBackendProvider : AIProvider {

    override val providerName = "GEMINI"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    override fun isAvailable(): Boolean = true

    override suspend fun generateResponse(
        messages: List<AIMessage>,
        memoryContext: String
    ): AIResponse = withContext(Dispatchers.IO) {

        val messageArray = JSONArray()

        messages.forEach { message ->
            messageArray.put(
                JSONObject().apply {
                    put("role", message.role)
                    put("content", message.content)
                }
            )
        }

        val json = JSONObject().apply {
            put("messages", messageArray)
            if (memoryContext.isNotBlank()) {
                put("memoryContext", memoryContext.take(10000))
            }
        }

        val body = json.toString().toRequestBody(
            "application/json; charset=utf-8".toMediaType()
        )

        val request = Request.Builder()
            .url("http://127.0.0.1:3000/api/chat")
            .post(body)
            .build()

        client.newCall(request).execute().use { response ->
            val responseText = response.body?.string().orEmpty()

            if (!response.isSuccessful) {
                throw Exception("Backend HTTP ${response.code}")
            }

            val result = JSONObject(responseText)

            if (!result.optBoolean("success", false)) {
                throw Exception("Backend AI request failed")
            }

            AIResponse(
                text = result.getString("text"),
                source = result.optString("source", providerName)
            )
        }
    }
}
