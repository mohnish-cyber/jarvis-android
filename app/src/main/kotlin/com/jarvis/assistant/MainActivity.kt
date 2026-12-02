package com.jarvis.assistant

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.jarvis.assistant.screen.ScreenCaptureService
import com.jarvis.assistant.system.PermissionInspector
import com.jarvis.assistant.ui.navigation.JarvisRoutes
import com.jarvis.assistant.ui.screens.*
import com.jarvis.assistant.ui.theme.JarvisColors
import com.jarvis.assistant.ui.theme.JarvisHudTheme
import com.jarvis.assistant.ui.viewmodel.JarvisViewModel
import com.jarvis.assistant.workflow.WorkflowScheduleWorker

class MainActivity : AppCompatActivity() {

    private val viewModel: JarvisViewModel by viewModels()
    private var biometricUnlocked by mutableStateOf(true)

    private val runtimePermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshSystemStatus()
    }

    private val documentPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            viewModel.summarizeDocumentUri(uri)
        }
    }

    private val modelImportLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val name = uri.lastPathSegment?.substringAfterLast('/') ?: "imported_model.task"
            viewModel.importLocalModelUri(uri, name)
        }
    }

    private val mediaProjectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val svcIntent = Intent(this, ScreenCaptureService::class.java).apply {
                putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, result.data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(svcIntent)
            } else {
                startService(svcIntent)
            }
            viewModel.showNotice("One-shot screen capture authorized — tap 'Analyze Now' to run offline OCR.")
        } else {
            viewModel.showNotice("Screen capture permission was not granted.")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            JarvisHudTheme {
                val settings by viewModel.settings.collectAsStateWithLifecycle()

                LaunchedEffect(settings.biometricLockEnabled) {
                    if (settings.biometricLockEnabled) {
                        biometricUnlocked = false
                        promptBiometricUnlock()
                    } else {
                        biometricUnlocked = true
                    }
                }

                if (!biometricUnlocked && settings.biometricLockEnabled) {
                    Surface(modifier = Modifier.fillMaxSize(), color = JarvisColors.DeepBlack) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("J.A.R.V.I.S LOCKED", color = JarvisColors.NeonCyan)
                                Spacer(Modifier.height(12.dp))
                                Button(onClick = ::promptBiometricUnlock) { Text("Unlock with Biometrics") }
                            }
                        }
                    }
                } else {
                    JarvisNavHost(
                        viewModel = viewModel,
                        onRequestRuntimePermissions = ::requestCorePermissions,
                        onPickDocument = { documentPickerLauncher.launch(arrayOf("text/*", "application/json", "application/pdf", "*/*")) },
                        onImportModel = { modelImportLauncher.launch(arrayOf("*/*")) },
                        onRequestScreenCapture = ::requestOneShotScreenCapture,
                        onOpenAccessibilitySettings = { PermissionInspector.openAccessibilitySettings(this) }
                    )
                }
            }
        }

        handleDeepLinkIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshSystemStatus()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDeepLinkIntent(intent)
    }

    private fun handleDeepLinkIntent(intent: Intent?) {
        val wfId = intent?.getStringExtra(WorkflowScheduleWorker.EXTRA_WORKFLOW_ID)
        if (!wfId.isNullOrBlank()) {
            viewModel.showNotice("Scheduled routine triggered — review & confirm in Workflow Library.")
        }
    }

    private fun requestCorePermissions() {
        val perms = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            add(Manifest.permission.READ_CALENDAR)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_CONNECT)
            }
        }
        runtimePermissionsLauncher.launch(perms.toTypedArray())
    }

    private fun requestOneShotScreenCapture() {
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjectionLauncher.launch(mpm.createScreenCaptureIntent())
    }

    private fun promptBiometricUnlock() {
        val bm = BiometricManager.from(this)
        val canAuth = bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        if (canAuth != BiometricManager.BIOMETRIC_SUCCESS) {
            biometricUnlocked = true
            return
        }
        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    biometricUnlocked = true
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock JARVIS")
            .setSubtitle("Authenticate to access your personal AI assistant")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
            .build()
        prompt.authenticate(info)
    }
}

@Composable
private fun JarvisNavHost(
    viewModel: JarvisViewModel,
    onRequestRuntimePermissions: () -> Unit,
    onPickDocument: () -> Unit,
    onImportModel: () -> Unit,
    onRequestScreenCapture: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit
) {
    val navController = rememberNavController()

    NavHost(navController = navController, startDestination = JarvisRoutes.SPLASH) {
        composable(JarvisRoutes.SPLASH) {
            SplashScreen(viewModel = viewModel) { onboardingDone ->
                val target = if (onboardingDone) JarvisRoutes.MAIN_HUD else JarvisRoutes.SETUP_WIZARD
                navController.navigate(target) {
                    popUpTo(JarvisRoutes.SPLASH) { inclusive = true }
                }
            }
        }
        composable(JarvisRoutes.SETUP_WIZARD) {
            SetupWizardScreen(
                viewModel = viewModel,
                onRequestRuntimePermissions = onRequestRuntimePermissions,
                onFinish = {
                    navController.navigate(JarvisRoutes.MAIN_HUD) {
                        popUpTo(JarvisRoutes.SETUP_WIZARD) { inclusive = true }
                    }
                }
            )
        }
        composable(JarvisRoutes.MAIN_HUD) {
            MainHudScreen(viewModel = viewModel, onNavigate = { route -> navController.navigate(route) })
        }
        composable(JarvisRoutes.VOICE_CHAT) {
            VoiceConversationScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
        }
        composable(JarvisRoutes.TEXT_CHAT) {
            TextConversationScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
        }
        composable(JarvisRoutes.DEVICE_CONTROL) {
            DeviceControlDashboardScreen(
                viewModel = viewModel,
                onPickDocumentForSummary = onPickDocument,
                onBack = { navController.popBackStack() }
            )
        }
        composable(JarvisRoutes.SCREEN_UNDERSTANDING) {
            ScreenUnderstandingScreen(
                viewModel = viewModel,
                onRequestScreenCapture = onRequestScreenCapture,
                onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                onOpenAccessibilityDiagnostics = { navController.navigate(JarvisRoutes.ACCESSIBILITY_DIAGNOSTICS) },
                onBack = { navController.popBackStack() }
            )
        }
        composable(JarvisRoutes.WATCH_MODE) {
            WatchModeScreen(
                viewModel = viewModel,
                onNavigate = { route -> navController.navigate(route) },
                onBack = { navController.popBackStack() }
            )
        }
        composable(JarvisRoutes.WORKFLOW_LIBRARY) {
            WorkflowLibraryScreen(
                viewModel = viewModel,
                onEditWorkflow = { id -> navController.navigate(JarvisRoutes.workflowEditor(id)) },
                onOpenMonitor = { navController.navigate(JarvisRoutes.EXECUTION_MONITOR) },
                onOpenWatchMode = { navController.navigate(JarvisRoutes.WATCH_MODE) },
                onBack = { navController.popBackStack() }
            )
        }
        composable(
            route = JarvisRoutes.WORKFLOW_EDITOR,
            arguments = listOf(navArgument("workflowId") { type = NavType.StringType })
        ) { backStackEntry ->
            val wfId = backStackEntry.arguments?.getString("workflowId").orEmpty()
            WorkflowEditorScreen(workflowId = wfId, viewModel = viewModel, onBack = { navController.popBackStack() })
        }
        composable(JarvisRoutes.EXECUTION_MONITOR) {
            LiveExecutionMonitorScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
        }
        composable(JarvisRoutes.MEMORY_DASHBOARD) {
            MemoryDashboardScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
        }
        composable(JarvisRoutes.MODEL_MANAGER) {
            AiModelManagerScreen(
                viewModel = viewModel,
                onImportLocalModelFile = onImportModel,
                onBack = { navController.popBackStack() }
            )
        }
        composable(JarvisRoutes.API_PROVIDERS) {
            ApiProviderSettingsScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
        }
        composable(JarvisRoutes.PRODUCTIVITY) {
            ProductivityDashboardScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
        }
        composable(JarvisRoutes.REMOTE_PAIRING) {
            RemotePairingScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
        }
        composable(JarvisRoutes.PRIVACY_PERMISSIONS) {
            PrivacyPermissionsCenterScreen(
                viewModel = viewModel,
                onRequestRuntimePermissions = onRequestRuntimePermissions,
                onOpenAccessibilityDiagnostics = { navController.navigate(JarvisRoutes.ACCESSIBILITY_DIAGNOSTICS) },
                onBack = { navController.popBackStack() }
            )
        }
        composable(JarvisRoutes.ACCESSIBILITY_DIAGNOSTICS) {
            AccessibilityDiagnosticScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() }
            )
        }
        composable(JarvisRoutes.PERFORMANCE_SETTINGS) {
            PerformanceSettingsScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
        }
        composable(JarvisRoutes.ACTIVITY_LOGS) {
            ActivityLogsScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
        }
        composable(JarvisRoutes.GENERAL_SETTINGS) {
            GeneralSettingsScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
        }
    }
}
