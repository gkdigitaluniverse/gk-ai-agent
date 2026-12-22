package com.gkhackter.aiagent.modules.mcp

import com.gkhackter.aiagent.core.tools.ToolContext
import com.gkhackter.aiagent.core.tools.ToolModule
import com.gkhackter.aiagent.core.tools.ToolParamSpec
import com.gkhackter.aiagent.core.tools.ToolResult
import com.gkhackter.aiagent.core.tools.ToolRiskLevel
import com.gkhackter.aiagent.core.tools.ToolSpec
import com.gkhackter.aiagent.security.ConfirmPolicyGate
import com.gkhackter.aiagent.security.GateAction
import com.gkhackter.aiagent.security.RiskCombine
import com.gkhackter.aiagent.security.RiskDecision
import com.gkhackter.aiagent.security.RiskLevel
import java.net.URI

/**
 * Decoupled Android Intent request model so UI-bypass launches can be tested cleanly on JVM.
 */
data class DirectIntentRequest(
    val action: String,
    val dataUri: String? = null,
    val targetPackage: String? = null,
    val extras: Map<String, String> = emptyMap()
)

data class DirectIntentResult(
    val launched: Boolean,
    val detail: String
)

fun interface AndroidIntentDispatcher {
    suspend fun dispatch(request: DirectIntentRequest): DirectIntentResult
}

/**
 * Decoupled HTTPS webhook transport contract.
 */
data class WebhookHttpRequest(
    val url: String,
    val method: String,
    val headers: Map<String, String>,
    val bodyJson: String? = null
)

data class WebhookHttpResponse(
    val statusCode: Int,
    val body: String
)

fun interface WebhookHttpClient {
    suspend fun execute(request: WebhookHttpRequest): WebhookHttpResponse
}

/**
 * Resolves a stored secret token by reference key without exposing raw secrets in logs.
 */
fun interface WebhookAuthProvider {
    fun resolveAuthHeader(authKeyRef: String): Pair<String, String>?
}

/**
 * Module K — Android Intents, Deep Links & Authenticated HTTPS Webhooks (Step 51).
 *
 * Bypasses fragile UI click chains whenever a direct Android Intent, deep link,
 * or authenticated HTTPS webhook can complete the action deterministically.
 */
class IntentAndWebhookToolModule(
    private val intentDispatcher: AndroidIntentDispatcher,
    private val webhookClient: WebhookHttpClient,
    private val authProvider: WebhookAuthProvider,
    private val allowlistedWebhookHosts: Set<String> = emptySet()
) : ToolModule {

    override val moduleId: String = "module_k_intents_webhooks"

    override val specs: List<ToolSpec> = listOf(
        ToolSpec(
            name = TOOL_OPEN_DEEP_LINK,
            moduleId = moduleId,
            description = "Open an HTTPS or allowlisted app deep link directly via Android ACTION_VIEW.",
            params = listOf(
                ToolParamSpec("uri", "string", "Target deep link URI"),
                ToolParamSpec("packageName", "string", "Optional explicit target package", required = false)
            ),
            defaultRisk = ToolRiskLevel.SAFE
        ),
        ToolSpec(
            name = TOOL_LAUNCH_APP_INTENT,
            moduleId = moduleId,
            description = "Launch an app or direct Android Intent action without tapping home screen icons.",
            params = listOf(
                ToolParamSpec("action", "string", "Android Intent action (e.g. android.intent.action.MAIN)"),
                ToolParamSpec("packageName", "string", "Target package name", required = false),
                ToolParamSpec("uri", "string", "Optional data URI", required = false)
            ),
            defaultRisk = ToolRiskLevel.CHANGE
        ),
        ToolSpec(
            name = TOOL_CALL_WEBHOOK,
            moduleId = moduleId,
            description = "Call an authenticated HTTPS webhook endpoint directly.",
            params = listOf(
                ToolParamSpec("url", "string", "HTTPS webhook URL"),
                ToolParamSpec("method", "string", "HTTP method: GET, POST, or PUT"),
                ToolParamSpec("authKeyRef", "string", "Reference key for stored auth token"),
                ToolParamSpec("bodyJson", "string", "Optional JSON request body", required = false)
            ),
            defaultRisk = ToolRiskLevel.SEND
        )
    )

    override suspend fun run(
        name: String,
        args: Map<String, Any?>,
        context: ToolContext
    ): ToolResult = when (name) {
        TOOL_OPEN_DEEP_LINK -> handleOpenDeepLink(args)
        TOOL_LAUNCH_APP_INTENT -> handleLaunchAppIntent(args)
        TOOL_CALL_WEBHOOK -> handleCallWebhook(args, context)
        else -> ToolResult.error("UNKNOWN_TOOL", "Unknown Module K tool: $name")
    }

    private suspend fun handleOpenDeepLink(args: Map<String, Any?>): ToolResult {
        val rawUri = (args["uri"] as? String)?.trim().orEmpty()
        val targetPkg = (args["packageName"] as? String)?.trim()?.takeIf { it.isNotEmpty() }

        if (rawUri.isEmpty()) {
            return ToolResult.error("INVALID_URI", "Deep link URI cannot be blank.")
        }
        val parsed = runCatching { URI(rawUri) }.getOrNull()
            ?: return ToolResult.error("INVALID_URI", "Malformed deep link URI.")

        val scheme = parsed.scheme?.lowercase().orEmpty()
        if (scheme in BLOCKED_URI_SCHEMES || scheme.isBlank()) {
            return ToolResult.error("BLOCKED_URI_SCHEME", "URI scheme '$scheme' is blocked for safety.")
        }
        if (scheme == "http") {
            return ToolResult.error("INSECURE_URI_SCHEME", "Plaintext http:// deep links are rejected; use https://.")
        }

        if (targetPkg != null && isProtectedIdentifier(targetPkg)) {
            return ToolResult.error("PROTECTED_PACKAGE_BLOCKED", "Protected package '$targetPkg' cannot be launched.")
        }
        if (isProtectedIdentifier(rawUri)) {
            return ToolResult.error("PROTECTED_URI_BLOCKED", "Payment/banking/security deep link is blocked.")
        }

        val dispatched = intentDispatcher.dispatch(
            DirectIntentRequest(
                action = ACTION_VIEW,
                dataUri = rawUri,
                targetPackage = targetPkg
            )
        )
        return if (dispatched.launched) {
            ToolResult.ok(
                output = dispatched.detail,
                metadata = mapOf("mode" to "DEEP_LINK", "scheme" to scheme)
            )
        } else {
            ToolResult.error("INTENT_DISPATCH_FAILED", dispatched.detail)
        }
    }

    private suspend fun handleLaunchAppIntent(args: Map<String, Any?>): ToolResult {
        val action = (args["action"] as? String)?.trim().orEmpty()
        val targetPkg = (args["packageName"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        val dataUri = (args["uri"] as? String)?.trim()?.takeIf { it.isNotEmpty() }

        if (action.isEmpty()) {
            return ToolResult.error("INVALID_ACTION", "Intent action cannot be blank.")
        }
        if (action in BLOCKED_INTENT_ACTIONS) {
            return ToolResult.error("BLOCKED_INTENT_ACTION", "Intent action '$action' is hard-blocked.")
        }
        if (targetPkg != null && isProtectedIdentifier(targetPkg)) {
            return ToolResult.error("PROTECTED_PACKAGE_BLOCKED", "Protected package '$targetPkg' is blocked.")
        }
        if (dataUri != null && isProtectedIdentifier(dataUri)) {
            return ToolResult.error("PROTECTED_URI_BLOCKED", "Protected URI target is blocked.")
        }

        val dispatched = intentDispatcher.dispatch(
            DirectIntentRequest(
                action = action,
                dataUri = dataUri,
                targetPackage = targetPkg
            )
        )
        return if (dispatched.launched) {
            ToolResult.ok(
                output = dispatched.detail,
                metadata = mapOf("mode" to "DIRECT_INTENT", "action" to action)
            )
        } else {
            ToolResult.error("INTENT_DISPATCH_FAILED", dispatched.detail)
        }
    }

    private suspend fun handleCallWebhook(args: Map<String, Any?>, context: ToolContext): ToolResult {
        val url = (args["url"] as? String)?.trim().orEmpty()
        val method = (args["method"] as? String)?.trim()?.uppercase().orEmpty()
        val authKeyRef = (args["authKeyRef"] as? String)?.trim().orEmpty()
        val bodyJson = args["bodyJson"] as? String

        if (url.isEmpty() || !url.lowercase().startsWith("https://")) {
            return ToolResult.error("HTTPS_REQUIRED", "Webhook URL must use HTTPS.")
        }
        if (method !in ALLOWED_HTTP_METHODS) {
            return ToolResult.error("METHOD_NOT_ALLOWED", "Unsupported HTTP method '$method'.")
        }

        val uri = runCatching { URI(url) }.getOrNull()
            ?: return ToolResult.error("INVALID_URL", "Malformed webhook URL.")
        val host = uri.host?.lowercase().orEmpty()
        if (host.isBlank() || isPrivateOrLoopbackHost(host)) {
            return ToolResult.error("SSRF_HOST_BLOCKED", "Private/loopback webhook host '$host' is blocked.")
        }
        if (allowlistedWebhookHosts.isNotEmpty() && host !in allowlistedWebhookHosts) {
            return ToolResult.error("WEBHOOK_HOST_NOT_ALLOWLISTED", "Host '$host' is not in webhook allowlist.")
        }

        val authHeader = authProvider.resolveAuthHeader(authKeyRef)
            ?: return ToolResult.error("MISSING_WEBHOOK_AUTH", "No credentials found for authKeyRef '$authKeyRef'.")

        val baseRisk = if (method == "GET") {
            RiskDecision(RiskLevel.SAFE, "Read-only HTTPS GET webhook.", "WEBHOOK_GET", false)
        } else {
            RiskDecision(RiskLevel.WEAK_HINT, "Mutating HTTPS $method webhook.", "WEBHOOK_MUTATE", false)
        }
        val combined = RiskCombine.combine(guard = baseRisk, untrustedPromptTaint = context.untrustedInputTainted)
        val gate = ConfirmPolicyGate.decide(combinedRisk = combined, untrustedPromptTaint = context.untrustedInputTainted)
        if (gate.action != GateAction.ALLOW) {
            return ToolResult.error("WEBHOOK_CONFIRM_REQUIRED", gate.summary)
        }

        val headers = linkedMapOf(
            "Accept" to "application/json",
            authHeader.first to authHeader.second
        )
        if (bodyJson != null) {
            headers["Content-Type"] = "application/json"
        }

        val response = webhookClient.execute(
            WebhookHttpRequest(
                url = url,
                method = method,
                headers = headers,
                bodyJson = bodyJson
            )
        )
        return if (response.statusCode in 200..299) {
            ToolResult.ok(
                output = response.body,
                metadata = mapOf("statusCode" to response.statusCode.toString(), "host" to host),
                taintsSession = true
            )
        } else {
            ToolResult.error(
                errorCode = "WEBHOOK_HTTP_${response.statusCode}",
                message = response.body
            )
        }
    }

    fun isProtectedIdentifier(value: String): Boolean {
        val lower = value.lowercase()
        return PROTECTED_KEYWORDS.any { lower.contains(it) }
    }

    fun isPrivateOrLoopbackHost(host: String): Boolean {
        return host == "localhost" ||
            host == "127.0.0.1" ||
            host == "::1" ||
            host == "0.0.0.0" ||
            host.startsWith("10.") ||
            host.startsWith("192.168.") ||
            host.startsWith("169.254.") ||
            host.startsWith("172.16.") ||
            host.endsWith(".local")
    }

    companion object {
        const val TOOL_OPEN_DEEP_LINK = "open_deep_link"
        const val TOOL_LAUNCH_APP_INTENT = "launch_app_intent"
        const val TOOL_CALL_WEBHOOK = "call_authenticated_webhook"

        const val ACTION_VIEW = "android.intent.action.VIEW"

        val ALLOWED_HTTP_METHODS = setOf("GET", "POST", "PUT")

        val BLOCKED_URI_SCHEMES = setOf(
            "file", "content", "javascript", "data", "upi", "tel", "sms", "smsto", "intent"
        )

        val BLOCKED_INTENT_ACTIONS = setOf(
            "android.intent.action.CALL",
            "android.intent.action.DELETE",
            "android.intent.action.UNINSTALL_PACKAGE",
            "android.intent.action.INSTALL_PACKAGE",
            "android.app.action.ADD_DEVICE_ADMIN"
        )

        val PROTECTED_KEYWORDS = setOf(
            "upi", "paytm", "phonepe", "paisa", "npci", "bhim",
            "bank", "sbi", "hdfc", "icici", "axis", "kotak",
            "authenticator", "password", "packageinstaller"
        )
    }
}
