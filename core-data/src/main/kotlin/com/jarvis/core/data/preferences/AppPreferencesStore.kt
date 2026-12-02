package com.jarvis.core.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.jarvis.core.domain.model.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.jarvisDataStore: DataStore<Preferences> by preferencesDataStore(name = "jarvis_settings")

data class AppSettings(
    val onboardingCompleted: Boolean = false,
    val performanceProfile: PerformanceProfile = PerformanceProfile.BALANCED,
    val lowPerformanceMode: Boolean = false,
    val interfaceMode: InterfaceMode = InterfaceMode.FULL_HUD,
    val personality: AssistantPersonality = AssistantPersonality.FORMAL_JARVIS,
    val wakeWord: String = "Jarvis",
    val language: SupportedLanguage = SupportedLanguage.AUTO,
    val sttEngine: SttEngineType = SttEngineType.VOSK_OFFLINE,
    val continuousListening: Boolean = false,
    val micSensitivity: Float = 0.55f,
    val ttsSpeechRate: Float = 1.0f,
    val ttsPitch: Float = 1.0f,
    val localOnlyMode: Boolean = true,
    val allowCloudFallback: Boolean = false,
    val preferOnlineForComplex: Boolean = false,
    val activeProvider: ProviderType = ProviderType.LOCAL_MEDIAPIPE,
    val activeLocalModelPath: String = "",
    val activeVoskModelPath: String = "",
    val biometricLockEnabled: Boolean = false,
    val privateConversationMode: Boolean = false,
    val memoryRetentionDays: Int = 365,
    val proactiveAssistantOptIn: Boolean = false,
    val morningBriefingTime: String = "08:00",
    val remoteServerEnabled: Boolean = false,
    val remoteServerPort: Int = 8765,
    val autoUnloadIdleModels: Boolean = true,
    val batteryAwareScheduling: Boolean = true,
    val searchProviderEndpoint: String = "https://api.duckduckgo.com/"
)

class AppPreferencesStore(private val context: Context) {

    private object Keys {
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val PERFORMANCE_PROFILE = stringPreferencesKey("performance_profile")
        val LOW_PERFORMANCE_MODE = booleanPreferencesKey("low_performance_mode")
        val INTERFACE_MODE = stringPreferencesKey("interface_mode")
        val PERSONALITY = stringPreferencesKey("personality")
        val WAKE_WORD = stringPreferencesKey("wake_word")
        val LANGUAGE = stringPreferencesKey("language")
        val STT_ENGINE = stringPreferencesKey("stt_engine")
        val CONTINUOUS_LISTENING = booleanPreferencesKey("continuous_listening")
        val MIC_SENSITIVITY = floatPreferencesKey("mic_sensitivity")
        val TTS_RATE = floatPreferencesKey("tts_rate")
        val TTS_PITCH = floatPreferencesKey("tts_pitch")
        val LOCAL_ONLY_MODE = booleanPreferencesKey("local_only_mode")
        val ALLOW_CLOUD_FALLBACK = booleanPreferencesKey("allow_cloud_fallback")
        val PREFER_ONLINE_COMPLEX = booleanPreferencesKey("prefer_online_complex")
        val ACTIVE_PROVIDER = stringPreferencesKey("active_provider")
        val ACTIVE_LOCAL_MODEL_PATH = stringPreferencesKey("active_local_model_path")
        val ACTIVE_VOSK_MODEL_PATH = stringPreferencesKey("active_vosk_model_path")
        val BIOMETRIC_LOCK = booleanPreferencesKey("biometric_lock")
        val PRIVATE_MODE = booleanPreferencesKey("private_mode")
        val MEMORY_RETENTION_DAYS = intPreferencesKey("memory_retention_days")
        val PROACTIVE_OPT_IN = booleanPreferencesKey("proactive_opt_in")
        val BRIEFING_TIME = stringPreferencesKey("briefing_time")
        val REMOTE_SERVER_ENABLED = booleanPreferencesKey("remote_server_enabled")
        val REMOTE_SERVER_PORT = intPreferencesKey("remote_server_port")
        val AUTO_UNLOAD_MODELS = booleanPreferencesKey("auto_unload_models")
        val BATTERY_AWARE_SCHEDULING = booleanPreferencesKey("battery_aware_scheduling")
        val SEARCH_ENDPOINT = stringPreferencesKey("search_endpoint")
    }

    val settingsFlow: Flow<AppSettings> = context.jarvisDataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { p ->
            AppSettings(
                onboardingCompleted = p[Keys.ONBOARDING_COMPLETED] ?: false,
                performanceProfile = p[Keys.PERFORMANCE_PROFILE]?.let { runCatching { PerformanceProfile.valueOf(it) }.getOrNull() } ?: PerformanceProfile.BALANCED,
                lowPerformanceMode = p[Keys.LOW_PERFORMANCE_MODE] ?: false,
                interfaceMode = p[Keys.INTERFACE_MODE]?.let { runCatching { InterfaceMode.valueOf(it) }.getOrNull() } ?: InterfaceMode.FULL_HUD,
                personality = p[Keys.PERSONALITY]?.let { runCatching { AssistantPersonality.valueOf(it) }.getOrNull() } ?: AssistantPersonality.FORMAL_JARVIS,
                wakeWord = p[Keys.WAKE_WORD] ?: "Jarvis",
                language = p[Keys.LANGUAGE]?.let { runCatching { SupportedLanguage.valueOf(it) }.getOrNull() } ?: SupportedLanguage.AUTO,
                sttEngine = p[Keys.STT_ENGINE]?.let { runCatching { SttEngineType.valueOf(it) }.getOrNull() } ?: SttEngineType.VOSK_OFFLINE,
                continuousListening = p[Keys.CONTINUOUS_LISTENING] ?: false,
                micSensitivity = p[Keys.MIC_SENSITIVITY] ?: 0.55f,
                ttsSpeechRate = p[Keys.TTS_RATE] ?: 1.0f,
                ttsPitch = p[Keys.TTS_PITCH] ?: 1.0f,
                localOnlyMode = p[Keys.LOCAL_ONLY_MODE] ?: true,
                allowCloudFallback = p[Keys.ALLOW_CLOUD_FALLBACK] ?: false,
                preferOnlineForComplex = p[Keys.PREFER_ONLINE_COMPLEX] ?: false,
                activeProvider = p[Keys.ACTIVE_PROVIDER]?.let { runCatching { ProviderType.valueOf(it) }.getOrNull() } ?: ProviderType.LOCAL_MEDIAPIPE,
                activeLocalModelPath = p[Keys.ACTIVE_LOCAL_MODEL_PATH] ?: "",
                activeVoskModelPath = p[Keys.ACTIVE_VOSK_MODEL_PATH] ?: "",
                biometricLockEnabled = p[Keys.BIOMETRIC_LOCK] ?: false,
                privateConversationMode = p[Keys.PRIVATE_MODE] ?: false,
                memoryRetentionDays = p[Keys.MEMORY_RETENTION_DAYS] ?: 365,
                proactiveAssistantOptIn = p[Keys.PROACTIVE_OPT_IN] ?: false,
                morningBriefingTime = p[Keys.BRIEFING_TIME] ?: "08:00",
                remoteServerEnabled = p[Keys.REMOTE_SERVER_ENABLED] ?: false,
                remoteServerPort = p[Keys.REMOTE_SERVER_PORT] ?: 8765,
                autoUnloadIdleModels = p[Keys.AUTO_UNLOAD_MODELS] ?: true,
                batteryAwareScheduling = p[Keys.BATTERY_AWARE_SCHEDULING] ?: true,
                searchProviderEndpoint = p[Keys.SEARCH_ENDPOINT] ?: "https://api.duckduckgo.com/"
            )
        }

    suspend fun update(block: (MutablePreferences) -> Unit) {
        context.jarvisDataStore.edit(block)
    }

    suspend fun setOnboardingCompleted(done: Boolean) = update { it[Keys.ONBOARDING_COMPLETED] = done }
    suspend fun setPerformanceProfile(profile: PerformanceProfile) = update {
        it[Keys.PERFORMANCE_PROFILE] = profile.name
        it[Keys.LOW_PERFORMANCE_MODE] = (profile == PerformanceProfile.LITE)
    }
    suspend fun setLowPerformanceMode(enabled: Boolean) = update { it[Keys.LOW_PERFORMANCE_MODE] = enabled }
    suspend fun setInterfaceMode(mode: InterfaceMode) = update { it[Keys.INTERFACE_MODE] = mode.name }
    suspend fun setPersonality(p: AssistantPersonality) = update { it[Keys.PERSONALITY] = p.name }
    suspend fun setWakeWord(word: String) = update { it[Keys.WAKE_WORD] = word.trim().ifBlank { "Jarvis" } }
    suspend fun setLanguage(lang: SupportedLanguage) = update { it[Keys.LANGUAGE] = lang.name }
    suspend fun setSttEngine(engine: SttEngineType) = update { it[Keys.STT_ENGINE] = engine.name }
    suspend fun setContinuousListening(enabled: Boolean) = update { it[Keys.CONTINUOUS_LISTENING] = enabled }
    suspend fun setMicSensitivity(v: Float) = update { it[Keys.MIC_SENSITIVITY] = v.coerceIn(0.1f, 1.0f) }
    suspend fun setTtsRate(v: Float) = update { it[Keys.TTS_RATE] = v.coerceIn(0.5f, 2.0f) }
    suspend fun setTtsPitch(v: Float) = update { it[Keys.TTS_PITCH] = v.coerceIn(0.5f, 2.0f) }
    suspend fun setLocalOnlyMode(enabled: Boolean) = update { it[Keys.LOCAL_ONLY_MODE] = enabled }
    suspend fun setAllowCloudFallback(enabled: Boolean) = update { it[Keys.ALLOW_CLOUD_FALLBACK] = enabled }
    suspend fun setPreferOnlineComplex(enabled: Boolean) = update { it[Keys.PREFER_ONLINE_COMPLEX] = enabled }
    suspend fun setActiveProvider(provider: ProviderType) = update { it[Keys.ACTIVE_PROVIDER] = provider.name }
    suspend fun setActiveLocalModelPath(path: String) = update { it[Keys.ACTIVE_LOCAL_MODEL_PATH] = path }
    suspend fun setActiveVoskModelPath(path: String) = update { it[Keys.ACTIVE_VOSK_MODEL_PATH] = path }
    suspend fun setBiometricLock(enabled: Boolean) = update { it[Keys.BIOMETRIC_LOCK] = enabled }
    suspend fun setPrivateMode(enabled: Boolean) = update { it[Keys.PRIVATE_MODE] = enabled }
    suspend fun setMemoryRetentionDays(days: Int) = update { it[Keys.MEMORY_RETENTION_DAYS] = days.coerceIn(1, 3650) }
    suspend fun setProactiveOptIn(enabled: Boolean) = update { it[Keys.PROACTIVE_OPT_IN] = enabled }
    suspend fun setMorningBriefingTime(time: String) = update { it[Keys.BRIEFING_TIME] = time }
    suspend fun setRemoteServerEnabled(enabled: Boolean) = update { it[Keys.REMOTE_SERVER_ENABLED] = enabled }
    suspend fun setRemoteServerPort(port: Int) = update { it[Keys.REMOTE_SERVER_PORT] = port.coerceIn(1024, 65535) }
    suspend fun setAutoUnloadModels(enabled: Boolean) = update { it[Keys.AUTO_UNLOAD_MODELS] = enabled }
    suspend fun setBatteryAwareScheduling(enabled: Boolean) = update { it[Keys.BATTERY_AWARE_SCHEDULING] = enabled }
    suspend fun setSearchEndpoint(endpoint: String) = update { it[Keys.SEARCH_ENDPOINT] = endpoint.trim() }
}
