package com.jarvis.assistant.ui.navigation

object JarvisRoutes {
    const val SPLASH = "splash"
    const val SETUP_WIZARD = "setup_wizard"
    const val MAIN_HUD = "main_hud"
    const val VOICE_CHAT = "voice_chat"
    const val TEXT_CHAT = "text_chat"
    const val DEVICE_CONTROL = "device_control"
    const val SCREEN_UNDERSTANDING = "screen_understanding"
    const val WATCH_MODE = "watch_mode"
    const val WORKFLOW_LIBRARY = "workflow_library"
    const val WORKFLOW_EDITOR = "workflow_editor/{workflowId}"
    const val EXECUTION_MONITOR = "execution_monitor"
    const val MEMORY_DASHBOARD = "memory_dashboard"
    const val MODEL_MANAGER = "model_manager"
    const val API_PROVIDERS = "api_providers"
    const val PRODUCTIVITY = "productivity"
    const val REMOTE_PAIRING = "remote_pairing"
    const val PRIVACY_PERMISSIONS = "privacy_permissions"
    const val PERFORMANCE_SETTINGS = "performance_settings"
    const val ACTIVITY_LOGS = "activity_logs"
    const val GENERAL_SETTINGS = "general_settings"
    const val ACCESSIBILITY_DIAGNOSTICS = "accessibility_diagnostics"

    fun workflowEditor(workflowId: String) = "workflow_editor/$workflowId"
}
