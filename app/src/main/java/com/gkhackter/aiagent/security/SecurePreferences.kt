package com.gkhackter.aiagent.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.gkhackter.aiagent.api.ThreeGearModelRouter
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
 * GK v5.0.1 Encrypted Preferences:
 * - Multi-account API key pool (3+ accounts)
 * - 3-Gear Model Router chains (Gear 1 Fast Clicker, Gear 2 Deep Coder, Gear 3 Live Voice)
 * - Automatic purge of any legacy 2.5 models
 * - Voice, Silent mode, Anti-Theft, Wake-Word ("जय श्री राम"), Mode 2 Watchdog + Auto Next Step Relay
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
            val direct = prefs.getString(KEY_GEMINI_API, "")?.trim().orEmpty()
            if (direct.isNotEmpty()) return direct
            return getApiKeyPool().firstOrNull { it.enabled && it.apiKey.isNotBlank() }?.apiKey.orEmpty()
        }
        set(value) {
            val clean = value.trim()
            prefs.edit().putString(KEY_GEMINI_API, clean).apply()
            if (clean.isNotEmpty()) {
                val pool = getApiKeyPool().toMutableList()
                val existingIdx = pool.indexOfFirst { it.apiKey == clean }
                if (existingIdx == -1) {
                    pool.add(0, ApiKeyEntry(label = "अकाउंट 1", apiKey = clean, enabled = true))
                    saveApiKeyPool(pool)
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
                    val key = obj.optString("apiKey").trim()
                    if (key.isNotEmpty()) {
                        parsed.add(
                            ApiKeyEntry(
                                id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                                label = obj.optString("label").ifBlank { "अकाउंट ${i + 1}" },
                                apiKey = key,
                                enabled = obj.optBoolean("enabled", true),
                                tier = obj.optString("tier").ifBlank { "SUBSCRIPTION" }
                            )
                        )
                    }
                }
            } catch (_: Throwable) {
            }
        }
        if (parsed.isEmpty()) {
            val legacy = prefs.getString(KEY_GEMINI_API, "")?.trim().orEmpty()
            if (legacy.isNotEmpty()) {
                parsed.add(ApiKeyEntry(label = "अकाउंट 1", apiKey = legacy, enabled = true))
            }
        }
        return parsed
    }

    fun saveApiKeyPool(entries: List<ApiKeyEntry>) {
        val arr = JSONArray()
        entries.filter { it.apiKey.isNotBlank() }.forEach { entry ->
            arr.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("label", entry.label.trim().ifBlank { "अकाउंट" })
                    .put("apiKey", entry.apiKey.trim())
                    .put("enabled", entry.enabled)
                    .put("tier", entry.tier)
            )
        }
        val firstEnabled = entries.firstOrNull { it.enabled && it.apiKey.isNotBlank() }?.apiKey.orEmpty()
        prefs.edit()
            .putString(KEY_API_KEY_POOL, arr.toString())
            .putString(KEY_GEMINI_API, firstEnabled)
            .apply()
    }

    fun addOrUpdateApiKey(label: String, apiKey: String, tier: String = "SUBSCRIPTION"): List<ApiKeyEntry> {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) return getApiKeyPool()
        val list = getApiKeyPool().toMutableList()
        val cleanLabel = label.trim().ifBlank { "अकाउंट ${list.size + 1}" }
        val existingIdx = list.indexOfFirst { it.apiKey == cleanKey }
        if (existingIdx >= 0) {
            list[existingIdx] = list[existingIdx].copy(label = cleanLabel, enabled = true, tier = tier)
        } else {
            list.add(ApiKeyEntry(label = cleanLabel, apiKey = cleanKey, enabled = true, tier = tier))
        }
        saveApiKeyPool(list)
        return list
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
        set(value) {
            val safe = if (value in ALLOWED_VOICES) value else DEFAULT_VOICE_NAME
            prefs.edit().putString(KEY_VOICE_NAME, safe).apply()
        }

    var silentLibraryMode: Boolean
        get() = prefs.getBoolean(KEY_SILENT_LIBRARY_MODE, false)
        set(value) = prefs.edit().putBoolean(KEY_SILENT_LIBRARY_MODE, value).apply()

    var antiTheftEnabled: Boolean
        get() = prefs.getBoolean(KEY_ANTI_THEFT_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_ANTI_THEFT_ENABLED, value).apply()

    var antiTheftOnlyWhenUnattended: Boolean
        get() = prefs.getBoolean(KEY_ANTI_THEFT_ONLY_UNATTENDED, true)
        set(value) = prefs.edit().putBoolean(KEY_ANTI_THEFT_ONLY_UNATTENDED, value).apply()

    var antiTheftMotionThreshold: Float
        get() = prefs.getFloat(KEY_ANTI_THEFT_SENSITIVITY, 3.2f)
        set(value) = prefs.edit().putFloat(KEY_ANTI_THEFT_SENSITIVITY, value.coerceIn(1.5f, 8.0f)).apply()

    var overlayOrbX: Int
        get() = prefs.getInt(KEY_ORB_X, 24)
        set(value) = prefs.edit().putInt(KEY_ORB_X, value).apply()

    var overlayOrbY: Int
        get() = prefs.getInt(KEY_ORB_Y, 220)
        set(value) = prefs.edit().putInt(KEY_ORB_Y, value).apply()

    var userDisplayName: String
        get() = prefs.getString(KEY_USER_NAME, DEFAULT_USER_NAME)?.trim().orEmpty().ifEmpty { DEFAULT_USER_NAME }
        set(value) = prefs.edit().putString(KEY_USER_NAME, value.trim().ifEmpty { DEFAULT_USER_NAME }).apply()

    var appLanguage: String
        get() = prefs.getString(KEY_APP_LANGUAGE, "hi") ?: "hi"
        set(value) = prefs.edit().putString(KEY_APP_LANGUAGE, value).apply()

    var wakeWordEnabled: Boolean
        get() = prefs.getBoolean(KEY_WAKE_WORD_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_WAKE_WORD_ENABLED, value).apply()

    var liveScreenStream1FpsEnabled: Boolean
        get() = prefs.getBoolean(KEY_LIVE_SCREEN_1FPS, true)
        set(value) = prefs.edit().putBoolean(KEY_LIVE_SCREEN_1FPS, value).apply()

    var supabaseUrl: String
        get() = prefs.getString(KEY_SUPABASE_URL, "")?.trim().orEmpty()
        set(value) = prefs.edit().putString(KEY_SUPABASE_URL, value.trim()).apply()

    var supabaseAnonKey: String
        get() = prefs.getString(KEY_SUPABASE_ANON, "")?.trim().orEmpty()
        set(value) = prefs.edit().putString(KEY_SUPABASE_ANON, value.trim()).apply()

    var bridgeDeviceId: String
        get() = prefs.getString(KEY_BRIDGE_DEVICE_ID, "gk-android-primary") ?: "gk-android-primary"
        set(value) = prefs.edit().putString(KEY_BRIDGE_DEVICE_ID, value.trim().ifEmpty { "gk-android-primary" }).apply()

    // Step 1: 3-Gear Model Chains (Zero 2.5 enforced on read & write)
    var gear1ModelsCsv: String
        get() {
            val raw = prefs.getString(KEY_GEAR1_MODELS, DEFAULT_GEAR1_MODELS) ?: DEFAULT_GEAR1_MODELS
            return sanitizeCsv(raw, DEFAULT_GEAR1_MODELS)
        }
        set(value) = prefs.edit().putString(KEY_GEAR1_MODELS, sanitizeCsv(value, DEFAULT_GEAR1_MODELS)).apply()

    var gear2ModelsCsv: String
        get() {
            val raw = prefs.getString(KEY_GEAR2_MODELS, DEFAULT_GEAR2_MODELS) ?: DEFAULT_GEAR2_MODELS
            return sanitizeCsv(raw, DEFAULT_GEAR2_MODELS)
        }
        set(value) = prefs.edit().putString(KEY_GEAR2_MODELS, sanitizeCsv(value, DEFAULT_GEAR2_MODELS)).apply()

    var gear3LiveModelsCsv: String
        get() {
            val raw = prefs.getString(KEY_GEAR3_LIVE_MODELS, DEFAULT_GEAR3_LIVE_MODELS) ?: DEFAULT_GEAR3_LIVE_MODELS
            return sanitizeCsv(raw, DEFAULT_GEAR3_LIVE_MODELS)
        }
        set(value) = prefs.edit().putString(KEY_GEAR3_LIVE_MODELS, sanitizeCsv(value, DEFAULT_GEAR3_LIVE_MODELS)).apply()

    var mode1Enabled: Boolean
        get() = prefs.getBoolean(KEY_MODE1_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_MODE1_ENABLED, value).apply()

    var mode2OfflineWatchdogEnabled: Boolean
        get() = prefs.getBoolean(KEY_MODE2_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_MODE2_ENABLED, value).apply()

    var mode2Enabled: Boolean
        get() = mode2OfflineWatchdogEnabled
        set(value) { mode2OfflineWatchdogEnabled = value }

    // v5.0.1: Built-in Auto Next Step Relay inside Mode 2 (active ONLY when floating bubble is running)
    var mode2NextStepRelayEnabled: Boolean
        get() = prefs.getBoolean(KEY_MODE2_NEXT_STEP_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_MODE2_NEXT_STEP_ENABLED, value).apply()

    var nextStepTriggerKeyword: String
        get() = prefs.getString(KEY_NEXT_STEP_TRIGGER, DEFAULT_NEXT_STEP_TRIGGER)?.trim().orEmpty()
            .ifEmpty { DEFAULT_NEXT_STEP_TRIGGER }
        set(value) = prefs.edit().putString(
            KEY_NEXT_STEP_TRIGGER,
            value.trim().ifEmpty { DEFAULT_NEXT_STEP_TRIGGER }
        ).apply()

    var nextStepReplyText: String
        get() = prefs.getString(KEY_NEXT_STEP_REPLY, DEFAULT_NEXT_STEP_REPLY)?.trim().orEmpty()
            .ifEmpty { DEFAULT_NEXT_STEP_REPLY }
        set(value) = prefs.edit().putString(
            KEY_NEXT_STEP_REPLY,
            value.trim().ifEmpty { DEFAULT_NEXT_STEP_REPLY }
        ).apply()

    var mode2AutoLockEnabled: Boolean
        get() = prefs.getBoolean(KEY_MODE2_AUTO_LOCK_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_MODE2_AUTO_LOCK_ENABLED, value).apply()

    var mode2LockTriggerKeyword: String
        get() = prefs.getString(KEY_MODE2_LOCK_TRIGGER, DEFAULT_LOCK_TRIGGER)?.trim().orEmpty()
            .ifEmpty { DEFAULT_LOCK_TRIGGER }
        set(value) = prefs.edit().putString(
            KEY_MODE2_LOCK_TRIGGER,
            value.trim().ifEmpty { DEFAULT_LOCK_TRIGGER }
        ).apply()

    var autoNextStepCount: Int
        get() = prefs.getInt(KEY_AUTO_NEXT_STEP_COUNT, 0)
        set(value) = prefs.edit().putInt(KEY_AUTO_NEXT_STEP_COUNT, value).apply()

    fun incrementAutoNextStepCount(): Int {
        val next = autoNextStepCount + 1
        autoNextStepCount = next
        return next
    }

    var antiTheftSensitivity: String
        get() = prefs.getString("anti_theft_sensitivity_mode", "MEDIUM") ?: "MEDIUM"
        set(value) = prefs.edit().putString("anti_theft_sensitivity_mode", value.ifBlank { "MEDIUM" }).apply()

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

    fun getGear1FastClickerModels(): List<String> =
        ThreeGearModelRouter.sanitizeModelList(
            gear1ModelsCsv.split(","),
            ThreeGearModelRouter.DEFAULT_GEAR_1_MODELS
        )

    fun getGear2DeepCoderModels(): List<String> =
        ThreeGearModelRouter.sanitizeModelList(
            gear2ModelsCsv.split(","),
            ThreeGearModelRouter.DEFAULT_GEAR_2_MODELS
        )

    fun getGear3LiveVoiceModels(): List<String> =
        ThreeGearModelRouter.sanitizeModelList(
            gear3LiveModelsCsv.split(","),
            ThreeGearModelRouter.DEFAULT_GEAR_3_MODELS
        )

    private fun sanitizeCsv(raw: String, fallback: String): String {
        val items = raw.split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() && !ThreeGearModelRouter.isForbiddenModel(it) }
            .distinct()
        return if (items.isEmpty()) fallback else items.joinToString(",")
    }

    companion object {
        private const val PREFS_FILE_NAME = "gk_ai_agent_secure_prefs"
        private const val KEY_APP_LANGUAGE = "app_language"
        private const val KEY_WAKE_WORD_ENABLED = "wake_word_enabled"
        private const val KEY_LIVE_SCREEN_1FPS = "live_screen_1fps_enabled"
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
        private const val KEY_GEAR1_MODELS = "v5_gear1_fast_clicker_csv"
        private const val KEY_GEAR2_MODELS = "v5_gear2_deep_coder_csv"
        private const val KEY_GEAR3_LIVE_MODELS = "v5_gear3_live_voice_csv"
        private const val KEY_MODE1_ENABLED = "mode1_enabled"
        private const val KEY_MODE2_ENABLED = "mode2_enabled"
        private const val KEY_MODE2_NEXT_STEP_ENABLED = "mode2_next_step_relay_enabled"
        private const val KEY_NEXT_STEP_TRIGGER = "mode2_next_step_trigger_v502"
        private const val KEY_NEXT_STEP_REPLY = "mode2_next_step_reply_v502"
        private const val KEY_MODE2_AUTO_LOCK_ENABLED = "mode2_auto_lock_enabled"
        private const val KEY_MODE2_LOCK_TRIGGER = "mode2_lock_trigger_v502"
        private const val KEY_AUTO_NEXT_STEP_COUNT = "auto_next_step_count"
        private const val KEY_BLACK_OVERLAY = "black_overlay_enabled"
        private const val KEY_SETUP_COMPLETED = "setup_completed"
        private const val KEY_ONBOARDING_COMPLETED = "onboarding_completed"
        private const val KEY_AUTO_PERM_CLICKS = "auto_perm_clicks"

        const val DEFAULT_USER_NAME = "जीके"
        const val DEFAULT_VOICE_NAME = "Charon"
        const val DEFAULT_NEXT_STEP_TRIGGER = "जय राम जी की नेक्स्ट स्टेप भेजो"
        const val DEFAULT_NEXT_STEP_REPLY = "अगला स्टेप शुरू करो"
        const val DEFAULT_LOCK_TRIGGER = "जय राम जी की सभी स्टेप पूरे हुए मोबाइल को लॉक करो"
        val ALLOWED_VOICES = listOf("Charon", "Fenrir", "Puck", "Aoede", "Kore")

        const val DEFAULT_GEAR1_MODELS = "gemma-4-26b-a4b-it,gemma-4-31b-it"
        const val DEFAULT_GEAR2_MODELS = "gemini-3.5-flash-lite,gemini-3.1-flash-lite,gemma-4-31b-it"
        const val DEFAULT_GEAR3_LIVE_MODELS =
            "gemini-4-live,gemini-3.8-live,gemini-3-flash-live,gemini-3.8-live-extended-thinking"
    }
}
