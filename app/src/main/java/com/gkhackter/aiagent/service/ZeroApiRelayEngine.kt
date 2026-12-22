package com.gkhackter.aiagent.service

import com.gkhackter.aiagent.core.database.OsRelayRuleEntity
import java.security.MessageDigest

/**
 * Raw local notification or accessibility event passed to [ZeroApiRelayEngine].
 */
data class IncomingRelayEvent(
    val packageName: String,
    val title: String,
    val body: String,
    val timestampMs: Long
)

/**
 * Decision produced for a single event against a single [OsRelayRuleEntity].
 */
data class RelayEvaluationResult(
    val shouldFire: Boolean,
    val ruleId: Long,
    val ruleName: String,
    val dedupeHash: String,
    val reason: String
)

/**
 * Persistent state store interface for cooldowns, dedupe hashes, and sliding hourly burst counts.
 * Backed by SQLite in production and in-memory maps in pure-JVM contract tests.
 */
interface RelayStateStore {
    fun getLastFiredAtMs(ruleId: Long): Long
    fun recordFired(ruleId: Long, dedupeHash: String, timestampMs: Long)
    fun hasRecentDedupeHash(dedupeHash: String, nowMs: Long, windowMs: Long): Boolean
    fun countFiredInWindow(ruleId: Long, nowMs: Long, windowMs: Long): Int
}

/**
 * Default in-memory implementation of [RelayStateStore] for testing and lightweight sessions.
 */
class InMemoryRelayStateStore : RelayStateStore {
    private val lastFired = mutableMapOf<Long, Long>()
    private val firedHistory = mutableMapOf<Long, MutableList<Long>>()
    private val dedupeTimestamps = mutableMapOf<String, Long>()

    override fun getLastFiredAtMs(ruleId: Long): Long = lastFired[ruleId] ?: 0L

    override fun recordFired(ruleId: Long, dedupeHash: String, timestampMs: Long) {
        lastFired[ruleId] = timestampMs
        firedHistory.getOrPut(ruleId) { mutableListOf() }.add(timestampMs)
        dedupeTimestamps[dedupeHash] = timestampMs
    }

    override fun hasRecentDedupeHash(dedupeHash: String, nowMs: Long, windowMs: Long): Boolean {
        val seenAt = dedupeTimestamps[dedupeHash] ?: return false
        return (nowMs - seenAt) in 0 until windowMs
    }

    override fun countFiredInWindow(ruleId: Long, nowMs: Long, windowMs: Long): Int {
        val list = firedHistory[ruleId] ?: return 0
        val cutoff = nowMs - windowMs
        return list.count { it > cutoff && it <= nowMs }
    }
}

/**
 * Ultra-strict 0-API local Notification/Event Background Relay evaluator (Step 49).
 *
 * Security & reliability gates executed strictly in order:
 * 1. Rule enabled check
 * 2. Hard protected-package blocklist (UPI/Banking/OTP/Password)
 * 3. Package allowlist check
 * 4. Literal or safe Regex pattern match
 * 5. SHA-256 dedupe hash suppression window
 * 6. SQLite cooldown check (`cooldownMs`)
 * 7. Sliding 1-hour burst cap (`maxPerHour`)
 */
class ZeroApiRelayEngine(
    private val stateStore: RelayStateStore,
    val dedupeWindowMs: Long = DEFAULT_DEDUPE_WINDOW_MS,
    private val protectedPackageKeywords: Set<String> = DEFAULT_PROTECTED_KEYWORDS
) {

    fun evaluate(event: IncomingRelayEvent, rules: List<OsRelayRuleEntity>): List<RelayEvaluationResult> {
        val results = mutableListOf<RelayEvaluationResult>()
        val combinedText = "${event.title}\n${event.body}".trim()

        for (rule in rules) {
            val hash = computeDedupeHash(rule.ruleId, event.packageName, event.title, event.body)

            if (!rule.isEnabled) {
                results.add(RelayEvaluationResult(false, rule.ruleId, rule.name, hash, "RULE_DISABLED"))
                continue
            }

            if (isProtectedPackage(event.packageName)) {
                results.add(RelayEvaluationResult(false, rule.ruleId, rule.name, hash, "PROTECTED_PACKAGE_BLOCKED"))
                continue
            }

            if (!isPackageAllowed(event.packageName, rule.packageAllowlist)) {
                results.add(RelayEvaluationResult(false, rule.ruleId, rule.name, hash, "PACKAGE_NOT_ALLOWLISTED"))
                continue
            }

            if (!matchesPattern(combinedText, rule.pattern, rule.isRegex)) {
                results.add(RelayEvaluationResult(false, rule.ruleId, rule.name, hash, "PATTERN_NO_MATCH"))
                continue
            }

            if (stateStore.hasRecentDedupeHash(hash, event.timestampMs, dedupeWindowMs)) {
                results.add(RelayEvaluationResult(false, rule.ruleId, rule.name, hash, "DUPLICATE_HASH_SUPPRESSED"))
                continue
            }

            val lastFiredAt = maxOf(rule.lastFiredAtMs, stateStore.getLastFiredAtMs(rule.ruleId))
            if (lastFiredAt > 0L && (event.timestampMs - lastFiredAt) < rule.cooldownMs) {
                results.add(RelayEvaluationResult(false, rule.ruleId, rule.name, hash, "COOLDOWN_ACTIVE"))
                continue
            }

            val hourlyCount = stateStore.countFiredInWindow(rule.ruleId, event.timestampMs, ONE_HOUR_MS)
            if (hourlyCount >= rule.maxPerHour) {
                results.add(RelayEvaluationResult(false, rule.ruleId, rule.name, hash, "HOURLY_BURST_CAP_REACHED"))
                continue
            }

            stateStore.recordFired(rule.ruleId, hash, event.timestampMs)
            results.add(RelayEvaluationResult(true, rule.ruleId, rule.name, hash, "FIRED_ZERO_API"))
        }

        return results
    }

    fun isProtectedPackage(packageName: String): Boolean {
        val lower = packageName.trim().lowercase()
        if (lower.isBlank()) return true
        return protectedPackageKeywords.any { lower.contains(it) }
    }

    fun isPackageAllowed(packageName: String, allowlistCsv: String): Boolean {
        val target = packageName.trim().lowercase()
        if (target.isBlank() || allowlistCsv.isBlank()) return false
        return allowlistCsv.split(",")
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .any { allowed -> target == allowed || target.startsWith("$allowed.") }
    }

    fun matchesPattern(text: String, pattern: String, isRegex: Boolean): Boolean {
        if (pattern.isBlank() || text.isBlank()) return false
        return if (isRegex) {
            try {
                Regex(pattern, setOf(RegexOption.IGNORE_CASE)).containsMatchIn(text)
            } catch (_: Exception) {
                false
            }
        } else {
            text.contains(pattern, ignoreCase = true)
        }
    }

    fun computeDedupeHash(ruleId: Long, packageName: String, title: String, body: String): String {
        val normalized = "$ruleId|${packageName.trim().lowercase()}|${title.trim()}|${body.trim()}"
        val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val ONE_HOUR_MS: Long = 60L * 60L * 1000L
        const val DEFAULT_DEDUPE_WINDOW_MS: Long = 60_000L // 60 seconds

        val DEFAULT_PROTECTED_KEYWORDS: Set<String> = setOf(
            "upi", "paytm", "phonepe", "paisa", "npci", "bhim",
            "bank", "sbi", "hdfc", "icici", "axis", "kotak",
            "authenticator", "password", "keyguard"
        )
    }
}
