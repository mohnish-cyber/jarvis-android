package com.jarvis.assistant.ai

import com.jarvis.core.domain.model.AgentToolCall
import com.jarvis.core.domain.model.AiProviderConfig
import com.jarvis.core.domain.model.ConversationMessage
import com.jarvis.core.domain.model.ProviderType
import com.jarvis.core.domain.model.ToolSchema
import kotlinx.coroutines.flow.Flow

data class AiChatRequest(
    val systemPrompt: String,
    val messages: List<ConversationMessage>,
    val userPrompt: String,
    val tools: List<ToolSchema> = emptyList(),
    val maxTokens: Int = 2048,
    val temperature: Float = 0.4f
)

sealed class AiStreamEvent {
    data class Token(val text: String) : AiStreamEvent()
    data class ToolCallDetected(val toolCall: AgentToolCall) : AiStreamEvent()
    data class Completed(
        val fullText: String,
        val estimatedTokens: Long,
        val providerName: String,
        val isOffline: Boolean
    ) : AiStreamEvent()
    data class Error(
        val message: String,
        val isRateLimited: Boolean = false,
        val isNetworkError: Boolean = false,
        val isModelNotFound: Boolean = false
    ) : AiStreamEvent()
}

interface AiProvider {
    val providerType: ProviderType
    fun streamChat(config: AiProviderConfig, apiKey: String?, request: AiChatRequest): Flow<AiStreamEvent>
    suspend fun testConnection(config: AiProviderConfig, apiKey: String?): Result<String>
    suspend fun discoverModels(config: AiProviderConfig, apiKey: String?): Result<List<String>> =
        Result.success(listOf(config.modelName))
}
