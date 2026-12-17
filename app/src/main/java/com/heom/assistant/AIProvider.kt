package com.heom.assistant

interface AIProvider {
    val providerName: String

    suspend fun generateResponse(
        messages: List<AIMessage>
    ): AIResponse

    fun isAvailable(): Boolean
}
