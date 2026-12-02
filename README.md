# JARVIS — Autonomous Personal AI Assistant for Android

A real, installable, offline-first Android AI assistant built in **Kotlin**, **Jetpack Compose**, and **Material 3** with a futuristic Iron Man-inspired HUD, modular Clean Architecture + MVVM (`:core-domain`, `:core-data`, `:app`), zero mandatory paid APIs, zero ads, and zero embedded secrets.

## Architecture Overview
- **`:core-domain`** — Pure Kotlin domain models, `IntelligentTaskRouter`, `LanguageDetector` (EN/HI/MR/Hinglish), `SensitiveContentDetector`, `PromptInjectionGuard`, strict `ToolSchemaRegistry`, `WorkflowCompiler` (Learn-by-Watching Stages B/C/F), `LoopGuard`, and offline `SemanticMemoryRanker`.
- **`:core-data`** — Room SQLite database (`version = 2` with tested `MIGRATION_1_2`), DataStore preferences, Android Keystore-backed `SecureCredentialStore` + AES-256-GCM field encryption, and clean repositories.
- **`:app`** — Futuristic HUD across all 20 screens, multi-provider AI brain (MediaPipe Tasks GenAI local LLM + Gemini / Groq / OpenRouter / OpenAI-compatible / Claude / Custom / Remote Ollama), Vosk offline STT + Android SpeechRecognizer + Android TTS with barge-in, official Android Device Control APIs, AccessibilityService, MediaProjection one-shot ML Kit OCR (Latin + Devanagari), Learn-by-Watching Recorder & Verified Executor, WorkManager scheduler, Internet Research with verified citations, Proactive Daily Briefing, and Authenticated Local Wi-Fi Remote Dashboard.

## Documentation
- [Setup & Build Guide](docs/SETUP_GUIDE.md)
- [User Manual](docs/USER_MANUAL.md)
- [Permission & Privacy Guide](docs/PERMISSION_GUIDE.md)
- [Workflow Recording Guide](docs/WORKFLOW_RECORDING_GUIDE.md)
- [Troubleshooting & Physical Device Testing Guide](docs/TROUBLESHOOTING_GUIDE.md)
- [Testing Report](docs/TESTING_REPORT.md)
- [Known Limitations](docs/KNOWN_LIMITATIONS.md)
- [Open-Source Licenses](docs/LICENSES.md)
- [Development Progress](DEVELOPMENT_PROGRESS.md)
