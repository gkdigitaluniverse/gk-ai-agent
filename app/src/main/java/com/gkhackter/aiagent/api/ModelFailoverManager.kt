package com.gkhackter.aiagent.api

import com.gkhackter.aiagent.security.SecurePreferences
import java.util.concurrent.ConcurrentHashMap

/**
 * Manages lawful single-project model failover across editable model IDs.
 * Live chain default (Unlimited RPD free tier): gemini-2.5-flash-native-audio-preview-12-2025 -> gemini-2.5-flash-native-audio-dialog (1M TPM) -> gemini-3.8-live -> gemini-4-live -> gemini-3-flash-live -> gemini-3.8-live-extended-thinking
 * Planner chain default (high RPD free tier): gemma-4-31b (14.4K RPD) -> gemma-4-26b (14.4K RPD) -> gemini-3.5-flash-lite -> gemini-3.1-flash-lite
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
