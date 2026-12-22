package com.gkhackter.aiagent.testing

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MaestroFlowContractTest {

    @Test
    fun `Maestro Tier 3 E2E flow covers all 7 required OS journeys`() {
        val candidates = listOf(
            File("../.maestro/full_os_e2e_flow.yaml"),
            File(".maestro/full_os_e2e_flow.yaml")
        )
        val flowFile = candidates.firstOrNull { it.exists() }
        assertTrue("Expected .maestro/full_os_e2e_flow.yaml to exist", flowFile != null)

        val content = flowFile!!.readText()
        assertTrue(content.contains("appId: com.gkhackter.aiagent"))
        assertTrue(content.contains("Onboarding"))
        assertTrue(content.contains("New Chat"))
        assertTrue(content.contains("Notepad"))
        assertTrue(content.contains("Memory"))
        assertTrue(content.contains("Script Studio"))
        assertTrue(content.contains("HITL"))
        assertTrue(content.contains("OEM Device Survival"))
    }

    @Test
    fun `nightly Maestro workflow references E2E YAML and uploads report artifact`() {
        val candidates = listOf(
            File("../.github/workflows/maestro-e2e-nightly.yml"),
            File(".github/workflows/maestro-e2e-nightly.yml")
        )
        val wfFile = candidates.firstOrNull { it.exists() }
        assertTrue("Expected .github/workflows/maestro-e2e-nightly.yml to exist", wfFile != null)

        val content = wfFile!!.readText()
        assertTrue(content.contains("schedule:"))
        assertTrue(content.contains(".maestro/full_os_e2e_flow.yaml"))
        assertTrue(content.contains("maestro-report.xml"))
    }
}
