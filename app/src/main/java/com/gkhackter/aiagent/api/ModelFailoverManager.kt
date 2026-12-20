package com.gkhackter.aiagent.api

import com.gkhackter.aiagent.security.SecurePreferences
import java.util.concurrent.ConcurrentHashMap

/**
 * Manages lawful single-project model failover across editable model IDs.
 * Live chain default: gemini-2.5-flash-native-audio-preview-12-2025 -> gemini-4-live -> gemini-3.8-live -> gemini-live-1
 * Planner chain default: gemini-3.5-flash-lite -> gemini-3.1-flash-lite -> gemini-helium
 */
class ModelFailoverManager(
    private val prefs: SecurePreferences,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val cooldownUntilMs = ConcurrentHashMap<String, Long>()
    private var totalTokensUsed: Long = 0L

    fun selectLiveModel(): String {
        val candidates = prefs.getLiveModels()
        return pickFirstAvailable(candidates)
    }

    fun selectPlannerModel(): String {
        val candidates = prefs.getPlannerModels()
        return pickFirstAvailable(candidates)
    }

    fun markModelRateLimitedOrFailed(modelId: String, cooldownMs: Long = DEFAULT_COOLDOWN_MS) {
        cooldownUntilMs[modelId] = clockMs() + cooldownMs
    }

    fun clearCooldown(modelId: String) {
        cooldownUntilMs.remove(modelId)
    }

    fun recordTokenUsage(tokens: Long) {
        if (tokens > 0) {
            totalTokensUsed += tokens
        }
    }

    fun getTotalTokensUsed(): Long = totalTokensUsed

    private fun pickFirstAvailable(candidates: List<String>): String {
        if (candidates.isEmpty()) return SecurePreferences.DEFAULT_LIVE_MODELS.substringBefore(",")
        val now = clockMs()
        val available = candidates.firstOrNull { (cooldownUntilMs[it] ?: 0L) <= now }
        return available ?: candidates.first()
    }

    companion object {
        const val DEFAULT_COOLDOWN_MS = 120_000L
    }
}
