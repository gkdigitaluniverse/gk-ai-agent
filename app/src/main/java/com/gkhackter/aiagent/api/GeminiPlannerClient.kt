package com.gkhackter.aiagent.api

import com.gkhackter.aiagent.agent.AgentRuntimeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class PlannerStep(
    val stepIndex: Int,
    val targetApp: String,
    val instruction: String,
    val verifyCondition: String
)

data class ApiTestResult(
    val success: Boolean,
    val modelUsed: String,
    val message: String,
    val statusCode: Int = 200
)

/**
 * Manager/Planner REST client using configurable Flash-Lite failover chain
 * (gemini-3.5-flash-lite -> gemini-3.1-flash-lite -> gemini-helium)
 * plus automatic Multi-Account API Key Pool rotation on 429/401/403/5xx.
 */
class GeminiPlannerClient(
    private val failover: ModelFailoverManager,
    private val keyPool: ApiKeyPoolManager? = null
) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun verifyApiKey(apiKey: String): ApiTestResult = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext ApiTestResult(false, "", "कृपया पहले अपनी Gemini API Key दर्ज करें।", 0)
        }
        val model = failover.selectPlannerModel()
        val url = "https://generativelanguage.googleapis.com/v1beta/models?key=${apiKey.trim()}"
        val request = Request.Builder().url(url).get().build()
        try {
            httpClient.newCall(request).execute().use { resp ->
                if (resp.isSuccessful) {
                    ApiTestResult(true, model, "कनेक्शन सफल! API Key सत्यापित है।", resp.code)
                } else {
                    ApiTestResult(false, model, "API त्रुटि (${resp.code}): कृपया अपनी Key जाँचें।", resp.code)
                }
            }
        } catch (t: Throwable) {
            ApiTestResult(false, model, "नेटवर्क त्रुटि: ${t.message ?: "कनेक्शन असफल"}", -1)
        }
    }

    suspend fun planSandboxToBrowserSteps(
        apiKey: String,
        sandboxMessage: String
    ): List<PlannerStep> = withContext(Dispatchers.IO) {
        if (sandboxMessage.isBlank()) return@withContext emptyList()

        val prompt = """
            नीचे दिए गए निर्देश को क्रमबद्ध Android ब्राउज़र/ऐप चरणों के JSON array में बदलें।
            प्रत्येक आइटम में ये फ़ील्ड हों: stepIndex (int), targetApp (string), instruction (string), verifyCondition (string).
            केवल शुद्ध JSON array लौटाएँ।
            निर्देश:
            $sandboxMessage
        """.trimIndent()

        val bodyJson = JSONObject().put(
            "contents",
            JSONArray().put(
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", prompt))
                )
            )
        ).put(
            "generationConfig",
            JSONObject().put("responseMimeType", "application/json")
        )

        val maxAttempts = 4
        for (attempt in 0 until maxAttempts) {
            val selectedEntry = keyPool?.selectActiveKey()
            val effectiveKey = selectedEntry?.apiKey ?: apiKey.trim()
            if (effectiveKey.isBlank()) return@withContext emptyList()

            val model = failover.selectPlannerModel()
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$effectiveKey"
            val request = Request.Builder()
                .url(url)
                .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
                .build()

            try {
                httpClient.newCall(request).execute().use { resp ->
                    if (resp.isSuccessful) {
                        keyPool?.markKeySuccess(selectedEntry?.id)
                        val raw = resp.body?.string().orEmpty()
                        recordRestTokens(raw)
                        return@withContext parseStepsFromResponse(raw)
                    } else {
                        if (resp.code == 429 || resp.code == 401 || resp.code == 403) {
                            keyPool?.markKeyFailed(selectedEntry?.id, resp.code, "Planner HTTP ${resp.code}")
                        }
                        if (resp.code == 429 || resp.code >= 500) {
                            failover.markModelRateLimitedOrFailed(model)
                        }
                    }
                }
            } catch (_: Throwable) {
                failover.markModelRateLimitedOrFailed(model)
            }
        }
        emptyList()
    }

    private fun recordRestTokens(rawResponseJson: String) {
        try {
            val total = JSONObject(rawResponseJson)
                .optJSONObject("usageMetadata")
                ?.optLong("totalTokenCount", 0L) ?: 0L
            if (total > 0L) {
                failover.recordTokenUsage(total)
                AgentRuntimeState.addTokensUsed(total)
            }
        } catch (_: Throwable) {
        }
    }

    fun parseStepsFromResponse(rawResponseJson: String): List<PlannerStep> {
        return try {
            val root = JSONObject(rawResponseJson)
            val text = root.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optString("text", "[]") ?: "[]"

            val arr = JSONArray(text)
            val result = mutableListOf<PlannerStep>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                result.add(
                    PlannerStep(
                        stepIndex = obj.optInt("stepIndex", i + 1),
                        targetApp = obj.optString("targetApp", "com.android.chrome"),
                        instruction = obj.optString("instruction", ""),
                        verifyCondition = obj.optString("verifyCondition", "screen updated")
                    )
                )
            }
            result
        } catch (_: Throwable) {
            emptyList()
        }
    }
}
