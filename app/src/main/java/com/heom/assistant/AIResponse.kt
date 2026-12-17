package com.heom.assistant

enum class AIResponseType {
    ANSWER,
    DEVICE_ACTION,
    WEB_SEARCH,
    CLARIFICATION,
    ERROR
}

data class AIResponse(
    val text: String,
    val type: AIResponseType = AIResponseType.ANSWER,
    val requiresApproval: Boolean = false,
    val action: String? = null,
    val source: String = "LOCAL"
)
