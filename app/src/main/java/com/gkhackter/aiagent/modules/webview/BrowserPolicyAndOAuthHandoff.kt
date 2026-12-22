package com.gkhackter.aiagent.modules.webview

import java.net.URI

enum class BrowserRouteAction {
    ALLOW_SUPERVISED_WEBVIEW,
    HANDOFF_CUSTOM_TAB_OAUTH,
    BLOCK_BANKING_DOMAIN,
    BLOCK_NOT_ALLOWLISTED,
    BLOCK_INVALID_URL
}

data class BrowserRouteDecision(
    val action: BrowserRouteAction,
    val host: String?,
    val reason: String
)

data class BrowserCookieWipeReport(
    val cookiesCleared: Boolean,
    val cacheCleared: Boolean,
    val historyCleared: Boolean,
    val timestampMs: Long
)

/**
 * PHASE 3 — STEP 32: Module E — Custom Tabs OAuth Handoff & Banking Blocklist Policy.
 *
 * Precedence:
 * 1. Invalid / non-HTTPS URLs -> `BLOCK_INVALID_URL`
 * 2. Immutable banking/UPI/payment blocklist (exact or subdomain) -> `BLOCK_BANKING_DOMAIN`
 * 3. OAuth / SSO sign-in endpoints -> `HANDOFF_CUSTOM_TAB_OAUTH` (never in embedded WebView)
 * 4. Domain allowlist (exact or subdomain) -> `ALLOW_SUPERVISED_WEBVIEW`
 * 5. Everything else -> `BLOCK_NOT_ALLOWLISTED`
 */
object BrowserDomainPolicy {

    val IMMUTABLE_BANKING_DOMAINS: Set<String> = setOf(
        "onlinesbi.sbi",
        "sbi.co.in",
        "hdfcbank.com",
        "icicibank.com",
        "axisbank.com",
        "kotak.com",
        "pnbindia.in",
        "bankofbaroda.in",
        "paytm.com",
        "phonepe.com",
        "pay.google.com",
        "npci.org.in",
        "bhimupi.org.in",
        "razorpay.com",
        "stripe.com",
        "paypal.com"
    )

    private val oauthHosts: Set<String> = setOf(
        "accounts.google.com",
        "login.microsoftonline.com",
        "appleid.apple.com"
    )

    private val oauthPathMarkers: List<String> = listOf(
        "/oauth",
        "/login/oauth",
        "/authorize",
        "/signin-oidc"
    )

    fun evaluate(rawUrl: String, allowedDomains: Set<String>): BrowserRouteDecision {
        val uri = try {
            URI(rawUrl.trim())
        } catch (_: Exception) {
            return BrowserRouteDecision(BrowserRouteAction.BLOCK_INVALID_URL, null, "Malformed URL.")
        }

        val scheme = uri.scheme?.lowercase()
        val host = uri.host?.lowercase()
        if (scheme != "https" || host.isNullOrBlank()) {
            return BrowserRouteDecision(
                BrowserRouteAction.BLOCK_INVALID_URL,
                host,
                "Only HTTPS URLs with a valid host are allowed."
            )
        }

        if (IMMUTABLE_BANKING_DOMAINS.any { matchesDomain(host, it) }) {
            return BrowserRouteDecision(
                BrowserRouteAction.BLOCK_BANKING_DOMAIN,
                host,
                "Blocked immutable banking/UPI/payment domain '$host'."
            )
        }

        val path = uri.path?.lowercase().orEmpty()
        if (oauthHosts.any { matchesDomain(host, it) } || oauthPathMarkers.any { path.contains(it) }) {
            return BrowserRouteDecision(
                BrowserRouteAction.HANDOFF_CUSTOM_TAB_OAUTH,
                host,
                "OAuth/sign-in handed off to system Custom Tab for '$host'."
            )
        }

        val normalizedAllow = allowedDomains.map { it.trim().lowercase().removePrefix("https://").removePrefix("http://").substringBefore("/") }
            .filter { it.isNotEmpty() }
        if (normalizedAllow.any { matchesDomain(host, it) }) {
            return BrowserRouteDecision(
                BrowserRouteAction.ALLOW_SUPERVISED_WEBVIEW,
                host,
                "Allowed inside hardened supervised WebView for '$host'."
            )
        }

        return BrowserRouteDecision(
            BrowserRouteAction.BLOCK_NOT_ALLOWLISTED,
            host,
            "Domain '$host' is not on the supervised allowlist."
        )
    }

    private fun matchesDomain(host: String, domain: String): Boolean =
        host == domain || host.endsWith(".$domain")
}
