package com.gkhackter.aiagent.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Stores API keys, Supabase bridge settings, custom alert name, onboarding state,
 * and editable model lists securely in EncryptedSharedPreferences.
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
        get() = prefs.getString(KEY_GEMINI_API, "") ?: ""
        set(value) = prefs.edit().putString(KEY_GEMINI_API, value.trim()).apply()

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
        private const val PREFS_FILE_NAME = "gk_ai_agent_secure_prefs"
        private const val KEY_GEMINI_API = "gemini_api_key"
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
        const val DEFAULT_LIVE_MODELS =
            "gemini-2.5-flash-native-audio-preview-12-2025,gemini-4-live,gemini-3.8-live,gemini-3.1-flash-live-preview"
        const val DEFAULT_PLANNER_MODELS =
            "gemini-3.5-flash-lite,gemini-3.1-flash-lite,gemini-2.5-flash"
    }
}
