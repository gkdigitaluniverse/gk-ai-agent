package com.gkhackter.aiagent.modules.mcp

import android.os.Build
import com.gkhackter.aiagent.core.tools.ToolRiskLevel
import com.gkhackter.aiagent.security.ConfirmPolicyGate
import com.gkhackter.aiagent.security.GateAction
import com.gkhackter.aiagent.security.RiskCombine
import com.gkhackter.aiagent.security.RiskDecision
import com.gkhackter.aiagent.security.RiskLevel

/**
 * Declares an externally discoverable Android 16 AppFunction entry point.
 */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
annotation class AppFunctionDeclaration(
    val id: String,
    val domain: String,
    val description: String,
    val riskLevel: ToolRiskLevel = ToolRiskLevel.SAFE,
    val requiresExplicitConfirmation: Boolean = false
)

/**
 * Runtime availability snapshot for Android 16 (API 36+) `AppFunctionManager`.
 */
data class AppFunctionRuntimeStatus(
    val sdkInt: Int,
    val isSupported: Boolean,
    val managerClassPresent: Boolean,
    val mode: String
)

/**
 * Dynamically probes whether Android 16 `AppFunctionManager` is available on this device
 * without requiring compileSdk 36 at build time.
 */
object AppFunctionCapabilityProbe {
    const val ANDROID_16_API_LEVEL: Int = 36
    const val SYSTEM_MANAGER_CLASS: String = "android.app.appfunctions.AppFunctionManager"

    fun checkSupport(
        sdkInt: Int = Build.VERSION.SDK_INT,
        classLoaderCheck: (String) -> Boolean = ::defaultClassExists
    ): AppFunctionRuntimeStatus {
        val classPresent = runCatching { classLoaderCheck(SYSTEM_MANAGER_CLASS) }.getOrDefault(false)
        val supported = sdkInt >= ANDROID_16_API_LEVEL && classPresent
        val mode = if (supported) {
            "ANDROID_16_APP_FUNCTIONS_ACTIVE"
        } else {
            "COMPAT_INTERNAL_FALLBACK"
        }
        return AppFunctionRuntimeStatus(
            sdkInt = sdkInt,
            isSupported = supported,
            managerClassPresent = classPresent,
            mode = mode
        )
    }

    private fun defaultClassExists(className: String): Boolean {
        return try {
            Class.forName(className)
            true
        } catch (_: ClassNotFoundException) {
            false
        }
    }
}

/**
 * Metadata descriptor extracted from [@AppFunctionDeclaration] methods.
 */
data class AppFunctionDescriptor(
    val id: String,
    val domain: String,
    val description: String,
    val riskLevel: ToolRiskLevel,
    val requiresExplicitConfirmation: Boolean
)

/**
 * Result returned to an AppFunctions caller (e.g. system assistant or allowlisted agent).
 */
data class AppFunctionResult(
    val success: Boolean,
    val functionId: String,
    val payload: Map<String, String> = emptyMap(),
    val errorCode: String? = null,
    val message: String = ""
)

/**
 * Decoupled delegates for Notepad, Script Studio, and Media Vault so AppFunctions
 * can be verified cleanly on JVM without native Room/Android dependencies.
 */
interface AppFunctionBackends {
    fun searchNotepad(query: String, limit: Int): List<Pair<String, String>>
    fun listScripts(): List<Pair<String, String>>
    fun runScript(scriptId: String): Pair<Boolean, String>
    fun listVaultMetadata(limit: Int): List<Map<String, String>>
}

/**
 * Module K — Android 16 AppFunctions Provider (Step 52).
 *
 * Safely exposes Notepad, Script Studio, and Media Vault capabilities:
 * - Enforces caller package allowlist.
 * - Routes every call through [RiskCombine] and [ConfirmPolicyGate].
 * - Requires explicit confirmation for mutating/execution functions (`script_studio.run_script`).
 * - Redacts raw file paths and secret fields from Media Vault metadata.
 */
class GkAppFunctionsProvider(
    private val backends: AppFunctionBackends,
    private val allowedCallerPackages: Set<String> = DEFAULT_ALLOWED_CALLERS
) {

    @AppFunctionDeclaration(
        id = FN_NOTEPAD_SEARCH,
        domain = "NOTEPAD",
        description = "Search user notepad documents by keyword and return titles with snippets.",
        riskLevel = ToolRiskLevel.SAFE,
        requiresExplicitConfirmation = false
    )
    fun searchNotepadFunction(query: String, limit: Int = 5): AppFunctionResult {
        val safeLimit = limit.coerceIn(1, 20)
        val hits = backends.searchNotepad(query.trim(), safeLimit)
        val payload = hits.mapIndexed { idx, (title, snippet) ->
            "hit_$idx" to "$title: $snippet"
        }.toMap()
        return AppFunctionResult(
            success = true,
            functionId = FN_NOTEPAD_SEARCH,
            payload = payload + ("count" to hits.size.toString()),
            message = "Returned ${hits.size} notepad matches."
        )
    }

    @AppFunctionDeclaration(
        id = FN_SCRIPT_LIST,
        domain = "SCRIPT_STUDIO",
        description = "List saved automation micro-scripts (IDs and names only).",
        riskLevel = ToolRiskLevel.SAFE,
        requiresExplicitConfirmation = false
    )
    fun listScriptsFunction(): AppFunctionResult {
        val scripts = backends.listScripts()
        val payload = scripts.associate { (id, name) -> "script_$id" to name }
        return AppFunctionResult(
            success = true,
            functionId = FN_SCRIPT_LIST,
            payload = payload + ("count" to scripts.size.toString()),
            message = "Listed ${scripts.size} scripts."
        )
    }

    @AppFunctionDeclaration(
        id = FN_SCRIPT_RUN,
        domain = "SCRIPT_STUDIO",
        description = "Execute a saved automation script after explicit user confirmation.",
        riskLevel = ToolRiskLevel.CHANGE,
        requiresExplicitConfirmation = true
    )
    fun runScriptFunction(scriptId: String): AppFunctionResult {
        if (scriptId.isBlank()) {
            return AppFunctionResult(false, FN_SCRIPT_RUN, errorCode = "INVALID_SCRIPT_ID", message = "Blank scriptId.")
        }
        val (ok, detail) = backends.runScript(scriptId.trim())
        return if (ok) {
            AppFunctionResult(true, FN_SCRIPT_RUN, payload = mapOf("scriptId" to scriptId.trim()), message = detail)
        } else {
            AppFunctionResult(false, FN_SCRIPT_RUN, errorCode = "SCRIPT_EXECUTION_FAILED", message = detail)
        }
    }

    @AppFunctionDeclaration(
        id = FN_VAULT_LIST_METADATA,
        domain = "MEDIA_VAULT",
        description = "List redacted metadata for private Media Vault entries without exposing raw file paths.",
        riskLevel = ToolRiskLevel.SAFE,
        requiresExplicitConfirmation = false
    )
    fun listVaultMetadataFunction(limit: Int = 10): AppFunctionResult {
        val safeLimit = limit.coerceIn(1, 25)
        val rawItems = backends.listVaultMetadata(safeLimit)
        val payload = linkedMapOf<String, String>()
        rawItems.forEachIndexed { idx, entry ->
            val sanitized = entry
                .filterKeys { key -> key.lowercase() !in REDACTED_VAULT_KEYS }
                .entries
                .sortedBy { it.key }
                .joinToString("; ") { "${it.key}=${it.value}" }
            payload["media_$idx"] = sanitized
        }
        payload["count"] = rawItems.size.toString()
        return AppFunctionResult(
            success = true,
            functionId = FN_VAULT_LIST_METADATA,
            payload = payload,
            message = "Returned ${rawItems.size} redacted vault entries."
        )
    }

    fun discoverDeclarations(): List<AppFunctionDescriptor> {
        return this::class.java.declaredMethods
            .mapNotNull { method -> method.getAnnotation(AppFunctionDeclaration::class.java) }
            .map { ann ->
                AppFunctionDescriptor(
                    id = ann.id,
                    domain = ann.domain,
                    description = ann.description,
                    riskLevel = ann.riskLevel,
                    requiresExplicitConfirmation = ann.requiresExplicitConfirmation
                )
            }
            .sortedBy { it.id }
    }

    fun invoke(
        functionId: String,
        callerPackage: String,
        args: Map<String, Any?> = emptyMap(),
        userConfirmed: Boolean = false,
        untrustedTaint: Boolean = false
    ): AppFunctionResult {
        val normalizedCaller = callerPackage.trim().lowercase()
        if (normalizedCaller.isBlank() || normalizedCaller !in allowedCallerPackages) {
            return AppFunctionResult(
                success = false,
                functionId = functionId,
                errorCode = "CALLER_NOT_ALLOWLISTED",
                message = "Caller '$callerPackage' is not authorized to invoke AppFunctions."
            )
        }

        val descriptor = discoverDeclarations().firstOrNull { it.id == functionId }
            ?: return AppFunctionResult(
                success = false,
                functionId = functionId,
                errorCode = "FUNCTION_NOT_FOUND",
                message = "Unknown AppFunction '$functionId'."
            )

        val baseRisk = when (descriptor.riskLevel) {
            ToolRiskLevel.SAFE -> RiskDecision(RiskLevel.SAFE, "Read-only AppFunction.", "APPFN_SAFE", false)
            ToolRiskLevel.CHANGE -> RiskDecision(RiskLevel.WEAK_HINT, "Mutating AppFunction.", "APPFN_CHANGE", false)
            ToolRiskLevel.SEND, ToolRiskLevel.DELETE -> RiskDecision(RiskLevel.STRONG_CONFIRM, "Sensitive AppFunction.", "APPFN_SENSITIVE", true)
            ToolRiskLevel.SECURITY, ToolRiskLevel.MONEY -> RiskDecision(RiskLevel.HARD_BLOCK, "Blocked AppFunction.", "APPFN_BLOCKED", true)
        }
        val combined = RiskCombine.combine(guard = baseRisk, untrustedPromptTaint = untrustedTaint)
        val gate = ConfirmPolicyGate.decide(combinedRisk = combined, untrustedPromptTaint = untrustedTaint)

        if (gate.action == GateAction.BLOCK_AND_TAKEOVER) {
            return AppFunctionResult(false, functionId, errorCode = "APPFN_HARD_BLOCKED", message = gate.summary)
        }
        if ((descriptor.requiresExplicitConfirmation || gate.action == GateAction.ASK_CONFIRM) && !userConfirmed) {
            return AppFunctionResult(
                success = false,
                functionId = functionId,
                errorCode = "CONFIRMATION_REQUIRED",
                message = "Explicit user confirmation required to run '$functionId'."
            )
        }

        return when (functionId) {
            FN_NOTEPAD_SEARCH -> searchNotepadFunction(
                query = (args["query"] as? String).orEmpty(),
                limit = (args["limit"] as? Int) ?: 5
            )
            FN_SCRIPT_LIST -> listScriptsFunction()
            FN_SCRIPT_RUN -> runScriptFunction(
                scriptId = (args["scriptId"] as? String).orEmpty()
            )
            FN_VAULT_LIST_METADATA -> listVaultMetadataFunction(
                limit = (args["limit"] as? Int) ?: 10
            )
            else -> AppFunctionResult(false, functionId, errorCode = "FUNCTION_NOT_FOUND", message = "Unsupported.")
        }
    }

    companion object {
        const val FN_NOTEPAD_SEARCH = "notepad.search_notes"
        const val FN_SCRIPT_LIST = "script_studio.list_scripts"
        const val FN_SCRIPT_RUN = "script_studio.run_script"
        const val FN_VAULT_LIST_METADATA = "media_vault.list_media_metadata"

        val DEFAULT_ALLOWED_CALLERS: Set<String> = setOf(
            "com.gkhackter.aiagent",
            "com.google.android.googlequicksearchbox",
            "com.android.systemui"
        )

        val REDACTED_VAULT_KEYS: Set<String> = setOf(
            "filepath", "file_path", "path", "uri", "rawuri", "raw_uri", "token", "secret", "apikey"
        )
    }
}
