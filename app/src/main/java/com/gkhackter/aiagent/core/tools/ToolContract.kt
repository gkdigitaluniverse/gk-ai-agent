package com.gkhackter.aiagent.core.tools

/**
 * Risk classification aligned with Module J (RiskGuard / RiskCombine / ConfirmPolicyGate).
 * Immutable contract shared by all 11 feature modules (Modules A–K).
 */
enum class ToolRiskLevel {
    SAFE,
    CHANGE,
    SEND,
    DELETE,
    SECURITY,
    MONEY
}

data class ToolParamSpec(
    val name: String,
    val type: String,
    val description: String,
    val required: Boolean = true
)

data class ToolSpec(
    val name: String,
    val moduleId: String,
    val description: String,
    val params: List<ToolParamSpec> = emptyList(),
    val defaultRisk: ToolRiskLevel = ToolRiskLevel.SAFE,
    /**
     * Anti-poisoning guard (Module I): If false, this tool (e.g. writing USER_VERIFIED memory
     * or auto-confirming sensitive external writes) is blocked whenever the session has ingested
     * untrusted third-party screen/web/notification data (`untrustedInputTainted == true`).
     */
    val allowWhenTainted: Boolean = true
)

data class ToolContext(
    val sessionId: String,
    val untrustedInputTainted: Boolean = false,
    val foregroundPackage: String? = null,
    val isUnattendedScheduledRun: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis()
)

data class ToolResult(
    val success: Boolean,
    val output: String,
    val errorCode: String? = null,
    val metadata: Map<String, String> = emptyMap(),
    /**
     * Set true by tools that return untrusted external content (WebView DOM, other AI app output,
     * third-party notifications/screens) so the orchestrator marks the session tainted.
     */
    val taintsSession: Boolean = false
) {
    companion object {
        fun ok(
            output: String,
            metadata: Map<String, String> = emptyMap(),
            taintsSession: Boolean = false
        ) = ToolResult(
            success = true,
            output = output,
            errorCode = null,
            metadata = metadata,
            taintsSession = taintsSession
        )

        fun error(
            errorCode: String,
            message: String,
            metadata: Map<String, String> = emptyMap()
        ) = ToolResult(
            success = false,
            output = message,
            errorCode = errorCode,
            metadata = metadata,
            taintsSession = false
        )
    }
}

/**
 * Decoupled capability contract (OpenPhoneUse ToolModule pattern).
 * Every feature module implements this interface and receives its dependencies via constructor
 * injection so 100% of business logic is JVM-testable with fakes.
 */
interface ToolModule {
    val moduleId: String
    val specs: List<ToolSpec>

    suspend fun run(
        name: String,
        args: Map<String, Any?>,
        context: ToolContext
    ): ToolResult
}

data class ToolGateDecision(
    val allowed: Boolean,
    val errorCode: String = "GATE_BLOCKED",
    val reason: String = ""
) {
    companion object {
        val ALLOW = ToolGateDecision(allowed = true, errorCode = "", reason = "")
    }
}

/**
 * Pre-execution safety hook plugged in by Module J (RiskCombine / ConfirmPolicyGate).
 */
fun interface ToolExecutionGate {
    suspend fun evaluate(
        spec: ToolSpec,
        args: Map<String, Any?>,
        context: ToolContext
    ): ToolGateDecision
}
