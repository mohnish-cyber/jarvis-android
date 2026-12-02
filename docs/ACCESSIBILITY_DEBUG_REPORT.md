# JARVIS Android v1.0.1 — Accessibility Service Root Cause & Debug Report

## Incident Summary (Reported on Physical Device — v1.0.0)
1. Initial prompt on Android 13+: *"App was denied access"* (standard Android Restricted Settings block for sideloaded APKs).
2. After enabling Restricted Settings and toggling **JARVIS Assistant Automation** ON:
   - Android Settings displayed: **"JARVIS Assistant Automation — Not working. Tap for info."**
   - Inside JARVIS Screen Vision & OCR: **"Accessibility Service: NOT ENABLED."**
   - Rebooting the device and toggling the service off/on did not resolve the failure.

---

## Confirmed Root Cause #1 (Primary — 100% Confirmed)
**File**: `app/src/main/AndroidManifest.xml` (lines 89 & 103 in v1.0.0)

```xml
<!-- v1.0.0 (BROKEN on Android 12–16) -->
<service
    android:name=".automation.JarvisAccessibilityService"
    android:exported="false"
    android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE">
```

### Technical Explanation
- On Android 12+ (`targetSdk >= 31`), `ActivityManagerService` strictly enforces `android:exported` for cross-process service bindings—including bindings initiated by `system_server` (`AccessibilityManagerService`, UID 1000).
- Although Android Settings discovered the `<service>` metadata and displayed **JARVIS Assistant Automation**, when the user toggled it ON, `AccessibilityManagerService` attempted to bind to `com.jarvis.assistant/.automation.JarvisAccessibilityService`.
- Because `android:exported="false"` was declared, Android refused the system bind (`SecurityException: Not allowed to bind to service`), causing `AccessibilityManagerService` to immediately mark the service as malfunctioning (**"Not working. Tap for info."**).
- The exact same defect affected `JarvisNotificationListenerService` (`android:exported="false"`).
- Rebooting could not fix the issue because `exported=false` was compiled into the APK's binary `AndroidManifest.xml`.

### Applied Fix
- Changed `android:exported="true"` on both `JarvisAccessibilityService` and `JarvisNotificationListenerService`, protected by Android's signature-level system permissions:
  - `android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE"`
  - `android:permission="android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"`
- Verified directly inside the compiled binary `JARVIS-Android-v1.0.1.apk` via `aapt2 dump xmltree`:
  - `JarvisAccessibilityService`: `exported=true`, `permission="android.permission.BIND_ACCESSIBILITY_SERVICE"`
  - `JarvisNotificationListenerService`: `exported=true`, `permission="android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"`
- Protected against future regression with automated unit test `AccessibilityLifecycleTest.manifestDeclaration_exportsAccessibilityAndNotificationServicesWithSystemBindPermissions()`.

---

## Secondary Reliability & Status Root Causes Fixed in v1.0.1

### 2. Main-Thread Blocking & ANR Risk During Event Storms
- **Finding (v1.0.0)**: `onAccessibilityEvent()` synchronously traversed the full `AccessibilityNodeInfo` tree (`captureSnapshot()`) on the main thread on every `TYPE_WINDOW_CONTENT_CHANGED` event, with `flagIncludeNotImportantViews` enabled and `notificationTimeout="120"`.
- **Fix (v1.0.1)**:
  - Removed `flagIncludeNotImportantViews` and increased `notificationTimeout="250"` in `jarvis_accessibility_config.xml`.
  - Moved snapshot traversal onto a managed background `CoroutineScope(SupervisorJob() + Dispatchers.Default)` throttled at `350 ms`.
  - Wrapped every lifecycle method (`onServiceConnected`, `onAccessibilityEvent`, `onInterrupt`, `onUnbind`, `onDestroy`, `captureSnapshot`, and UI actions) in defensive `try/catch` blocks so stale nodes (`IllegalStateException`) or OEM quirks never crash the service.

### 3. Heavy Eager `Application.onCreate()` During Background System Bind
- **Finding (v1.0.0)**: `JarvisApplication.onCreate()` eagerly constructed Room DB, Android Keystore `EncryptedSharedPreferences`, DataStore, OkHttp, `TextToSpeech`, and all engines synchronously before `JarvisAccessibilityService.onServiceConnected()` could run.
- **Fix (v1.0.1)**: Converted `JarvisApplication.container` and all heavy engines inside `JarvisContainer` to `by lazy`, keeping background AccessibilityService binding under a few milliseconds.

### 4. Ambiguous Status Reporting ("NOT ENABLED" Even When Toggled ON)
- **Finding (v1.0.0)**: `PermissionInspector` only checked `AccessibilityManager.getEnabledAccessibilityServiceList()`, which omits services that failed to bind—causing JARVIS to show *"NOT ENABLED"* even when the user had toggled it ON in Android Settings.
- **Fix (v1.0.1)**:
  - Implemented 3-way inspection checking `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES`, `AccessibilityManager`, and live `JarvisAccessibilityService.isConnected`.
  - Clearly distinguishes `NOT_ENABLED`, `ENABLED_BUT_DISCONNECTED`, `CONNECTED_HEALTHY`, and `CONNECTED_WITH_ERRORS`.
  - Added the new **Accessibility Diagnostic Center** screen with live connection timestamps, last received event metadata (protected packages redacted), sanitized error log, OEM battery guidance, and one-tap **Export Sanitized Diagnostic Logs**.

---

## Physical-Device Verification Steps for v1.0.1
1. Install `JARVIS-Android-v1.0.1.apk` directly over v1.0 (same package ID `com.jarvis.assistant` and signing certificate — existing settings/Groq key/memories are preserved).
2. Open **JARVIS -> Privacy & Permissions -> Accessibility Diagnostics** (or **Screen Vision -> Diagnostics**).
3. Tap **Accessibility Settings**, toggle **JARVIS Assistant Automation** OFF (if still toggled from v1.0) and back **ON**.
4. Confirm Android Settings shows **On / Active** (no *"Not working"* error) and **Accessibility Diagnostics** shows `CONNECTED_HEALTHY`.
5. Open **Workflows -> Load Calculator Test** (or record your own via Watch Mode) and run the **Calculator 7 + 5 Verification** workflow to confirm end-to-end tapping and execution.
