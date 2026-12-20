package com.gkhackter.aiagent.api

import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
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
    fun onTextOutput(text: String)
    fun onToolCall(call: LiveToolCall)
    fun onInterrupted()
    fun onGoAway(timeLeft: String)
    fun onSessionResumptionUpdate(newHandle: String)
    fun onUsageTokens(totalTokens: Long)
    fun onError(code: Int, message: String, isPoisoned1011: Boolean)
    fun onClosed(code: Int, reason: String)
}

/**
 * Official Gemini Live API BidiGenerateContent WebSocket client.
 * - Keeps contextWindowCompression OFF (prevents known 1011 audio+video disconnect bug).
 * - Configures automaticActivityDetection (prefix_padding_ms=300, silence_duration_ms=500) for Barge-In.
 * - Uses realtimeInput.text for gemini-3.1-flash-live-preview compatibility.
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
    private val setupDone = AtomicBoolean(false)
    @Volatile
    private var activeModelId: String = ""

    fun connect(
        apiKey: String,
        modelId: String,
        systemInstruction: String,
        resumptionHandle: String? = null
    ) {
        closeCleanly()
        activeModelId = modelId
        setupDone.set(false)

        val wsUrl =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$apiKey"
        val request = Request.Builder().url(wsUrl).build()

        webSocket = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val setupPayload = buildSetupPayload(modelId, systemInstruction, resumptionHandle)
                webSocket.send(setupPayload.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleServerMessage(text)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                if (code == 1011 || code == 1008) {
                    listener.onError(code, reason, code == 1011)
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
                val is1011 = code == 1011 || (t.message?.contains("1011") == true)
                listener.onError(code, t.message ?: "WebSocket failure", is1011)
            }
        })
    }

    fun isReady(): Boolean = setupDone.get() && webSocket != null

    fun sendPcmAudio16k(pcmBytes: ByteArray) {
        if (!isReady()) return
        val b64 = Base64.encodeToString(pcmBytes, Base64.NO_WRAP)
        val msg = JSONObject().put(
            "realtimeInput",
            JSONObject().put(
                "audio",
                JSONObject()
                    .put("mimeType", "audio/pcm;rate=16000")
                    .put("data", b64)
            )
        )
        webSocket?.send(msg.toString())
    }

    fun sendCompressedScreenshot(jpegBytes: ByteArray) {
        if (!isReady()) return
        val b64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
        val msg = JSONObject().put(
            "realtimeInput",
            JSONObject().put(
                "video",
                JSONObject()
                    .put("mimeType", "image/jpeg")
                    .put("data", b64)
            )
        )
        webSocket?.send(msg.toString())
    }

    fun sendTextInstruction(text: String) {
        if (!isReady()) return
        // Always use realtimeInput.text so gemini-3.1-flash-live-preview and 2.5-native-audio both accept it
        val msg = JSONObject().put(
            "realtimeInput",
            JSONObject().put("text", text)
        )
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
        resumptionHandle: String?
    ): JSONObject {
        val modelResource = if (modelId.startsWith("models/")) modelId else "models/$modelId"
        val setup = JSONObject()
            .put("model", modelResource)
            .put(
                "generationConfig",
                JSONObject().put("responseModalities", JSONArray().put("AUDIO"))
            )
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
                        .put("prefixPaddingMs", 300)
                        .put("silenceDurationMs", 500)
                )
            )
            .put("tools", JSONArray().put(JSONObject().put("functionDeclarations", buildToolDeclarations())))

        if (!resumptionHandle.isNullOrBlank()) {
            setup.put("sessionResumption", JSONObject().put("handle", resumptionHandle))
        }
        // NOTE: contextWindowCompression is intentionally omitted (OFF) to avoid known 1011 bug.
        return JSONObject().put("setup", setup)
    }

    private fun buildToolDeclarations(): JSONArray {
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

        return JSONArray()
            .put(
                decl(
                    "tap",
                    "Tap screen coordinates (normalized 0..1000)",
                    JSONObject()
                        .put("x", JSONObject().put("type", "INTEGER"))
                        .put("y", JSONObject().put("type", "INTEGER")),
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
                        .put("y2", JSONObject().put("type", "INTEGER")),
                    listOf("x1", "y1", "x2", "y2")
                )
            )
            .put(
                decl(
                    "type_text",
                    "Type text into focused non-password input box",
                    JSONObject().put("text", JSONObject().put("type", "STRING")),
                    listOf("text")
                )
            )
            .put(
                decl(
                    "update_memory",
                    "Save milestone to local Room DB and memory.txt for Zero-Amnesia session reset",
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
                    "Safely pause and alert user by custom name when Captcha, OTP, or sensitive prompt appears",
                    JSONObject().put("reason", JSONObject().put("type", "STRING")),
                    listOf("reason")
                )
            )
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
            if (handle.isNotBlank()) {
                listener.onSessionResumptionUpdate(handle)
            }
        }

        json.optJSONObject("usageMetadata")?.let { usage ->
            val total = usage.optLong("totalTokenCount", 0L)
            if (total > 0L) listener.onUsageTokens(total)
        }

        json.optJSONObject("serverContent")?.let { sc ->
            if (sc.optBoolean("interrupted", false)) {
                listener.onInterrupted()
            }
            val parts = sc.optJSONObject("modelTurn")?.optJSONArray("parts")
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    val part = parts.optJSONObject(i) ?: continue
                    val txt = part.optString("text", "")
                    if (txt.isNotBlank()) listener.onTextOutput(txt)
                    val inlineData = part.optJSONObject("inlineData")
                    if (inlineData != null && inlineData.optString("mimeType").startsWith("audio/pcm")) {
                        val b64 = inlineData.optString("data", "")
                        if (b64.isNotBlank()) {
                            val bytes = Base64.decode(b64, Base64.DEFAULT)
                            listener.onAudioOutputPcm24k(bytes)
                        }
                    }
                }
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
