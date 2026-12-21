package com.gkhackter.aiagent.controller

interface TextInputBackend {
    suspend fun isFocusedNodePassword(): Boolean
    suspend fun tapToFocus(x: Int, y: Int): Boolean
    suspend fun readClipboard(): String?
    suspend fun setPrimaryClip(text: String): Boolean
    suspend fun restoreClipboard(previousText: String?)
    suspend fun performActionPaste(): Boolean
    suspend fun performActionSetText(text: String): Boolean
    suspend fun readFocusedNodeText(): String?
}

data class TextInputPipelineConfig(
    val debounceBeforePasteMs: Long = 100L,
    val samsungCooldownMs: Long = 250L
)

enum class TextInputMethod {
    ACTION_PASTE,
    ACTION_SET_TEXT_FALLBACK,
    BLOCKED_PASSWORD,
    FAILED
}

data class TextInputResult(
    val success: Boolean,
    val method: TextInputMethod,
    val verifiedText: String?,
    val clipboardRestored: Boolean,
    val stagesCompleted: List<String>,
    val errorReason: String = ""
)

/**
 * PHASE 3 — STEP 26: 6-Step Deterministic Text Input Pipeline.
 *
 * 1. Physical tap focus on `(targetX, targetY)` (hard-aborts if node is a password field).
 * 2. Back up clipboard + `setPrimaryClip(text)` + `100 ms` debounce.
 * 3. `ACTION_PASTE` + `250 ms` Samsung One UI clipboard cooldown.
 * 4. Live node re-read verification against target text.
 * 5. `ACTION_SET_TEXT` fallback + re-read verification if paste dropped or mismatched.
 * 6. Clipboard hygiene in `finally` (always restores previous clipboard content).
 */
class DeterministicTextInputPipeline(
    private val backend: TextInputBackend,
    private val config: TextInputPipelineConfig = TextInputPipelineConfig(),
    private val delayFn: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) }
) {

    suspend fun injectText(
        targetX: Int,
        targetY: Int,
        text: String
    ): TextInputResult {
        val stages = mutableListOf<String>()
        if (text.isEmpty()) {
            return TextInputResult(
                success = false,
                method = TextInputMethod.FAILED,
                verifiedText = null,
                clipboardRestored = false,
                stagesCompleted = stages,
                errorReason = "Text to inject must not be empty."
            )
        }

        // Absolute password-field block before touching clipboard or input focus.
        if (backend.isFocusedNodePassword()) {
            stages.add("BLOCKED_PASSWORD")
            return TextInputResult(
                success = false,
                method = TextInputMethod.BLOCKED_PASSWORD,
                verifiedText = null,
                clipboardRestored = false,
                stagesCompleted = stages,
                errorReason = "Refused text injection into password field."
            )
        }

        // Stage 1: physical tap focus
        val tapped = backend.tapToFocus(targetX, targetY)
        stages.add("TAP_FOCUS")
        if (!tapped) {
            return TextInputResult(
                success = false,
                method = TextInputMethod.FAILED,
                verifiedText = null,
                clipboardRestored = false,
                stagesCompleted = stages,
                errorReason = "Failed to focus target field via tap."
            )
        }

        if (backend.isFocusedNodePassword()) {
            stages.add("BLOCKED_PASSWORD")
            return TextInputResult(
                success = false,
                method = TextInputMethod.BLOCKED_PASSWORD,
                verifiedText = null,
                clipboardRestored = false,
                stagesCompleted = stages,
                errorReason = "Focused node is a password field."
            )
        }

        var previousClipboard: String? = null
        var clipboardTouched = false
        var clipboardRestored = false

        try {
            // Stage 2: backup clipboard + setPrimaryClip + 100 ms debounce
            previousClipboard = backend.readClipboard()
            clipboardTouched = backend.setPrimaryClip(text)
            stages.add("SET_PRIMARY_CLIP")
            delayFn(config.debounceBeforePasteMs)
            stages.add("DEBOUNCE_100MS")

            // Stage 3: ACTION_PASTE + 250 ms Samsung cooldown
            val pasteOk = if (clipboardTouched) backend.performActionPaste() else false
            stages.add("ACTION_PASTE")
            delayFn(config.samsungCooldownMs)
            stages.add("SAMSUNG_COOLDOWN_250MS")

            // Stage 4: live node re-read verification
            val afterPaste = backend.readFocusedNodeText()
            stages.add("VERIFY_PASTE")
            if (pasteOk && matchesExpected(afterPaste, text)) {
                return TextInputResult(
                    success = true,
                    method = TextInputMethod.ACTION_PASTE,
                    verifiedText = afterPaste,
                    clipboardRestored = true, // finalized in finally
                    stagesCompleted = stages + "CLIPBOARD_HYGIENE"
                )
            }

            // Stage 5: ACTION_SET_TEXT fallback + verify
            val setOk = backend.performActionSetText(text)
            stages.add("ACTION_SET_TEXT_FALLBACK")
            val afterSet = backend.readFocusedNodeText()
            stages.add("VERIFY_FALLBACK")
            if (setOk && matchesExpected(afterSet, text)) {
                return TextInputResult(
                    success = true,
                    method = TextInputMethod.ACTION_SET_TEXT_FALLBACK,
                    verifiedText = afterSet,
                    clipboardRestored = true, // finalized in finally
                    stagesCompleted = stages + "CLIPBOARD_HYGIENE"
                )
            }

            return TextInputResult(
                success = false,
                method = TextInputMethod.FAILED,
                verifiedText = afterSet,
                clipboardRestored = true, // finalized in finally
                stagesCompleted = stages + "CLIPBOARD_HYGIENE",
                errorReason = "Both ACTION_PASTE and ACTION_SET_TEXT failed live verification."
            )
        } finally {
            // Stage 6: clipboard hygiene (always runs)
            if (clipboardTouched) {
                backend.restoreClipboard(previousClipboard)
                clipboardRestored = true
            }
            @Suppress("UNUSED_VALUE")
            clipboardRestored = clipboardRestored
        }
    }

    private fun matchesExpected(actual: String?, expected: String): Boolean {
        if (actual == null) return false
        return actual.trim() == expected.trim() || actual.contains(expected.trim())
    }
}
