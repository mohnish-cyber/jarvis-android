# JARVIS Android — Known Limitations & Honest Feature Matrix

## Implemented & Verified in Automated Tests
- Multi-module Kotlin + Jetpack Compose + Material 3 app (`:core-domain`, `:core-data`, `:app`), all 20 screens compiled into `JARVIS-Android-v1.0.apk`.
- Room SQLite persistence with `MIGRATION_1_2` verified in Robolectric tests, plus simulated app-restart persistence.
- Android Keystore-backed credential store (`EncryptedSharedPreferences` + AES-256-GCM helper) with zero embedded API keys.
- Security layer: `SensitiveContentDetector`, `PromptInjectionGuard`, and strict `ToolSchemaRegistry` argument validation verified in unit tests.
- Multi-provider AI streaming (OpenAI-compatible/Groq/OpenRouter/Custom, Gemini, Claude, Remote Ollama) + rate-limit fallback + network error handling verified against real HTTP `MockWebServer`.
- Learn-by-Watching Stage A–F pipeline (`WatchModeRecorder`, `WorkflowCompiler`, versioned JSON storage, `WorkflowExecutor`, `LoopGuard`, checkpoints, live corrections, and revision rollback).
- Authenticated Local Wi-Fi Remote Dashboard (6-digit one-time pairing, SHA-256 expiring tokens, revocation, per-IP rate limiting).
- Lawful Internet Research engine with verified source citations and prompt-injection fencing.

## Hardware-Dependent / Partially Tested (Requires Physical Android Device)
- **Live Microphone / Wake Word / Bluetooth SCO**: Wired to `AudioRecord` + `vosk-android` and Android `SpeechRecognizer`, but live acoustic accuracy and hardware wake-word latency could not be measured in this headless Linux VM and require physical-device validation.
- **On-Device LLM Inference Speed**: Wired to `com.google.mediapipe:tasks-genai:0.10.24` (`LlmInference`). Practical inference speed depends on device RAM (4–8+ GB recommended), 64-bit arm64 ABI, and user downloading a compatible `.task`/`.bin` model file.
- **GGUF / llama.cpp Native Runtime**: Model catalog supports downloading/storing GGUF models and connecting to a Remote Ollama server, while on-device direct inference currently uses MediaPipe Tasks GenAI (`.task`/`.bin`); native JNI `llama.cpp` bundling was omitted to avoid bloating the APK with large multi-ABI C++ binaries and NDK build fragility.
- **AccessibilityService, MediaProjection OCR & Floating Overlay**: Fully implemented using official Android APIs; cross-app gesture/UI verification requires testing on a physical device or Android emulator with Play/system UI.
- **Remote HTTPS/TLS**: The local Wi-Fi dashboard uses authenticated HTTP on LAN by default (`192.168.x.x`) and is disabled by default; for off-LAN access, users should tunnel over a private encrypted VPN (e.g., WireGuard or Tailscale) rather than port-forwarding to the public internet.
- **Not Production-Certified**: Physical-device QA, instrumentation UI test execution on real Android hardware, and independent security penetration testing have not yet been performed.
