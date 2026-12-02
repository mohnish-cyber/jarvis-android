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
 * Clean manual dependency injection container keeping all business logic
 * completely separated from Jetpack Compose UI and easily testable.
 */
class JarvisContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: JarvisDatabase = JarvisDatabase.create(appContext)
    val crypto: SecureCredentialStore = SecureCredentialStore(appContext)
    val preferences: AppPreferencesStore = AppPreferencesStore(appContext)
    val httpClient = createJarvisHttpClient()

    // Repositories
    val conversationRepo = ConversationRepository(database)
    val memoryRepo = MemoryRepository(database, crypto)
    val workflowRepo = WorkflowRepository(database)
    val providerConfigRepo = ProviderConfigRepository(database, crypto)
    val productivityRepo = ProductivityRepository(database)
    val remoteAccessRepo = RemoteAccessRepository(database)
    val logRepo = ActivityLogRepository(database)

    // Core Engines
    val localLlmProvider = MediaPipeLocalLlmProvider(appContext)
    val modelCatalog = ModelCatalogManager(appContext, httpClient)
    val aiBrain = AiBrainCoordinator(localLlmProvider, providerConfigRepo, logRepo, httpClient)
    val ttsEngine = JarvisTtsEngine(appContext)
    val voicePipeline = VoicePipelineManager(appContext, modelCatalog, ttsEngine)
    val deviceController = AndroidDeviceController(appContext)
    val screenVision = ScreenVisionAnalyzer()
    val watchRecorder = WatchModeRecorder(workflowRepo, logRepo)
    val workflowExecutor = WorkflowExecutor(deviceController, screenVision, workflowRepo, logRepo)
    val researchEngine = InternetResearchEngine(httpClient)
    val proactiveEngine = ProactiveAssistantEngine(appContext, productivityRepo, workflowRepo)

    val orchestrator: JarvisOrchestrator = JarvisOrchestrator(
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

    val remoteServer: RemoteDashboardServer = RemoteDashboardServer(
        context = appContext,
        remoteRepo = remoteAccessRepo,
        workflowRepo = workflowRepo,
        logRepo = logRepo,
        onCommandSubmitted = { cmd -> orchestrator.handleUserInput(cmd, speakResponse = false) },
        onEmergencyStop = { orchestrator.emergencyStop() },
        statusProvider = { workflowExecutor.progress.value }
    )
}

class JarvisApplication : Application() {
    lateinit var container: JarvisContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = JarvisContainer(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND) {
            // Protect 3-4 GB RAM devices by unloading idle local LLM on memory pressure
            container.localLlmProvider.unloadModel()
        }
    }
}
