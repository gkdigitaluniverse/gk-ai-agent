package com.gkhackter.aiagent.modules.mcp

import com.gkhackter.aiagent.core.tools.ToolContext
import com.gkhackter.aiagent.core.tools.ToolRiskLevel
import com.gkhackter.aiagent.security.GateAction
import com.gkhackter.aiagent.security.LlmRiskAssessment
import com.gkhackter.aiagent.security.RiskLevel
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class McpClientModuleTest {

    private class FakeMcpTransport(
        private val toolsToReturn: List<McpDiscoveredTool>,
        private val callResult: McpToolCallResponse = McpToolCallResponse(false, "ok_payload")
    ) : McpTransport {
        val disconnected = mutableListOf<String>()

        override suspend fun connect(config: McpServerConfig): Boolean = true

        override suspend fun listTools(config: McpServerConfig): List<McpDiscoveredTool> = toolsToReturn

        override suspend fun callTool(
            config: McpServerConfig,
            toolName: String,
            arguments: Map<String, Any?>
        ): McpToolCallResponse = callResult

        override suspend fun disconnect(serverId: String) {
            disconnected.add(serverId)
        }
    }

    @Test
    fun `rejects insecure HTTP endpoint when requireHttps is true`() {
        val module = McpClientModule(FakeMcpTransport(emptyList()))
        val accepted = module.registerServer(
            McpServerConfig(
                serverId = "insecure",
                displayName = "Insecure",
                endpointUrl = "http://example.com/mcp",
                requireHttps = true
            )
        )
        assertFalse(accepted)
        assertTrue(module.listRegisteredServers().isEmpty())
    }

    @Test
    fun `discovers tools and safe read-only MCP call succeeds with session taint`() = runTest {
        val safeTool = McpDiscoveredTool(
            serverId = "docs",
            name = "search_articles",
            description = "Search indexed help articles",
            declaredRiskHint = ToolRiskLevel.SAFE
        )
        val module = McpClientModule(FakeMcpTransport(listOf(safeTool), McpToolCallResponse(false, "Article 1")))
        assertTrue(
            module.registerServer(
                McpServerConfig(
                    serverId = "docs",
                    displayName = "Docs",
                    endpointUrl = "https://mcp.example.com/sse",
                    transport = McpTransportType.SSE
                )
            )
        )

        val discovered = module.discoverTools("docs")
        assertEquals(1, discovered.size)
        assertEquals(1, module.specs.size)

        val result = module.run("mcp_docs_search_articles", mapOf("q" to "room"), ToolContext("sess_1"))
        assertTrue(result.success)
        assertEquals("Article 1", result.output)
        assertTrue("External MCP response must taint session", result.taintsSession)
    }

    @Test
    fun `destructive MCP tool cannot be downgraded by LLM safe override via RiskCombine`() = runTest {
        val deleteTool = McpDiscoveredTool(
            serverId = "repo",
            name = "delete_branch",
            description = "Delete remote git branch",
            declaredRiskHint = ToolRiskLevel.DELETE
        )
        val module = McpClientModule(FakeMcpTransport(listOf(deleteTool)))
        module.registerServer(
            McpServerConfig("repo", "Repo", "https://mcp.example.com/http", McpTransportType.STREAMABLE_HTTP)
        )
        module.discoverTools("repo")

        val gate = module.evaluateGate(
            tool = deleteTool,
            llmAssessment = LlmRiskAssessment(
                level = RiskLevel.SAFE,
                reason = "Looks harmless",
                confidentSafeOverride = true
            )
        )
        assertEquals(GateAction.ASK_CONFIRM, gate.action)
        assertEquals(RiskLevel.STRONG_CONFIRM, gate.effectiveRisk.level)

        val result = module.run("mcp_repo_delete_branch", emptyMap(), ToolContext("sess_1"))
        assertFalse(result.success)
        assertEquals("MCP_CONFIRM_REQUIRED", result.errorCode)
    }

    @Test
    fun `money or security MCP tools are HARD_BLOCKED`() = runTest {
        val payTool = McpDiscoveredTool(
            serverId = "wallet",
            name = "issue_invoice_refund",
            description = "Refund payment amount",
            declaredRiskHint = ToolRiskLevel.MONEY
        )
        val module = McpClientModule(FakeMcpTransport(listOf(payTool)))
        module.registerServer(
            McpServerConfig("wallet", "Wallet", "https://mcp.example.com/http")
        )
        module.discoverTools("wallet")

        val result = module.run("mcp_wallet_issue_invoice_refund", emptyMap(), ToolContext("sess_1"))
        assertFalse(result.success)
        assertEquals("MCP_HARD_BLOCKED", result.errorCode)
    }

    @Test
    fun `tainted session escalates WEAK_HINT change tool to ASK_CONFIRM`() = runTest {
        val changeTool = McpDiscoveredTool(
            serverId = "notes",
            name = "update_draft",
            description = "Update remote note draft",
            declaredRiskHint = ToolRiskLevel.CHANGE
        )
        val module = McpClientModule(FakeMcpTransport(listOf(changeTool)))
        module.registerServer(
            McpServerConfig("notes", "Notes", "https://mcp.example.com/http")
        )
        module.discoverTools("notes")

        val cleanResult = module.run("mcp_notes_update_draft", emptyMap(), ToolContext("sess_1", untrustedInputTainted = false))
        assertTrue(cleanResult.success)

        val taintedResult = module.run("mcp_notes_update_draft", emptyMap(), ToolContext("sess_1", untrustedInputTainted = true))
        assertFalse(taintedResult.success)
        assertEquals("MCP_CONFIRM_REQUIRED", taintedResult.errorCode)
    }
}
