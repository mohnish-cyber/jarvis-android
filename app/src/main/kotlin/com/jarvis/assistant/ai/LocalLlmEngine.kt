package com.jarvis.assistant.ai

import android.content.Context
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.jarvis.assistant.system.HardwareInspector
import com.jarvis.core.domain.model.AiProviderConfig
import com.jarvis.core.domain.model.ProviderType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.File

data class LocalInferenceStatus(
    val isLoaded: Boolean = false,
    val loadedModelPath: String = "",
    val loadedModelName: String = "",
    val runtimeName: String = "MediaPipe LLM Inference",
    val lastError: String? = null
)

/**
 * Real on-device LLM inference engine powered by Google MediaPipe Tasks GenAI (.task / .bin models).
 * Automatically checks available RAM, enforces single-model residency, and supports explicit unloading
 * to protect 3-4 GB RAM Android devices.
 */
class MediaPipeLocalLlmProvider(private val context: Context) : AiProvider {
    override val providerType: ProviderType = ProviderType.LOCAL_MEDIAPIPE

    private var llmInference: LlmInference? = null
    private val _status = MutableStateFlow(LocalInferenceStatus())
    val status: StateFlow<LocalInferenceStatus> = _status.asStateFlow()

    suspend fun loadModel(modelFile: File): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(modelFile.exists() && modelFile.length() > 1024) {
                "Local model file not found or incomplete: ${modelFile.name}"
            }
            val hw = HardwareInspector.inspect(context)
            if (!hw.is64Bit) {
                error("This device uses a 32-bit ABI (${hw.supportedAbis.joinToString()}). On-device LLM inference requires 64-bit arm64-v8a.")
            }
            if (hw.availableRamMb < 900) {
                error("Low available RAM (${hw.availableRamMb} MB). Close background apps or switch to Lite Mode.")
            }

            // Unload any previous model first (never hold two large models in RAM simultaneously)
            unloadModel()

            val options = LlmInference.LlmInferenceOptions.builder()
                .setModelPath(modelFile.absolutePath)
                .setMaxTokens(768)
                .build()

            llmInference = LlmInference.createFromOptions(context.applicationContext, options)
            _status.value = LocalInferenceStatus(
                isLoaded = true,
                loadedModelPath = modelFile.absolutePath,
                loadedModelName = modelFile.name,
                runtimeName = "MediaPipe LLM Inference"
            )
            "Loaded local model ${modelFile.name}"
        }.onFailure { err ->
            _status.value = LocalInferenceStatus(
                isLoaded = false,
                lastError = err.localizedMessage ?: "Failed to initialize MediaPipe LLM"
            )
        }
    }

    fun unloadModel() {
        runCatching { llmInference?.close() }
        llmInference = null
        _status.value = LocalInferenceStatus(isLoaded = false)
    }

    override fun streamChat(config: AiProviderConfig, apiKey: String?, request: AiChatRequest): Flow<AiStreamEvent> = callbackFlow {
        val engine = llmInference
        if (engine == null) {
            trySend(
                AiStreamEvent.Error(
                    "No local LLM model is currently loaded. Download or import a compatible MediaPipe .task/.bin model in AI Model Manager, or enable an online provider in API Provider Settings."
                )
            )
            close()
            return@callbackFlow
        }

        val prompt = buildString {
            appendLine(request.systemPrompt)
            request.messages.takeLast(6).forEach { msg ->
                appendLine("${msg.role.uppercase()}: ${msg.content}")
            }
            appendLine("USER: ${request.userPrompt}")
            append("ASSISTANT:")
        }

        val full = StringBuilder()
        try {
            val response = engine.generateResponse(prompt)
            if (response.isNotEmpty()) {
                full.append(response)
                trySend(AiStreamEvent.Token(response))
            }
            trySend(
                AiStreamEvent.Completed(
                    fullText = full.toString(),
                    estimatedTokens = ((prompt.length + full.length) / 4L).coerceAtLeast(1L),
                    providerName = "Local MediaPipe (${_status.value.loadedModelName})",
                    isOffline = true
                )
            )
        } catch (e: Throwable) {
            trySend(AiStreamEvent.Error("Local inference failed: ${e.localizedMessage}"))
        }
        close()
        awaitClose { }
    }.flowOn(Dispatchers.IO)

    override suspend fun testConnection(config: AiProviderConfig, apiKey: String?): Result<String> {
        val st = _status.value
        return if (st.isLoaded) Result.success("Local model loaded and ready: ${st.loadedModelName}")
        else Result.failure(IllegalStateException("No local model loaded yet. Open AI Model Manager to install one."))
    }
}
