package com.gkhackter.aiagent.modules.mcp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppFunctionsProviderTest {

    private class FakeBackends : AppFunctionBackends {
        val executedScripts = mutableListOf<String>()

        override fun searchNotepad(query: String, limit: Int): List<Pair<String, String>> {
            return listOf("Sprint Plan" to "Matched $query in Phase 5")
        }

        override fun listScripts(): List<Pair<String, String>> {
            return listOf("s1" to "Daily Backup", "s2" to "Inbox Digest")
        }

        override fun runScript(scriptId: String): Pair<Boolean, String> {
            executedScripts.add(scriptId)
            return true to "Executed $scriptId"
        }

        override fun listVaultMetadata(limit: Int): List<Map<String, String>> {
            return listOf(
                mapOf(
                    "id" to "v1",
                    "type" to "VIDEO",
                    "caption" to "Emulator proof",
                    "filePath" to "/data/user/0/com.gkhackter.aiagent/files/vault/secret.mp4",
                    "rawUri" to "content://secret/1",
                    "token" to "leaked_token"
                )
            )
        }
    }

    @Test
    fun `dynamic AppFunctionManager probe activates only on API 36+ when system class exists`() {
        val api35 = AppFunctionCapabilityProbe.checkSupport(sdkInt = 35, classLoaderCheck = { true })
        assertFalse(api35.isSupported)
        assertEquals("COMPAT_INTERNAL_FALLBACK", api35.mode)

        val api36NoClass = AppFunctionCapabilityProbe.checkSupport(sdkInt = 36, classLoaderCheck = { false })
        assertFalse(api36NoClass.isSupported)

        val api36Ready = AppFunctionCapabilityProbe.checkSupport(sdkInt = 36, classLoaderCheck = { true })
        assertTrue(api36Ready.isSupported)
        assertEquals("ANDROID_16_APP_FUNCTIONS_ACTIVE", api36Ready.mode)
    }

    @Test
    fun `discovers all four @AppFunctionDeclaration endpoints across Notepad, Script Studio, and Media Vault`() {
        val provider = GkAppFunctionsProvider(FakeBackends())
        val declarations = provider.discoverDeclarations()
        val ids = declarations.map { it.id }.toSet()

        assertEquals(4, declarations.size)
        assertTrue(GkAppFunctionsProvider.FN_NOTEPAD_SEARCH in ids)
        assertTrue(GkAppFunctionsProvider.FN_SCRIPT_LIST in ids)
        assertTrue(GkAppFunctionsProvider.FN_SCRIPT_RUN in ids)
        assertTrue(GkAppFunctionsProvider.FN_VAULT_LIST_METADATA in ids)
    }

    @Test
    fun `blocks unauthorized caller packages`() {
        val provider = GkAppFunctionsProvider(FakeBackends())
        val res = provider.invoke(
            functionId = GkAppFunctionsProvider.FN_NOTEPAD_SEARCH,
            callerPackage = "com.malicious.spyware",
            args = mapOf("query" to "keys")
        )
        assertFalse(res.success)
        assertEquals("CALLER_NOT_ALLOWLISTED", res.errorCode)
    }

    @Test
    fun `script execution requires explicit user confirmation`() {
        val backends = FakeBackends()
        val provider = GkAppFunctionsProvider(backends)

        val unconfirmed = provider.invoke(
            functionId = GkAppFunctionsProvider.FN_SCRIPT_RUN,
            callerPackage = "com.gkhackter.aiagent",
            args = mapOf("scriptId" to "s1"),
            userConfirmed = false
        )
        assertFalse(unconfirmed.success)
        assertEquals("CONFIRMATION_REQUIRED", unconfirmed.errorCode)
        assertTrue(backends.executedScripts.isEmpty())

        val confirmed = provider.invoke(
            functionId = GkAppFunctionsProvider.FN_SCRIPT_RUN,
            callerPackage = "com.gkhackter.aiagent",
            args = mapOf("scriptId" to "s1"),
            userConfirmed = true
        )
        assertTrue(confirmed.success)
        assertEquals(listOf("s1"), backends.executedScripts)
    }

    @Test
    fun `media vault AppFunction redacts raw filePath, rawUri, and token fields`() {
        val provider = GkAppFunctionsProvider(FakeBackends())
        val res = provider.invoke(
            functionId = GkAppFunctionsProvider.FN_VAULT_LIST_METADATA,
            callerPackage = "com.google.android.googlequicksearchbox"
        )
        assertTrue(res.success)
        val entry = res.payload["media_0"].orEmpty()
        assertTrue(entry.contains("caption=Emulator proof"))
        assertTrue(entry.contains("type=VIDEO"))
        assertFalse("filePath must be redacted", entry.contains("secret.mp4"))
        assertFalse("rawUri must be redacted", entry.contains("content://"))
        assertFalse("token must be redacted", entry.contains("leaked_token"))
    }
}
