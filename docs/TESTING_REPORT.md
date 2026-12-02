# JARVIS Android — Automated Testing Report

**Date**: 2026-12-02  
**Environment**: Linux Ubuntu 24.04 devbox, OpenJDK 21, Gradle 8.9, AGP 8.7.2, Android SDK 35  
**Command Executed**:
```bash
./gradlew :core-domain:test :core-data:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest --no-daemon
```

## Summary of Executed Automated Tests (19 / 19 Passed)

| Module | Test Suite | Tests | Passed | Failed | Skipped | Duration |
|---|---|---:|---:|---:|---:|---:|
| `:core-domain` | `CoreDomainSuiteTest` (JVM) | 8 | 8 | 0 | 0 | 0.446s |
| `:core-data` | `CoreDataPersistenceTest` (Robolectric API 34) | 5 | 5 | 0 | 0 | 24.715s |
| `:app` | `JarvisAppIntegrationTest` (Robolectric + MockWebServer) | 6 | 6 | 0 | 0 | 12.513s |
| **Total** | | **19** | **19** | **0** | **0** | **37.674s** |

## Covered Verification Areas
- **Tool Schema Validation & Sensitive Action Confirmation**: Verified blocking of unknown tools, shell injection tokens, OTP/password memory storage, and mandatory confirmation on `draft_message` (`HIGH`) and `delete_file` (`CRITICAL`).
- **Prompt-Injection Resistance**: Verified detection & `<UNTRUSTED_DATA>` fencing of hostile instruction-override and tool-trigger payloads.
- **Intelligent Model Routing & Cloud Consent**: Verified deterministic local routing (device tools, memory, watch mode, screen vision), sensitive-content local lock, and refusal to auto-switch local -> cloud when `allowCloudFallback = false`.
- **Multilingual Language Detection**: Caught and fixed a Hindi/Marathi shared-word bug (`आज`) during testing; verified EN, HI, MR, and Hinglish classification.
- **Memory Persistence, Deletion, Knowledge Graph & App Restart**: Verified Room SQLite CRUD, knowledge graph auto-indexing, OTP refusal, permanent deletion, and database reopen survival simulating app restarts.
- **Conversation State & Private Mode**: Verified normal messages persist while private-mode messages are excluded from Room.
- **Database Migration (`MIGRATION_1_2`)**: Verified upgrading a v1 SQLite schema to v2 preserves existing rows and creates `execution_checkpoints` + `paired_remote_devices.lastIp`.
- **AI Provider Switching, Streaming, Rate-Limit Fallback & Network Failure Recovery**: Verified real OkHttp SSE streaming + HTTP 429 fallback (Groq -> OpenRouter) and clean network error reporting via `MockWebServer`.
- **Workflow Recording, Serialization, Execution, Loop Termination, Revision Rollback & Cancellation**: Verified `WatchModeRecorder`, `WorkflowCompiler`, JSON round-trip, `WorkflowExecutor` multi-iteration execution, immediate cancellation, and revision rollback.
- **Permission Enforcement**: Verified `JarvisOrchestrator` blocks Accessibility-dependent tools when Accessibility Service is not enabled and queues confirmation plans for sensitive actions.
- **Remote Authentication**: Verified 6-digit one-time pairing, SHA-256 token verification, invalid-code rejection, device revocation, and per-IP rate limiting (>30 req/min).
- **Internet Research**: Verified structured DuckDuckGo endpoint parsing and verified source citation output via `MockWebServer`.

## Build & Artifact Verification
- **Debug APK (`JARVIS-Android-v1.0.apk`)**: Built successfully (`195 MB`), verified with Android SDK `apksigner verify` (APK Signature Scheme v2: `true`, 1 signer).
- **Instrumentation Test APK (`app-debug-androidTest.apk`)**: Compiled cleanly (`2.0 MB`).

## Untested / Physical-Device-Only Items (Honest Disclosure)
No physical Android handset or GUI Android emulator was attached in this headless Linux VM, so the following were **compiled and unit-tested where possible, but NOT executed on physical Android hardware**:
- Live microphone PCM capture, acoustic wake-word triggering, and Bluetooth SCO headset routing.
- Real-time on-device MediaPipe LLM token generation throughput on 3–4 GB RAM handsets.
- Cross-app AccessibilityService tap/scroll gestures, MediaProjection system dialog, ML Kit OCR on live camera/screen bitmaps, and Floating Overlay window dragging.
- `JarvisHudInstrumentationTest` execution on an Android emulator/device (`./gradlew connectedDebugAndroidTest`).
- Signed release APK (no private release signing keystore was supplied; release signing hooks are configured via `JARVIS_KEYSTORE_*` environment variables).
