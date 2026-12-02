# Changelog

## [1.0.1] — 2026-12-02 (Critical Accessibility Service Hotfix & UI Polish)

### Critical Bug Fixes
- **AccessibilityService & NotificationListenerService Binding Fixed (Android 12–16)**: Changed `android:exported="false"` to `android:exported="true"` (protected by `android.permission.BIND_ACCESSIBILITY_SERVICE` and `android.permission.BIND_NOTIFICATION_LISTENER_SERVICE`) in `AndroidManifest.xml`, fixing Android's *"JARVIS Assistant Automation — Not working. Tap for info."* binding failure.
- **Accessibility Service Stability & ANR Prevention**:
  - Removed `flagIncludeNotImportantViews` and raised `notificationTimeout` to `250ms` in `jarvis_accessibility_config.xml`.
  - Moved `AccessibilityNodeInfo` tree snapshot traversal off the main thread onto a throttled background coroutine scope (`350ms` throttle).
  - Isolated per-event and IPC exceptions defensively so malformed/stale nodes never crash the service.
  - Added proper `onUnbind()` disconnection tracking and automatic state restoration on reconnect.
  - Made `JarvisApplication.container` and heavy engines lazily initialized for instant background service startup.
- **Accurate 3-State Accessibility Status**: Distinguished `NOT_ENABLED`, `ENABLED_BUT_DISCONNECTED`, `CONNECTED_HEALTHY`, and `CONNECTED_WITH_ERRORS` using `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES`, `AccessibilityManager`, and live service binding.

### New Features
- **Accessibility Diagnostic Center (Screen 21)**: Displays permission status, enabled status, live binding status, last successful connection, last received event (protected packages redacted), last sanitized exception, Android version, device manufacturer/model, OEM battery guidance, Open Accessibility Settings, Open App Info (Restricted Settings), Refresh, and Export Sanitized Diagnostic Logs.
- **Automatic AI Model Discovery & HTTP 404 Self-Healing**: Added `discoverModels()` across Groq, OpenRouter, Gemini, Claude, OpenAI-compatible, Custom, and Remote Ollama providers. Discontinued model HTTP 404 responses automatically discover active models, persist an active replacement, and retry.
- **Calculator 7 + 5 Verification Workflow**: One-tap template in Workflow Library for quick end-to-end Accessibility verification.

### UI & Functional Improvements
- Fixed distorted Online/Offline status badge in `HudScreenScaffold` TopAppBar on narrow phone displays.
- Fixed truncated AI responses (increased online `maxTokens` from `768` to `2048`; expanded Main HUD preview with direct tap-to-open-full-Chat link).
- Fixed oversized OCR buttons, empty vertical container, and excessive dead space in Screen Vision & Main HUD.
- Added `FriendlyErrorFormatter` so raw HTTP/JSON errors are never shown or spoken aloud via TTS.
- Distinguished `CONNECTED ✓`, `CONFIGURED (UNTESTED)`, `CONNECTION ERROR`, and `NOT CONFIGURED` states in API Provider Settings.
- Added `MemoryExtractor` to cleanly strip EN/HI/MR/Hinglish trigger wrappers and generate concise memory titles.
- Upgraded `LanguageDetector` and `IntelligentTaskRouter` for accurate Devanagari and Romanized Marathi routing.

### Upgrade Compatibility
- `versionCode` incremented `1 -> 2`, `versionName` set to `1.0.1`.
- Identical `applicationId` (`com.jarvis.assistant`), signing certificate, and Room DB schema (`version = 2`) for seamless in-place upgrade over v1.0.0.

---

## [1.0.0] — 2026-12-02
- Initial full release of JARVIS Android (multi-module Clean Architecture + MVVM, 20 Compose HUD screens, multi-provider AI brain, Vosk offline STT & TTS, Room persistent memory & knowledge graph, Android device control, ML Kit offline OCR, Learn-by-Watching Stages A–F, WorkManager scheduling, Internet Research, Proactive Daily Briefing, and Authenticated Local Wi-Fi Remote Dashboard).
