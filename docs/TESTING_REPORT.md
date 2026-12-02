# JARVIS Android — Automated Testing Report (v1.0.1)

**Date**: 2026-12-02  
**Build Version**: `1.0.1` (`versionCode = 2`, `applicationId = com.jarvis.assistant`)  
**Environment**: Linux Ubuntu 24.04 devbox, OpenJDK 21, Gradle 8.9, AGP 8.7.2, Android SDK 35  
**Command Executed**:
```bash
./gradlew :core-domain:test :core-data:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest --no-daemon
```

## Summary of Executed Automated Tests (27 / 27 Passed)

| Module | Test Suite | Tests | Passed | Failed | Skipped | Duration |
|---|---|---:|---:|---:|---:|---:|
| `:core-domain` | `CoreDomainSuiteTest` (JVM) | 11 | 11 | 0 | 0 | 0.613s |
| `:core-data` | `CoreDataPersistenceTest` (Robolectric API 34) | 5 | 5 | 0 | 0 | 23.805s |
| `:app` | `AccessibilityLifecycleTest` (Robolectric + MockWebServer) | 5 | 5 | 0 | 0 | 15.587s |
| `:app` | `JarvisAppIntegrationTest` (Robolectric + MockWebServer) | 6 | 6 | 0 | 0 | 5.175s |
| **Total** | | **27** | **27** | **0** | **0** | **45.180s** |

## New Verification Added in v1.0.1
- **Compiled Manifest Accessibility Binding Check**: Verified `JarvisAccessibilityService` and `JarvisNotificationListenerService` both declare `exported = true` guarded by `BIND_ACCESSIBILITY_SERVICE` / `BIND_NOTIFICATION_LISTENER_SERVICE` both in Robolectric `PackageManager` and via `aapt2 dump xmltree` on the packaged APK.
- **Accessibility Lifecycle & Failure Recovery**: Verified `onServiceConnected()`, event telemetry tracking, automatic banking-package redaction (`[protected-package]`), `onInterrupt()`, graceful `onUnbind()`, reconnect state restoration (`reconnectCount`), and clean `onDestroy()`.
- **3-State Accessibility Health Inspection & Sanitized Export**: Verified `NOT_ENABLED`, `ENABLED_BUT_DISCONNECTED`, and `CONNECTED_HEALTHY` transitions plus zero-secret diagnostic export.
- **Calculator End-to-End Automation Flow**: Verified Watch Mode recording -> workflow compilation (5 steps) -> Room persistence -> confirmed repeated loop execution (2 iterations x 5 steps = 10 verified steps).
- **HTTP 404 Automatic Model Discovery & Recovery**: Verified `MockWebServer` 404 (`model_decommissioned`) triggers live `/models` discovery, filters non-chat models (e.g., `whisper-large-v3`), updates config, retries chat seamlessly, and marks provider `CONNECTED`.
- **Clean Memory Extraction, Marathi Routing & Friendly Error Formatting**: Verified natural trigger removal across EN/HI/MR/Hinglish, Devanagari + Romanized Marathi detection, and zero raw HTTP/JSON strings in UI or TTS output.

## Upgrade Compatibility & APK Signature Verification
- **Application ID**: `com.jarvis.assistant` (identical to v1.0.0)
- **Version**: `versionCode = 2`, `versionName = 1.0.1` (clean in-place upgrade over v1.0.0 `versionCode = 1`)
- **Database Schema**: Room `version = 2` (unchanged — preserves all user memories, conversations, workflows, and provider configs)
- **APK Signature (`apksigner verify --print-certs`)**:
  - Verified using APK Signature Scheme v2: `true`
  - Signer #1 certificate SHA-256: `ddc7ddd9eb4ae13e2002ea2d51d1f31fca3b92dc612522407ff058fcf6e78880` (identical signing key to v1.0.0!)

## Physical-Device Verification Status (Honest Disclosure)
- **v1.0.0 physical-device feedback received from user**: APK install, initialization, Groq HTTP 200, AI conversation, battery telemetry, media volume, app launch, memory saving, Hindi & Hinglish responses worked; Accessibility Service failed with *"Not working"* due to `exported="false"`.
- **v1.0.1 physical-device testing**: **Pending user installation on physical Android phone.** No physical Android device or GUI emulator was connected to this headless Linux VM, so real-device Accessibility binding, live Calculator UI tapping, Watch Mode cross-app recording, MediaProjection OCR dialog, and live microphone wake-word accuracy must be confirmed by the user after installing `JARVIS-Android-v1.0.1.apk`.
