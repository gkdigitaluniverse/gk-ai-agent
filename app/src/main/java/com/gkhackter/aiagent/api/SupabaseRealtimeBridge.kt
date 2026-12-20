package com.gkhackter.aiagent.api

import com.gkhackter.aiagent.security.SecurePreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class BridgeCommand(
    val commandId: String,
    val screenTag: String,
    val actionPrompt: String
)

/**
 * Two-Way Supabase Realtime + Screen-Tag Automation Bridge.
 * Credentials are read exclusively from EncryptedSharedPreferences (never hardcoded).
 */
class SupabaseRealtimeBridge(
    private val prefs: SecurePreferences
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var realtimeSocket: WebSocket? = null

    fun isConfigured(): Boolean =
        prefs.supabaseUrl.startsWith("https://") && prefs.supabaseAnonKey.isNotBlank()

    suspend fun testConnection(): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        if (!isConfigured()) {
            return@withContext false to "Supabase URL और Anon Key सेटिंग्स में दर्ज करें।"
        }
        val baseUrl = prefs.supabaseUrl.trimEnd('/')
        val req = Request.Builder()
            .url("$baseUrl/rest/v1/")
            .addHeader("apikey", prefs.supabaseAnonKey)
            .addHeader("Authorization", "Bearer ${prefs.supabaseAnonKey}")
            .get()
            .build()
        try {
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    true to "Supabase ब्रिज कनेक्शन सफल ✓"
                } else {
                    false to "Supabase त्रुटि (${resp.code})"
                }
            }
        } catch (t: Throwable) {
            false to "ब्रिज नेटवर्क त्रुटि: ${t.message ?: "असफल"}"
        }
    }

    suspend fun publishScreenTag(
        screenTag: String,
        packageName: String,
        status: String,
        summary: String
    ): Boolean = withContext(Dispatchers.IO) {
        if (!isConfigured()) return@withContext false
        val baseUrl = prefs.supabaseUrl.trimEnd('/')
        val payload = JSONObject()
            .put("device_id", prefs.bridgeDeviceId)
            .put("screen_tag", screenTag)
            .put("package_name", packageName)
            .put("status", status)
            .put("summary", summary)
            .put("updated_at_ms", System.currentTimeMillis())

        val req = Request.Builder()
            .url("$baseUrl/rest/v1/agent_screen_tags")
            .addHeader("apikey", prefs.supabaseAnonKey)
            .addHeader("Authorization", "Bearer ${prefs.supabaseAnonKey}")
            .addHeader("Prefer", "return=minimal")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()
        try {
            client.newCall(req).execute().use { it.isSuccessful }
        } catch (_: Throwable) {
            false
        }
    }

    fun connectRealtime(onCommandReceived: (BridgeCommand) -> Unit) {
        disconnect()
        if (!isConfigured()) return
        val wsBase = prefs.supabaseUrl.trimEnd('/').replaceFirst("https://", "wss://")
        val wsUrl = "$wsBase/realtime/v1/websocket?apikey=${prefs.supabaseAnonKey}&vsn=1.0.0"

        val req = Request.Builder().url(wsUrl).build()
        realtimeSocket = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val join = JSONObject()
                    .put("topic", "realtime:public:agent_commands")
                    .put("event", "phx_join")
                    .put("payload", JSONObject())
                    .put("ref", "1")
                webSocket.send(join.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    val msg = JSONObject(text)
                    val record = msg.optJSONObject("payload")?.optJSONObject("record") ?: return
                    val targetDevice = record.optString("device_id", "")
                    if (targetDevice.isNotBlank() && targetDevice != prefs.bridgeDeviceId) return
                    val prompt = record.optString("action_prompt", "")
                    if (prompt.isNotBlank()) {
                        onCommandReceived(
                            BridgeCommand(
                                commandId = record.optString("id", ""),
                                screenTag = record.optString("screen_tag", "REMOTE"),
                                actionPrompt = prompt
                            )
                        )
                    }
                } catch (_: Throwable) {
                }
            }
        })
    }

    fun disconnect() {
        try {
            realtimeSocket?.close(1000, "Bridge disconnect")
        } catch (_: Throwable) {
        }
        realtimeSocket = null
    }
}
