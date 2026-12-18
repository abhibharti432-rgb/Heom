package com.heom.assistant

import kotlinx.coroutines.CancellationException

class AIEngine(
    private val context: AIContext,
    private val provider: AIProvider? = null,
    private val personalMemory: PersonalMemory? = null
) {
    suspend fun ask(question: String): AIResponse {
        val input = question.trim()

        if (input.isBlank()) {
            return AIResponse(
                text = "कृपया अपना सवाल बताइए।",
                type = AIResponseType.CLARIFICATION
            )
        }

        val activeProvider = provider

        if (activeProvider == null) {
            return AIResponse(
                text = "अभी कोई AI Model कनेक्ट नहीं है।",
                type = AIResponseType.ERROR,
                source = "LOCAL"
            )
        }

        if (!activeProvider.isAvailable()) {
            return AIResponse(
                text = "AI Model अभी उपलब्ध नहीं है।",
                type = AIResponseType.ERROR,
                source = activeProvider.providerName
            )
        }

        return try {
            context.addMessage("user", input)

            val response = activeProvider.generateResponse(
                context.getHistory(),
                personalMemory?.buildContext().orEmpty()
            )

            if (response.text.isBlank()) {
                AIResponse(
                    text = "AI से उपयोगी जवाब नहीं मिला।",
                    type = AIResponseType.ERROR,
                    source = activeProvider.providerName
                )
            } else {
                context.addMessage("assistant", response.text)
                response
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AIResponse(
                text = "AI सेवा अभी उपलब्ध नहीं है। दोबारा कोशिश करें।",
                type = AIResponseType.ERROR,
                source = activeProvider.providerName
            )
        }
    }
}
