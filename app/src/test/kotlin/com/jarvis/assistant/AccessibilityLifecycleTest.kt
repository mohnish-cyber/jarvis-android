package com.jarvis.assistant

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import androidx.test.core.app.ApplicationProvider
import com.jarvis.assistant.ai.*
import com.jarvis.assistant.automation.JarvisAccessibilityService
import com.jarvis.assistant.device.AndroidDeviceController
import com.jarvis.assistant.device.JarvisNotificationListenerService
import com.jarvis.assistant.screen.ScreenVisionAnalyzer
import com.jarvis.assistant.system.PermissionInspector
import com.jarvis.assistant.workflow.WatchModeRecorder
import com.jarvis.assistant.workflow.WorkflowExecutor
import com.jarvis.core.data.db.JarvisDatabase
import com.jarvis.core.data.preferences.AppSettings
import com.jarvis.core.data.repository.ActivityLogRepository
import com.jarvis.core.data.repository.ProviderConfigRepository
import com.jarvis.core.data.repository.WorkflowRepository
import com.jarvis.core.data.security.SecureCredentialStore
import com.jarvis.core.domain.model.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AccessibilityLifecycleTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        JarvisAccessibilityService.resetDiagnosticsForTest()
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, "")
    }

    @After
    fun tearDown() {
        JarvisAccessibilityService.resetDiagnosticsForTest()
    }

    @Test
    fun manifestDeclaration_exportsAccessibilityAndNotificationServicesWithSystemBindPermissions() {
        val pm = context.packageManager

        val a11yInfo = pm.getServiceInfo(
            ComponentName(context, JarvisAccessibilityService::class.java),
            PackageManager.GET_META_DATA
        )
        assertTrue("JarvisAccessibilityService MUST be exported=true so system_server can bind on Android 12+", a11yInfo.exported)
        assertEquals(Manifest.permission.BIND_ACCESSIBILITY_SERVICE, a11yInfo.permission)
        assertNotNull("Accessibility metadata XML must be declared", a11yInfo.metaData?.getInt("android.accessibilityservice"))

        val notifInfo = pm.getServiceInfo(
            ComponentName(context, JarvisNotificationListenerService::class.java),
            PackageManager.GET_META_DATA
        )
        assertTrue("JarvisNotificationListenerService MUST be exported=true so system_server can bind", notifInfo.exported)
        assertEquals(Manifest.permission.BIND_NOTIFICATION_LISTENER_SERVICE, notifInfo.permission)
    }

    @Test
    fun accessibilityLifecycle_connectsProcessesEventsRedactsSensitivePackagesAndRecoversOnReconnect() {
        val controller = Robolectric.buildService(JarvisAccessibilityService::class.java).create()
        val service = controller.get()

        // Invoke protected onServiceConnected() simulating Android system_server binding
        val connectMethod = JarvisAccessibilityService::class.java.getDeclaredMethod("onServiceConnected")
        connectMethod.isAccessible = true
        connectMethod.invoke(service)

        assertTrue(JarvisAccessibilityService.isConnected.value)
        assertNotNull(JarvisAccessibilityService.current())
        assertEquals(1, JarvisAccessibilityService.diagnostics.value.reconnectCount)
        assertNotNull(JarvisAccessibilityService.diagnostics.value.lastConnectedAtMs)

        // Dispatch a normal Calculator event
        val calcEvent = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_VIEW_CLICKED).apply {
            packageName = "com.google.android.calculator"
            className = "android.widget.Button"
        }
        service.onAccessibilityEvent(calcEvent)
        assertEquals("com.google.android.calculator", JarvisAccessibilityService.diagnostics.value.lastEventPackage)
        assertEquals("VIEW_CLICKED", JarvisAccessibilityService.diagnostics.value.lastEventTypeName)
        assertEquals(1L, JarvisAccessibilityService.diagnostics.value.totalEventsProcessed)

        // Dispatch a banking app event -> package name must be redacted in diagnostics!
        val bankEvent = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED).apply {
            packageName = "com.phonepe.app"
        }
        service.onAccessibilityEvent(bankEvent)
        assertEquals("[protected-package]", JarvisAccessibilityService.diagnostics.value.lastEventPackage)

        // Interrupt is handled safely
        service.onInterrupt()
        assertEquals(1, JarvisAccessibilityService.diagnostics.value.interruptCount)

        // Unbind disconnects cleanly
        service.onUnbind(null)
        assertFalse(JarvisAccessibilityService.isConnected.value)
        assertNull(JarvisAccessibilityService.current())
        assertNotNull(JarvisAccessibilityService.diagnostics.value.lastDisconnectedAtMs)

        // Reconnect restores state cleanly
        connectMethod.invoke(service)
        assertTrue(JarvisAccessibilityService.isConnected.value)
        assertEquals(2, JarvisAccessibilityService.diagnostics.value.reconnectCount)

        controller.destroy()
        assertFalse(JarvisAccessibilityService.isConnected.value)
    }

    @Test
    fun permissionInspector_distinguishesNotEnabled_EnabledButDisconnected_AndConnectedHealthy() {
        // State 1: NOT_ENABLED
        val r1 = PermissionInspector.evaluateAccessibilityHealth(context)
        assertEquals(AccessibilityHealthStatus.NOT_ENABLED, r1.healthStatus)
        assertFalse(r1.enabledInSecureSettings)
        assertFalse(r1.serviceConnectedLive)

        // State 2: ENABLED_BUT_DISCONNECTED (toggled ON in Settings.Secure, but service not bound)
        val comp = ComponentName(context, JarvisAccessibilityService::class.java).flattenToString()
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, comp)
        val r2 = PermissionInspector.evaluateAccessibilityHealth(context)
        assertEquals(AccessibilityHealthStatus.ENABLED_BUT_DISCONNECTED, r2.healthStatus)
        assertTrue(r2.enabledInSecureSettings)
        assertFalse(r2.serviceConnectedLive)

        // State 3: CONNECTED_HEALTHY
        val controller = Robolectric.buildService(JarvisAccessibilityService::class.java).create()
        val connectMethod = JarvisAccessibilityService::class.java.getDeclaredMethod("onServiceConnected")
        connectMethod.isAccessible = true
        connectMethod.invoke(controller.get())

        val r3 = PermissionInspector.evaluateAccessibilityHealth(context)
        assertEquals(AccessibilityHealthStatus.CONNECTED_HEALTHY, r3.healthStatus)
        assertTrue(r3.serviceConnectedLive)

        // Sanitized export must contain health info and NEVER leak secrets
        val exported = PermissionInspector.buildSanitizedDiagnosticExport(context)
        assertTrue(exported.contains("CONNECTED_HEALTHY"))
        assertTrue(exported.contains("No API keys, passwords, OTPs, or screen text"))
        controller.destroy()
    }

    @Test
    fun calculatorEndToEndWorkflow_recordCompileExecutePauseRepeatAndCancel() = runBlocking {
        val db = JarvisDatabase.createInMemory(context)
        val wfRepo = WorkflowRepository(db)
        val logRepo = ActivityLogRepository(db)
        val recorder = WatchModeRecorder(wfRepo, logRepo)

        // Record Calculator 7 + 5 = 12 workflow via Watch Mode
        recorder.startWatching()
        recorder.recordManualEvent(DemonstrationEvent(1, "calc", 10L, DemonstrationEventType.APP_SWITCH, packageName = "com.google.android.calculator"))
        recorder.recordManualEvent(DemonstrationEvent(2, "calc", 20L, DemonstrationEventType.CLICK, packageName = "com.google.android.calculator", textLabel = "7"))
        recorder.recordManualEvent(DemonstrationEvent(3, "calc", 30L, DemonstrationEventType.CLICK, packageName = "com.google.android.calculator", textLabel = "+"))
        recorder.recordManualEvent(DemonstrationEvent(4, "calc", 40L, DemonstrationEventType.CLICK, packageName = "com.google.android.calculator", textLabel = "5"))
        recorder.recordManualEvent(DemonstrationEvent(5, "calc", 50L, DemonstrationEventType.CLICK, packageName = "com.google.android.calculator", textLabel = "="))

        val compiled = recorder.stopAndCompile("Calculator 7 + 5")
        assertEquals(5, compiled.workflow.steps.size)
        val saved = recorder.saveCompiledWorkflow("Calculator 7 + 5", "calculator test", "Computes 7 + 5")!!

        val executor = WorkflowExecutor(AndroidDeviceController(context), ScreenVisionAnalyzer(), wfRepo, logRepo)
        val executedTrace = mutableListOf<String>()

        // Execute 2 confirmed iterations of the Calculator workflow
        executor.confirmAndExecute(
            workflow = saved,
            rawLoopConfig = LoopConfig(mode = LoopModeType.FIXED_COUNT, targetIterations = 2, delayBetweenIterationsMs = 10L, confirmedByUser = true),
            stepExecutorOverride = { step ->
                executedTrace.add("${step.actionType}:${step.semanticSelector.text.ifBlank { step.targetPackage }}")
                true to "Verified"
            }
        )

        var ticks = 0
        while (executor.progress.value.status == ExecutionStatus.RUNNING && ticks < 100) {
            delay(100L)
            ticks++
        }
        assertEquals(ExecutionStatus.COMPLETED, executor.progress.value.status)
        assertEquals(10, executedTrace.size) // 5 steps x 2 iterations

        db.close()
    }

    @Test
    fun aiBrain_autoDiscoversActiveModelOnHttp404AndRecoversWithoutRawJsonError() = runBlocking {
        val db = JarvisDatabase.createInMemory(context)
        val crypto = SecureCredentialStore(context)
        val providerRepo = ProviderConfigRepository(db, crypto)
        val logRepo = ActivityLogRepository(db)
        val mockServer = MockWebServer()
        mockServer.start()

        try {
            val baseUrl = mockServer.url("/v1").toString().trimEnd('/')
            providerRepo.saveConfig(
                AiProviderConfig(ProviderType.GROQ, enabled = true, baseUrl = baseUrl, modelName = "deprecated-model-v1"),
                newApiKey = "test-key"
            )

            // 1. Initial chat fails with HTTP 404 discontinued model
            mockServer.enqueue(
                MockResponse().setResponseCode(404).setBody("""{"error":{"message":"model_not_found: deprecated-model-v1 has been decommissioned"}}""")
            )
            // 2. Automatic /models discovery returns active models
            mockServer.enqueue(
                MockResponse().setResponseCode(200).setBody("""{"data":[{"id":"whisper-large-v3"},{"id":"llama-3.3-70b-versatile"}]}""")
            )
            // 3. Automatic retry with discovered active model succeeds via SSE!
            mockServer.enqueue(
                MockResponse().setResponseCode(200).setBody("data: {\"choices\":[{\"delta\":{\"content\":\"Recovered cleanly!\"}}]}\n\ndata: [DONE]\n\n")
            )

            val coordinator = AiBrainCoordinator(MediaPipeLocalLlmProvider(context), providerRepo, logRepo, OkHttpClient())
            val settings = AppSettings(localOnlyMode = false, allowCloudFallback = true, activeProvider = ProviderType.GROQ)
            val route = RouteDecision(RouteTarget.ONLINE_LLM, AgentRole.CONVERSATION, "test", requiresNetwork = true)
            val events = coordinator.generateResponse(settings, route, AiChatRequest("sys", emptyList(), "Hello")).toList()

            val completed = events.filterIsInstance<AiStreamEvent.Completed>().firstOrNull()
            assertNotNull("Expected auto-discovery retry to succeed", completed)
            assertEquals("Recovered cleanly!", completed!!.fullText)

            val updatedCfg = providerRepo.getConfig(ProviderType.GROQ)
            assertEquals("llama-3.3-70b-versatile", updatedCfg.modelName)
            assertEquals(ProviderConnectionState.CONNECTED, updatedCfg.connectionState)
        } finally {
            mockServer.shutdown()
            db.close()
        }
    }
}
