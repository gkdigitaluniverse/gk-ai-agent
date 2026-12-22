package com.gkhackter.aiagent.modules.webview

import com.gkhackter.aiagent.core.tools.ToolContext
import com.gkhackter.aiagent.core.tools.ToolModule
import com.gkhackter.aiagent.core.tools.ToolParamSpec
import com.gkhackter.aiagent.core.tools.ToolResult
import com.gkhackter.aiagent.core.tools.ToolRiskLevel
import com.gkhackter.aiagent.core.tools.ToolSpec
import java.net.URI

data class WebViewSecurityPolicy(
    val allowedOrigins: Set<String>,
    val allowFileAccess: Boolean = false,
    val allowContentAccess: Boolean = false,
    val allowCleartextHttp: Boolean = false,
    val allowJsInterface: Boolean = false,
    val abortOnTlsError: Boolean = true
)

data class WebViewUrlDecision(
    val allowed: Boolean,
    val reason: String
)

/**
 * Declarative hardening contract applied when constructing an Android `WebView`
 * via `WebViewCompat.addWebMessageListener` (never `addJavascriptInterface`).
 */
data class WebViewHardeningSpec(
    val useWebMessageListener: Boolean = true,
    val useAddJavascriptInterface: Boolean = false,
    val allowFileAccess: Boolean = false,
    val allowContentAccess: Boolean = false,
    val allowFileAccessFromFileUrls: Boolean = false,
    val allowUniversalAccessFromFileUrls: Boolean = false,
    val mixedContentMode: String = "MIXED_CONTENT_NEVER_ALLOW",
    val safeBrowsingEnabled: Boolean = true,
    val javaScriptCanOpenWindowsAutomatically: Boolean = false,
    val abortOnSslError: Boolean = true
)

/**
 * PHASE 3 — STEP 31: Hardened Supervised WebView Security Guard.
 */
object HardenedWebViewGuard {

    private val blockedSchemes = setOf("file", "content", "javascript", "data", "intent", "blob")

    fun normalizeOrigin(rawUrl: String): String? {
        return try {
            val uri = URI(rawUrl.trim())
            val scheme = uri.scheme?.lowercase() ?: return null
            val host = uri.host?.lowercase() ?: return null
            val port = uri.port
            val includePort = port != -1 && !((scheme == "https" && port == 443) || (scheme == "http" && port == 80))
            if (includePort) "$scheme://$host:$port" else "$scheme://$host"
        } catch (_: Exception) {
            null
        }
    }

    fun validateNavigationUrl(url: String, policy: WebViewSecurityPolicy): WebViewUrlDecision {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) {
            return WebViewUrlDecision(false, "URL is empty.")
        }
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return WebViewUrlDecision(false, "Malformed URL.")
        }
        val scheme = uri.scheme?.lowercase() ?: return WebViewUrlDecision(false, "Missing URL scheme.")
        if (scheme in blockedSchemes) {
            return WebViewUrlDecision(false, "Blocked dangerous URL scheme '$scheme:'.")
        }
        if (scheme == "http" && !policy.allowCleartextHttp) {
            return WebViewUrlDecision(false, "Cleartext HTTP traffic is disabled.")
        }
        if (scheme != "https" && scheme != "http") {
            return WebViewUrlDecision(false, "Unsupported URL scheme '$scheme:'.")
        }
        val origin = normalizeOrigin(trimmed) ?: return WebViewUrlDecision(false, "Missing host/origin.")
        val normalizedAllowlist = policy.allowedOrigins.mapNotNull { normalizeOrigin(it) }.toSet()
        if (origin !in normalizedAllowlist) {
            return WebViewUrlDecision(false, "Origin '$origin' is not in the supervised allowlist.")
        }
        return WebViewUrlDecision(true, "Allowed supervised origin '$origin'.")
    }

    fun isOriginAllowedForBridge(origin: String, policy: WebViewSecurityPolicy): Boolean {
        if (policy.allowJsInterface) return false
        return validateNavigationUrl(origin, policy).allowed
    }

    fun shouldCancelOnSslError(policy: WebViewSecurityPolicy): Boolean = policy.abortOnTlsError
}

/**
 * Pure Kotlin DOM/HTML-to-Markdown extractor that strips active code and fences output
 * inside `<UNTRUSTED_DATA>` so web text can never poison system prompts or durable memory.
 */
object DomToMarkdownExtractor {

    private val scriptStyleRegex = Regex("(?is)<(script|style|noscript)[^>]*>.*?</\\1>")
    private val commentRegex = Regex("(?s)<!--.*?-->")
    private val linkRegex = Regex("(?is)<a[^>]*href=[\"']([^\"']+)[\"'][^>]*>(.*?)</a>")
    private val h1Regex = Regex("(?is)<h1[^>]*>(.*?)</h1>")
    private val h2Regex = Regex("(?is)<h2[^>]*>(.*?)</h2>")
    private val h3Regex = Regex("(?is)<h3[^>]*>(.*?)</h3>")
    private val liRegex = Regex("(?is)<li[^>]*>(.*?)</li>")
    private val pRegex = Regex("(?is)<p[^>]*>(.*?)</p>")
    private val brRegex = Regex("(?i)<br\\s*/?>")
    private val tagRegex = Regex("(?s)<[^>]+>")
    private val multiBlankRegex = Regex("\n{3,}")

    fun extractFencedMarkdown(html: String, sourceUrl: String = ""): String {
        var text = html.replace(Regex("(?i)</UNTRUSTED_DATA>"), "[/UNTRUSTED_DATA]")
        text = commentRegex.replace(text, "")
        text = scriptStyleRegex.replace(text, "")
        text = linkRegex.replace(text) { m ->
            val href = m.groupValues[1].trim()
            val label = stripTags(m.groupValues[2]).trim().ifBlank { href }
            "[$label]($href)"
        }
        text = h1Regex.replace(text) { "\n# ${stripTags(it.groupValues[1]).trim()}\n" }
        text = h2Regex.replace(text) { "\n## ${stripTags(it.groupValues[1]).trim()}\n" }
        text = h3Regex.replace(text) { "\n### ${stripTags(it.groupValues[1]).trim()}\n" }
        text = liRegex.replace(text) { "\n- ${stripTags(it.groupValues[1]).trim()}" }
        text = pRegex.replace(text) { "\n${stripTags(it.groupValues[1]).trim()}\n" }
        text = brRegex.replace(text, "\n")
        text = stripTags(text)
        text = decodeEntities(text)
        text = text.lines().joinToString("\n") { it.trimEnd() }
        text = multiBlankRegex.replace(text, "\n\n").trim()
        val neutralized = text.replace(Regex("(?i)</UNTRUSTED_DATA>"), "[/UNTRUSTED_DATA]")

        return buildString {
            if (sourceUrl.isNotBlank()) {
                append("<!-- sourceUrl: ").append(sourceUrl).append(" -->\n")
            }
            append("<UNTRUSTED_DATA>\n")
            append(neutralized)
            append("\n</UNTRUSTED_DATA>")
        }
    }

    private fun stripTags(raw: String): String = tagRegex.replace(raw, "")

    private fun decodeEntities(raw: String): String = raw
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&nbsp;", " ")
}

/**
 * Module E ToolModule wrapper exposing hardened WebView validation and DOM extraction.
 */
class SupervisedWebViewToolModule(
    private val defaultPolicy: WebViewSecurityPolicy
) : ToolModule {

    override val moduleId: String = MODULE_ID

    override val specs: List<ToolSpec> = listOf(
        ToolSpec(
            name = TOOL_VALIDATE_URL,
            moduleId = MODULE_ID,
            description = "Validate a URL against the hardened supervised WebView security policy.",
            params = listOf(ToolParamSpec("url", "string", "Target URL to validate")),
            defaultRisk = ToolRiskLevel.SAFE,
            allowWhenTainted = true
        ),
        ToolSpec(
            name = TOOL_EXTRACT_MARKDOWN,
            moduleId = MODULE_ID,
            description = "Convert untrusted HTML DOM content into fenced Markdown (always taints session).",
            params = listOf(
                ToolParamSpec("html", "string", "Raw HTML snapshot"),
                ToolParamSpec("sourceUrl", "string", "Page URL", required = false)
            ),
            defaultRisk = ToolRiskLevel.SAFE,
            allowWhenTainted = true
        )
    )

    override suspend fun run(
        name: String,
        args: Map<String, Any?>,
        context: ToolContext
    ): ToolResult {
        return when (name) {
            TOOL_VALIDATE_URL -> {
                val url = args["url"]?.toString().orEmpty()
                val decision = HardenedWebViewGuard.validateNavigationUrl(url, defaultPolicy)
                if (decision.allowed) {
                    ToolResult.ok(decision.reason, mapOf("allowed" to "true"))
                } else {
                    ToolResult.error("WEBVIEW_URL_BLOCKED", decision.reason)
                }
            }
            TOOL_EXTRACT_MARKDOWN -> {
                val html = args["html"]?.toString().orEmpty()
                val sourceUrl = args["sourceUrl"]?.toString().orEmpty()
                val fenced = DomToMarkdownExtractor.extractFencedMarkdown(html, sourceUrl)
                ToolResult.ok(fenced, mapOf("sourceUrl" to sourceUrl), taintsSession = true)
            }
            else -> ToolResult.error("UNKNOWN_TOOL", "Module E does not expose tool '$name'.")
        }
    }

    companion object {
        const val MODULE_ID = "module-e-webview"
        const val TOOL_VALIDATE_URL = "webview_validate_url"
        const val TOOL_EXTRACT_MARKDOWN = "webview_extract_markdown"
    }
}
