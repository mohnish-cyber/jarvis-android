# JARVIS Android — Known Limitations (v1.0.1)

## Resolved Since v1.0.0
- Fixed Android 12–16 AccessibilityService and NotificationListenerService bind failure (`android:exported="true"` with system `BIND_*` permissions).
- Moved Accessibility snapshot traversal off the main thread with throttling and exception isolation.
- Made `JarvisApplication` startup lazy so background service binds are instant.
- Added Accessibility Diagnostic Center with 3-state health reporting and sanitized log export.
- Added automatic AI model discovery (with HTTP 404 self-healing retry), friendly error formatting, distinct Configured vs Connected provider badges, cleaner memory extraction, upgraded Marathi detection, and UI layout fixes (status badge, Screen Vision OCR buttons, HUD preview truncation & dead space).

## Current Limitations & Physical-Device Dependencies
- **v1.0.1 Physical-Device Validation Pending**: While all 27 automated unit/Robolectric/MockWebServer tests pass and the compiled APK's binary manifest + upgrade signature are verified, v1.0.1 has not yet been executed on physical Android hardware.
- **Android 13–16 Sideloaded APK Restricted Settings**: Android blocks Accessibility permission on sideloaded APKs until the user explicitly enables *App Info -> 3-dot menu -> Allow restricted settings*. This is an intentional Android OS security control that JARVIS respects and documents in the Accessibility Diagnostic Center.
- **OEM Aggressive Background Killers**: Some OEM ROMs (MIUI/HyperOS, ColorOS, FuntouchOS, One UI) may unbind AccessibilityServices under aggressive battery optimization unless JARVIS is set to *Unrestricted* battery usage.
- **Calculator Package Variations Across OEMs**: The built-in Calculator verification workflow auto-detects installed Calculator packages (fallback `com.google.android.calculator`) and uses semantic selectors (`"7"`, `"+"`, `"5"`, `"="`); some OEM calculators use localized symbols (`+` vs `add`), which can be adjusted in the Visual Workflow Editor or recorded directly in Watch Mode.
- **On-Device Local LLM Runtime**: MediaPipe Tasks GenAI (`.task`/`.bin`) is integrated for on-device inference (requires 64-bit arm64 and sufficient RAM); native JNI `llama.cpp` GGUF execution inside the APK remains deferred (GGUF models can be used via Remote Ollama).
- **Signing Key**: `JARVIS-Android-v1.0.1.apk` is signed with the same debug signing keystore as v1.0.0 so it upgrades cleanly in place; production Play Store distribution requires a dedicated release keystore (`JARVIS_KEYSTORE_*`).
