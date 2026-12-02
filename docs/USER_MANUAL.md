# JARVIS Android — User Manual

## Interface Modes
Switch anytime from the Main HUD top bar:
1. **Full HUD** — Iron Man-inspired dark navy/cyan dashboard with animated Arc Reactor core, real-time audio waveform, live battery/RAM/storage telemetry, and 16 module shortcuts.
2. **Floating Bubble** — Draggable glowing cyan orb over other apps (`SYSTEM_ALERT_WINDOW`) that expands into quick Push-to-Talk, Full HUD, and **Emergency Stop** controls, and turns red (`REC`) when Watch Mode is recording.
3. **Minimal Voice** — Foreground wake-word voice assistant with a persistent Android notification and one-tap Stop button.

## Everyday Voice & Text Commands (100% Offline Core)
- **Device Control**: `"Turn flashlight on"`, `"Set volume to 60"`, `"Open Calculator"`, `"Check battery status"`, `"Set a timer for 5 minutes"`, `"Set an alarm for 7:30 AM"`, `"Navigate to Pune Station"`, `"Open Wi-Fi settings"`, `"Scroll down"`, `"Go back"`, `"Pause music"`.
- **Memory**: `"Jarvis, remember my Physics exam is on Monday"`, `"What do you remember about me?"`, `"Forget Physics exam"` (asks confirmation).
- **Screen Vision**: `"What is on my screen?"`, `"Summarize this page"`, `"Find the download button"`.
- **Learn-by-Watching**: `"Jarvis, watch me"`, `"Jarvis, stop watching"`, `"Run my morning routine"`, `"Repeat this 5 times"`, `"Do what I just showed you"`.
- **Productivity**: `"Give me my morning briefing"`, `"Remind me to study at 7 PM"`.
- **Internet Research (Online)**: `"Search the web for Kotlin coroutines"`, `"Research James Webb Space Telescope"` (returns verified source links).

## Multilingual Support
Automatically detects English, Hindi (हिन्दी), Marathi (मराठी), and Hinglish, or manually lock your preferred language in **Voice Conversation** or **General Settings**.

## Safety & Emergency Stop
- Every screen includes a red **STOP** button in the top bar that immediately halts active AI streams, TTS speech, microphone capture, Watch Mode recording, and running workflows.
- High-risk actions (drafting messages/emails, deleting files, forgetting memories, running workflows) always display an explicit **Approve / Deny** confirmation gate.
