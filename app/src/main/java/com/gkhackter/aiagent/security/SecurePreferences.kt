package com.gkhackter.aiagent.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class ApiKeyEntry(
    val id: String = UUID.randomUUID().toString(),
    val label: String,
    val apiKey: String,
    val enabled: Boolean = true,
    val tier: String = "SUBSCRIPTION"
)

/**
 * Stores encrypted API key pool (3+ subscription accounts), Jarvis voice & silent mode,
 * Smart Anti-Theft Guard settings, OK GK Wake-Word toggle, Supabase bridge settings,
 * custom alert name, overlay coordinates, language, onboarding state, and model failover lists.
 */
class SecurePreferences(context: Context) {

    private val prefs: SharedPreferences = createEncryptedPrefs(context)

    private fun createEncryptedPrefs(context: Context): SharedPreferences {
        return try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                PREFS_FILE_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (_: Throwable) {
            context.getSharedPreferences("${PREFS_FILE_NAME}_test_fallback", Context.MODE_PRIVATE)
        }
    }

    var geminiApiKey: String
        get() {
            val legacy = prefs.getString(KEY_GEMINI_API, "")?.trim() ?: ""
            if (legacy.isNotEmpty()) return legacy
            return getApiKeyPool().firstOrNull { it.enabled && it.apiKey.isNotBlank() }?.apiKey ?: ""
        }
        set(value) {
            val trimmed = value.trim()
            prefs.edit().putString(KEY_GEMINI_API, trimmed).apply()
            if (trimmed.isNotEmpty()) {
                val pool = getApiKeyPool().toMutableList()
                val existingIdx = pool.indexOfFirst { it.apiKey == trimmed }
                if (existingIdx == -1) {
                    if (pool.isEmpty()) {
                        pool.add(ApiKeyEntry(label = "Account 1 (Primary)", apiKey = trimmed))
                    } else {
                        pool[0] = pool[0].copy(apiKey = trimmed, enabled = true)
                    }
                    saveApiKeyPoolInternal(pool)
                }
            }
        }

    fun getApiKeyPool(): List<ApiKeyEntry> {
        val raw = prefs.getString(KEY_API_KEY_POOL, null)
        val parsed = mutableListOf<ApiKeyEntry>()
        if (!raw.isNullOrBlank()) {
            try {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val key = obj.optString("apiKey", "").trim()
                    if (key.isEmpty()) continue
                    parsed.add(
                        ApiKeyEntry(
                            id = obj.optString("id", UUID.randomUUID().toString()),
                            label = obj.optString("label", "Account ${i + 1}").ifBlank { "Account ${i + 1}" },
                            apiKey = key,
                            enabled = obj.optBoolean("enabled", true),
                            tier = obj.optString("tier", "SUBSCRIPTION")
                        )
                    )
                }
            } catch (_: Throwable) {
            }
        }
        if (parsed.isEmpty()) {
            val legacy = prefs.getString(KEY_GEMINI_API, "")?.trim() ?: ""
            if (legacy.isNotEmpty()) {
                val migrated = listOf(ApiKeyEntry(label = "Account 1 (Primary)", apiKey = legacy))
                saveApiKeyPoolInternal(migrated)
                return migrated
            }
        }
        return parsed
    }

    fun saveApiKeyPool(entries: List<ApiKeyEntry>) {
        val cleaned = entries
            .mapNotNull { entry ->
                val trimmedKey = entry.apiKey.trim()
                if (trimmedKey.isEmpty()) null
                else entry.copy(
                    apiKey = trimmedKey,
                    label = entry.label.trim().ifEmpty { "Account" }
                )
            }
        saveApiKeyPoolInternal(cleaned)
        val primary = cleaned.firstOrNull { it.enabled }?.apiKey ?: cleaned.firstOrNull()?.apiKey ?: ""
        prefs.edit().putString(KEY_GEMINI_API, primary).apply()
    }

    private fun saveApiKeyPoolInternal(entries: List<ApiKeyEntry>) {
        val arr = JSONArray()
        entries.forEach { e ->
            arr.put(
                JSONObject()
                    .put("id", e.id)
                    .put("label", e.label)
                    .put("apiKey", e.apiKey)
                    .put("enabled", e.enabled)
                    .put("tier", e.tier)
            )
        }
        prefs.edit().putString(KEY_API_KEY_POOL, arr.toString()).apply()
    }

    fun addApiKey(label: String, apiKey: String, tier: String = "SUBSCRIPTION"): List<ApiKeyEntry> {
        val trimmed = apiKey.trim()
        if (trimmed.isEmpty()) return getApiKeyPool()
        val current = getApiKeyPool().toMutableList()
        val finalLabel = label.trim().ifEmpty { "Account ${current.size + 1}" }
        current.add(ApiKeyEntry(label = finalLabel, apiKey = trimmed, enabled = true, tier = tier))
        saveApiKeyPool(current)
        return current
    }

    fun removeApiKey(id: String): List<ApiKeyEntry> {
        val updated = getApiKeyPool().filterNot { it.id == id }
        saveApiKeyPool(updated)
        return updated
    }

    fun setApiKeyEnabled(id: String, enabled: Boolean): List<ApiKeyEntry> {
        val updated = getApiKeyPool().map { if (it.id == id) it.copy(enabled = enabled) else it }
        saveApiKeyPool(updated)
        return updated
    }

    var selectedVoiceName: String
        get() = prefs.getString(KEY_VOICE_NAME, DEFAULT_VOICE_NAME) ?: DEFAULT_VOICE_NAME
        set(value) = prefs.edit().putString(
            KEY_VOICE_NAME,
            if (value in ALLOWED_VOICES) value else DEFAULT_VOICE_NAME
        ).apply()

    var silentLibraryMode: Boolean
        get() = prefs.getBoolean(KEY_SILENT_LIBRARY_MODE, false)
        set(value) = prefs.edit().putBoolean(KEY_SILENT_LIBRARY_MODE, value).apply()

    var wakeWordEnabled: Boolean
        get() = prefs.getBoolean(KEY_WAKE_WORD_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_WAKE_WORD_ENABLED, value).apply()

    var antiTheftEnabled: Boolean
        get() = prefs.getBoolean(KEY_ANTI_THEFT_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_ANTI_THEFT_ENABLED, value).apply()

    var antiTheftOnlyUnattended: Boolean
        get() = prefs.getBoolean(KEY_ANTI_THEFT_ONLY_UNATTENDED, true)
        set(value) = prefs.edit().putBoolean(KEY_ANTI_THEFT_ONLY_UNATTENDED, value).apply()

    var antiTheftSensitivity: String
        get() = prefs.getString(KEY_ANTI_THEFT_SENSITIVITY, "MEDIUM") ?: "MEDIUM"
        set(value) = prefs.edit().putString(
            KEY_ANTI_THEFT_SENSITIVITY,
            if (value in setOf("LOW", "MEDIUM", "HIGH")) value else "MEDIUM"
        ).apply()

    var overlayOrbX: Int
        get() = prefs.getInt(KEY_ORB_X, -1)
        set(value) = prefs.edit().putInt(KEY_ORB_X, value).apply()

    var appLanguage: String
        get() = prefs.getString(KEY_APP_LANGUAGE, "hi") ?: "hi"
        set(value) = prefs.edit().putString(KEY_APP_LANGUAGE, if (value == "en") "en" else "hi").apply()

    var overlayOrbY: Int
        get() = prefs.getInt(KEY_ORB_Y, -1)
        set(value) = prefs.edit().putInt(KEY_ORB_Y, value).apply()

    var userDisplayName: String
        get() = prefs.getString(KEY_USER_NAME, DEFAULT_USER_NAME) ?: DEFAULT_USER_NAME
        set(value) = prefs.edit().putString(KEY_USER_NAME, value.trim().ifEmpty { DEFAULT_USER_NAME }).apply()

    var supabaseUrl: String
        get() = prefs.getString(KEY_SUPABASE_URL, "") ?: ""
        set(value) = prefs.edit().putString(KEY_SUPABASE_URL, value.trim()).apply()

    var supabaseAnonKey: String
        get() = prefs.getString(KEY_SUPABASE_ANON, "") ?: ""
        set(value) = prefs.edit().putString(KEY_SUPABASE_ANON, value.trim()).apply()

    var bridgeDeviceId: String
        get() = prefs.getString(KEY_BRIDGE_DEVICE_ID, "gk-android-primary") ?: "gk-android-primary"
        set(value) = prefs.edit().putString(KEY_BRIDGE_DEVICE_ID, value.trim().ifEmpty { "gk-android-primary" }).apply()

    var liveModelFailoverCsv: String
        get() = prefs.getString(KEY_LIVE_MODELS, DEFAULT_LIVE_MODELS) ?: DEFAULT_LIVE_MODELS
        set(value) = prefs.edit().putString(KEY_LIVE_MODELS, value.trim().ifEmpty { DEFAULT_LIVE_MODELS }).apply()

    var plannerModelFailoverCsv: String
        get() = prefs.getString(KEY_PLANNER_MODELS, DEFAULT_PLANNER_MODELS) ?: DEFAULT_PLANNER_MODELS
        set(value) = prefs.edit().putString(KEY_PLANNER_MODELS, value.trim().ifEmpty { DEFAULT_PLANNER_MODELS }).apply()

    var mode1Enabled: Boolean
        get() = prefs.getBoolean(KEY_MODE1_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_MODE1_ENABLED, value).apply()

    var mode2Enabled: Boolean
        get() = prefs.getBoolean(KEY_MODE2_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_MODE2_ENABLED, value).apply()

    var blackOverlayEnabled: Boolean
        get() = prefs.getBoolean(KEY_BLACK_OVERLAY, true)
        set(value) = prefs.edit().putBoolean(KEY_BLACK_OVERLAY, value).apply()

    var setupCompleted: Boolean
        get() = prefs.getBoolean(KEY_SETUP_COMPLETED, false)
        set(value) = prefs.edit().putBoolean(KEY_SETUP_COMPLETED, value).apply()

    var onboardingCompleted: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDING_COMPLETED, false)
        set(value) = prefs.edit().putBoolean(KEY_ONBOARDING_COMPLETED, value).apply()

    var autoPermissionClickCount: Int
        get() = prefs.getInt(KEY_AUTO_PERM_CLICKS, 0)
        set(value) = prefs.edit().putInt(KEY_AUTO_PERM_CLICKS, value).apply()

    fun incrementAutoPermissionClicks(): Int {
        val next = autoPermissionClickCount + 1
        autoPermissionClickCount = next
        return next
    }

    fun getLiveModels(): List<String> =
        liveModelFailoverCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() }

    fun getPlannerModels(): List<String> =
        plannerModelFailoverCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() }

    companion object {
        private const val KEY_APP_LANGUAGE = "app_language"
        private const val KEY_WAKE_WORD_ENABLED = "wake_word_enabled"
        private const val PREFS_FILE_NAME = "gk_ai_agent_secure_prefs"
        private const val KEY_GEMINI_API = "gemini_api_key"
        private const val KEY_API_KEY_POOL = "gemini_api_key_pool_json"
        private const val KEY_VOICE_NAME = "live_voice_name"
        private const val KEY_SILENT_LIBRARY_MODE = "silent_library_mode"
        private const val KEY_ANTI_THEFT_ENABLED = "anti_theft_enabled"
        private const val KEY_ANTI_THEFT_ONLY_UNATTENDED = "anti_theft_only_unattended"
        private const val KEY_ANTI_THEFT_SENSITIVITY = "anti_theft_sensitivity"
        private const val KEY_ORB_X = "overlay_orb_x"
        private const val KEY_ORB_Y = "overlay_orb_y"
        private const val KEY_USER_NAME = "user_display_name"
        private const val KEY_SUPABASE_URL = "supabase_url"
        private const val KEY_SUPABASE_ANON = "supabase_anon_key"
        private const val KEY_BRIDGE_DEVICE_ID = "bridge_device_id"
        private const val KEY_LIVE_MODELS = "live_models_csv"
        private const val KEY_PLANNER_MODELS = "planner_models_csv"
        private const val KEY_MODE1_ENABLED = "mode1_enabled"
        private const val KEY_MODE2_ENABLED = "mode2_enabled"
        private const val KEY_BLACK_OVERLAY = "black_overlay_enabled"
        private const val KEY_SETUP_COMPLETED = "setup_completed"
        private const val KEY_ONBOARDING_COMPLETED = "onboarding_completed"
        private const val KEY_AUTO_PERM_CLICKS = "auto_perm_clicks"

        const val DEFAULT_USER_NAME = "जीके"
        const val DEFAULT_VOICE_NAME = "Charon"
        val ALLOWED_VOICES = listOf("Charon", "Fenrir", "Puck", "Aoede", "Kore")

        const val DEFAULT_LIVE_MODELS =
            "gemini-2.5-flash-native-audio-preview-12-2025,gemini-2.5-flash-native-audio-dialog,gemini-3.8-live,gemini-4-live,gemini-3-flash-live,gemini-3.8-live-extended-thinking"
        const val DEFAULT_PLANNER_MODELS =
            "gemma-4-31b,gemma-4-26b,gemini-3.5-flash-lite,gemini-3.1-flash-lite"
    }
}
