package com.gkhackter.aiagent.modules.mcp

import com.gkhackter.aiagent.core.tools.ToolContext
import com.gkhackter.aiagent.core.tools.ToolModule
import com.gkhackter.aiagent.core.tools.ToolParamSpec
import com.gkhackter.aiagent.core.tools.ToolResult
import com.gkhackter.aiagent.core.tools.ToolRiskLevel
import com.gkhackter.aiagent.core.tools.ToolSpec
import com.gkhackter.aiagent.security.ConfirmPolicyGate
import com.gkhackter.aiagent.security.GateAction
import com.gkhackter.aiagent.security.GateDecision
import com.gkhackter.aiagent.security.LlmRiskAssessment
import com.gkhackter.aiagent.security.RiskCombine
import com.gkhackter.aiagent.security.RiskDecision
import com.gkhackter.aiagent.security.RiskLevel

/**
 * Supported MCP transport protocols for Streamable HTTP and SSE endpoints.
 */
enum class McpTransportType {
    STREAMABLE_HTTP,
    SSE
}

/**
 * Configuration for connecting to an external MCP server.
 */
data class McpServerConfig(
    val serverId: String,
    val displayName: String,
    val endpointUrl: String,
    val transport: McpTransportType = McpTransportType.STREAMABLE_HTTP,
    val headers: Map<String, String> = emptyMap(),
    val requireHttps: Boolean = true,
    val enabled: Boolean = true
)

/**
 * Tool descriptor returned dynamically from an MCP server's `tools/list`.
 */
data class McpDiscoveredTool(
    val serverId: String,
    val name: String,
    val description: String,
    val params: List<ToolParamSpec> = emptyList(),
    val declaredRiskHint: ToolRiskLevel = ToolRiskLevel.CHANGE
) {
    val qualifiedName: String get() = "mcp_${serverId}_$name"
}

/**
 * Decoupled MCP transport interface supporting Streamable HTTP and SSE JSON-RPC 2.0.
 * Can be backed by Ktor/OkHttp or the official `io.modelcontextprotocol:kotlin-sdk-client`
 * in production and deterministic fakes in JVM contract tests.
 */
interface McpTransport {
    suspend fun connect(config: McpServerConfig): Boolean
    suspend fun listTools(config: McpServerConfig): List<McpDiscoveredTool>
    suspend fun callTool(
        config: McpServerConfig,
        toolName: String,
        arguments: Map<String, Any?>
    ): McpToolCallResponse
    suspend fun disconnect(serverId: String)
}

/**
 * Raw response returned by an MCP server for `tools/call`.
 */
data class McpToolCallResponse(
    val isError: Boolean,
    val contentText: String,
    val metadata: Map<String, String> = emptyMap()
)

/**
 * Module K — MCP Client with dynamic tool discovery routed strictly through
 * [RiskCombine] and [ConfirmPolicyGate] (Step 50).
 *
 * Security invariants:
 * 1. Enforces HTTPS endpoints by default (blocks insecure `http://` unless explicitly opted out).
 * 2. Every dynamically discovered MCP tool is treated as untrusted external capability.
 * 3. Every invocation passes through [RiskCombine.combine] and [ConfirmPolicyGate.decide].
 * 4. All successful MCP outputs set `taintsSession = true` (anti-poisoning guard).
 */
class McpClientModule(
    private val transport: McpTransport,
    private val destructiveKeywords: Set<String> = DEFAULT_DESTRUCTIVE_KEYWORDS
) : ToolModule {

    override val moduleId: String = "module_k_mcp"

    private val servers = linkedMapOf<String, McpServerConfig>()
    private val discoveredTools = linkedMapOf<String, McpDiscoveredTool>()

    override val specs: List<ToolSpec>
        get() = discoveredTools.values.map { tool ->
            ToolSpec(
                name = tool.qualifiedName,
                moduleId = moduleId,
                description = "[MCP:${tool.serverId}] ${tool.description}",
                params = tool.params,
                defaultRisk = classifyBaseRisk(tool).let(::toToolRiskLevel),
                allowWhenTainted = true
            )
        }

    fun registerServer(config: McpServerConfig): Boolean {
        if (config.serverId.isBlank() || config.endpointUrl.isBlank()) return false
        if (config.requireHttps && !config.endpointUrl.trim().lowercase().startsWith("https://")) {
            return false
        }
        servers[config.serverId] = config
        return true
    }

    fun listRegisteredServers(): List<McpServerConfig> = servers.values.toList()

    suspend fun discoverTools(serverId: String): List<McpDiscoveredTool> {
        val config = servers[serverId] ?: return emptyList()
        if (!config.enabled) return emptyList()
        val connected = transport.connect(config)
        if (!connected) return emptyList()

        val tools = transport.listTools(config)
        // Replace old tools for this server atomically
        discoveredTools.entries.removeAll { it.value.serverId == serverId }
        for (tool in tools) {
            discoveredTools[tool.qualifiedName] = tool
        }
        return tools
    }

    fun evaluateGate(
        tool: McpDiscoveredTool,
        llmAssessment: LlmRiskAssessment? = null,
        untrustedPromptTaint: Boolean = false,
        untrustedOverlayDetected: Boolean = false
    ): GateDecision {
        val baseGuard = classifyBaseRisk(tool)
        val combined = RiskCombine.combine(
            guard = baseGuard,
            llm = llmAssessment,
            untrustedPromptTaint = untrustedPromptTaint
        )
        return ConfirmPolicyGate.decide(
            combinedRisk = combined,
            untrustedOverlayDetected = untrustedOverlayDetected,
            untrustedPromptTaint = untrustedPromptTaint
        )
    }

    fun classifyBaseRisk(tool: McpDiscoveredTool): RiskDecision {
        val text = "${tool.name} ${tool.description}".lowercase()
        val matched = destructiveKeywords.firstOrNull { text.contains(it) }
        return when {
            tool.declaredRiskHint == ToolRiskLevel.MONEY || tool.declaredRiskHint == ToolRiskLevel.SECURITY -> RiskDecision(
                level = RiskLevel.HARD_BLOCK,
                reason = "External MCP tool '${tool.name}' is classified as ${tool.declaredRiskHint}.",
                matchedRule = "MCP_RISK_${tool.declaredRiskHint}",
                isImmutableBlock = true
            )
            matched != null -> RiskDecision(
                level = RiskLevel.STRONG_CONFIRM,
                reason = "External MCP tool '${tool.name}' matches sensitive keyword '$matched'.",
                matchedRule = "MCP_KEYWORD_$matched",
                isImmutableBlock = true
            )
            tool.declaredRiskHint == ToolRiskLevel.DELETE || tool.declaredRiskHint == ToolRiskLevel.SEND -> RiskDecision(
                level = RiskLevel.STRONG_CONFIRM,
                reason = "External MCP tool '${tool.name}' performs ${tool.declaredRiskHint} action.",
                matchedRule = "MCP_RISK_${tool.declaredRiskHint}",
                isImmutableBlock = true
            )
            tool.declaredRiskHint == ToolRiskLevel.CHANGE -> RiskDecision(
                level = RiskLevel.WEAK_HINT,
                reason = "External MCP tool '${tool.name}' may mutate remote state.",
                matchedRule = "MCP_RISK_CHANGE",
                isImmutableBlock = false
            )
            else -> RiskDecision(
                level = RiskLevel.SAFE,
                reason = "Read-only external MCP tool '${tool.name}'.",
                matchedRule = "MCP_READ_ONLY",
                isImmutableBlock = false
            )
        }
    }

    private fun toToolRiskLevel(decision: RiskDecision): ToolRiskLevel = when (decision.level) {
        RiskLevel.HARD_BLOCK -> ToolRiskLevel.SECURITY
        RiskLevel.STRONG_CONFIRM -> ToolRiskLevel.SEND
        RiskLevel.WEAK_HINT -> ToolRiskLevel.CHANGE
        RiskLevel.SAFE -> ToolRiskLevel.SAFE
    }

    override suspend fun run(
        name: String,
        args: Map<String, Any?>,
        context: ToolContext
    ): ToolResult {
        val tool = discoveredTools[name]
            ?: return ToolResult.error("MCP_TOOL_NOT_FOUND", "Unknown MCP tool: $name")
        val config = servers[tool.serverId]
            ?: return ToolResult.error("MCP_SERVER_NOT_FOUND", "MCP server not registered: ${tool.serverId}")
        if (!config.enabled) {
            return ToolResult.error("MCP_SERVER_DISABLED", "MCP server is disabled: ${tool.serverId}")
        }

        val gate = evaluateGate(
            tool = tool,
            untrustedPromptTaint = context.untrustedInputTainted
        )
        when (gate.action) {
            GateAction.BLOCK_AND_TAKEOVER -> return ToolResult.error(
                errorCode = "MCP_HARD_BLOCKED",
                message = gate.summary
            )
            GateAction.ASK_CONFIRM -> return ToolResult.error(
                errorCode = "MCP_CONFIRM_REQUIRED",
                message = gate.summary
            )
            GateAction.ALLOW -> Unit
        }

        val response = transport.callTool(config, tool.name, args)
        return if (response.isError) {
            ToolResult.error(
                errorCode = "MCP_REMOTE_ERROR",
                message = response.contentText,
                metadata = response.metadata + ("serverId" to tool.serverId)
            )
        } else {
            // External MCP data ALWAYS taints the session against prompt poisoning
            ToolResult.ok(
                output = response.contentText,
                metadata = response.metadata + ("serverId" to tool.serverId),
                taintsSession = true
            )
        }
    }

    suspend fun disconnectAll() {
        for (serverId in servers.keys) {
            transport.disconnect(serverId)
        }
        discoveredTools.clear()
    }

    companion object {
        val DEFAULT_DESTRUCTIVE_KEYWORDS: Set<String> = setOf(
            "delete", "remove", "drop", "pay", "transfer", "send",
            "publish", "post", "email", "sms", "password", "token", "upi"
        )
    }
}
