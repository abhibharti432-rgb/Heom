package com.heom.assistant

data class AIMessage(
    val role: String,
    val content: String,
    val timestamp: Long = System.currentTimeMillis()
)

class AIContext(
    private val maxMessages: Int = 20
) {
    private val history = mutableListOf<AIMessage>()

    @Synchronized
    fun addMessage(role: String, content: String) {
        if (role !in listOf("user", "assistant")) return
        if (content.isBlank()) return

        history.add(AIMessage(role, content.trim()))

        while (history.size > maxMessages) {
            history.removeAt(0)
        }
    }

    @Synchronized
    fun getHistory(): List<AIMessage> {
        return history.toList()
    }

    @Synchronized
    fun clear() {
        history.clear()
    }
}
