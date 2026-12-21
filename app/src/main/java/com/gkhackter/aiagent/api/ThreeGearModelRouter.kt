package com.gkhackter.aiagent.api

import com.gkhackter.aiagent.security.SecurePreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

enum class ModelGear(val label: String, val thinkingEnabled: Boolean) {
    GEAR_1_FAST_CLICKER("Gear 1 • Fast Clicker", false),
    GEAR_2_DEEP_CODER("Gear 2 • Deep Coder", true),
    GEAR_3_LIVE_VOICE("Gear 3 • Live Voice", false)
}

data class ModelVerificationReport(
    val success: Boolean,
    val verifiedModels: Set<String>,
    val gear1Active: List<String>,
    val gear2Active: List<String>,
    val gear3Active: List<String>,
    val message: String,
    val statusCode: Int = 200
)

/**
 * GK v5.0 Step 1 — 3-Gear Model Router + /v1beta/models Auto-Verify + Zero 2.5 Enforcement:
 * - Gear 1 (Fast Clicker, Thinking OFF): gemma-4-26b-a4b-it <-> gemma-4-31b-it round-robin rotation
 *   (32K TPM combined, 28.8K RPD).
 * - Gear 2 (Deep Coder / Kaggle / Website / Report, Thinking ON):
 *   gemini-3.5-flash-lite -> gemini-3.1-flash-lite (250K TPM, 1,000 RPD) -> gemma-4-31b-it.
 * - Gear 3 (Live Voice Companion, Unlimited RPD):
 *   gemini-4-live -> gemini-3.8-live -> gemini-3-flash-live -> gemini-3.8-live-extended-thinking.
 * - ZERO 2.5: Any model containing "2.5" is permanently blocked from selection or persistence.
 */
class ThreeGearModelRouter(
    private val prefs: SecurePreferences,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()
) {
    private val cooldownUntilMs = ConcurrentHashMap<String, Long>()
    private val verifiedLiveModels = ConcurrentHashMap.newKeySet<String>()
    private val gear1RotationCursor = AtomicInteger(0)

    @Volatile
    private var totalTokensUsed: Long = 0L

    @Volatile
    private var lastVerifiedEpochMs: Long = 0L

    fun selectModel(gear: ModelGear): String {
        val rawCandidates = when (gear) {
            ModelGear.GEAR_1_FAST_CLICKER -> prefs.getGear1FastClickerModels()
            ModelGear.GEAR_2_DEEP_CODER -> prefs.getGear2DeepCoderModels()
            ModelGear.GEAR_3_LIVE_VOICE -> prefs.getGear3LiveVoiceModels()
        }
        val cleanCandidates = sanitizeModelList(rawCandidates, defaultChainFor(gear))
        val prioritized = prioritizeVerified(cleanCandidates)

        return when (gear) {
            ModelGear.GEAR_1_FAST_CLICKER -> pickRoundRobinAvailable(prioritized)
            ModelGear.GEAR_2_DEEP_CODER,
            ModelGear.GEAR_3_LIVE_VOICE -> pickFirstAvailable(prioritized)
        }
    }

    fun selectGear1FastClicker(): String = selectModel(ModelGear.GEAR_1_FAST_CLICKER)
    fun selectGear2DeepCoder(): String = selectModel(ModelGear.GEAR_2_DEEP_CODER)
    fun selectGear3LiveVoice(): String = selectModel(ModelGear.GEAR_3_LIVE_VOICE)

    /**
     * Automatically classifies a user/agent prompt into Gear 1 (Fast UI Clicker)
     * vs Gear 2 (Deep Coder / Kaggle / Website / Report / Strategy).
     */
    fun classifyTaskGear(prompt: String): ModelGear {
        val lower = prompt.lowercase()
        val deepKeywords = listOf(
            "code", "kotlin", "python", "kaggle", "notebook", "website", "html", "css",
            "javascript", "react", "supabase", "sql", "report", "analytics", "analyze",
            "analysis", "plan", "architecture", "script", "debug", "refactor", "build",
            "कोड", "रिपोर्ट", "विश्लेषण", "वेबसाइट", "प्लान", "स्क्रिप्ट"
        )
        return if (deepKeywords.any { lower.contains(it) } || prompt.length > 260) {
            ModelGear.GEAR_2_DEEP_CODER
        } else {
            ModelGear.GEAR_1_FAST_CLICKER
        }
    }

    fun markModelRateLimitedOrFailed(modelId: String, cooldownMs: Long = DEFAULT_COOLDOWN_MS) {
        if (modelId.isNotBlank()) {
            cooldownUntilMs[modelId] = clockMs() + cooldownMs
        }
    }

    fun clearCooldown(modelId: String) {
        cooldownUntilMs.remove(modelId)
    }

    fun recordTokenUsage(tokens: Long) {
        if (tokens > 0) totalTokensUsed += tokens
    }

    fun getTotalTokensUsed(): Long = totalTokensUsed

    fun getVerifiedModels(): Set<String> = verifiedLiveModels.toSet()

    fun setVerifiedModelsForTest(models: Set<String>) {
        verifiedLiveModels.clear()
        verifiedLiveModels.addAll(models.filterNot { isForbiddenModel(it) })
        lastVerifiedEpochMs = clockMs()
    }

    /**
     * Queries official Gemini `/v1beta/models` endpoint to auto-verify which Gear 1/2/3
     * models are live on the user's API key. Never admits any 2.5 model.
     */
    suspend fun autoVerifyModels(apiKey: String): ModelVerificationReport = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext ModelVerificationReport(
                success = false,
                verifiedModels = emptySet(),
                gear1Active = emptyList(),
                gear2Active = emptyList(),
                gear3Active = emptyList(),
                message = "कृपया पहले Gemini API Key दर्ज करें।",
                statusCode = 0
            )
        }
        val url = "https://generativelanguage.googleapis.com/v1beta/models?key=$apiKey&pageSize=200"
        val req = Request.Builder().url(url).get().build()
        try {
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext ModelVerificationReport(
                        success = false,
                        verifiedModels = emptySet(),
                        gear1Active = emptyList(),
                        gear2Active = emptyList(),
                        gear3Active = emptyList(),
                        message = "मॉडल वेरिफिकेशन विफल (HTTP ${resp.code})",
                        statusCode = resp.code
                    )
                }
                val parsedIds = parseModelIdsFromV1BetaResponse(raw)
                verifiedLiveModels.clear()
                verifiedLiveModels.addAll(parsedIds)
                lastVerifiedEpochMs = clockMs()

                val g1 = prefs.getGear1FastClickerModels().filter { it in parsedIds }
                val g2 = prefs.getGear2DeepCoderModels().filter { it in parsedIds }
                val g3 = prefs.getGear3LiveVoiceModels().filter { it in parsedIds }

                ModelVerificationReport(
                    success = true,
                    verifiedModels = parsedIds,
                    gear1Active = g1.ifEmpty { DEFAULT_GEAR_1_MODELS },
                    gear2Active = g2.ifEmpty { DEFAULT_GEAR_2_MODELS },
                    gear3Active = g3.ifEmpty { DEFAULT_GEAR_3_MODELS },
                    message = "3-Gear Auto-Verify सफल: ${parsedIds.size} मॉडल लाइव (G1:${g1.size}, G2:${g2.size}, G3:${g3.size})",
                    statusCode = resp.code
                )
            }
        } catch (t: Throwable) {
            ModelVerificationReport(
                success = false,
                verifiedModels = emptySet(),
                gear1Active = emptyList(),
                gear2Active = emptyList(),
                gear3Active = emptyList(),
                message = "नेटवर्क त्रुटि: ${t.message ?: "अज्ञात"}",
                statusCode = -1
            )
        }
    }

    private fun prioritizeVerified(candidates: List<String>): List<String> {
        if (verifiedLiveModels.isEmpty()) return candidates
        val verified = candidates.filter { it in verifiedLiveModels }
        val unverified = candidates.filterNot { it in verifiedLiveModels }
        return if (verified.isNotEmpty()) verified + unverified else candidates
    }

    private fun pickRoundRobinAvailable(candidates: List<String>): String {
        val now = clockMs()
        val size = candidates.size
        if (size == 0) return DEFAULT_GEAR_1_MODELS.first()
        val start = Math.floorMod(gear1RotationCursor.getAndIncrement(), size)
        for (offset in 0 until size) {
            val candidate = candidates[(start + offset) % size]
            val until = cooldownUntilMs[candidate] ?: 0L
            if (now >= until) return candidate
        }
        return candidates[start]
    }

    private fun pickFirstAvailable(candidates: List<String>): String {
        val now = clockMs()
        for (candidate in candidates) {
            val until = cooldownUntilMs[candidate] ?: 0L
            if (now >= until) return candidate
        }
        return candidates.first()
    }

    companion object {
        const val DEFAULT_COOLDOWN_MS = 60_000L

        val DEFAULT_GEAR_1_MODELS = listOf(
            "gemma-4-26b-a4b-it",
            "gemma-4-31b-it"
        )

        val DEFAULT_GEAR_2_MODELS = listOf(
            "gemini-3.5-flash-lite",
            "gemini-3.1-flash-lite",
            "gemma-4-31b-it"
        )

        val DEFAULT_GEAR_3_MODELS = listOf(
            "gemini-4-live",
            "gemini-3.8-live",
            "gemini-3-flash-live",
            "gemini-3.8-live-extended-thinking"
        )

        fun defaultChainFor(gear: ModelGear): List<String> = when (gear) {
            ModelGear.GEAR_1_FAST_CLICKER -> DEFAULT_GEAR_1_MODELS
            ModelGear.GEAR_2_DEEP_CODER -> DEFAULT_GEAR_2_MODELS
            ModelGear.GEAR_3_LIVE_VOICE -> DEFAULT_GEAR_3_MODELS
        }

        /**
         * Hard ban on legacy 2.5 models (e.g. gemini-2.5-flash-native-audio-preview-12-2025).
         */
        fun isForbiddenModel(modelId: String): Boolean {
            val lower = modelId.trim().lowercase()
            return lower.isEmpty() || lower.contains("2.5") || lower.contains("gemini-2.0")
        }

        fun sanitizeModelList(raw: List<String>, fallback: List<String>): List<String> {
            val cleaned = raw.map { it.trim() }
                .filter { it.isNotEmpty() && !isForbiddenModel(it) }
                .distinct()
            return cleaned.ifEmpty { fallback }
        }

        fun parseModelIdsFromV1BetaResponse(jsonRaw: String): Set<String> {
            val result = linkedSetOf<String>()
            val root = JSONObject(jsonRaw)
            val arr = root.optJSONArray("models") ?: return result
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val rawName = obj.optString("name").removePrefix("models/").trim()
                if (rawName.isNotEmpty() && !isForbiddenModel(rawName)) {
                    result.add(rawName)
                }
            }
            return result
        }
    }
}
