package com.jarvis.assistant

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.jarvis.assistant.ai.*
import com.jarvis.assistant.device.AndroidDeviceController
import com.jarvis.assistant.remote.RemoteDashboardServer
import com.jarvis.assistant.research.InternetResearchEngine
import com.jarvis.assistant.screen.ScreenVisionAnalyzer
import com.jarvis.assistant.workflow.WatchModeRecorder
import com.jarvis.assistant.workflow.WorkflowExecutor
import com.jarvis.core.data.db.JarvisDatabase
import com.jarvis.core.data.preferences.AppSettings
import com.jarvis.core.data.repository.*
import com.jarvis.core.data.security.SecureCredentialStore
import com.jarvis.core.domain.model.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class JarvisAppIntegrationTest {
    private lateinit var context: Context
    private lateinit var db: JarvisDatabase
    private lateinit var crypto: SecureCredentialStore
    private lateinit var mockServer: MockWebServer

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = JarvisDatabase.createInMemory(context)
        crypto = SecureCredentialStore(context)
        mockServer = MockWebServer()
        mockServer.start()
    }

    @After
    fun teardown() {
        mockServer.shutdown()
        db.close()
    }

    @Test
    fun aiProviderSwitching_streamingAndRateLimitFallback_worksWithRealHttp() = runTest {
        val providerRepo = ProviderConfigRepository(db, crypto)
        val logRepo = ActivityLogRepository(db)
        val localLlm = MediaPipeLocalLlmProvider(context)
        val client = OkHttpClient()
        val coordinator = AiBrainCoordinator(localLlm, providerRepo, logRepo, client)

        val baseUrl = mockServer.url("/v1").toString().trimEnd('/')
        providerRepo.saveConfig(
            AiProviderConfig(ProviderType.GROQ, enabled = true, baseUrl = baseUrl, modelName = "llama-3.3-70b", monthlySpendingLimitUsd = 0.0),
            newApiKey = "test-groq-key"
        )
        providerRepo.saveConfig(
            AiProviderConfig(ProviderType.OPENROUTER, enabled = true, baseUrl = baseUrl, modelName = "llama-3.2:free", monthlySpendingLimitUsd = 0.0),
            newApiKey = "test-or-key"
        )

        // First two calls to Groq return 429 (initial + 1 retry), third call falls back to OpenRouter SSE stream!
        mockServer.enqueue(MockResponse().setResponseCode(429).setBody("rate limited"))
        mockServer.enqueue(MockResponse().setResponseCode(429).setBody("rate limited"))
        val sseBody = "data: {\"choices\":[{\"delta\":{\"content\":\"Hello \"}}]}\n\n" +
            "data: {\"choices\":[{\"delta\":{\"content\":\"Sir.\"}}]}\n\n" +
            "data: [DONE]\n\n"
        mockServer.enqueue(MockResponse().setResponseCode(200).setBody(sseBody))

        val settings = AppSettings(
            localOnlyMode = false,
            allowCloudFallback = true,
            activeProvider = ProviderType.GROQ
        )
        val route = RouteDecision(RouteTarget.ONLINE_LLM, AgentRole.CONVERSATION, "test", requiresNetwork = true)
        val events = coordinator.generateResponse(settings, route, AiChatRequest("System", emptyList(), "Hi")).toList()

        val completed = events.filterIsInstance<AiStreamEvent.Completed>().firstOrNull()
        assertNotNull("Expected fallback provider to complete stream", completed)
        assertEquals("Hello Sir.", completed!!.fullText)
        assertTrue(completed.providerName.contains("OpenRouter"))
    }

    @Test
    fun networkFailureRecovery_reportsCleanErrorWithoutCrashing() = runTest {
        val client = OkHttpClient()
        val provider = OpenAiCompatibleProvider(ProviderType.GROQ, client)
        val badCfg = AiProviderConfig(ProviderType.GROQ, enabled = true, baseUrl = "http://127.0.0.1:1/v1", modelName = "test")
        val events = provider.streamChat(badCfg, "key", AiChatRequest("sys", emptyList(), "hello")).toList()
        val err = events.filterIsInstance<AiStreamEvent.Error>().firstOrNull()
        assertNotNull(err)
        assertTrue(err!!.isNetworkError)
    }

    @Test
    fun workflowRecording_execution_loopTermination_andCancellation() = kotlinx.coroutines.runBlocking {
        val wfRepo = WorkflowRepository(db)
        val logRepo = ActivityLogRepository(db)
        val recorder = WatchModeRecorder(wfRepo, logRepo)

        recorder.startWatching()
        recorder.recordManualEvent(DemonstrationEvent(1, "s", 10L, DemonstrationEventType.APP_SWITCH, packageName = "com.example.study"))
        recorder.recordManualEvent(DemonstrationEvent(2, "s", 20L, DemonstrationEventType.CLICK, packageName = "com.example.study", textLabel = "Notes"))
        val compiled = recorder.stopAndCompile("Open Study Materials")
        assertEquals(2, compiled.workflow.steps.size)
        val saved = recorder.saveCompiledWorkflow("Open Study Materials", "open study materials", "Opens study notes")
        assertNotNull(saved)

        val executor = WorkflowExecutor(AndroidDeviceController(context), ScreenVisionAnalyzer(), wfRepo, logRepo)
        var executedSteps = 0
        executor.confirmAndExecute(
            workflow = saved!!,
            rawLoopConfig = LoopConfig(mode = LoopModeType.FIXED_COUNT, targetIterations = 2, delayBetweenIterationsMs = 10L, confirmedByUser = true),
            stepExecutorOverride = { step ->
                executedSteps++
                true to "Verified ${step.actionType}"
            }
        )

        var waited = 0
        while (executor.progress.value.status == ExecutionStatus.RUNNING && waited < 60) {
            delay(100L)
            waited++
        }
        assertEquals(ExecutionStatus.COMPLETED, executor.progress.value.status)
        assertEquals(4, executedSteps)

        // Test immediate cancellation
        executor.confirmAndExecute(
            workflow = saved,
            rawLoopConfig = LoopConfig(mode = LoopModeType.FIXED_COUNT, targetIterations = 10, delayBetweenIterationsMs = 500L, confirmedByUser = true),
            stepExecutorOverride = { _ -> delay(250L); true to "ok" }
        )
        delay(80L)
        executor.cancelExecution()
        assertEquals(ExecutionStatus.CANCELLED, executor.progress.value.status)
    }

    @Test
    fun permissionEnforcement_andSensitiveActionConfirmationGate() = kotlinx.coroutines.runBlocking {
        val container = JarvisContainer(context)
        // Without Accessibility enabled on Robolectric, navigation tool must be blocked by permission check
        val blockedPerm = container.orchestrator.handleUserInput("go back", speakResponse = false)
        assertTrue("Expected permission requirement notice, got: $blockedPerm", blockedPerm.contains("Permission required", ignoreCase = true))

        // Drafting an SMS is HIGH risk and must queue a pending ExecutionPlan requiring explicit user approval
        val confirmMsg = container.orchestrator.handleUserInput("draft message to Mom saying Reached safely", speakResponse = false)
        assertTrue("Expected confirmation prompt, got: $confirmMsg", confirmMsg.contains("Confirmation required", ignoreCase = true))
        assertNotNull(container.orchestrator.pendingPlan.value)

        // Denying clears the pending plan without executing
        container.orchestrator.denyPendingPlan()
        assertNull(container.orchestrator.pendingPlan.value)
        container.database.close()
    }

    @Test
    fun remoteAuthentication_pairingExpiryRevocationAndRateLimit() = runTest {
        val remoteRepo = RemoteAccessRepository(db)
        val wfRepo = WorkflowRepository(db)
        val logRepo = ActivityLogRepository(db)
        val server = RemoteDashboardServer(
            context = context,
            remoteRepo = remoteRepo,
            workflowRepo = wfRepo,
            logRepo = logRepo,
            onCommandSubmitted = { "ACK: $it" },
            onEmergencyStop = {},
            statusProvider = { ExecutionProgress() }
        )

        val code = server.generatePairingCode()
        assertEquals(6, code.length)

        // Wrong code rejected
        val badPair = server.pairWithCode("000000", "BadDevice", "192.168.1.50")
        assertTrue(badPair.isFailure)

        // Valid code succeeds and consumes one-time code
        val goodPair = server.pairWithCode(code, "iPad Pro", "192.168.1.20")
        assertTrue(goodPair.isSuccess)
        val (token, device) = goodPair.getOrThrow()

        // Reusing same code fails
        assertTrue(server.pairWithCode(code, "Second", "192.168.1.21").isFailure)

        // Token authenticates validly
        val authed = remoteRepo.authenticateToken(token, "192.168.1.20")
        assertNotNull(authed)
        assertEquals("iPad Pro", authed!!.deviceName)

        // Revoking immediately rejects token
        remoteRepo.revokeDevice(device.id)
        assertNull(remoteRepo.authenticateToken(token, "192.168.1.20"))

        // Rate limiting triggers after 30 requests within a minute
        var triggered = false
        for (i in 1..35) {
            if (server.isRateLimited("192.168.1.99", nowMs = 100_000L)) {
                triggered = true
                break
            }
        }
        assertTrue("Rate limiter should block abusive client", triggered)
    }

    @Test
    fun internetResearchEngine_returnsVerifiedCitationsFromEndpoint() = runTest {
        val engine = InternetResearchEngine(OkHttpClient())
        mockServer.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "Heading": "Kotlin",
                  "AbstractText": "Kotlin is a cross-platform statically typed programming language.",
                  "AbstractURL": "https://kotlinlang.org",
                  "RelatedTopics": []
                }
                """.trimIndent()
            )
        )
        val res = engine.research("Kotlin", customEndpoint = mockServer.url("/").toString())
        assertTrue(res.isSuccess)
        val report = res.getOrThrow()
        assertTrue(report.summary.contains("Kotlin"))
        assertTrue(report.citations.any { it.url == "https://kotlinlang.org" })
    }
}
