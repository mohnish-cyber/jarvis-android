# JARVIS Android — Setup & Build Guide

## 1. Installing the Compiled APK on Android (No PC Required)
1. Download `JARVIS-Android-v1.0.apk` onto your Android 10+ (API 29+) phone or tablet.
2. Open the APK file from your file manager.
3. If prompted, allow **Install unknown apps** for your file manager/browser.
4. Launch **JARVIS** and complete the 4-step Initialization Wizard:
   - Confirm the auto-recommended Performance Profile (**Lite**, **Balanced**, or **Advanced**).
   - Set your wake word (`Jarvis` by default) and preferred language (`Auto`, `English`, `Hindi`, `Marathi`, or `Hinglish`).
   - Choose **Local-Only Mode** (on by default) or opt into optional cloud providers.
   - Grant desired runtime permissions.

## 2. Optional Offline Voice & Offline AI Models
1. Open **AI Model Manager** from the Main HUD.
2. Review storage size, estimated RAM requirement, and the live **Hardware Check** badge before downloading.
3. For 100% offline speech & wake-word recognition on 3–4 GB RAM devices, download **Vosk Small English STT (40 MB)** or **Vosk Small Hindi/Marathi STT (42 MB)**.
4. For on-device LLM inference (64-bit arm64 devices with sufficient RAM), download a MediaPipe `.task` model (e.g., Gemma 3 1B INT4) or import a local `.task`/`.bin` file via the upload icon.

## 3. Optional Online AI Providers (Bring Your Own Key)
- No private API keys are ever embedded in the APK.
- Open **AI APIs** (`ApiProviderSettingsScreen`), select Gemini, Groq, OpenRouter, OpenAI-compatible, Claude, Custom Endpoint, or Remote Ollama, enter your own key (encrypted in Android Keystore), set a spending limit (`$0.00` by default), and explicitly disable **Local-Only Mode** if you wish to send non-sensitive prompts online.

## 4. Building from Source (Linux / macOS / Windows / GitHub Actions)
- Requirements: JDK 17 or JDK 21 and Android SDK (API 35).
- Build debug APK:
  ```bash
  ./gradlew :app:assembleDebug
  ```
- Run all automated JVM & Robolectric tests:
  ```bash
  ./gradlew :core-domain:test :core-data:testDebugUnitTest :app:testDebugUnitTest
  ```
- Run Android instrumentation tests on a connected device/emulator:
  ```bash
  ./gradlew :app:connectedDebugAndroidTest
  ```
- Optional signed release APK (when keystore environment variables are set):
  ```bash
  export JARVIS_KEYSTORE_PATH=/path/to/release.jks
  export JARVIS_KEYSTORE_PASSWORD=...
  export JARVIS_KEY_ALIAS=jarvis
  export JARVIS_KEY_PASSWORD=...
  ./gradlew :app:assembleRelease
  ```
