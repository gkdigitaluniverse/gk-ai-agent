package com.gkhackter.aiagent

import com.gkhackter.aiagent.core.tools.ToolContext
import com.gkhackter.aiagent.core.tools.ToolExecutionGate
import com.gkhackter.aiagent.core.tools.ToolGateDecision
import com.gkhackter.aiagent.core.tools.ToolModule
import com.gkhackter.aiagent.core.tools.ToolParamSpec
import com.gkhackter.aiagent.core.tools.ToolRegistry
import com.gkhackter.aiagent.core.tools.ToolResult
import com.gkhackter.aiagent.core.tools.ToolRiskLevel
import com.gkhackter.aiagent.core.tools.ToolSpec
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PHASE 0 — STEP 3: ToolModule DI & Registry Contract Test.
 * Verifies deterministic registration, parameter validation, anti-poisoning taint blocking,
 * Module J pre-execution safety gate integration, and exception isolation.
 */
class ToolModuleContractTest {

    private class FakeMemoryModule : ToolModule {
        override val moduleId = "module-i-memory"
        var writeCount = 0

        override val specs = listOf(
            ToolSpec(
                name = "memory_save_verified",
                moduleId = moduleId,
                description = "Saves a USER_VERIFIED memory fact",
                params = listOf(
                    ToolParamSpec("category", "string", "Memory category", required = true),
                    ToolParamSpec("fact", "string", "Verified fact", required = true)
                ),
                defaultRisk = ToolRiskLevel.CHANGE,
                allowWhenTainted = false
            )
        )

        override suspend fun run(
            name: String,
            args: Map<String, Any?>,
            context: ToolContext
        ): ToolResult {
            writeCount++
            return ToolResult.ok("saved:${args["category"]}:${args["fact"]}")
        }
    }

    private class FakeWebModule : ToolModule {
        override val moduleId = "module-e-browser"
        override val specs = listOf(
            ToolSpec(
                name = "web_read_page",
                moduleId = moduleId,
                description = "Reads external webpage text",
                params = listOf(ToolParamSpec("url", "string", "Target URL", required = true)),
                defaultRisk = ToolRiskLevel.SAFE,
                allowWhenTainted = true
            ),
            ToolSpec(
                name = "web_crash_sim",
                moduleId = moduleId,
                description = "Throws runtime error to verify containment",
                defaultRisk = ToolRiskLevel.SAFE
            )
        )

        override suspend fun run(
            name: String,
            args: Map<String, Any?>,
            context: ToolContext
        ): ToolResult {
            if (name == "web_crash_sim") {
                throw IllegalStateException("Simulated DOM timeout")
            }
            return ToolResult.ok("page:${args["url"]}", taintsSession = true)
        }
    }

    @Test
    fun registry_executesValidToolAndPropagatesTaintFlag() = runTest {
        val registry = ToolRegistry()
        registry.register(FakeWebModule())

        assertNotNull(registry.findSpec("web_read_page"))
        val result = registry.execute(
            name = "web_read_page",
            args = mapOf("url" to "https://example.com"),
            context = ToolContext(sessionId = "sess-1")
        )
        assertTrue(result.success)
        assertEquals("page:https://example.com", result.output)
        assertTrue(result.taintsSession)
    }

    @Test
    fun registry_blocksNonTaintSafeToolWhenSessionIsTainted() = runTest {
        val memory = FakeMemoryModule()
        val registry = ToolRegistry()
        registry.register(memory)

        // Blocked when tainted
        val blocked = registry.execute(
            name = "memory_save_verified",
            args = mapOf("category" to "PROFILE", "fact" to "Injected text"),
            context = ToolContext(sessionId = "sess-2", untrustedInputTainted = true)
        )
        assertFalse(blocked.success)
        assertEquals(ToolRegistry.ERR_TAINT_POLICY_BLOCKED, blocked.errorCode)
        assertEquals(0, memory.writeCount)

        // Allowed when clean
        val allowed = registry.execute(
            name = "memory_save_verified",
            args = mapOf("category" to "PROFILE", "fact" to "User prefers Hindi"),
            context = ToolContext(sessionId = "sess-2", untrustedInputTainted = false)
        )
        assertTrue(allowed.success)
        assertEquals(1, memory.writeCount)
    }

    @Test
    fun registry_validatesRequiredParamsAndUnknownTools() = runTest {
        val registry = ToolRegistry()
        registry.register(FakeMemoryModule())

        val missing = registry.execute(
            name = "memory_save_verified",
            args = mapOf("category" to "PROFILE"),
            context = ToolContext(sessionId = "sess-3")
        )
        assertFalse(missing.success)
        assertEquals(ToolRegistry.ERR_MISSING_REQUIRED_PARAM, missing.errorCode)

        val unknown = registry.execute(
            name = "does_not_exist",
            args = emptyMap(),
            context = ToolContext(sessionId = "sess-3")
        )
        assertFalse(unknown.success)
        assertEquals(ToolRegistry.ERR_TOOL_NOT_FOUND, unknown.errorCode)
    }

    @Test
    fun registry_invokesSafetyGateAndContainsToolExceptions() = runTest {
        val gate = ToolExecutionGate { spec, _, _ ->
            if (spec.defaultRisk == ToolRiskLevel.CHANGE) {
                ToolGateDecision(allowed = false, errorCode = "HITL_REQUIRED", reason = "Needs user confirmation")
            } else {
                ToolGateDecision.ALLOW
            }
        }
        val registry = ToolRegistry(executionGate = gate)
        registry.register(FakeMemoryModule())
        registry.register(FakeWebModule())

        val gated = registry.execute(
            name = "memory_save_verified",
            args = mapOf("category" to "WORKFLOW", "fact" to "Test"),
            context = ToolContext(sessionId = "sess-4")
        )
        assertFalse(gated.success)
        assertEquals("HITL_REQUIRED", gated.errorCode)

        val crashed = registry.execute(
            name = "web_crash_sim",
            args = emptyMap(),
            context = ToolContext(sessionId = "sess-4")
        )
        assertFalse(crashed.success)
        assertEquals(ToolRegistry.ERR_TOOL_EXECUTION_FAILED, crashed.errorCode)
        assertTrue(crashed.output.contains("Simulated DOM timeout"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun registry_rejectsDuplicateToolNames() {
        val registry = ToolRegistry()
        registry.register(FakeMemoryModule())
        registry.register(FakeMemoryModule())
    }
}
