package com.gkhackter.aiagent.api

import android.util.Base64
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

data class VerifyCompleteResult(
    val verified: Boolean,
    val reason: String,
    val missingRequirement: String = "",
    val modelUsed: String = ""
)

/**
 * GK v5.0 3-Gear REST Client powered by ThreeGearModelRouter:
 * - Gear 1 (Fast Clicker, Thinking OFF): gemma-4-26b-a4b-it <-> gemma-4-31b-it
 *   for Text-First Batched UI Actions, Set-of-Mark Vision Clicker, and Self-Healing.
 * - Gear 2 (Deep Coder / Planner / Report, Thinking ON):
 *   gemini-3.5-flash-lite -> gemini-3.1-flash-lite -> gemma-4-31b-it.
 * - Auto-rotates across Multi-Account ApiKeyPoolManager on 429/401/403/5xx.
 */
class GeminiPlannerClient(
    private val router: ThreeGearModelRouter,
    private val keyPool: ApiKeyPoolManager? = null
) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    suspend fun verifyApiKey(apiKey: String): ApiTestResult = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext ApiTestResult(false, "", "कृपया पहले अपनी Gemini API Key दर्ज करें।", 0)
        }
        val report = router.autoVerifyModels(apiKey)
        if (report.success) {
            val activeModel = report.gear1Active.firstOrNull()
                ?: report.gear2Active.firstOrNull()
                ?: router.selectGear1FastClicker()
            AgentRuntimeState.setActiveModelAndGear(activeModel, ModelGear.GEAR_1_FAST_CLICKER.label)
            return@withContext ApiTestResult(
                success = true,
                modelUsed = activeModel,
                message = report.message,
                statusCode = report.statusCode
            )
        }
        ApiTestResult(
            success = false,
            modelUsed = "",
            message = report.message,
            statusCode = report.statusCode
        )
    }

    /**
     * Step 1 & 3: Executes a text-only or multimodal (Set-of-Mark JPEG) REST call
     * on the chosen Gear with automatic model & API key rotation.
     */
    suspend fun generateRawJsonOrText(
        prompt: String,
        gear: ModelGear = router.classifyTaskGear(prompt),
        jpegImageBytes: ByteArray? = null,
        explicitApiKey: String? = null,
        maxRetries: Int = 3
    ): Pair<String?, String> = withContext(Dispatchers.IO) {
        var lastModel = ""
        repeat(maxRetries) {
            val keyEntry = keyPool?.selectActiveKey()
            val apiKey = explicitApiKey?.takeIf { it.isNotBlank() } ?: keyEntry?.apiKey.orEmpty()
            if (apiKey.isBlank()) return@withContext null to ""

            val modelId = router.selectModel(gear)
            lastModel = modelId
            AgentRuntimeState.setActiveModelAndGear(modelId, gear.label)

            val parts = JSONArray().put(JSONObject().put("text", prompt))
            if (jpegImageBytes != null && jpegImageBytes.isNotEmpty()) {
                val b64 = Base64.encodeToString(jpegImageBytes, Base64.NO_WRAP)
                parts.put(
                    JSONObject().put(
                        "inline_data",
                        JSONObject()
                            .put("mime_type", "image/jpeg")
                            .put("data", b64)
                    )
                )
            }

            val generationConfig = JSONObject()
                .put("temperature", if (gear == ModelGear.GEAR_1_FAST_CLICKER) 0.1 else 0.35)
                .put("maxOutputTokens", if (gear == ModelGear.GEAR_1_FAST_CLICKER) 650 else 2048)

            // Gear 2 (gemini-3.x flash-lite) uses Thinking ON; Gear 1 (gemma-4) keeps Thinking OFF
            if (gear.thinkingEnabled && modelId.startsWith("gemini-")) {
                generationConfig.put(
                    "thinkingConfig",
                    JSONObject().put("thinkingBudget", 2048)
                )
            }

            val payload = JSONObject()
                .put("contents", JSONArray().put(JSONObject().put("parts", parts)))
                .put("generationConfig", generationConfig)

            val url = "https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent?key=$apiKey"
            val req = Request.Builder()
                .url(url)
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()

            try {
                httpClient.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) {
                        keyPool?.markKeySuccess(keyEntry?.id)
                        val text = extractResponseText(raw)
                        extractTotalTokens(raw)?.let { router.recordTokenUsage(it) }
                        return@withContext text to modelId
                    } else {
                        if (resp.code == 429 || resp.code == 401 || resp.code == 403 || resp.code >= 500) {
                            keyPool?.markKeyFailed(keyEntry?.id, resp.code, "REST ${resp.code}")
                            router.markModelRateLimitedOrFailed(modelId)
                        }
                    }
                }
            } catch (_: Throwable) {
                router.markModelRateLimitedOrFailed(modelId, 15_000L)
            }
        }
        null to lastModel
    }

    /**
     * Step 3: Text-First Batched Actions (2-5 actions per AI call on Gear 1).
     */
    suspend fun requestBatchedUiActions(
        goal: String,
        compactUiMap: String,
        checkpointContext: String,
        apiKey: String? = null
    ): String? {
        val prompt = buildString {
            appendLine("You are GK v5.0 Fast UI Clicker (Gear 1). Output ONLY a valid JSON array of 1 to 5 batched UI actions.")
            appendLine("Allowed actions:")
            appendLine("""{"action":"tap_id","id":1,"reason":"..."}""")
            appendLine("""{"action":"type_text","id":2,"text":"hello","reason":"..."}""")
            appendLine("""{"action":"swipe","direction":"down|up|left|right","reason":"..."}""")
            appendLine("""{"action":"open_app","app":"Chrome","reason":"..."}""")
            appendLine("""{"action":"press_back","reason":"..."}""")
            appendLine("""{"action":"wait","ms":2500,"reason":"loading"}""")
            appendLine("""{"action":"request_som","reason":"unlabeled icon or webview"}""")
            appendLine("""{"action":"verify_complete","summary":"what was achieved"}""")
            appendLine()
            appendLine("GOAL: $goal")
            if (checkpointContext.isNotBlank()) appendLine("CHECKPOINT: $checkpointContext")
            appendLine("UI_MAP:")
            appendLine(compactUiMap)
        }
        return generateRawJsonOrText(prompt, ModelGear.GEAR_1_FAST_CLICKER, null, apiKey).first
    }

    /**
     * Step 2 & 3: Set-of-Mark (SoM) Vision Clicker / Self-Healing fallback on Gear 1.
     */
    suspend fun resolveSetOfMarkStep(
        goal: String,
        failedStepHint: String,
        compactUiMap: String,
        somJpegBytes: ByteArray,
        apiKey: String? = null
    ): JSONObject? {
        val prompt = buildString {
            appendLine("You are GK v5.0 Set-of-Mark Vision Clicker & Self-Healer.")
            appendLine("Look at the red/yellow numbered [1], [2], [3] boxes on the screenshot.")
            appendLine("Return ONLY a single JSON object:")
            appendLine("""{"id":3,"targetText":"exact label if visible","contentDesc":"desc","action":"tap_id","reason":"..."}""")
            appendLine("GOAL: $goal")
            appendLine("FAILED_STEP_HINT: $failedStepHint")
            appendLine("UI_MAP: $compactUiMap")
        }
        val raw = generateRawJsonOrText(
            prompt = prompt,
            gear = ModelGear.GEAR_1_FAST_CLICKER,
            jpegImageBytes = somJpegBytes,
            explicitApiKey = apiKey
        ).first ?: return null
        return parseFirstJsonObject(raw)
    }

    /**
     * Step 4: Mandatory AI Final Verification (`VERIFY_COMPLETE`) before marking a task DONE.
     * Refuses DONE unless real target screen & saved output proof are confirmed.
     */
    suspend fun verifyTaskComplete(
        goal: String,
        compactUiMap: String,
        collectedDataSummary: String,
        apiKey: String? = null
    ): VerifyCompleteResult {
        val prompt = buildString {
            appendLine("You are GK v5.0 Mandatory Final Auditor (VERIFY_COMPLETE).")
            appendLine("Check strictly whether the GOAL is genuinely completed on the real target screen and any required dynamic daily data/output is saved.")
            appendLine("NEVER approve DONE if the screen is still loading, blank, wrong app, or missing saved output.")
            appendLine("Return ONLY JSON: {\"verified\":true|false,\"reason\":\"short Hindi/English reason\",\"missingRequirement\":\"next step if false\"}")
            appendLine("GOAL: $goal")
            appendLine("COLLECTED_OUTPUT: $collectedDataSummary")
            appendLine("CURRENT_SCREEN_UI_MAP:")
            appendLine(compactUiMap)
        }
        val (raw, modelUsed) = generateRawJsonOrText(
            prompt = prompt,
            gear = ModelGear.GEAR_2_DEEP_CODER,
            jpegImageBytes = null,
            explicitApiKey = apiKey
        )
        if (raw.isNullOrBlank()) {
            return VerifyCompleteResult(
                verified = false,
                reason = "AI ऑडिट उत्तर नहीं मिला — टास्क को अधूरा मानकर पुनः प्रयास किया जाएगा।",
                missingRequirement = "Retry screen verification",
                modelUsed = modelUsed
            )
        }
        val obj = parseFirstJsonObject(raw)
        val verified = obj?.optBoolean("verified", false) ?: false
        val reason = obj?.optString("reason", "असत्यापित") ?: "असत्यापित"
        val missing = obj?.optString("missingRequirement", "") ?: ""
        return VerifyCompleteResult(
            verified = verified,
            reason = reason,
            missingRequirement = missing,
            modelUsed = modelUsed
        )
    }

    suspend fun createPlan(goal: String, apiKey: String): List<PlannerStep> {
        val prompt = buildString {
            appendLine("Break this Android automation goal into 3 to 6 concise sequential steps.")
            appendLine("Return ONLY a JSON array: [{\"stepIndex\":1,\"targetApp\":\"...\",\"instruction\":\"...\",\"verifyCondition\":\"...\"}]")
            appendLine("GOAL: $goal")
        }
        val raw = generateRawJsonOrText(prompt, ModelGear.GEAR_2_DEEP_CODER, null, apiKey).first
            ?: return emptyList()
        return parsePlannerSteps(raw)
    }

    companion object {
        fun extractResponseText(rawJson: String): String? {
            return try {
                val root = JSONObject(rawJson)
                val candidates = root.optJSONArray("candidates") ?: return null
                val first = candidates.optJSONObject(0) ?: return null
                val parts = first.optJSONObject("content")?.optJSONArray("parts") ?: return null
                val sb = StringBuilder()
                for (i in 0 until parts.length()) {
                    val p = parts.optJSONObject(i) ?: continue
                    if (p.optBoolean("thought", false)) continue
                    val t = p.optString("text", "")
                    if (t.isNotBlank()) sb.append(t)
                }
                sb.toString().trim().ifEmpty { null }
            } catch (_: Throwable) {
                null
            }
        }

        fun extractTotalTokens(rawJson: String): Long? {
            return try {
                val usage = JSONObject(rawJson).optJSONObject("usageMetadata") ?: return null
                val total = usage.optLong("totalTokenCount", 0L)
                if (total > 0L) total else null
            } catch (_: Throwable) {
                null
            }
        }

        fun parseFirstJsonObject(raw: String): JSONObject? {
            val start = raw.indexOf('{')
            val end = raw.lastIndexOf('}')
            if (start < 0 || end <= start) return null
            return try {
                JSONObject(raw.substring(start, end + 1))
            } catch (_: Throwable) {
                null
            }
        }

        fun parsePlannerSteps(raw: String): List<PlannerStep> {
            val start = raw.indexOf('[')
            val end = raw.lastIndexOf(']')
            if (start < 0 || end <= start) return emptyList()
            return try {
                val arr = JSONArray(raw.substring(start, end + 1))
                (0 until arr.length()).mapNotNull { idx ->
                    val o = arr.optJSONObject(idx) ?: return@mapNotNull null
                    PlannerStep(
                        stepIndex = o.optInt("stepIndex", idx + 1),
                        targetApp = o.optString("targetApp", ""),
                        instruction = o.optString("instruction", ""),
                        verifyCondition = o.optString("verifyCondition", "")
                    )
                }
            } catch (_: Throwable) {
                emptyList()
            }
        }
    }
}
