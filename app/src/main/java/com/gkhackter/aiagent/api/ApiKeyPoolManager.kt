package com.gkhackter.aiagent.api

import com.gkhackter.aiagent.agent.AgentRuntimeState
import com.gkhackter.aiagent.security.ApiKeyEntry
import com.gkhackter.aiagent.security.SecurePreferences
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

enum class ApiKeyHealth {
    ACTIVE,
    READY,
    COOLDOWN,
    AUTH_ERROR,
    DISABLED
}

data class ApiKeyStatusSnapshot(
    val id: String,
    val label: String,
    val maskedSuffix: String,
    val health: ApiKeyHealth,
    val cooldownRemainingSec: Int = 0,
    val lastError: String = ""
)

/**
 * Thread-safe Multi-Account API Key Pool & Automatic Failover Rotation Manager.
 * Designed for users with multiple legitimate paid/subscription Gemini API keys (3+ accounts).
 * Automatically rotates on HTTP/WebSocket 429 (quota/rate limit), 401/403 (auth), or 5xx/1011 errors.
 */
class ApiKeyPoolManager(private val prefs: SecurePreferences) {

    private val cooldownUntilMs = ConcurrentHashMap<String, Long>()
    private val authFailedKeys = ConcurrentHashMap<String, String>()
    private val consecutiveFailures = ConcurrentHashMap<String, Int>()
    private val lastErrors = ConcurrentHashMap<String, String>()
    private val cursor = AtomicInteger(0)

    @Volatile
    private var activeKeyId: String? = null

    fun selectActiveKey(): ApiKeyEntry? {
        val enabledKeys = prefs.getApiKeyPool().filter { it.enabled && it.apiKey.isNotBlank() }
        if (enabledKeys.isEmpty()) return null

        val now = System.currentTimeMillis()
        val start = Math.floorMod(cursor.get(), enabledKeys.size)

        // Pass 1: healthy key (neither auth-failed nor in cooldown)
        for (offset in enabledKeys.indices) {
            val candidate = enabledKeys[(start + offset) % enabledKeys.size]
            val isAuthDead = authFailedKeys.containsKey(candidate.id)
            val until = cooldownUntilMs[candidate.id] ?: 0L
            if (!isAuthDead && until <= now) {
                activeKeyId = candidate.id
                AgentRuntimeState.setActiveKeyLabel(candidate.label)
                return candidate
            }
        }

        // Pass 2: if all non-auth-dead keys are in temporary cooldown, pick the one expiring soonest
        val nonDead = enabledKeys.filterNot { authFailedKeys.containsKey(it.id) }
        val soonest = nonDead.minByOrNull { cooldownUntilMs[it.id] ?: 0L }
        if (soonest != null) {
            activeKeyId = soonest.id
            AgentRuntimeState.setActiveKeyLabel("${soonest.label} (Cooldown)")
            return soonest
        }

        return null
    }

    fun markKeySuccess(keyId: String?) {
        if (keyId.isNullOrBlank()) return
        consecutiveFailures.remove(keyId)
        cooldownUntilMs.remove(keyId)
        authFailedKeys.remove(keyId)
        lastErrors.remove(keyId)
        activeKeyId = keyId
        val label = prefs.getApiKeyPool().firstOrNull { it.id == keyId }?.label ?: ""
        if (label.isNotBlank()) {
            AgentRuntimeState.setActiveKeyLabel(label)
        }
    }

    /**
     * Records a failure for [keyId], applies appropriate cooldown, and advances rotation cursor
     * so the next call to [selectActiveKey] immediately switches to the next healthy account.
     */
    fun markKeyFailed(keyId: String?, statusCode: Int, reason: String = "") {
        if (keyId.isNullOrBlank()) return
        val now = System.currentTimeMillis()
        val hits = (consecutiveFailures[keyId] ?: 0) + 1
        consecutiveFailures[keyId] = hits
        lastErrors[keyId] = reason.ifBlank { "HTTP/WS $statusCode" }

        when (statusCode) {
            401, 403 -> {
                authFailedKeys[keyId] = lastErrors[keyId] ?: "Auth Error ($statusCode)"
            }
            429 -> {
                val backoffMs = (BASE_429_COOLDOWN_MS shl (hits - 1).coerceAtMost(3))
                    .coerceAtMost(MAX_429_COOLDOWN_MS)
                cooldownUntilMs[keyId] = now + backoffMs
            }
            else -> {
                cooldownUntilMs[keyId] = now + TRANSIENT_COOLDOWN_MS
            }
        }
        cursor.incrementAndGet()
    }

    fun hasAnyUsableKey(): Boolean {
        val enabledKeys = prefs.getApiKeyPool().filter { it.enabled && it.apiKey.isNotBlank() }
        return enabledKeys.any { !authFailedKeys.containsKey(it.id) }
    }

    fun resetKeyHealth(keyId: String? = null) {
        if (keyId == null) {
            cooldownUntilMs.clear()
            authFailedKeys.clear()
            consecutiveFailures.clear()
            lastErrors.clear()
        } else {
            cooldownUntilMs.remove(keyId)
            authFailedKeys.remove(keyId)
            consecutiveFailures.remove(keyId)
            lastErrors.remove(keyId)
        }
    }

    fun getStatusSnapshot(): List<ApiKeyStatusSnapshot> {
        val now = System.currentTimeMillis()
        return prefs.getApiKeyPool().map { entry ->
            val suffix = if (entry.apiKey.length >= 4) "••••${entry.apiKey.takeLast(4)}" else "••••"
            val until = cooldownUntilMs[entry.id] ?: 0L
            val health = when {
                !entry.enabled -> ApiKeyHealth.DISABLED
                authFailedKeys.containsKey(entry.id) -> ApiKeyHealth.AUTH_ERROR
                until > now -> ApiKeyHealth.COOLDOWN
                entry.id == activeKeyId -> ApiKeyHealth.ACTIVE
                else -> ApiKeyHealth.READY
            }
            val remainingSec = if (until > now) ((until - now) / 1000L).toInt() else 0
            ApiKeyStatusSnapshot(
                id = entry.id,
                label = entry.label,
                maskedSuffix = suffix,
                health = health,
                cooldownRemainingSec = remainingSec,
                lastError = lastErrors[entry.id] ?: ""
            )
        }
    }

    companion object {
        private const val BASE_429_COOLDOWN_MS = 120_000L
        private const val MAX_429_COOLDOWN_MS = 15 * 60_000L
        private const val TRANSIENT_COOLDOWN_MS = 60_000L
    }
}
