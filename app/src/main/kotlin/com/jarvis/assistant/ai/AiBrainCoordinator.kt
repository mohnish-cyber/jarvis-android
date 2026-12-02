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
 * spending-limit enforcement (default $0.00), automatic active-model discovery
 * on HTTP 404 discontinued models, provider connection verification, and fallback.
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

    suspend fun discoverModels(type: ProviderType): Result<List<String>> {
        val provider = providers[type] ?: return Result.failure(IllegalArgumentException("Unsupported provider: $type"))
        val cfg = providerConfigRepo.getConfig(type)
        val key = providerConfigRepo.getApiKey(type)
        return provider.discoverModels(cfg, key).onSuccess { models ->
            providerConfigRepo.cacheDiscoveredModels(type, models)
            providerConfigRepo.markConnectionVerified(type, true)
            // Clear stale lastError once verified
            if (cfg.lastError != null) {
                providerConfigRepo.saveConfig(cfg.copy(lastError = null))
            }
        }.onFailure { err ->
            providerConfigRepo.markConnectionVerified(type, false)
            providerConfigRepo.saveConfig(cfg.copy(lastError = err.localizedMessage))
        }
    }

    suspend fun testProvider(type: ProviderType): Result<String> {
        val provider = providers[type] ?: return Result.failure(IllegalArgumentException("Unsupported provider: $type"))
        val cfg = providerConfigRepo.getConfig(type)
        val key = providerConfigRepo.getApiKey(type)
        return provider.testConnection(cfg, key).onSuccess {
            providerConfigRepo.markConnectionVerified(type, true)
            if (cfg.lastError != null) providerConfigRepo.saveConfig(cfg.copy(lastError = null))
            // Also populate discovered models cache when testing
            provider.discoverModels(cfg, key).onSuccess { models ->
                providerConfigRepo.cacheDiscoveredModels(type, models)
            }
        }.onFailure { err ->
            providerConfigRepo.markConnectionVerified(type, false)
            providerConfigRepo.saveConfig(cfg.copy(lastError = err.localizedMessage))
        }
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
                    "No AI model is currently ready for this request. " +
                        "Install an offline model in AI Model Manager or enable an online provider in API Provider Settings."
                )
            )
            return@flow
        }

        var lastError: String? = null
        for (providerType in candidateOrder) {
            val provider = providers[providerType] ?: continue
            var config = providerConfigRepo.getConfig(providerType)

            if (!providerType.isLocal && config.estimatedSpentUsd > config.monthlySpendingLimitUsd && config.monthlySpendingLimitUsd == 0.0) {
                lastError = "${providerType.displayName} blocked by \$0.00 spending limit."
                continue
            }

            if (!providerType.isLocal && (routeDecision.containsSensitiveContent || settings.localOnlyMode)) {
                lastError = "Blocked cloud transmission due to Local-Only / sensitive content policy."
                continue
            }

            val apiKey = providerConfigRepo.getApiKey(providerType)
            var succeeded = false
            var shouldFallback = false
            var modelMissing = false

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
                        if (event.isModelNotFound && !providerType.isLocal) {
                            modelMissing = true
                        } else {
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
            }

            // Automatic recovery when a configured model ID was discontinued (HTTP 404):
            // Discover live active models, switch to the best available one, persist, and retry once!
            if (!succeeded && modelMissing) {
                val discovered = provider.discoverModels(config, apiKey).getOrNull().orEmpty()
                val replacement = selectBestReplacementModel(providerType, discovered, config.modelName)
                if (replacement != null) {
                    providerConfigRepo.cacheDiscoveredModels(providerType, discovered)
                    config = config.copy(modelName = replacement, lastError = null)
                    providerConfigRepo.saveConfig(config)
                    logRepo.log(
                        LogCategory.AI,
                        LogSeverity.INFO,
                        "Auto-updated discontinued model on ${providerType.displayName}",
                        "Switched to active discovered model: $replacement"
                    )
                    provider.streamChat(config, apiKey, request).collect { retryEvent ->
                        when (retryEvent) {
                            is AiStreamEvent.Token -> emit(retryEvent)
                            is AiStreamEvent.ToolCallDetected -> emit(retryEvent)
                            is AiStreamEvent.Completed -> {
                                succeeded = true
                                providerConfigRepo.recordUsage(providerType, retryEvent.estimatedTokens, 0.0, null)
                                emit(retryEvent)
                            }
                            is AiStreamEvent.Error -> {
                                lastError = retryEvent.message
                                providerConfigRepo.recordUsage(providerType, 0, 0.0, retryEvent.message)
                                shouldFallback = true
                            }
                        }
                    }
                } else {
                    providerConfigRepo.recordUsage(providerType, 0, 0.0, lastError)
                    shouldFallback = true
                }
            }

            if (succeeded) return@flow
            if (!shouldFallback) return@flow
        }

        emit(AiStreamEvent.Error(lastError ?: "All configured AI providers were unavailable."))
    }

    private fun selectBestReplacementModel(type: ProviderType, discovered: List<String>, failedModel: String): String? {
        val candidates = discovered.filter { !it.equals(failedModel, ignoreCase = true) }
        if (candidates.isEmpty()) return null
        val preferredKeywords = when (type) {
            ProviderType.GROQ -> listOf("llama-3.3-70b", "llama-3.1-8b", "qwen", "gemma")
            ProviderType.GOOGLE_GEMINI -> listOf("gemini-2.5-flash", "gemini-2.0-flash", "gemini-1.5-flash")
            ProviderType.OPENROUTER -> listOf(":free", "llama", "qwen", "gemma")
            ProviderType.ANTHROPIC_CLAUDE -> listOf("claude-3-5-haiku", "claude-3-5-sonnet", "claude")
            else -> listOf("instruct", "chat", "flash", "mini")
        }
        for (kw in preferredKeywords) {
            candidates.firstOrNull { it.contains(kw, ignoreCase = true) }?.let { return it }
        }
        return candidates.first()
    }

    private suspend fun buildProviderOrder(settings: AppSettings, route: RouteDecision): List<ProviderType> {
        val list = mutableListOf<ProviderType>()

        if (route.target == RouteTarget.LOCAL_LLM || settings.localOnlyMode || route.containsSensitiveContent) {
            if (localProvider.status.value.isLoaded) {
                list.add(ProviderType.LOCAL_MEDIAPIPE)
            }
            if (!settings.localOnlyMode && !route.containsSensitiveContent && settings.allowCloudFallback) {
                list.addAll(enabledOnlineProviders(settings.activeProvider))
            }
            return list
        }

        if (!settings.activeProvider.isLocal) {
            val activeCfg = providerConfigRepo.getConfig(settings.activeProvider)
            if (activeCfg.enabled) list.add(settings.activeProvider)
        }
        list.addAll(enabledOnlineProviders(settings.activeProvider).filter { it !in list })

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
