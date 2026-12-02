# JARVIS Android — Troubleshooting & Physical Device Testing Guide

## Common Issues & Fixes
1. **No AI response on open-ended questions**
   - JARVIS does not ship hardcoded fake AI responses or embedded paid API keys.
   - Install a free offline MediaPipe `.task` model in **AI Model Manager**, OR disable **Local-Only Mode** and configure an API key (e.g., Gemini, Groq, OpenRouter free tier, or Remote Ollama) in **AI APIs**.
2. **Offline Voice says "Vosk model not downloaded yet"**
   - Open **AI Model Manager** and download **Vosk Small English STT (40 MB)** or **Vosk Small Hindi/Marathi STT (42 MB)**. Until downloaded, JARVIS clearly indicates when falling back to Android's system `SpeechRecognizer`.
3. **Device feels slow or RAM is tight (3–4 GB devices)**
   - Open **Performance Settings** and select **Lite Mode** (disables rotating Arc Core animations, keeps deterministic tools + lightweight voice + optional cloud AI, and avoids loading multi-GB local LLMs).
4. **Accessibility automation doesn't tap elements**
   - Verify **JARVIS Assistant Automation** is enabled in Android Accessibility Settings. Note that Android blocks automation inside banking/FLAG_SECURE/lockscreen windows by design.
5. **Remote Dashboard unreachable from iPad / another phone**
   - Ensure both devices are on the same local Wi-Fi network (or connected via your private VPN such as Tailscale/WireGuard), verify Remote Access is toggled ON in **Remote Pairing**, and pair using a fresh 6-digit code.

## Physical Device Testing Checklist
Because microphone audio, wake-word listening, MediaProjection screenshots, Accessibility UI traversal, Bluetooth SCO headsets, and foreground services require real Android hardware, verify these on a physical Android 10–15 device:
- [ ] Microphone & real-time waveform response in **Voice Conversation**
- [ ] Offline Vosk STT download + wake-word `"Jarvis"` trigger + TTS barge-in interruption
- [ ] Accessibility Service enablement + `"What is on my screen?"` live tree readout
- [ ] One-shot MediaProjection prompt + ML Kit offline OCR (Latin & Devanagari)
- [ ] Watch Mode cross-app demonstration recording + banking-app redaction verification
- [ ] Floating Bubble overlay drag/expand + Emergency Stop button
- [ ] Local Wi-Fi Remote Dashboard pairing from a second phone/iPad browser
