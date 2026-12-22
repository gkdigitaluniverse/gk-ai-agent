package com.gkhackter.aiagent.modules.scripts

import java.util.Locale

/**
 * Module B — Trajectory-to-Script Induction (Step 38: "Save as 0-API Script").
 *
 * Converts a sequence of verified `audit_actions` rows into a reusable, zero-API
 * [DslScript] while:
 * 1. Dropping unverified/failed actions and deduplicating consecutive identical clicks.
 * 2. Hard-blocking any trajectory touching protected banking/UPI/wallet packages.
 * 3. Refusing to bake secrets, OTPs, PINs, or API keys into saved scripts.
 * 4. Extracting dynamic `{{variables}}` (explicit mappings + email/phone/URL/number patterns).
 */
data class VerifiedAuditAction(
    val actionId: Long,
    val sessionId: String,
    val packageName: String,
    val actionType: String,
    val resourceId: String? = null,
    val contentDesc: String? = null,
    val exactText: String? = null,
    val role: String? = null,
    val bounds: DslBounds? = null,
    val inputValue: String? = null,
    val verifiedOk: Boolean = true,
    val timestampMs: Long = 0L
)

sealed interface InducedScriptResult {
    data class Success(
        val script: DslScript,
        val dslJson: String,
        val extractedVariables: Map<String, String>,
        val savedScriptId: Long? = null,
        val skippedActions: Int = 0
    ) : InducedScriptResult

    data class Rejected(
        val errorCode: String,
        val reason: String
    ) : InducedScriptResult
}

object InductionSafetyFilter {
    private val secretValuePatterns = listOf(
        Regex("(?i)AIza[0-9A-Za-z\\-_]{20,}"),
        Regex("(?i)sk-[0-9A-Za-z]{20,}"),
        Regex("(?i)ghp_[0-9A-Za-z]{20,}"),
        Regex("(?i)bearer\\s+[0-9A-Za-z._\\-]{16,}")
    )

    private val sensitiveFieldHints = listOf(
        "password", "passcode", "pin", "otp", "cvv", "mpin", "api_key", "apikey", "token", "secret"
    )

    fun isSecretAction(action: VerifiedAuditAction): Boolean {
        val value = action.inputValue.orEmpty()
        if (value.isBlank()) return false
        if (secretValuePatterns.any { it.containsMatchIn(value) }) return true

        val selectorHints = listOfNotNull(
            action.resourceId,
            action.contentDesc,
            action.exactText
        ).joinToString(" ").lowercase(Locale.US)

        return sensitiveFieldHints.any { selectorHints.contains(it) }
    }
}

class VariableExtractor {
    private val emailRegex = Regex("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}")
    private val urlRegex = Regex("https?://\\S+")
    private val phoneRegex = Regex("\\+?\\d[\\d\\s\\-]{8,14}\\d")

    fun extract(
        rawValue: String?,
        explicitVariables: Map<String, String>,
        extracted: MutableMap<String, String>,
        counters: MutableMap<String, Int>
    ): String? {
        if (rawValue.isNullOrBlank()) return rawValue
        var result: String = rawValue.orEmpty()

        // 1. Explicit caller-provided literal -> variable name substitutions
        for ((literal, varName) in explicitVariables) {
            if (literal.isNotBlank() && result.contains(literal)) {
                val safeName = varName.trim().lowercase(Locale.US).replace(Regex("[^a-z0-9_]"), "_")
                result = result.replace(literal, "{{$safeName}}")
                extracted[safeName] = literal
            }
        }

        // 2. Pattern-based dynamic parameter extraction
        result = replaceMatches(result, urlRegex, "url", extracted, counters)
        result = replaceMatches(result, emailRegex, "email", extracted, counters)
        result = replaceMatches(result, phoneRegex, "phone", extracted, counters)
        return result
    }

    private fun replaceMatches(
        input: String,
        regex: Regex,
        prefix: String,
        extracted: MutableMap<String, String>,
        counters: MutableMap<String, Int>
    ): String = regex.replace(input) { match ->
        val found = match.value
        val existingKey = extracted.entries.firstOrNull { it.value == found }?.key
        val key = existingKey ?: run {
            val idx = (counters[prefix] ?: 0) + 1
            counters[prefix] = idx
            "${prefix}_$idx".also { extracted[it] = found }
        }
        "{{$key}}"
    }
}

class TrajectoryToScriptInductor(
    private val scriptRepository: ScriptRepository? = null,
    private val variableExtractor: VariableExtractor = VariableExtractor()
) {

    suspend fun induce(
        name: String,
        sessionId: String,
        actions: List<VerifiedAuditAction>,
        explicitVariables: Map<String, String> = emptyMap(),
        persist: Boolean = true,
        nowMs: Long = System.currentTimeMillis()
    ): InducedScriptResult {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) {
            return InducedScriptResult.Rejected("EMPTY_NAME", "Script name cannot be blank.")
        }

        val verified = actions.filter { it.verifiedOk }.sortedBy { it.timestampMs }
        val skipped = actions.size - verified.size
        if (verified.isEmpty()) {
            return InducedScriptResult.Rejected(
                "NO_VERIFIED_ACTIONS",
                "No verified audit actions are available to induce a 0-API script."
            )
        }

        val protectedHit = verified.firstOrNull { ScriptTriggerEngine.isProtectedFinancialPackage(it.packageName) }
        if (protectedHit != null) {
            return InducedScriptResult.Rejected(
                "PROTECTED_PACKAGE_BLOCKED",
                "Refusing to save script touching protected package: ${protectedHit.packageName}"
            )
        }

        val secretHit = verified.firstOrNull { InductionSafetyFilter.isSecretAction(it) }
        if (secretHit != null) {
            return InducedScriptResult.Rejected(
                "SECRET_INPUT_BLOCKED",
                "Refusing to save script containing sensitive credential/OTP input."
            )
        }

        val extractedVars = linkedMapOf<String, String>()
        val counters = mutableMapOf<String, Int>()
        val steps = mutableListOf<DslStep>()
        var lastSignature: String? = null

        for (action in verified) {
            val dslAction = runCatching {
                DslActionType.valueOf(action.actionType.uppercase(Locale.US))
            }.getOrNull() ?: continue

            val selector = DslSelector(
                resourceId = action.resourceId?.takeIf { it.isNotBlank() },
                contentDesc = action.contentDesc?.takeIf { it.isNotBlank() },
                exactText = action.exactText?.takeIf { it.isNotBlank() },
                role = action.role?.takeIf { it.isNotBlank() },
                bounds = action.bounds
            ).takeUnless { it.isEmpty() }

            val templatedValue = variableExtractor.extract(
                rawValue = action.inputValue,
                explicitVariables = explicitVariables,
                extracted = extractedVars,
                counters = counters
            )

            // Deduplicate immediate identical duplicate taps
            val sig = "${dslAction.name}|${selector?.resourceId}|${selector?.contentDesc}|${selector?.exactText}|$templatedValue"
            if (dslAction == DslActionType.CLICK && sig == lastSignature) {
                continue
            }
            lastSignature = sig

            steps.add(
                DslStep(
                    id = "s_${steps.size + 1}",
                    action = dslAction,
                    selector = selector,
                    value = templatedValue,
                    waitAfterMs = DslConstants.DEFAULT_PACING_MS
                )
            )
        }

        if (steps.isEmpty()) {
            return InducedScriptResult.Rejected(
                "NO_SUPPORTED_STEPS",
                "Verified actions contained no supported DSL step types."
            )
        }

        val scriptId = "induced_${sessionId.trim().replace(Regex("[^a-zA-Z0-9_-]"), "_")}_$nowMs"
        val primaryPackage = verified.firstOrNull { it.packageName.isNotBlank() }?.packageName.orEmpty()
        val script = DslScript(
            scriptId = scriptId,
            name = cleanName,
            version = 1,
            targetPackage = primaryPackage,
            defaultPacingMs = DslConstants.DEFAULT_PACING_MS,
            steps = steps
        )
        val dslJson = DslJsonParser.toJson(script)

        val savedId = if (persist && scriptRepository != null) {
            scriptRepository.upsertScript(
                MicroScriptRecord(
                    name = cleanName,
                    dslJson = dslJson,
                    triggerType = ScriptTriggerType.MANUAL.name,
                    triggerConfigJson = TriggerConfig(packageWhitelist = if (primaryPackage.isNotBlank()) setOf(primaryPackage) else emptySet()).toJson(),
                    healState = "HEALTHY",
                    isEnabled = true,
                    updatedAtMs = nowMs
                )
            )
        } else {
            null
        }

        return InducedScriptResult.Success(
            script = script,
            dslJson = dslJson,
            extractedVariables = extractedVars,
            savedScriptId = savedId,
            skippedActions = skipped
        )
    }
}
