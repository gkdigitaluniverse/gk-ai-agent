package com.gkhackter.aiagent.agent

/**
 * Pure-Kotlin screen state verifier for 10-hour reliable automation:
 * compares before/after (packageName, textSnippet) after UI actions,
 * detects stalled clicks immediately, and emits crisp non-apologizing retry hints.
 */
class ScreenChangeVerifier {

    private var consecutiveStalls: Int = 0

    data class VerificationResult(
        val screenChanged: Boolean,
        val consecutiveStalls: Int,
        val retryHint: String?
    )

    fun verify(
        beforePackage: String,
        beforeText: String,
        afterPackage: String,
        afterText: String
    ): VerificationResult {
        val pkgChanged = beforePackage.trim() != afterPackage.trim()
        val normBefore = beforeText.replace(Regex("\\s+"), " ").trim().take(1200)
        val normAfter = afterText.replace(Regex("\\s+"), " ").trim().take(1200)
        val textChanged = normBefore != normAfter
        val changed = pkgChanged || textChanged

        return if (changed) {
            consecutiveStalls = 0
            VerificationResult(
                screenChanged = true,
                consecutiveStalls = 0,
                retryHint = null
            )
        } else {
            consecutiveStalls += 1
            val hint = when {
                consecutiveStalls == 1 ->
                    "स्क्रीन नहीं बदली। माफ़ी मत माँगो—get_ui_map से नई ID लो या scroll_and_find_text / wait_seconds(3) आज़माओ।"
                consecutiveStalls == 2 ->
                    "लगातार 2 बार स्क्रीन वही है। तरीका बदलो: अलग बटन ID चुनो, थोड़ा स्क्रॉल करो या वापस जाकर दूसरा रास्ता लो।"
                else ->
                    "स्क्रीन 3+ बार से रुकी है। बिना बार-बार माफ़ी माँगे यूज़र को साफ़ 1 लाइन में स्क्रीन की असली स्थिति बताकर पूछो या सुरक्षित वैकल्पिक कदम चुनो।"
            }
            VerificationResult(
                screenChanged = false,
                consecutiveStalls = consecutiveStalls,
                retryHint = hint
            )
        }
    }

    fun reset() {
        consecutiveStalls = 0
    }
}
