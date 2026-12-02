package com.jarvis.core.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class AssistantState {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
    EXECUTING,
    RECORDING,
    ERROR
}

@Serializable
enum class InterfaceMode {
    FULL_HUD,
    FLOATING_BUBBLE,
    MINIMAL_VOICE
}

@Serializable
enum class PerformanceProfile(
    val displayName: String,
    val description: String,
    val animationsEnabled: Boolean,
    val allowLocalLlm: Boolean,
    val allowLocalOcr: Boolean,
    val maxContextMessages: Int
) {
    LITE(
        displayName = "Lite Mode",
        description = "Minimal animations, deterministic tools, lightweight voice, low RAM usage (3-4 GB devices)",
        animationsEnabled = false,
        allowLocalLlm = false,
        allowLocalOcr = false,
        maxContextMessages = 8
    ),
    BALANCED(
        displayName = "Balanced Mode",
        description = "Moderate HUD animations, optional small local LLM, on-device OCR, standard automation",
        animationsEnabled = true,
        allowLocalLlm = true,
        allowLocalOcr = true,
        maxContextMessages = 16
    ),
    ADVANCED(
        displayName = "Advanced Mode",
        description = "Full futuristic HUD effects, larger local models where supported, enhanced screen analysis",
        animationsEnabled = true,
        allowLocalLlm = true,
        allowLocalOcr = true,
        maxContextMessages = 32
    )
}

@Serializable
enum class AssistantPersonality(val displayName: String, val systemDirective: String) {
    FORMAL_JARVIS(
        displayName = "Formal JARVIS",
        systemDirective = "You are JARVIS, a composed, intelligent, respectful personal assistant. Speak concisely, clearly, and politely. Address the user thoughtfully without being verbose."
    ),
    CONCISE_TACTICAL(
        displayName = "Concise Tactical",
        systemDirective = "You are JARVIS in tactical mode. Provide crisp, direct, high-signal operational responses and clear status reports."
    ),
    FRIENDLY_MENTOR(
        displayName = "Friendly Mentor",
        systemDirective = "You are JARVIS in mentor mode. Be warm, encouraging, structured, and helpful while keeping instructions practical and accurate."
    )
}

@Serializable
enum class SupportedLanguage(val code: String, val displayName: String, val bcp47: String) {
    AUTO("auto", "Auto Detect", "en-US"),
    ENGLISH("en", "English", "en-US"),
    HINDI("hi", "हिन्दी (Hindi)", "hi-IN"),
    MARATHI("mr", "मराठी (Marathi)", "mr-IN"),
    HINGLISH("hi-Latn", "Hinglish (Mixed)", "en-IN")
}

@Serializable
enum class SttEngineType(val displayName: String, val requiresInternet: Boolean) {
    VOSK_OFFLINE("Vosk Offline STT", false),
    ANDROID_SPEECH_RECOGNIZER("Android System SpeechRecognizer (may require internet)", true)
}

@Serializable
enum class ProviderType(
    val displayName: String,
    val isLocal: Boolean,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val supportsStreaming: Boolean = true,
    val supportsTools: Boolean = true,
    val supportsVision: Boolean = false
) {
    LOCAL_MEDIAPIPE(
        displayName = "Local AI (MediaPipe On-Device)",
        isLocal = true,
        defaultBaseUrl = "local://mediapipe",
        defaultModel = "gemma-2b-it-gpu-int4.bin",
        supportsStreaming = true,
        supportsTools = false,
        supportsVision = false
    ),
    LOCAL_GGUF_BRIDGE(
        displayName = "Local AI (GGUF / llama.cpp Bridge)",
        isLocal = true,
        defaultBaseUrl = "local://gguf",
        defaultModel = "qwen2.5-1.5b-instruct-q4_k_m.gguf",
        supportsStreaming = true,
        supportsTools = false,
        supportsVision = false
    ),
    GOOGLE_GEMINI(
        displayName = "Google Gemini",
        isLocal = false,
        defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta",
        defaultModel = "gemini-2.0-flash",
        supportsStreaming = true,
        supportsTools = true,
        supportsVision = true
    ),
    GROQ(
        displayName = "Groq",
        isLocal = false,
        defaultBaseUrl = "https://api.groq.com/openai/v1",
        defaultModel = "llama-3.3-70b-versatile",
        supportsStreaming = true,
        supportsTools = true,
        supportsVision = false
    ),
    OPENROUTER(
        displayName = "OpenRouter",
        isLocal = false,
        defaultBaseUrl = "https://openrouter.ai/api/v1",
        defaultModel = "meta-llama/llama-3.2-3b-instruct:free",
        supportsStreaming = true,
        supportsTools = true,
        supportsVision = true
    ),
    OPENAI_COMPATIBLE(
        displayName = "OpenAI-Compatible API",
        isLocal = false,
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModel = "gpt-4o-mini",
        supportsStreaming = true,
        supportsTools = true,
        supportsVision = true
    ),
    ANTHROPIC_CLAUDE(
        displayName = "Anthropic Claude",
        isLocal = false,
        defaultBaseUrl = "https://api.anthropic.com/v1",
        defaultModel = "claude-3-5-haiku-latest",
        supportsStreaming = true,
        supportsTools = true,
        supportsVision = true
    ),
    CUSTOM_ENDPOINT(
        displayName = "Custom OpenAI-Compatible Endpoint",
        isLocal = false,
        defaultBaseUrl = "https://example.com/v1",
        defaultModel = "default",
        supportsStreaming = true,
        supportsTools = true,
        supportsVision = false
    ),
    REMOTE_OLLAMA(
        displayName = "Remote Ollama Server (LAN/VPN)",
        isLocal = false,
        defaultBaseUrl = "http://192.168.1.100:11434",
        defaultModel = "qwen2.5:3b",
        supportsStreaming = true,
        supportsTools = true,
        supportsVision = false
    )
}

@Serializable
enum class RiskLevel {
    LOW,
    MEDIUM,
    HIGH,
    CRITICAL
}

@Serializable
enum class MemoryCategory(val displayName: String) {
    PREFERENCE("Preferences"),
    FACT("Important Facts"),
    PERSON("People & Relationships"),
    PROJECT("Projects"),
    GOAL("Goals"),
    DIARY("Daily Diary"),
    WORKFLOW("Learned Workflows"),
    CORRECTION("Corrections"),
    FREQUENT_APP("Frequent Apps"),
    WORKING_CONTEXT("Working Context")
}

@Serializable
enum class LogSeverity {
    DEBUG,
    INFO,
    WARN,
    ERROR,
    SECURITY
}

@Serializable
enum class LogCategory {
    SYSTEM,
    VOICE,
    AI,
    MEMORY,
    DEVICE_CONTROL,
    SCREEN_VISION,
    WORKFLOW,
    REMOTE_ACCESS,
    RESEARCH,
    SECURITY
}

@Serializable
data class HardwareCapabilities(
    val totalRamMb: Long,
    val availableRamMb: Long,
    val cpuCores: Int,
    val supportedAbis: List<String>,
    val sdkInt: Int,
    val freeStorageMb: Long,
    val batteryPercent: Int = 100,
    val isCharging: Boolean = false,
    val isThermalThrottled: Boolean = false
) {
    val is64Bit: Boolean get() = supportedAbis.any { it.contains("64") }

    val recommendedProfile: PerformanceProfile
        get() = when {
            totalRamMb < 4200 || cpuCores <= 4 -> PerformanceProfile.LITE
            totalRamMb < 7500 -> PerformanceProfile.BALANCED
            else -> PerformanceProfile.ADVANCED
        }
}

@Serializable
enum class ModelCompatibility {
    COMPATIBLE,
    TIGHT_RAM,
    INSUFFICIENT_RAM,
    INSUFFICIENT_STORAGE,
    UNSUPPORTED_ARCH
}

@Serializable
data class LocalModelSpec(
    val id: String,
    val name: String,
    val family: String,
    val format: String, // "mediapipe-task", "gguf", "vosk-zip"
    val downloadUrl: String,
    val sizeMb: Long,
    val estimatedRamMb: Long,
    val requires64Bit: Boolean = true,
    val languageTags: List<String> = listOf("en"),
    val license: String,
    val description: String,
    val isSpeechModel: Boolean = false
) {
    fun evaluateCompatibility(hw: HardwareCapabilities): ModelCompatibility {
        if (requires64Bit && !hw.is64Bit) return ModelCompatibility.UNSUPPORTED_ARCH
        if (hw.freeStorageMb < (sizeMb + 250)) return ModelCompatibility.INSUFFICIENT_STORAGE
        if (hw.totalRamMb < estimatedRamMb + 1024) return ModelCompatibility.INSUFFICIENT_RAM
        if (hw.availableRamMb < estimatedRamMb) return ModelCompatibility.TIGHT_RAM
        return ModelCompatibility.COMPATIBLE
    }
}

@Serializable
data class Citation(
    val title: String,
    val url: String,
    val snippet: String = "",
    val verified: Boolean = true
)

@Serializable
data class ConversationMessage(
    val id: Long = 0,
    val sessionId: String,
    val role: String, // "user", "assistant", "system", "tool"
    val content: String,
    val providerName: String = "",
    val isOffline: Boolean = true,
    val detectedLanguage: SupportedLanguage = SupportedLanguage.ENGLISH,
    val citations: List<Citation> = emptyList(),
    val isPrivate: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis()
)

@Serializable
enum class ProviderConnectionState {
    NOT_CONFIGURED,
    CONFIGURED_UNTESTED,
    CONNECTED,
    ERROR
}

@Serializable
enum class AccessibilityHealthStatus(val displayName: String) {
    NOT_ENABLED("Not Enabled in Android Settings"),
    ENABLED_BUT_DISCONNECTED("Enabled in Settings, Service Disconnected"),
    CONNECTED_HEALTHY("Connected & Healthy"),
    CONNECTED_WITH_ERRORS("Connected (Recent Recoverable Errors)")
}

@Serializable
data class AiProviderConfig(
    val providerType: ProviderType,
    val enabled: Boolean = false,
    val baseUrl: String = providerType.defaultBaseUrl,
    val modelName: String = providerType.defaultModel,
    val hasApiKey: Boolean = false,
    val monthlySpendingLimitUsd: Double = 0.0,
    val estimatedSpentUsd: Double = 0.0,
    val totalRequests: Long = 0,
    val totalTokens: Long = 0,
    val lastError: String? = null,
    val connectionState: ProviderConnectionState = ProviderConnectionState.NOT_CONFIGURED,
    val discoveredModels: List<String> = emptyList()
)

@Serializable
data class MemoryItem(
    val id: Long = 0,
    val title: String,
    val content: String,
    val category: MemoryCategory,
    val tags: List<String> = emptyList(),
    val importance: Int = 3, // 1..5
    val isEncrypted: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
    val expiresAtMs: Long? = null
)

@Serializable
data class KnowledgeEntity(
    val id: Long = 0,
    val name: String,
    val entityType: String, // Person, Project, App, Place, Goal, Concept
    val attributesJson: String = "{}",
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Serializable
data class KnowledgeRelation(
    val id: Long = 0,
    val sourceEntityId: Long,
    val relationType: String, // WORKS_ON, PREFERS, KNOWS, USES_APP, DEPENDS_ON
    val targetEntityId: Long,
    val confidence: Float = 1.0f,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Serializable
data class MemorySearchQuery(
    val text: String = "",
    val category: MemoryCategory? = null,
    val fromTimestampMs: Long? = null,
    val toTimestampMs: Long? = null,
    val limit: Int = 25
)

@Serializable
data class ProductivityTask(
    val id: Long = 0,
    val title: String,
    val notes: String = "",
    val dueAtMs: Long? = null,
    val isCompleted: Boolean = false,
    val category: String = "General",
    val priority: Int = 2,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Serializable
data class GoalItem(
    val id: Long = 0,
    val title: String,
    val targetDescription: String = "",
    val progressPercent: Int = 0,
    val deadlineMs: Long? = null,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Serializable
data class DiaryEntry(
    val id: Long = 0,
    val dateKey: String, // YYYY-MM-DD
    val summary: String,
    val mood: String = "Focused",
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Serializable
data class CalendarSummary(
    val title: String,
    val startMs: Long,
    val endMs: Long,
    val location: String = ""
)

@Serializable
data class DailyBriefing(
    val generatedAtMs: Long,
    val greeting: String,
    val batterySummary: String,
    val upcomingEvents: List<CalendarSummary>,
    val pendingTasks: List<ProductivityTask>,
    val activeGoals: List<GoalItem>,
    val suggestedWorkflows: List<String>,
    val notes: String
)

@Serializable
data class PairedRemoteDevice(
    val id: String,
    val deviceName: String,
    val tokenHash: String,
    val pairedAtMs: Long,
    val expiresAtMs: Long,
    val lastSeenMs: Long,
    val lastIp: String = "",
    val isRevoked: Boolean = false
)

@Serializable
data class ActivityLogEntry(
    val id: Long = 0,
    val category: LogCategory,
    val severity: LogSeverity,
    val title: String,
    val detail: String,
    val timestampMs: Long = System.currentTimeMillis()
)
