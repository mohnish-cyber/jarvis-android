# JARVIS Android — Learn-by-Watching Workflow Recording Guide

## Stage A: Watch Mode (Visible Recording)
1. Enable **JARVIS Assistant Automation** in Android Accessibility Settings (via Privacy Center).
2. Open **Watch Mode** (or say `"Jarvis, watch me"`).
3. Tap **Start Watching**. A visible recording banner (and red `REC` floating indicator if overlay is granted) confirms recording is active.
4. Perform your task naturally across non-sensitive apps. Optionally attach narration notes explaining your steps.
5. Passwords, OTPs, secure fields, and banking/wallet windows are automatically skipped and counted as redacted.
6. Use **Pause** / **Resume** anytime.

## Stage B & C: Compile, Name & Edit
1. Tap **Stop & Compile** (or say `"Jarvis, stop watching"`).
2. JARVIS automatically cleans duplicate noisy events, detects dynamic text variables, flags any steps with weak UI selectors for clarification, and classifies risk levels.
3. Name your workflow (e.g., *Daily News Check*, *Open Study Materials*), assign a voice trigger phrase, and tap **Save Versioned Workflow**.
4. Open **Workflow Library -> Edit** to visually adjust steps, semantic/OCR selectors, timeouts, retries, or rollback to an earlier revision.

## Stage D, E & F: Confirmed Execution, Loops & Live Corrections
1. Tap **Run** or **Loop** (fixed iteration count up to safety cap 25, or condition-based `"folder is empty"` stop text), or **Daily** for WorkManager scheduling.
2. Review the **Pre-Flight Confirmation** card (step count, sensitive steps, permissions, estimated duration) and tap **Confirm & Run**.
3. Monitor progress in **Live Execution Monitor**. If an element changes and JARVIS pauses for clarification, enter a live correction (**Skip Step**, **Click Other**, **Use App**) — JARVIS saves the correction as a new versioned workflow revision with full rollback history!
