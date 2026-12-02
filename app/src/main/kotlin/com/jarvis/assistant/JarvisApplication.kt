package com.jarvis.assistant

import android.app.Application
import android.content.Context
import com.jarvis.assistant.agent.JarvisOrchestrator
import com.jarvis.assistant.ai.AiBrainCoordinator
import com.jarvis.assistant.ai.MediaPipeLocalLlmProvider
import com.jarvis.assistant.ai.ModelCatalogManager
import com.jarvis.assistant.ai.createJarvisHttpClient
import com.jarvis.assistant.device.AndroidDeviceController
import com.jarvis.assistant.proactive.ProactiveAssistantEngine
import com.jarvis.assistant.remote.RemoteDashboardServer
import com.jarvis.assistant.research.InternetResearchEngine
import com.jarvis.assistant.screen.ScreenVisionAnalyzer
import com.jarvis.assistant.voice.JarvisTtsEngine
import com.jarvis.assistant.voice.VoicePipelineManager
import com.jarvis.assistant.workflow.WatchModeRecorder
import com.jarvis.assistant.workflow.WorkflowExecutor
import com.jarvis.core.data.db.JarvisDatabase
import com.jarvis.core.data.preferences.AppPreferencesStore
import com.jarvis.core.data.repository.*
import com.jarvis.core.data.security.SecureCredentialStore

/**
 * Clean manual dependency injection container with lazy engine initialization
 * so background system binds (such as JarvisAccessibilityService after reboot)
 * complete in milliseconds without blocking Application.onCreate().
 */
class JarvisContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: JarvisDatabase by lazy { JarvisDatabase.create(appContext) }
    val crypto: SecureCredentialStore by lazy { SecureCredentialStore(appContext) }
    val preferences: AppPreferencesStore by lazy { AppPreferencesStore(appContext) }
    val httpClient by lazy { createJarvisHttpClient() }

    // Repositories
    val conversationRepo by lazy { ConversationRepository(database) }
    val memoryRepo by lazy { MemoryRepository(database, crypto) }
    val workflowRepo by lazy { WorkflowRepository(database) }
    val providerConfigRepo by lazy { ProviderConfigRepository(database, crypto) }
    val productivityRepo by lazy { ProductivityRepository(database) }
    val remoteAccessRepo by lazy { RemoteAccessRepository(database) }
    val logRepo by lazy { ActivityLogRepository(database) }

    // Core Engines
    val localLlmProvider by lazy { MediaPipeLocalLlmProvider(appContext) }
    val modelCatalog by lazy { ModelCatalogManager(appContext, httpClient) }
    val aiBrain by lazy { AiBrainCoordinator(localLlmProvider, providerConfigRepo, logRepo, httpClient) }
    val ttsEngine by lazy { JarvisTtsEngine(appContext) }
    val voicePipeline by lazy { VoicePipelineManager(appContext, modelCatalog, ttsEngine) }
    val deviceController by lazy { AndroidDeviceController(appContext) }
    val screenVision by lazy { ScreenVisionAnalyzer() }
    val watchRecorder by lazy { WatchModeRecorder(workflowRepo, logRepo) }
    val workflowExecutor by lazy { WorkflowExecutor(deviceController, screenVision, workflowRepo, logRepo) }
    val researchEngine by lazy { InternetResearchEngine(httpClient) }
    val proactiveEngine by lazy { ProactiveAssistantEngine(appContext, productivityRepo, workflowRepo) }

    val orchestrator: JarvisOrchestrator by lazy {
        JarvisOrchestrator(
            context = appContext,
            preferences = preferences,
            conversationRepo = conversationRepo,
            memoryRepo = memoryRepo,
            workflowRepo = workflowRepo,
            productivityRepo = productivityRepo,
            logRepo = logRepo,
            aiBrain = aiBrain,
            voicePipeline = voicePipeline,
            ttsEngine = ttsEngine,
            deviceController = deviceController,
            screenVision = screenVision,
            watchRecorder = watchRecorder,
            workflowExecutor = workflowExecutor,
            researchEngine = researchEngine,
            proactiveEngine = proactiveEngine
        )
    }

    val remoteServer: RemoteDashboardServer by lazy {
        RemoteDashboardServer(
            context = appContext,
            remoteRepo = remoteAccessRepo,
            workflowRepo = workflowRepo,
            logRepo = logRepo,
            onCommandSubmitted = { cmd -> orchestrator.handleUserInput(cmd, speakResponse = false) },
            onEmergencyStop = { orchestrator.emergencyStop() },
            statusProvider = { workflowExecutor.progress.value }
        )
    }
}

class JarvisApplication : Application() {
    // Lazy container guarantees zero heavy main-thread work when Android binds JarvisAccessibilityService in the background
    private val _containerDelegate = lazy { JarvisContainer(this) }
    val container: JarvisContainer by _containerDelegate

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND && _containerDelegate.isInitialized()) {
            // Protect 3-4 GB RAM devices by unloading idle local LLM on memory pressure
            runCatching { container.localLlmProvider.unloadModel() }
        }
    }
}
