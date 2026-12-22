package com.gkhackter.aiagent.modules.scripts

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TrajectoryToScriptInductorTest {

    @Test
    fun induce_extractsVariablesDeduplicatesClicksAndPersistsScript() = runBlocking {
        val repo = FakeScriptRepository()
        val inductor = TrajectoryToScriptInductor(scriptRepository = repo)

        val actions = listOf(
            VerifiedAuditAction(1L, "sess1", "com.example.mail", "SET_TEXT", resourceId = "com.example.mail:id/to", inputValue = "alex@example.com", timestampMs = 1L),
            VerifiedAuditAction(2L, "sess1", "com.example.mail", "SET_TEXT", resourceId = "com.example.mail:id/body", inputValue = "Call +919876543210 or visit https://example.com/hi for GK", timestampMs = 2L),
            VerifiedAuditAction(3L, "sess1", "com.example.mail", "CLICK", contentDesc = "Send", verifiedOk = false, timestampMs = 3L),
            VerifiedAuditAction(4L, "sess1", "com.example.mail", "CLICK", contentDesc = "Send", verifiedOk = true, timestampMs = 4L),
            VerifiedAuditAction(5L, "sess1", "com.example.mail", "CLICK", contentDesc = "Send", verifiedOk = true, timestampMs = 5L)
        )

        val res = inductor.induce(
            name = "Send Followup",
            sessionId = "sess1",
            actions = actions,
            explicitVariables = mapOf("GK" to "recipient_name"),
            nowMs = 50_000L
        )

        assertTrue(res is InducedScriptResult.Success)
        val ok = res as InducedScriptResult.Success
        assertEquals(1, ok.skippedActions)
        assertEquals(3, ok.script.steps.size) // duplicate Send click collapsed
        assertEquals("{{email_1}}", ok.script.steps[0].value)
        assertEquals("Call {{phone_1}} or visit {{url_1}} for {{recipient_name}}", ok.script.steps[1].value)
        assertEquals("alex@example.com", ok.extractedVariables["email_1"])
        assertEquals("+919876543210", ok.extractedVariables["phone_1"])
        assertEquals("https://example.com/hi", ok.extractedVariables["url_1"])
        assertEquals("GK", ok.extractedVariables["recipient_name"])
        assertNotNull(ok.savedScriptId)
        assertEquals(1, repo.getEnabledScripts().size)

        // Verify round-trip parse into DslJsonParser
        val parsed = DslJsonParser.parse(ok.dslJson)
        assertEquals(3, parsed.steps.size)
        assertEquals("com.example.mail", parsed.targetPackage)
    }

    @Test
    fun induce_blocksProtectedFinancialPackageAndSecretInputs() = runBlocking {
        val inductor = TrajectoryToScriptInductor()

        val upiRes = inductor.induce(
            name = "UPI Attempt",
            sessionId = "s2",
            actions = listOf(
                VerifiedAuditAction(1L, "s2", "com.google.android.apps.nbu.paisa.user", "CLICK", exactText = "Pay")
            )
        )
        assertTrue(upiRes is InducedScriptResult.Rejected)
        assertEquals("PROTECTED_PACKAGE_BLOCKED", (upiRes as InducedScriptResult.Rejected).errorCode)

        val otpRes = inductor.induce(
            name = "OTP Save",
            sessionId = "s3",
            actions = listOf(
                VerifiedAuditAction(1L, "s3", "com.example.app", "SET_TEXT", resourceId = "com.example.app:id/otp_input", inputValue = "482910")
            )
        )
        assertTrue(otpRes is InducedScriptResult.Rejected)
        assertEquals("SECRET_INPUT_BLOCKED", (otpRes as InducedScriptResult.Rejected).errorCode)
    }

    @Test
    fun induce_rejectsWhenNoVerifiedActionsRemain() = runBlocking {
        val inductor = TrajectoryToScriptInductor()
        val res = inductor.induce(
            name = "Empty",
            sessionId = "s4",
            actions = listOf(
                VerifiedAuditAction(1L, "s4", "com.example.app", "CLICK", exactText = "Ok", verifiedOk = false)
            )
        )
        assertTrue(res is InducedScriptResult.Rejected)
        assertEquals("NO_VERIFIED_ACTIONS", (res as InducedScriptResult.Rejected).errorCode)
    }

    private class FakeScriptRepository : ScriptRepository {
        private var nextId = 1L
        private val items = linkedMapOf<Long, MicroScriptRecord>()
        private val logs = mutableListOf<ScriptRunLogRecord>()

        override suspend fun upsertScript(script: MicroScriptRecord): Long {
            val id = if (script.scriptId > 0L) script.scriptId else nextId++
            items[id] = script.copy(scriptId = id)
            return id
        }

        override suspend fun getEnabledScripts(): List<MicroScriptRecord> =
            items.values.filter { it.isEnabled }

        override suspend fun insertRunLog(log: ScriptRunLogRecord): Long {
            val id = logs.size + 1L
            logs.add(log.copy(runId = id))
            return id
        }

        override suspend fun getLogsForScript(scriptId: Long, limit: Int): List<ScriptRunLogRecord> =
            logs.filter { it.scriptId == scriptId }.takeLast(limit).reversed()
    }
}
