package com.jarvis.assistant.ai

import com.jarvis.core.domain.model.AgentToolCall
import com.jarvis.core.domain.model.AiProviderConfig
import com.jarvis.core.domain.model.ProviderType
import com.jarvis.core.domain.model.ToolSchema
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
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

    override suspend fun testConnection(config: AiProviderConfig, apiKey: String?): Result<String> {
        return kotlinx.coroutines.withContext(Dispatchers.IO) {
            runCatching {
                val url = config.baseUrl.trimEnd('/') + "/models"
                val builder = Request.Builder().url(url).get()
                if (!apiKey.isNullOrBlank()) builder.header("Authorization", "Bearer $apiKey")
                client.newCall(builder.build()).execute().use { resp ->
                    if (resp.isSuccessful) "Connected to ${providerType.displayName} (HTTP ${resp.code})"
                    else error("HTTP ${resp.code}: ${resp.message}")
                }
            }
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
                                emit(AiStreamEvent.Error("Rate limit exceeded on ${providerType.displayName} (HTTP 429). Try another provider or local AI.", isRateLimited = true))
                                return
                            }
                        }
                        else -> {
                            val errBody = resp.body?.string()?.take(240).orEmpty()
                            emit(AiStreamEvent.Error("${providerType.displayName} error HTTP ${resp.code}: $errBody"))
                            return
                        }
                    }
                }
            } catch (e: IOException) {
                if (attempt < 2) {
                    delay(800L)
                } else {
                    emit(AiStreamEvent.Error("Network error reaching ${providerType.displayName}: ${e.localizedMessage}", isNetworkError = true))
                    return
                }
            }
        }
    }
}

/**
 * Google Gemini REST SSE streaming provider.
 */
class GeminiAiProvider(private val client: OkHttpClient) : AiProvider {
    override val providerType: ProviderType = ProviderType.GOOGLE_GEMINI

    override fun streamChat(config: AiProviderConfig, apiKey: String?, request: AiChatRequest): Flow<AiStreamEvent> = flow {
        if (apiKey.isNullOrBlank()) {
            emit(AiStreamEvent.Error("Google Gemini API key is not configured. Add your own key in API Provider Settings."))
            return@flow
        }

        val url = "${config.baseUrl.trimEnd('/')}/models/${config.modelName}:streamGenerateContent?alt=sse&key=$apiKey"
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
                    val is429 = resp.code == 429
                    emit(AiStreamEvent.Error("Gemini HTTP ${resp.code}: ${resp.body?.string()?.take(220)}", isRateLimited = is429))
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
                emit(AiStreamEvent.Completed(text, ((request.userPrompt.length + text.length) / 4L).coerceAtLeast(1L), "Google Gemini (${config.modelName})", false))
            }
        } catch (e: IOException) {
            emit(AiStreamEvent.Error("Network error reaching Gemini: ${e.localizedMessage}", isNetworkError = true))
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun testConnection(config: AiProviderConfig, apiKey: String?): Result<String> =
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            runCatching {
                require(!apiKey.isNullOrBlank()) { "API key missing" }
                val url = "${config.baseUrl.trimEnd('/')}/models?key=$apiKey"
                client.newCall(Request.Builder().url(url).get().build()).execute().use { resp ->
                    if (resp.isSuccessful) "Connected to Google Gemini (HTTP ${resp.code})"
                    else error("Gemini HTTP ${resp.code}")
                }
            }
        }
}

/**
 * Anthropic Claude Messages SSE streaming provider.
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
                    emit(AiStreamEvent.Error("Claude HTTP ${resp.code}: ${resp.body?.string()?.take(220)}", isRateLimited = resp.code == 429))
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
            emit(AiStreamEvent.Error("Network error reaching Claude: ${e.localizedMessage}", isNetworkError = true))
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun testConnection(config: AiProviderConfig, apiKey: String?): Result<String> =
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            runCatching {
                require(!apiKey.isNullOrBlank()) { "API key missing" }
                val url = "${config.baseUrl.trimEnd('/')}/models"
                val req = Request.Builder()
                    .url(url)
                    .header("x-api-key", apiKey)
                    .header("anthropic-version", "2023-06-01")
                    .get().build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) "Connected to Anthropic Claude (HTTP ${resp.code})"
                    else error("Claude HTTP ${resp.code}")
                }
            }
        }
}

/**
 * Optional Remote Ollama Server (connects to user's own PC/LAN/VPN Ollama instance — never assumes desktop Ollama runs natively on Android).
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
                    emit(AiStreamEvent.Error("Remote Ollama HTTP ${resp.code}: ${resp.message}"))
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
            emit(AiStreamEvent.Error("Cannot reach remote Ollama at ${config.baseUrl}: ${e.localizedMessage}", isNetworkError = true))
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun testConnection(config: AiProviderConfig, apiKey: String?): Result<String> =
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            runCatching {
                val url = "${config.baseUrl.trimEnd('/')}/api/tags"
                val builder = Request.Builder().url(url).get()
                if (!apiKey.isNullOrBlank()) builder.header("Authorization", "Bearer $apiKey")
                client.newCall(builder.build()).execute().use { resp ->
                    if (resp.isSuccessful) "Connected to Remote Ollama server at ${config.baseUrl}"
                    else error("Remote Ollama HTTP ${resp.code}")
                }
            }
        }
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
