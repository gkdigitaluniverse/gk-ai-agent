package com.gkhackter.aiagent.api

import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class LiveToolCall(
    val id: String,
    val name: String,
    val args: JSONObject
)

interface GeminiLiveListener {
    fun onSetupComplete()
    fun onAudioOutputPcm24k(pcmBytes: ByteArray)
    fun onTurnComplete()
    fun onUserTranscript(text: String)
    fun onAssistantTranscript(text: String)
    fun onToolCall(call: LiveToolCall)
    fun onInterrupted()
    fun onGoAway(timeLeft: String)
    fun onSessionResumptionUpdate(newHandle: String)
    fun onUsageTokens(totalTokens: Long)
    fun onError(code: Int, message: String, isPoisoned1011: Boolean)
    fun onClosed(code: Int, reason: String)
}

/**
 * Official Gemini Live API BidiGenerateContent WebSocket client (GK v4.2):
 * - Supports prebuilt voice selection (Charon, Fenrir, Puck, Aoede, Kore) via speechConfig.
 * - Includes Phase 2 Background Self-App Control Tools (`create_schedule`, `list_schedules`,
 *   `delete_schedule`, `set_watchdog_mode`, `set_silent_mode`, `set_app_language`, `get_app_status`).
 * - Supports millisecond VAD (`120ms/180ms`), `thinkingBudget = 0`, and split memory tools.
 */
class GeminiLiveClient(
    private val listener: GeminiLiveListener
) {
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var webSocket: WebSocket? = null
    @Volatile
    private var activeModelId: String = ""
    private val setupDone = AtomicBoolean(false)

    fun connect(
        apiKey: String,
        modelId: String,
        systemInstruction: String,
        resumptionHandle: String? = null,
        voiceName: String = "Charon",
        allowTaskCompleteTool: Boolean = false
    ) {
        closeCleanly()
        setupDone.set(false)
        activeModelId = modelId.lowercase()

        val wsUrl =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=${apiKey.trim()}"
        val request = Request.Builder().url(wsUrl).build()

        webSocket = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val setupPayload = buildSetupPayload(
                    modelId = modelId,
                    systemInstruction = systemInstruction,
                    resumptionHandle = resumptionHandle,
                    voiceName = voiceName,
                    allowTaskCompleteTool = allowTaskCompleteTool
                )
                webSocket.send(setupPayload.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleServerMessage(text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                handleServerMessage(bytes.utf8())
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                setupDone.set(false)
                if (code != 1000) {
                    listener.onError(code, reason.ifBlank { "कनेक्शन बंद ($code)" }, code == 1011)
                }
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                setupDone.set(false)
                listener.onClosed(code, reason)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                setupDone.set(false)
                val code = response?.code ?: 1011
                val msg = buildString {
                    append(t.message ?: "WebSocket कनेक्शन विफल")
                    if (response != null) append(" (HTTP ${response.code})")
                }
                val is1011 = code == 1011 || msg.contains("1011")
                listener.onError(code, msg, is1011)
            }
        })
    }

    fun isReady(): Boolean = setupDone.get() && webSocket != null

    private fun isModernLiveModel(): Boolean {
        return activeModelId.contains("gemini-3") ||
            activeModelId.contains("gemini-4") ||
            activeModelId.contains("gemini-live-")
    }

    fun sendPcmAudio16k(pcmBytes: ByteArray) {
        if (!isReady()) return
        val b64 = Base64.encodeToString(pcmBytes, Base64.NO_WRAP)
        val blob = JSONObject()
            .put("mimeType", "audio/pcm;rate=16000")
            .put("data", b64)
        val realtimeInput = if (isModernLiveModel()) {
            JSONObject().put("audio", blob)
        } else {
            JSONObject().put("mediaChunks", JSONArray().put(blob))
        }
        webSocket?.send(JSONObject().put("realtimeInput", realtimeInput).toString())
    }

    fun sendCompressedScreenshot(jpegBytes: ByteArray) {
        if (!isReady()) return
        val b64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
        val blob = JSONObject()
            .put("mimeType", "image/jpeg")
            .put("data", b64)
        val realtimeInput = if (isModernLiveModel()) {
            JSONObject().put("video", blob)
        } else {
            JSONObject().put("mediaChunks", JSONArray().put(blob))
        }
        webSocket?.send(JSONObject().put("realtimeInput", realtimeInput).toString())
    }

    fun sendTextInstruction(text: String) {
        if (!isReady() || text.isBlank()) return
        val msg = if (isModernLiveModel()) {
            JSONObject().put("realtimeInput", JSONObject().put("text", text))
        } else {
            JSONObject().put(
                "clientContent",
                JSONObject()
                    .put(
                        "turns",
                        JSONArray().put(
                            JSONObject()
                                .put("role", "user")
                                .put("parts", JSONArray().put(JSONObject().put("text", text)))
                        )
                    )
                    .put("turnComplete", true)
            )
        }
        webSocket?.send(msg.toString())
    }

    fun sendToolResponse(callId: String, name: String, responseJson: JSONObject) {
        if (!isReady()) return
        val msg = JSONObject().put(
            "toolResponse",
            JSONObject().put(
                "functionResponses",
                JSONArray().put(
                    JSONObject()
                        .put("id", callId)
                        .put("name", name)
                        .put("response", responseJson)
                )
            )
        )
        webSocket?.send(msg.toString())
    }

    fun closeCleanly() {
        setupDone.set(false)
        try {
            webSocket?.close(1000, "Clean session close")
        } catch (_: Throwable) {
        }
        webSocket = null
    }

    private fun buildSetupPayload(
        modelId: String,
        systemInstruction: String,
        resumptionHandle: String?,
        voiceName: String,
        allowTaskCompleteTool: Boolean
    ): JSONObject {
        val safeModelId = if (ThreeGearModelRouter.isForbiddenModel(modelId)) {
            ThreeGearModelRouter.DEFAULT_GEAR_3_MODELS.first()
        } else {
            modelId
        }
        val modelResource = if (safeModelId.startsWith("models/")) safeModelId else "models/$safeModelId"
        val generationConfig = JSONObject()
            .put("responseModalities", JSONArray().put("AUDIO"))
            .put(
                "speechConfig",
                JSONObject().put(
                    "voiceConfig",
                    JSONObject().put(
                        "prebuiltVoiceConfig",
                        JSONObject().put("voiceName", voiceName.ifBlank { "Charon" })
                    )
                )
            )
        // GK v5.0: Zero 2.5 models — Gear 3 uses gemini-4-live / gemini-3.8-live family only

        val setup = JSONObject()
            .put("model", modelResource)
            .put("generationConfig", generationConfig)
            .put("inputAudioTranscription", JSONObject())
            .put("outputAudioTranscription", JSONObject())
            .put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", systemInstruction))
                )
            )
            .put(
                "realtimeInputConfig",
                JSONObject().put(
                    "automaticActivityDetection",
                    JSONObject()
                        .put("disabled", false)
                        .put("prefixPaddingMs", 200)
                        .put("silenceDurationMs", 450)
                )
            )
            .put(
                "tools",
                JSONArray().put(
                    JSONObject().put("functionDeclarations", buildToolDeclarations(allowTaskCompleteTool))
                )
            )

        // Official Gemini Live API contextWindowCompression (slidingWindow) prevents hitting 128K in ~2 min on audio+video
        setup.put(
            "contextWindowCompression",
            JSONObject().put("slidingWindow", JSONObject())
        )
        // Always include sessionResumption ({} on first connect) so server emits reusable handles across GoAway/reconnects
        val resumptionObj = JSONObject()
        if (!resumptionHandle.isNullOrBlank()) {
            resumptionObj.put("handle", resumptionHandle)
        }
        setup.put("sessionResumption", resumptionObj)
        return JSONObject().put("setup", setup)
    }

    private fun buildToolDeclarations(allowTaskCompleteTool: Boolean): JSONArray {
        fun decl(name: String, description: String, props: JSONObject, required: List<String>): JSONObject {
            val reqArr = JSONArray()
            required.forEach { reqArr.put(it) }
            return JSONObject()
                .put("name", name)
                .put("description", description)
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put("properties", props)
                        .put("required", reqArr)
                )
        }

        val arr = JSONArray()
            .put(
                decl(
                    "open_app",
                    "Launch an installed Android app by display name (e.g. Chrome, YouTube, Instagram, ChatGPT, WhatsApp, Gemini) or package name",
                    JSONObject().put("app_name", JSONObject().put("type", "STRING")),
                    listOf("app_name")
                )
            )
            .put(
                decl(
                    "open_url",
                    "TURBO WEB & PORTALS: Open any website, web portal name (e.g. 'Google Flow', 'Kaggle', 'GitHub', 'ChatGPT', 'YouTube Studio'), URL, or search query directly in Chrome browser. ALWAYS call this when user asks to open any website or web tool — NEVER tap_text on Home Screen for websites!",
                    JSONObject().put("url", JSONObject().put("type", "STRING")),
                    listOf("url")
                )
            )
            .put(
                decl(
                    "tap_text",
                    "TURBO: Instantly click any visible button, tab, link, or input field matching exact or partial text on screen in 50ms. Prefer this over guessing x,y coordinates.",
                    JSONObject()
                        .put("text", JSONObject().put("type", "STRING"))
                        .put("label", JSONObject().put("type", "STRING")),
                    listOf("text")
                )
            )
            .put(
                decl(
                    "web_fetch",
                    "TURBO 10X RESEARCH: Fetch and extract clean readable text directly from any public web URL in 0.3 seconds without slow manual scrolling.",
                    JSONObject().put("url", JSONObject().put("type", "STRING")),
                    listOf("url")
                )
            )
            .put(
                decl(
                    "tap",
                    "Tap screen coordinates normalized 0..1000 with a short Hindi milestone label",
                    JSONObject()
                        .put("x", JSONObject().put("type", "INTEGER"))
                        .put("y", JSONObject().put("type", "INTEGER"))
                        .put("label", JSONObject().put("type", "STRING")),
                    listOf("x", "y")
                )
            )
            .put(
                decl(
                    "swipe",
                    "Perform curved human-like swipe from (x1,y1) to (x2,y2)",
                    JSONObject()
                        .put("x1", JSONObject().put("type", "INTEGER"))
                        .put("y1", JSONObject().put("type", "INTEGER"))
                        .put("x2", JSONObject().put("type", "INTEGER"))
                        .put("y2", JSONObject().put("type", "INTEGER"))
                        .put("label", JSONObject().put("type", "STRING")),
                    listOf("x1", "y1", "x2", "y2")
                )
            )
            .put(
                decl(
                    "type_text",
                    "SAFETY LOCK: Type text ONLY into an EMPTY/NEW non-password input box. NEVER overwrites existing user notes or API keys! For saving research/notes/drafts, ALWAYS call save_internal_note FIRST.",
                    JSONObject()
                        .put("text", JSONObject().put("type", "STRING"))
                        .put("append_if_non_empty", JSONObject().put("type", "BOOLEAN")),
                    listOf("text")
                )
            )
            .put(
                decl(
                    "save_internal_note",
                    "PRIMARY SAFE NOTES: Save or append research, trending lists, hooks, or reports safely inside GK's own built-in Notes Vault.",
                    JSONObject()
                        .put("title", JSONObject().put("type", "STRING"))
                        .put("content", JSONObject().put("type", "STRING"))
                        .put("append", JSONObject().put("type", "BOOLEAN")),
                    listOf("title", "content")
                )
            )
            .put(
                decl(
                    "read_internal_notes",
                    "List all saved notes in GK's built-in Notes Vault, or read a specific note by title.",
                    JSONObject().put("title", JSONObject().put("type", "STRING")),
                    emptyList()
                )
            )
            // Phase 2: Background Self-App Control Tools (NO screen tapping needed!)
            .put(
                decl(
                    "create_schedule",
                    "SELF-APP CONTROL: Create and arm a scheduled task directly inside GK app in background (e.g., 'Schedule YouTube research at 22:30 for 60 minutes'). Never tap GK app screens to create schedules!",
                    JSONObject()
                        .put("title", JSONObject().put("type", "STRING"))
                        .put("prompt_text", JSONObject().put("type", "STRING"))
                        .put("hour", JSONObject().put("type", "INTEGER"))
                        .put("minute", JSONObject().put("type", "INTEGER"))
                        .put("recurrence_type", JSONObject().put("type", "STRING"))
                        .put("max_duration_minutes", JSONObject().put("type", "INTEGER")),
                    listOf("title", "prompt_text", "hour", "minute")
                )
            )
            .put(
                decl(
                    "list_schedules",
                    "SELF-APP CONTROL: List all active and paused schedules saved inside GK app.",
                    JSONObject(),
                    emptyList()
                )
            )
            .put(
                decl(
                    "delete_schedule",
                    "SELF-APP CONTROL: Cancel and delete a schedule inside GK app by its schedule_id.",
                    JSONObject().put("schedule_id", JSONObject().put("type", "INTEGER")),
                    listOf("schedule_id")
                )
            )
            .put(
                decl(
                    "set_watchdog_mode",
                    "SELF-APP CONTROL: Turn GK's offline 0-API Gemini Permission Watchdog (Mode 2) ON or OFF directly in background.",
                    JSONObject().put("enabled", JSONObject().put("type", "BOOLEAN")),
                    listOf("enabled")
                )
            )
            .put(
                decl(
                    "set_silent_mode",
                    "SELF-APP CONTROL: Turn GK's Library Silent Mode ON (text captions only) or OFF (loudspeaker voice) directly in background.",
                    JSONObject().put("enabled", JSONObject().put("type", "BOOLEAN")),
                    listOf("enabled")
                )
            )
            .put(
                decl(
                    "set_app_language",
                    "SELF-APP CONTROL: Switch GK app UI language directly between Hindi ('hi') and English ('en').",
                    JSONObject().put("language", JSONObject().put("type", "STRING")),
                    listOf("language")
                )
            )
            .put(
                decl(
                    "get_app_status",
                    "SELF-APP CONTROL: Inspect GK app's internal status (active chat, Mode 1/2, silent mode, wake-word, language, API key pool count, schedules count).",
                    JSONObject(),
                    emptyList()
                )
            )
            .put(
                decl(
                    "press_back",
                    "Press Android Back button",
                    JSONObject(),
                    emptyList()
                )
            )
            .put(
                decl(
                    "press_home",
                    "Go to Android Home screen",
                    JSONObject(),
                    emptyList()
                )
            )
            .put(
                decl(
                    "open_quick_settings",
                    "Open Android Quick Settings shade from top of screen (use for turning on Screen Recorder, Wi-Fi, Torch, Bluetooth, etc.).",
                    JSONObject(),
                    emptyList()
                )
            )
            .put(
                decl(
                    "scroll_and_find_text",
                    "Scroll down up to max_scrolls times to find and click any button, link, or option on long screens (Instagram profile, Chrome web pages, Google Flow, Kaggle).",
                    JSONObject()
                        .put("text", JSONObject().put("type", "STRING"))
                        .put("max_scrolls", JSONObject().put("type", "INTEGER")),
                    listOf("text")
                )
            )
            .put(
                decl(
                    "wait_seconds",
                    "Wait 2 to 15 seconds for video generation (Google Flow), webpage loading, or heavy app screens, then automatically read the updated screen and take a fresh screenshot.",
                    JSONObject()
                        .put("seconds", JSONObject().put("type", "INTEGER"))
                        .put("reason", JSONObject().put("type", "STRING")),
                    listOf("seconds")
                )
            )
            .put(
                decl(
                    "get_ui_map",
                    "Return a numbered map ([1], [2], [3]...) of all visible buttons, toggles, and input boxes on the current screen so you can call tap_id or paste_into_id accurately instead of guessing coordinates.",
                    JSONObject(),
                    emptyList()
                )
            )
            .put(
                decl(
                    "tap_id",
                    "Tap an exact button/link/toggle by its numeric ID from get_ui_map (far more reliable than raw pixel coordinates).",
                    JSONObject().put("id", JSONObject().put("type", "INTEGER")),
                    listOf("id")
                )
            )
            .put(
                decl(
                    "paste_into_id",
                    "Focus an input box by its numeric ID from get_ui_map and paste/type text reliably (works on Chrome React/WebView like Google Flow, ChatGPT, Kaggle, and native Android apps).",
                    JSONObject()
                        .put("id", JSONObject().put("type", "INTEGER"))
                        .put("text", JSONObject().put("type", "STRING"))
                        .put("append_if_non_empty", JSONObject().put("type", "BOOLEAN")),
                    listOf("id", "text")
                )
            )
            .put(
                decl(
                    "read_screen",
                    "Read visible text from current Android screen AccessibilityNodeInfo tree",
                    JSONObject(),
                    emptyList()
                )
            )
            .put(
                decl(
                    "remember_fact",
                    "Save a permanent User Profile fact, preference, or project detail into global profile memory across all future chats",
                    JSONObject()
                        .put("fact_key", JSONObject().put("type", "STRING"))
                        .put("fact_value", JSONObject().put("type", "STRING"))
                        .put("category", JSONObject().put("type", "STRING")),
                    listOf("fact_key", "fact_value")
                )
            )
            .put(
                decl(
                    "plan_mission",
                    "Create a multi-step checklist for a long task so progress survives resets and displays live on screen",
                    JSONObject()
                        .put("title", JSONObject().put("type", "STRING"))
                        .put("steps_csv", JSONObject().put("type", "STRING")),
                    listOf("title", "steps_csv")
                )
            )
            .put(
                decl(
                    "update_mission_step",
                    "Update status of a numbered step in the active multi-step mission (DONE, IN_PROGRESS, SKIPPED, BLOCKED)",
                    JSONObject()
                        .put("step_order", JSONObject().put("type", "INTEGER"))
                        .put("status", JSONObject().put("type", "STRING"))
                        .put("note", JSONObject().put("type", "STRING")),
                    listOf("step_order", "status")
                )
            )
            .put(
                decl(
                    "update_memory",
                    "Save milestone to current chat compressed memory and local Room DB",
                    JSONObject()
                        .put("step_summary", JSONObject().put("type", "STRING"))
                        .put("next_action", JSONObject().put("type", "STRING"))
                        .put("saved_data", JSONObject().put("type", "STRING")),
                    listOf("step_summary", "next_action")
                )
            )
            .put(
                decl(
                    "pause_for_human",
                    "Safely pause and alert user when OTP, Captcha, or sensitive private data appears. For non-OTP sensitive data, politely tell user 'यहाँ आपकी गोपनीय जानकारी है, कृपया आप खुद कर लें' and wait for explicit override.",
                    JSONObject().put("reason", JSONObject().put("type", "STRING")),
                    listOf("reason")
                )
            )

        if (allowTaskCompleteTool) {
            arr.put(
                decl(
                    "task_complete",
                    "Call ONLY after EVERY scheduled subtask is completed and verified on screen",
                    JSONObject().put("summary", JSONObject().put("type", "STRING")),
                    listOf("summary")
                )
            )
        }
        // GK v5.0 Step 2: 0-API Local Micro-Agent Script Builder Tool
        arr.put(
            tool(
                name = "create_automation_script",
                description = "Creates and saves a reusable 0-API local Micro-Agent script in Room DB that runs at 100ms/step with Auto Self-Healing.",
                props = JSONObject()
                    .put("name", strProp("Short Hindi/English script name"))
                    .put("description", strProp("What this 0-API script automates"))
                    .put("triggerType", strProp("ON_TEXT_APPEARS, SCHEDULE_DAILY, or MANUAL_RUN"))
                    .put("triggerValue", strProp("Trigger text (for ON_TEXT_APPEARS) or HH:mm (for SCHEDULE_DAILY)"))
                    .put("targetPackage", strProp("Target Android package name or empty for any app"))
                    .put("stepsJson", strProp("JSON array of steps: [{action,targetText,contentDesc,textInput,waitMs}]")),
                required = listOf("name", "triggerType", "stepsJson")
            )
        )

        // GK v5.0 Step 3: Text-First Batched Actions (2-5 actions in 1 call)
        arr.put(
            tool(
                name = "execute_batch_actions",
                description = "Executes 2 to 5 sequential UI actions (tap_id, type_text, swipe, wait, press_back) in a single fast batch.",
                props = JSONObject()
                    .put("actionsJson", strProp("JSON array of 1 to 5 UI actions")),
                required = listOf("actionsJson")
            )
        )

        // GK v5.0 Step 4: Mandatory AI Final Verification Gate
        arr.put(
            tool(
                name = "verify_complete",
                description = "Mandatory final audit before marking any task DONE. Verifies real target screen and saved output.",
                props = JSONObject()
                    .put("goal", strProp("Original user goal"))
                    .put("summary", strProp("Summary of collected/saved output")),
                required = listOf("goal", "summary")
            )
        )

        return arr
    }

    private fun handleServerMessage(rawJson: String) {
        val json = try {
            JSONObject(rawJson)
        } catch (_: Throwable) {
            return
        }

        if (json.has("setupComplete")) {
            setupDone.set(true)
            listener.onSetupComplete()
        }

        json.optJSONObject("goAway")?.let { goAway ->
            listener.onGoAway(goAway.optString("timeLeft", "50s"))
        }

        json.optJSONObject("sessionResumptionUpdate")?.let { upd ->
            val handle = upd.optString("newHandle", "")
            if (handle.isNotBlank()) listener.onSessionResumptionUpdate(handle)
        }

        json.optJSONObject("usageMetadata")?.let { usage ->
            val total = usage.optLong("totalTokenCount", 0L)
            if (total > 0L) listener.onUsageTokens(total)
        }

        json.optJSONObject("serverContent")?.let { sc ->
            if (sc.optBoolean("interrupted", false)) {
                listener.onInterrupted()
            }
            sc.optJSONObject("inputTranscription")?.optString("text", "")?.takeIf { it.isNotBlank() }?.let {
                listener.onUserTranscript(it)
            }
            sc.optJSONObject("outputTranscription")?.optString("text", "")?.takeIf { it.isNotBlank() }?.let {
                listener.onAssistantTranscript(it)
            }
            val parts = sc.optJSONObject("modelTurn")?.optJSONArray("parts")
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    val part = parts.optJSONObject(i) ?: continue
                    if (part.optBoolean("thought", false)) continue
                    val txt = part.optString("text", "")
                    if (txt.isNotBlank()) listener.onAssistantTranscript(txt)
                    val inlineData = part.optJSONObject("inlineData")
                    if (inlineData != null && inlineData.optString("mimeType").startsWith("audio/pcm")) {
                        val b64 = inlineData.optString("data", "")
                        if (b64.isNotBlank()) {
                            listener.onAudioOutputPcm24k(Base64.decode(b64, Base64.DEFAULT))
                        }
                    }
                }
            }
            if (sc.optBoolean("turnComplete", false)) {
                listener.onTurnComplete()
            }
        }

        if (json.has("toolCallCancellation")) {
            listener.onInterrupted()
        }

        json.optJSONObject("toolCall")?.optJSONArray("functionCalls")?.let { calls ->
            for (i in 0 until calls.length()) {
                val fc = calls.optJSONObject(i) ?: continue
                listener.onToolCall(
                    LiveToolCall(
                        id = fc.optString("id", "call_$i"),
                        name = fc.optString("name", ""),
                        args = fc.optJSONObject("args") ?: JSONObject()
                    )
                )
            }
        }
    }
}
