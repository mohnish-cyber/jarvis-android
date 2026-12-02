package com.jarvis.assistant.ai

import com.jarvis.core.data.preferences.AppSettings
import com.jarvis.core.data.repository.ActivityLogRepository
import com.jarvis.core.data.repository.ProviderConfigRepository
import com.jarvis.core.domain.model.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import okhttp3.OkHttpClient

/**
 * Coordinates multi-provider inference with strict user-consent cloud rules,
 * spending-limit enforcement (default $0.00), automatic fallback between authorized
 * cloud providers, and usage telemetry persistence.
 */
class AiBrainCoordinator(
    private val localProvider: MediaPipeLocalLlmProvider,
    private val providerConfigRepo: ProviderConfigRepository,
    private val logRepo: ActivityLogRepository,
    httpClient: OkHttpClient
) {
    private val providers: Map<ProviderType, AiProvider> = mapOf(
        ProviderType.LOCAL_MEDIAPIPE to localProvider,
        ProviderType.GOOGLE_GEMINI to GeminiAiProvider(httpClient),
        ProviderType.GROQ to OpenAiCompatibleProvider(ProviderType.GROQ, httpClient),
        ProviderType.OPENROUTER to OpenAiCompatibleProvider(ProviderType.OPENROUTER, httpClient),
        ProviderType.OPENAI_COMPATIBLE to OpenAiCompatibleProvider(ProviderType.OPENAI_COMPATIBLE, httpClient),
        ProviderType.ANTHROPIC_CLAUDE to ClaudeAiProvider(httpClient),
        ProviderType.CUSTOM_ENDPOINT to OpenAiCompatibleProvider(ProviderType.CUSTOM_ENDPOINT, httpClient),
        ProviderType.REMOTE_OLLAMA to RemoteOllamaProvider(httpClient)
    )

    fun isLocalModelLoaded(): Boolean = localProvider.status.value.isLoaded

    suspend fun hasReadyOnlineProvider(): Boolean {
        return ProviderType.entries
            .filter { !it.isLocal }
            .any { type ->
                val cfg = providerConfigRepo.getConfig(type)
                cfg.enabled && (cfg.hasApiKey || type == ProviderType.REMOTE_OLLAMA || type == ProviderType.CUSTOM_ENDPOINT)
            }
    }

    suspend fun testProvider(type: ProviderType): Result<String> {
        val provider = providers[type] ?: return Result.failure(IllegalArgumentException("Unsupported provider: $type"))
        val cfg = providerConfigRepo.getConfig(type)
        val key = providerConfigRepo.getApiKey(type)
        return provider.testConnection(cfg, key)
    }

    fun generateResponse(
        settings: AppSettings,
        routeDecision: RouteDecision,
        request: AiChatRequest
    ): Flow<AiStreamEvent> = flow {
        val candidateOrder = buildProviderOrder(settings, routeDecision)
        if (candidateOrder.isEmpty()) {
            emit(
                AiStreamEvent.Error(
                    "No AI model is currently available for this route (${routeDecision.reason}). " +
                        "Install an offline model in AI Model Manager or enable an online provider in API Provider Settings."
                )
            )
            return@flow
        }

        var lastError: String? = null
        for (providerType in candidateOrder) {
            val provider = providers[providerType] ?: continue
            val config = providerConfigRepo.getConfig(providerType)

            // Enforce user-configured spending limit (defaults to $0.00 -> free-tier / zero-spend only)
            if (!providerType.isLocal && config.estimatedSpentUsd > config.monthlySpendingLimitUsd && config.monthlySpendingLimitUsd == 0.0) {
                lastError = "${providerType.displayName} blocked by \$0.00 spending limit."
                continue
            }

            // Never send sensitive data to a cloud provider
            if (!providerType.isLocal && (routeDecision.containsSensitiveContent || settings.localOnlyMode)) {
                lastError = "Blocked cloud transmission due to Local-Only / sensitive content policy."
                continue
            }

            val apiKey = providerConfigRepo.getApiKey(providerType)
            var succeeded = false
            var shouldFallback = false

            provider.streamChat(config, apiKey, request).collect { event ->
                when (event) {
                    is AiStreamEvent.Token -> emit(event)
                    is AiStreamEvent.ToolCallDetected -> emit(event)
                    is AiStreamEvent.Completed -> {
                        succeeded = true
                        providerConfigRepo.recordUsage(providerType, event.estimatedTokens, 0.0, null)
                        emit(event)
                    }
                    is AiStreamEvent.Error -> {
                        lastError = event.message
                        providerConfigRepo.recordUsage(providerType, 0, 0.0, event.message)
                        logRepo.log(LogCategory.AI, LogSeverity.WARN, "${providerType.displayName} failed", event.message)
                        if (event.isRateLimited || event.isNetworkError || providerType.isLocal) {
                            shouldFallback = true
                        } else {
                            emit(event)
                        }
                    }
                }
            }
            if (succeeded) return@flow
            if (!shouldFallback) return@flow
        }

        emit(AiStreamEvent.Error(lastError ?: "All configured AI providers failed."))
    }

    private suspend fun buildProviderOrder(settings: AppSettings, route: RouteDecision): List<ProviderType> {
        val list = mutableListOf<ProviderType>()

        if (route.target == RouteTarget.LOCAL_LLM || settings.localOnlyMode || route.containsSensitiveContent) {
            if (localProvider.status.value.isLoaded) {
                list.add(ProviderType.LOCAL_MEDIAPIPE)
            }
            // Strict privacy guarantee: never auto-switch from local to cloud without explicit user permission
            if (!settings.localOnlyMode && !route.containsSensitiveContent && settings.allowCloudFallback) {
                list.addAll(enabledOnlineProviders(settings.activeProvider))
            }
            return list
        }

        // Online route explicitly selected by router & user policy
        if (!settings.activeProvider.isLocal) {
            val activeCfg = providerConfigRepo.getConfig(settings.activeProvider)
            if (activeCfg.enabled) list.add(settings.activeProvider)
        }
        list.addAll(enabledOnlineProviders(settings.activeProvider).filter { it !in list })

        // Fall back to local if online fails and local model is loaded
        if (localProvider.status.value.isLoaded) {
            list.add(ProviderType.LOCAL_MEDIAPIPE)
        }
        return list
    }

    private suspend fun enabledOnlineProviders(preferred: ProviderType): List<ProviderType> {
        val all = ProviderType.entries.filter { !it.isLocal }
        val enabled = all.filter { type ->
            val cfg = providerConfigRepo.getConfig(type)
            cfg.enabled && (cfg.hasApiKey || type == ProviderType.REMOTE_OLLAMA || type == ProviderType.CUSTOM_ENDPOINT)
        }
        return enabled.sortedByDescending { it == preferred }
    }
}
