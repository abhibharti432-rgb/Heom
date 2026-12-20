package com.heom.assistant

import android.content.Context

object OMProAI {
    @Volatile
    private var sharedEngine: AIEngine? = null

    fun get(context: Context): AIEngine {
        return sharedEngine ?: synchronized(this) {
            sharedEngine ?: AIEngine(
                AIContext(),
                GeminiBackendProvider(),
                PersonalMemory(context.applicationContext)
            ).also {
                sharedEngine = it
            }
        }
    }
}
