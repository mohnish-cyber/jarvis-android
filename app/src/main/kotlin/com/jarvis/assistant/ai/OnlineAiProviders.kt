package com.jarvis.assistant.ai

import com.jarvis.core.domain.ai.FriendlyErrorFormatter
import com.jarvis.core.domain.model.AgentToolCall
import com.jarvis.core.domain.model.AiProviderConfig
import com.jarvis.core.domain.model.ProviderType
import com.jarvis.core.domain.model.ToolSchema
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
private val aiJson = Json { ignoreUnknownKeys = true; isLenient = true }

fun createJarvisHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(20, TimeUnit.SECONDS)
    .readTimeout(60, TimeUnit.SECONDS)
    .writeTimeout(20, TimeUnit.SECONDS)
    .build()

/**
 * Unified OpenAI-compatible SSE streaming provider covering:
 * Groq, OpenRouter, OpenAI-compatible APIs, and Custom API endpoints.
 * Includes automatic chat model discovery and friendly error formatting.
 */
class OpenAiCompatibleProvider(
    override val providerType: ProviderType,
    private val client: OkHttpClient
) : AiProvider {

    override fun streamChat(config: AiProviderConfig, apiKey: String?, request: AiChatRequest): Flow<AiStreamEvent> = flow {
        if (apiKey.isNullOrBlank() && providerType != ProviderType.CUSTOM_ENDPOINT) {
            emit(AiStreamEvent.Error("API key required for ${providerType.displayName}. Configure it in API Provider Settings."))
            return@flow
        }

        val url = config.baseUrl.trimEnd('/') + "/chat/completions"
        val payload = buildJsonObject {
            put("model", config.modelName)
            put("stream", true)
            put("temperature", request.temperature)
            put("max_tokens", request.maxTokens)
            putJsonArray("messages") {
                addJsonObject {
                    put("role", "system")
                    put("content", request.systemPrompt)
                }
                request.messages.takeLast(12).forEach { msg ->
                    addJsonObject {
                        put("role", if (msg.role == "assistant") "assistant" else "user")
                        put("content", msg.content)
                    }
                }
                addJsonObject {
                    put("role", "user")
                    put("content", request.userPrompt)
                }
            }
            if (request.tools.isNotEmpty() && providerType.supportsTools) {
                putJsonArray("tools") {
                    request.tools.take(12).forEach { schema ->
                        add(schema.toOpenAiToolJson())
                    }
                }
            }
        }

        val httpReqBuilder = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .header("Accept", "text/event-stream")
            .post(payload.toString().toRequestBody(jsonMediaType))

        if (!apiKey.isNullOrBlank()) {
            httpReqBuilder.header("Authorization", "Bearer $apiKey")
        }
        if (providerType == ProviderType.OPENROUTER) {
            httpReqBuilder.header("HTTP-Referer", "https://jarvis-android.local")
            httpReqBuilder.header("X-Title", "JARVIS Android Assistant")
        }

        executeWithRetry(httpReqBuilder.build()) { response ->
            val sb = StringBuilder()
            var pendingToolName = ""
            val pendingToolArgs = StringBuilder()

            val reader = response.body?.charStream()?.buffered()
                ?: throw IOException("Empty streaming response body")

            reader.useLines { lines ->
                for (rawLine in lines) {
                    val line = rawLine.trim()
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data == "[DONE]" || data.isEmpty()) break

                    val obj = runCatching { aiJson.parseToJsonElement(data).jsonObject }.getOrNull() ?: continue
                    val delta = obj["choices"]?.jsonArray?.firstOrNull()?.jsonObject?.get("delta")?.jsonObject ?: continue

                    delta["content"]?.jsonPrimitive?.contentOrNull?.let { token ->
                        if (token.isNotEmpty()) {
                            sb.append(token)
                            emit(AiStreamEvent.Token(token))
                        }
                    }

                    delta["tool_calls"]?.jsonArray?.firstOrNull()?.jsonObject?.get("function")?.jsonObject?.let { fn ->
                        fn["name"]?.jsonPrimitive?.contentOrNull?.let { if (it.isNotBlank()) pendingToolName = it }
                        fn["arguments"]?.jsonPrimitive?.contentOrNull?.let { pendingToolArgs.append(it) }
                    }
                }
            }

            if (pendingToolName.isNotBlank()) {
                val parsedArgs = parseFlatArgs(pendingToolArgs.toString())
                emit(
                    AiStreamEvent.ToolCallDetected(
                        AgentToolCall(
                            id = UUID.randomUUID().toString().take(8),
                            toolName = pendingToolName,
                            arguments = parsedArgs
                        )
                    )
                )
            }

            val full = sb.toString()
            emit(
                AiStreamEvent.Completed(
                    fullText = full,
                    estimatedTokens = ((request.userPrompt.length + full.length) / 4L).coerceAtLeast(1L),
                    providerName = "${providerType.displayName} (${config.modelName})",
                    isOffline = false
                )
            )
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun discoverModels(config: AiProviderConfig, apiKey: String?): Result<List<String>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = config.baseUrl.trimEnd('/') + "/models"
                val builder = Request.Builder().url(url).get()
                if (!apiKey.isNullOrBlank()) builder.header("Authorization", "Bearer $apiKey")
                client.newCall(builder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        error(FriendlyErrorFormatter.formatProviderError(providerType.displayName, resp.code, resp.body?.string()))
                    }
                    val body = resp.body?.string().orEmpty()
                    val arr = aiJson.parseToJsonElement(body).jsonObject["data"]?.jsonArray ?: JsonArray(emptyList())
                    val nonChatTokens = listOf("whisper", "tts", "audio", "embed", "moderation", "guard", "dall-e", "transcribe")
                    arr.mapNotNull { it.jsonObject["id"]?.jsonPrimitive?.contentOrNull }
                        .filter { id -> nonChatTokens.none { id.lowercase().contains(it) } }
                        .distinct()
                        .sorted()
                }
            }
        }

    override suspend fun testConnection(config: AiProviderConfig, apiKey: String?): Result<String> {
        return discoverModels(config, apiKey).map { models ->
            "Connected to ${providerType.displayName} (${models.size} active chat model(s) discovered)"
        }
    }

    private suspend fun kotlinx.coroutines.flow.FlowCollector<AiStreamEvent>.executeWithRetry(
        request: Request,
        onSuccess: suspend (okhttp3.Response) -> Unit
    ) {
        var attempt = 0
        while (attempt < 2) {
            attempt++
            try {
                client.newCall(request).execute().use { resp ->
                    when {
                        resp.isSuccessful -> {
                            onSuccess(resp)
                            return
                        }
                        resp.code == 429 -> {
                            if (attempt < 2) {
                                delay(1200L)
                            } else {
                                emit(
                                    AiStreamEvent.Error(
                                        FriendlyErrorFormatter.formatProviderError(providerType.displayName, 429),
                                        isRateLimited = true
                                    )
                                )
                                return
                            }
                        }
                        else -> {
                            val errBody = resp.body?.string().orEmpty()
                            val missingModel = resp.code == 404 ||
                                errBody.contains("decommissioned", ignoreCase = true) ||
                                errBody.contains("model_not_found", ignoreCase = true) ||
                                errBody.contains("does not exist", ignoreCase = true)
                            emit(
                                AiStreamEvent.Error(
                                    FriendlyErrorFormatter.formatProviderError(providerType.displayName, resp.code, errBody),
                                    isModelNotFound = missingModel
                                )
                            )
                            return
                        }
                    }
                }
            } catch (e: IOException) {
                if (attempt < 2) {
                    delay(800L)
                } else {
                    emit(
                        AiStreamEvent.Error(
                            FriendlyErrorFormatter.formatProviderError(providerType.displayName, null, exceptionMessage = e.localizedMessage),
                            isNetworkError = true
                        )
                    )
                    return
                }
            }
        }
    }
}

/**
 * Google Gemini REST SSE streaming provider with automatic active model discovery.
 */
class GeminiAiProvider(private val client: OkHttpClient) : AiProvider {
    override val providerType: ProviderType = ProviderType.GOOGLE_GEMINI

    override fun streamChat(config: AiProviderConfig, apiKey: String?, request: AiChatRequest): Flow<AiStreamEvent> = flow {
        if (apiKey.isNullOrBlank()) {
            emit(AiStreamEvent.Error("Google Gemini API key is not configured. Add your own key in API Provider Settings."))
            return@flow
        }

        val cleanModel = config.modelName.removePrefix("models/")
        val url = "${config.baseUrl.trimEnd('/')}/models/$cleanModel:streamGenerateContent?alt=sse&key=$apiKey"
        val body = buildJsonObject {
            putJsonObject("systemInstruction") {
                putJsonArray("parts") { addJsonObject { put("text", request.systemPrompt) } }
            }
            putJsonArray("contents") {
                request.messages.takeLast(10).forEach { m ->
                    addJsonObject {
                        put("role", if (m.role == "assistant") "model" else "user")
                        putJsonArray("parts") { addJsonObject { put("text", m.content) } }
                    }
                }
                addJsonObject {
                    put("role", "user")
                    putJsonArray("parts") { addJsonObject { put("text", request.userPrompt) } }
                }
            }
            putJsonObject("generationConfig") {
                put("temperature", request.temperature)
                put("maxOutputTokens", request.maxTokens)
            }
        }

        val req = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .post(body.toString().toRequestBody(jsonMediaType))
            .build()

        try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val errBody = resp.body?.string().orEmpty()
                    emit(
                        AiStreamEvent.Error(
                            FriendlyErrorFormatter.formatProviderError("Google Gemini", resp.code, errBody),
                            isRateLimited = resp.code == 429,
                            isModelNotFound = resp.code == 404
                        )
                    )
                    return@flow
                }
                val full = StringBuilder()
                val reader = resp.body?.charStream()?.buffered() ?: throw IOException("Empty Gemini stream")
                reader.useLines { lines ->
                    for (raw in lines) {
                        val line = raw.trim()
                        if (!line.startsWith("data:")) continue
                        val payload = line.removePrefix("data:").trim()
                        val obj = runCatching { aiJson.parseToJsonElement(payload).jsonObject }.getOrNull() ?: continue
                        val parts = obj["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
                            ?.get("content")?.jsonObject?.get("parts")?.jsonArray ?: continue
                        for (part in parts) {
                            part.jsonObject["text"]?.jsonPrimitive?.contentOrNull?.let { tok ->
                                full.append(tok)
                                emit(AiStreamEvent.Token(tok))
                            }
                        }
                    }
                }
                val text = full.toString()
                emit(AiStreamEvent.Completed(text, ((request.userPrompt.length + text.length) / 4L).coerceAtLeast(1L), "Google Gemini ($cleanModel)", false))
            }
        } catch (e: IOException) {
            emit(AiStreamEvent.Error(FriendlyErrorFormatter.formatProviderError("Google Gemini", null, exceptionMessage = e.localizedMessage), isNetworkError = true))
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun discoverModels(config: AiProviderConfig, apiKey: String?): Result<List<String>> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(!apiKey.isNullOrBlank()) { "API key missing" }
                val url = "${config.baseUrl.trimEnd('/')}/models?key=$apiKey"
                client.newCall(Request.Builder().url(url).get().build()).execute().use { resp ->
                    if (!resp.isSuccessful) error(FriendlyErrorFormatter.formatProviderError("Google Gemini", resp.code, resp.body?.string()))
                    val arr = aiJson.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject["models"]?.jsonArray ?: JsonArray(emptyList())
                    arr.mapNotNull { el ->
                        val obj = el.jsonObject
                        val methods = obj["supportedGenerationMethods"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
                        if ("generateContent" in methods) {
                            obj["name"]?.jsonPrimitive?.contentOrNull?.removePrefix("models/")
                        } else null
                    }.distinct().sorted()
                }
            }
        }

    override suspend fun testConnection(config: AiProviderConfig, apiKey: String?): Result<String> =
        discoverModels(config, apiKey).map { "Connected to Google Gemini (${it.size} models available)" }
}

/**
 * Anthropic Claude Messages SSE streaming provider with model discovery.
 */
class ClaudeAiProvider(private val client: OkHttpClient) : AiProvider {
    override val providerType: ProviderType = ProviderType.ANTHROPIC_CLAUDE

    override fun streamChat(config: AiProviderConfig, apiKey: String?, request: AiChatRequest): Flow<AiStreamEvent> = flow {
        if (apiKey.isNullOrBlank()) {
            emit(AiStreamEvent.Error("Anthropic Claude API key is not configured."))
            return@flow
        }
        val url = "${config.baseUrl.trimEnd('/')}/messages"
        val body = buildJsonObject {
            put("model", config.modelName)
            put("max_tokens", request.maxTokens)
            put("system", request.systemPrompt)
            put("stream", true)
            putJsonArray("messages") {
                request.messages.takeLast(10).forEach { m ->
                    addJsonObject {
                        put("role", if (m.role == "assistant") "assistant" else "user")
                        put("content", m.content)
                    }
                }
                addJsonObject {
                    put("role", "user")
                    put("content", request.userPrompt)
                }
            }
        }
        val req = Request.Builder()
            .url(url)
            .header("x-api-key", apiKey)
            .header("anthropic-version", "2023-06-01")
            .header("Content-Type", "application/json")
            .post(body.toString().toRequestBody(jsonMediaType))
            .build()
        try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val errBody = resp.body?.string().orEmpty()
                    emit(
                        AiStreamEvent.Error(
                            FriendlyErrorFormatter.formatProviderError("Anthropic Claude", resp.code, errBody),
                            isRateLimited = resp.code == 429,
                            isModelNotFound = resp.code == 404
                        )
                    )
                    return@flow
                }
                val full = StringBuilder()
                val reader = resp.body?.charStream()?.buffered() ?: throw IOException("Empty Claude stream")
                reader.useLines { lines ->
                    for (raw in lines) {
                        val line = raw.trim()
                        if (!line.startsWith("data:")) continue
                        val obj = runCatching { aiJson.parseToJsonElement(line.removePrefix("data:").trim()).jsonObject }.getOrNull() ?: continue
                        val deltaText = obj["delta"]?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull
                        if (!deltaText.isNullOrEmpty()) {
                            full.append(deltaText)
                            emit(AiStreamEvent.Token(deltaText))
                        }
                    }
                }
                val text = full.toString()
                emit(AiStreamEvent.Completed(text, ((request.userPrompt.length + text.length) / 4L).coerceAtLeast(1L), "Claude (${config.modelName})", false))
            }
        } catch (e: IOException) {
            emit(AiStreamEvent.Error(FriendlyErrorFormatter.formatProviderError("Anthropic Claude", null, exceptionMessage = e.localizedMessage), isNetworkError = true))
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun discoverModels(config: AiProviderConfig, apiKey: String?): Result<List<String>> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(!apiKey.isNullOrBlank()) { "API key missing" }
                val url = "${config.baseUrl.trimEnd('/')}/models"
                val req = Request.Builder()
                    .url(url)
                    .header("x-api-key", apiKey)
                    .header("anthropic-version", "2023-06-01")
                    .get().build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error(FriendlyErrorFormatter.formatProviderError("Anthropic Claude", resp.code, resp.body?.string()))
                    val arr = aiJson.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject["data"]?.jsonArray ?: JsonArray(emptyList())
                    arr.mapNotNull { it.jsonObject["id"]?.jsonPrimitive?.contentOrNull }.distinct().sorted()
                }
            }
        }

    override suspend fun testConnection(config: AiProviderConfig, apiKey: String?): Result<String> =
        discoverModels(config, apiKey).map { "Connected to Anthropic Claude (${it.size} models available)" }
}

/**
 * Optional Remote Ollama Server (connects to user's own PC/LAN/VPN Ollama instance).
 */
class RemoteOllamaProvider(private val client: OkHttpClient) : AiProvider {
    override val providerType: ProviderType = ProviderType.REMOTE_OLLAMA

    override fun streamChat(config: AiProviderConfig, apiKey: String?, request: AiChatRequest): Flow<AiStreamEvent> = flow {
        val url = "${config.baseUrl.trimEnd('/')}/api/chat"
        val body = buildJsonObject {
            put("model", config.modelName)
            put("stream", true)
            putJsonArray("messages") {
                addJsonObject { put("role", "system"); put("content", request.systemPrompt) }
                request.messages.takeLast(10).forEach { m ->
                    addJsonObject {
                        put("role", if (m.role == "assistant") "assistant" else "user")
                        put("content", m.content)
                    }
                }
                addJsonObject { put("role", "user"); put("content", request.userPrompt) }
            }
        }
        val reqBuilder = Request.Builder().url(url).post(body.toString().toRequestBody(jsonMediaType))
        if (!apiKey.isNullOrBlank()) reqBuilder.header("Authorization", "Bearer $apiKey")
        try {
            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val errBody = resp.body?.string().orEmpty()
                    emit(
                        AiStreamEvent.Error(
                            FriendlyErrorFormatter.formatProviderError("Remote Ollama", resp.code, errBody),
                            isModelNotFound = resp.code == 404
                        )
                    )
                    return@flow
                }
                val full = StringBuilder()
                val reader = resp.body?.charStream()?.buffered() ?: throw IOException("Empty Ollama response")
                reader.useLines { lines ->
                    for (line in lines) {
                        if (line.isBlank()) continue
                        val obj = runCatching { aiJson.parseToJsonElement(line).jsonObject }.getOrNull() ?: continue
                        val content = obj["message"]?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull
                        if (!content.isNullOrEmpty()) {
                            full.append(content)
                            emit(AiStreamEvent.Token(content))
                        }
                    }
                }
                val text = full.toString()
                emit(AiStreamEvent.Completed(text, ((request.userPrompt.length + text.length) / 4L).coerceAtLeast(1L), "Remote Ollama (${config.modelName})", false))
            }
        } catch (e: IOException) {
            emit(AiStreamEvent.Error(FriendlyErrorFormatter.formatProviderError("Remote Ollama", null, exceptionMessage = e.localizedMessage), isNetworkError = true))
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun discoverModels(config: AiProviderConfig, apiKey: String?): Result<List<String>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "${config.baseUrl.trimEnd('/')}/api/tags"
                val builder = Request.Builder().url(url).get()
                if (!apiKey.isNullOrBlank()) builder.header("Authorization", "Bearer $apiKey")
                client.newCall(builder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) error(FriendlyErrorFormatter.formatProviderError("Remote Ollama", resp.code, resp.body?.string()))
                    val arr = aiJson.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject["models"]?.jsonArray ?: JsonArray(emptyList())
                    arr.mapNotNull { it.jsonObject["name"]?.jsonPrimitive?.contentOrNull }.distinct().sorted()
                }
            }
        }

    override suspend fun testConnection(config: AiProviderConfig, apiKey: String?): Result<String> =
        discoverModels(config, apiKey).map { "Connected to Remote Ollama (${it.size} models installed)" }
}

private fun ToolSchema.toOpenAiToolJson(): JsonObject = buildJsonObject {
    put("type", "function")
    putJsonObject("function") {
        put("name", name)
        put("description", description)
        putJsonObject("parameters") {
            put("type", "object")
            putJsonObject("properties") {
                parameters.forEach { p ->
                    putJsonObject(p.name) {
                        put("type", if (p.type == "int") "integer" else p.type)
                        put("description", p.description)
                    }
                }
            }
            putJsonArray("required") {
                parameters.filter { it.required }.forEach { add(it.name) }
            }
        }
    }
}

private fun parseFlatArgs(jsonText: String): Map<String, String> {
    val obj = runCatching { aiJson.parseToJsonElement(jsonText).jsonObject }.getOrNull() ?: return emptyMap()
    return obj.mapValues { (_, v) ->
        (v as? JsonPrimitive)?.contentOrNull ?: v.toString()
    }
}
