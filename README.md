# GK AI Agent — 24×7 Autonomous Android AI Mobile Agent & FIFO Scheduler

Open-source native Android application built with **Kotlin, Jetpack Compose, Material 3, Room DB, WorkManager, AlarmManager, OkHttp WebSockets, and EncryptedSharedPreferences**.

## Key Features
- **5-Year-Old-Simple Hindi UI**: 4-tab Material 3 interface (होम, शेड्यूल, सेटअप, सेटिंग्स) with giant touch targets and 1-tap Traffic-Light Permission Setup Wizard.
- **Mode 1 (AI Screen Control)**: Official Gemini Live API (`BidiGenerateContent`) WebSocket client with 5-step **Zero-Amnesia Auto-Resume** (9m30s proactive reset + Room DB & `memory.txt` sync), configurable single-project model failover, Full-Duplex 16kHz AEC + 24kHz AudioTrack + Barge-In, and Sandbox-to-Browser closed-loop automation.
- **Mode 2 (100% Offline Gemini Auto-Permission)**: Zero API calls, zero token cost. Strict package lock (`com.google.android.apps.bard`, `com.google.android.googlequicksearchbox`), language-independent 2-button structural lock, circular ↓ scroll-to-bottom helper, and 5-second cooldown.
- **Hard Guardrail Security Layer**: Non-bypassable blocklist for UPI, Banking, Payment, SMS/OTP, Password Managers, and post-setup Settings; automatic safe pause with custom-name Hindi TTS alert on Captcha, OTP, Password fields, or destructive/database-delete actions; always-visible 3-color Floating Kill-Switch (Green/Yellow/Red).
- **12+ Hour Unattended Operation**: Android 15/16/17 compliant `specialUse` Foreground Service, `WakeBridgeActivity` (`requestDismissKeyguard`), 0% brightness AMOLED-safe Black Overlay, Non-Preemptive FIFO Task Queue, and `GLOBAL_ACTION_LOCK_SCREEN` Auto-Sleep.
- **Two-Way Supabase Realtime + Screen-Tag Bridge**: Optional remote command and screen-tag sync configured securely inside the app's Settings screen.

## Privacy & Security
No private API keys, keystores, or personal credentials are stored in this repository. Enter your own Google AI Studio Gemini API Key and optional Supabase settings inside the app's **सेटिंग्स** tab (encrypted locally via `EncryptedSharedPreferences`).
