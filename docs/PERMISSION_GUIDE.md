# JARVIS Android — Permission & Privacy Guide

JARVIS never requires root access, never auto-approves permissions, and never bypasses Android sandboxing or lock screens. Every permission is optional and transparently managed inside **Privacy & Permissions Center**.

| Permission | Purpose | Required for Core App? |
|---|---|---|
| `RECORD_AUDIO` | Push-to-talk, Vosk offline STT, wake-word detection, voice waveform | Optional (text works without it) |
| `POST_NOTIFICATIONS` | Visible foreground service indicators (voice, overlay, remote) and reminders | Recommended on Android 13+ |
| `SYSTEM_ALERT_WINDOW` | Compact Floating Assistant Bubble & visible Watch Mode `REC` indicator | Optional |
| `BIND_ACCESSIBILITY_SERVICE` | Reading non-sensitive UI labels, semantic taps/scrolls, visible Watch Mode recording | Optional (required for UI automation) |
| `MediaProjection` (one-shot prompt) | On-demand single screenshot for offline ML Kit OCR | Optional (per-use system dialog) |
| `BIND_NOTIFICATION_LISTENER_SERVICE` | Reading active non-sensitive notifications on request (OTPs automatically redacted) | Optional |
| `READ_CALENDAR` | Including upcoming 24h events in Daily Briefing | Optional |
| `BLUETOOTH_CONNECT` | Routing Bluetooth headset microphone where supported | Optional |
| `USE_BIOMETRIC` | Optional Biometric App Lock | Optional |

## Automatic Privacy Protections
- **Sensitive App & Field Exclusion**: Password fields (`isPassword`), OTP patterns, CVV/card numbers, API keys, and banking/wallet/password-manager packages are automatically excluded from Watch Mode, Screen Vision, Notification Reading, and Persistent Memory.
- **Prompt-Injection Defense**: All screen text, OCR output, and webpage content is wrapped inside `<UNTRUSTED_DATA>` fences and checked for override/exfiltration directives.
- **Remote Access**: Disabled by default. Requires local Wi-Fi/VPN, a 6-digit one-time pairing code, expiring 24-hour SHA-256 hashed bearer tokens, per-IP rate limiting, and displays a persistent Android notification whenever active.
