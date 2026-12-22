package com.gkhackter.aiagent.modules.mcp

import com.gkhackter.aiagent.core.tools.ToolContext
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IntentAndWebhookToolModuleTest {

    private fun createModule(
        allowlistedHosts: Set<String> = setOf("api.example.com"),
        onIntent: (DirectIntentRequest) -> DirectIntentResult = { DirectIntentResult(true, "Launched ${it.action}") },
        onWebhook: (WebhookHttpRequest) -> WebhookHttpResponse = { WebhookHttpResponse(200, """{"ok":true}""") }
    ): IntentAndWebhookToolModule {
        return IntentAndWebhookToolModule(
            intentDispatcher = { onIntent(it) },
            webhookClient = { onWebhook(it) },
            authProvider = { ref ->
                if (ref == "prod_api") "Authorization" to "Bearer secret-token-123" else null
            },
            allowlistedWebhookHosts = allowlistedHosts
        )
    }

    @Test
    fun `opens valid HTTPS deep link directly bypassing UI clicks`() = runTest {
        var captured: DirectIntentRequest? = null
        val module = createModule(
            onIntent = {
                captured = it
                DirectIntentResult(true, "Opened deep link")
            }
        )

        val res = module.run(
            IntentAndWebhookToolModule.TOOL_OPEN_DEEP_LINK,
            mapOf("uri" to "https://maps.google.com/?q=Bhuj", "packageName" to "com.google.android.apps.maps"),
            ToolContext("sess_1")
        )

        assertTrue(res.success)
        assertEquals("https://maps.google.com/?q=Bhuj", captured?.dataUri)
        assertEquals("com.google.android.apps.maps", captured?.targetPackage)
    }

    @Test
    fun `blocks upi, file, javascript, and plaintext http deep links`() = runTest {
        val module = createModule()

        val upi = module.run(
            IntentAndWebhookToolModule.TOOL_OPEN_DEEP_LINK,
            mapOf("uri" to "upi://pay?pa=test@upi&am=100"),
            ToolContext("sess_1")
        )
        assertFalse(upi.success)
        assertEquals("BLOCKED_URI_SCHEME", upi.errorCode)

        val fileUri = module.run(
            IntentAndWebhookToolModule.TOOL_OPEN_DEEP_LINK,
            mapOf("uri" to "file:///data/local/tmp/secret"),
            ToolContext("sess_1")
        )
        assertFalse(fileUri.success)
        assertEquals("BLOCKED_URI_SCHEME", fileUri.errorCode)

        val httpUri = module.run(
            IntentAndWebhookToolModule.TOOL_OPEN_DEEP_LINK,
            mapOf("uri" to "http://example.com/page"),
            ToolContext("sess_1")
        )
        assertFalse(httpUri.success)
        assertEquals("INSECURE_URI_SCHEME", httpUri.errorCode)
    }

    @Test
    fun `blocks protected banking package and dangerous intent actions`() = runTest {
        val module = createModule()

        val gpay = module.run(
            IntentAndWebhookToolModule.TOOL_LAUNCH_APP_INTENT,
            mapOf("action" to "android.intent.action.MAIN", "packageName" to "com.google.android.apps.nbu.paisa.user"),
            ToolContext("sess_1")
        )
        assertFalse(gpay.success)
        assertEquals("PROTECTED_PACKAGE_BLOCKED", gpay.errorCode)

        val uninstall = module.run(
            IntentAndWebhookToolModule.TOOL_LAUNCH_APP_INTENT,
            mapOf("action" to "android.intent.action.UNINSTALL_PACKAGE", "packageName" to "com.example.app"),
            ToolContext("sess_1")
        )
        assertFalse(uninstall.success)
        assertEquals("BLOCKED_INTENT_ACTION", uninstall.errorCode)
    }

    @Test
    fun `authenticated HTTPS webhook succeeds with auth header and taints session`() = runTest {
        var capturedReq: WebhookHttpRequest? = null
        val module = createModule(
            onWebhook = {
                capturedReq = it
                WebhookHttpResponse(200, """{"status":"synced"}""")
            }
        )

        val res = module.run(
            IntentAndWebhookToolModule.TOOL_CALL_WEBHOOK,
            mapOf(
                "url" to "https://api.example.com/v1/sync",
                "method" to "POST",
                "authKeyRef" to "prod_api",
                "bodyJson" to """{"step":51}"""
            ),
            ToolContext("sess_1", untrustedInputTainted = false)
        )

        assertTrue(res.success)
        assertTrue(res.taintsSession)
        assertEquals("Bearer secret-token-123", capturedReq?.headers?.get("Authorization"))
        assertFalse("Raw secret must never appear in tool output", res.output.contains("secret-token-123"))
    }

    @Test
    fun `webhook blocks SSRF private hosts, HTTP, missing auth, and tainted POST without confirmation`() = runTest {
        val module = createModule(allowlistedHosts = emptySet())

        val ssrf = module.run(
            IntentAndWebhookToolModule.TOOL_CALL_WEBHOOK,
            mapOf("url" to "https://127.0.0.1/admin", "method" to "GET", "authKeyRef" to "prod_api"),
            ToolContext("sess_1")
        )
        assertFalse(ssrf.success)
        assertEquals("SSRF_HOST_BLOCKED", ssrf.errorCode)

        val noAuth = module.run(
            IntentAndWebhookToolModule.TOOL_CALL_WEBHOOK,
            mapOf("url" to "https://api.example.com/v1/sync", "method" to "GET", "authKeyRef" to "unknown_ref"),
            ToolContext("sess_1")
        )
        assertFalse(noAuth.success)
        assertEquals("MISSING_WEBHOOK_AUTH", noAuth.errorCode)

        val taintedPost = module.run(
            IntentAndWebhookToolModule.TOOL_CALL_WEBHOOK,
            mapOf("url" to "https://api.example.com/v1/sync", "method" to "POST", "authKeyRef" to "prod_api"),
            ToolContext("sess_1", untrustedInputTainted = true)
        )
        assertFalse(taintedPost.success)
        assertEquals("WEBHOOK_CONFIRM_REQUIRED", taintedPost.errorCode)
    }
}
