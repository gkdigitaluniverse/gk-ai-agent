# GK AI Agent v5.0 (`com.gkhackter.aiagent`)

Clean-slate v5.0 rebuild of the GK Android AI Agent (Kotlin + Jetpack Compose + Material 3 + Room DB).

## What's New in v5.0 (5-Step Architecture)

1. **Step 1 — 3-Gear Model Router + `/v1beta/models` Auto-Verify + Zero 2.5**:
   - **Gear 1 (Fast Clicker, Thinking OFF)**: `gemma-4-26b-a4b-it` <-> `gemma-4-31b-it` round-robin rotation (`32K TPM`, `28.8K RPD`).
   - **Gear 2 (Deep Coder / Kaggle / Website / Report, Thinking ON)**: `gemini-3.5-flash-lite` -> `gemini-3.1-flash-lite` (`250K TPM`, `1,000 RPD`) -> `gemma-4-31b-it`.
   - **Gear 3 (Live Voice Companion, Unlimited RPD)**: `gemini-4-live` -> `gemini-3.8-live` -> `gemini-3-flash-live` -> `gemini-3.8-live-extended-thinking`.
   - Permanent hard-ban on legacy `2.5` models.
2. **Step 2 — 0-API Local Micro-Agent Script Engine + Auto Self-Healing**:
   - Room DB `automation_scripts` table with 100ms/step local execution (`ON_TEXT_APPEARS`, `SCHEDULE_DAILY`, `MANUAL_RUN`).
   - AI `create_automation_script` tool + 3-second Auto Self-Healing via Gear 1 + Set-of-Mark screenshot that auto-patches Room DB.
3. **Step 3 — Text-First Batched Actions + Set-of-Mark (SoM) Vision Clicker**:
   - Compact ~250-token text UI map + 2–5 batched actions per AI call.
   - On-demand crisp red/yellow `[1]`, `[2]`, `[3]` Set-of-Mark overlays for unlabeled icons, WebViews, or failed text taps.
   - Universal Clipboard + `ACTION_PASTE` + text verification for Chrome, React, WebView, and Kaggle.
4. **Step 4 — 10-Hour State Machine + Smart Loading Guard + Mandatory `VERIFY_COMPLETE` + 1 FPS MediaProjection**:
   - Persistent Room DB `task_checkpoints` (`goal`, `completedSteps`, `collectedData`, `nextStep`).
   - Smart Loading Guard waits 2.5s on spinners/skeletons instead of pressing Back.
   - Mandatory `VERIFY_COMPLETE` AI audit refuses `DONE` until real target screen & saved output are verified.
   - True `MediaProjection` 1 FPS live screen streaming for Live Voice mode.
5. **Step 5 — Pure AMOLED Dark + Glass UI Redesign**:
   - Slide-out Navigation Drawer (zero bottom bar clutter), 3D-depth Animated Orb, dedicated 0-API Micro-Agent Scripts screen, and human-friendly Settings with collapsible Advanced/Developer controls.

## Preserved Core Safety & Features
- Mode 2 100% Offline `अनुमति दें` Watchdog
- `"जय श्री राम"` Hands-Free Wake-Word
- Hard-Block Security Guardrails (UPI, Banking, Notes, API Keys, OTP/Captcha)
- Non-Preemptive FIFO Task Queue & Automated Signed APK CI (`KEYSTORE_BASE64`)
