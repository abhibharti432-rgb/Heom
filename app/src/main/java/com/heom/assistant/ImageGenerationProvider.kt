package com.heom.assistant

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class GeneratedImage(
    val text: String,
    val imageBase64: String,
    val mimeType: String,
    val source: String
)

class ImageGenerationProvider {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .build()

    suspend fun generate(prompt: String): GeneratedImage =
        withContext(Dispatchers.IO) {

            val json = JSONObject().put("prompt", prompt)

            val body = json.toString().toRequestBody(
                "application/json; charset=utf-8".toMediaType()
            )

            val request = Request.Builder()
                .url("http://127.0.0.1:3000/api/images/generate")
                .post(body)
                .build()

            client.newCall(request).execute().use { response ->
                val responseText = response.body?.string().orEmpty()

                if (!response.isSuccessful) {
                    val error = JSONObject(responseText)
                        .optString("error", "Image generation failed")
                    throw Exception(error)
                }

                val result = JSONObject(responseText)

                if (!result.optBoolean("success", false)) {
                    throw Exception(
                        result.optString("error", "Image generation failed")
                    )
                }

                val image = result.optString("imageBase64", "")

                if (image.isBlank()) {
                    throw Exception("AI did not return an image")
                }

                GeneratedImage(
                    text = result.optString("text", "आपकी तस्वीर तैयार है।"),
                    imageBase64 = image,
                    mimeType = result.optString("mimeType", "image/png"),
                    source = result.optString("source", "GEMINI_IMAGE")
                )
            }
        }
}
