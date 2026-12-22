package com.gkhackter.aiagent.testing

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ReleaseAuditContractTest {

    @Test
    fun `final release notes document is locked and references frozen v5_0_3 core`() {
        val candidates = listOf(
            File("../RELEASE_NOTES_FINAL.md"),
            File("RELEASE_NOTES_FINAL.md")
        )
        val notes = candidates.firstOrNull { it.exists() }
        assertTrue("Expected RELEASE_NOTES_FINAL.md at repo root", notes != null)
        val text = notes!!.readText()
        assertTrue(text.contains("GK AI Agent OS"))
        assertTrue(text.contains("v5.0.3"))
        assertTrue(text.contains("0 `[PENDING]`"))
        assertTrue(text.contains("Phase 6"))
    }

    @Test
    fun `all frozen core service entry points remain present`() {
        val serviceDir = listOf(
            File("src/main/java/com/gkhackter/aiagent/service"),
            File("app/src/main/java/com/gkhackter/aiagent/service")
        ).firstOrNull { it.exists() }
        assertTrue("Expected service source directory", serviceDir != null)

        val required = listOf(
            "AgentForegroundService.kt",
            "AgentAccessibilityService.kt",
            "WakeBridgeActivity.kt",
            "ScreenCaptureService.kt",
            "NonPreemptiveFifoQueueEngine.kt",
            "ZeroApiRelayEngine.kt",
            "OemSurvivalHealthChecker.kt"
        )
        for (name in required) {
            assertTrue("Missing required service file: $name", File(serviceDir, name).exists())
        }
    }

    @Test
    fun `all Phase 3 to Phase 6 module packages remain present`() {
        val baseDir = listOf(
            File("src/main/java/com/gkhackter/aiagent"),
            File("app/src/main/java/com/gkhackter/aiagent")
        ).firstOrNull { it.exists() }
        assertTrue("Expected main source root", baseDir != null)

        val requiredDirs = listOf(
            "core/database",
            "core/tools",
            "security",
            "modules/notepad",
            "modules/memory",
            "modules/webview",
            "modules/vault",
            "modules/scripts",
            "modules/knowledge",
            "modules/mcp",
            "voice",
            "testing",
            "ui/screens"
        )
        for (rel in requiredDirs) {
            assertTrue("Missing required module package: $rel", File(baseDir, rel).isDirectory)
        }
    }
}
