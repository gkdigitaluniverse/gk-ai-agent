package com.gkhackter.aiagent.modules.scripts

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import com.gkhackter.aiagent.core.database.AgentOsDatabase
import java.util.Locale
import java.util.regex.PatternSyntaxException
import org.json.JSONArray
import org.json.JSONObject

/**
 * Module B — Trigger Engine (Step 37).
 *
 * Supports:
 * - `MANUAL`: explicit user invocation.
 * - `SCHEDULE`: due-time invocation (`nowMs >= scheduleEpochMs`).
 * - `ON_TEXT_APPEARS`: screen-text trigger strictly gated by:
 *   1. Non-empty package whitelist.
 *   2. Immutable banking/UPI/wallet safety blocklist (even if whitelisted).
 *   3. Exact / Contains / safe-Regex text matching.
 *   4. Atomic transactional cooldown claim (`nowMs - lastFiredAtMs >= cooldownMs`).
 */
enum class ScriptTriggerType {
    MANUAL,
    SCHEDULE,
    ON_TEXT_APPEARS
}

enum class TextMatchMode {
    EXACT,
    CONTAINS,
    REGEX
}

data class TriggerConfig(
    val packageWhitelist: Set<String> = emptySet(),
    val pattern: String = "",
    val matchMode: TextMatchMode = TextMatchMode.EXACT,
    val ignoreCase: Boolean = true,
    val scheduleEpochMs: Long = 0L
) {
    fun toJson(): String {
        val arr = JSONArray()
        packageWhitelist.forEach { arr.put(it) }
        return JSONObject()
            .put("packageWhitelist", arr)
            .put("pattern", pattern)
            .put("matchMode", matchMode.name)
            .put("ignoreCase", ignoreCase)
            .put("scheduleEpochMs", scheduleEpochMs)
            .toString()
    }

    companion object {
        const val MAX_REGEX_LENGTH = 128

        fun fromJson(json: String): TriggerConfig {
            if (json.isBlank()) return TriggerConfig()
            val obj = runCatching { JSONObject(json) }.getOrNull() ?: return TriggerConfig()
            val wlArr = obj.optJSONArray("packageWhitelist")
            val wl = buildSet {
                if (wlArr != null) {
                    for (i in 0 until wlArr.length()) {
                        val pkg = wlArr.optString(i).trim()
                        if (pkg.isNotEmpty()) add(pkg)
                    }
                }
            }
            val mode = runCatching {
                TextMatchMode.valueOf(obj.optString("matchMode", TextMatchMode.EXACT.name).uppercase(Locale.US))
            }.getOrDefault(TextMatchMode.EXACT)
            return TriggerConfig(
                packageWhitelist = wl,
                pattern = obj.optString("pattern", ""),
                matchMode = mode,
                ignoreCase = obj.optBoolean("ignoreCase", true),
                scheduleEpochMs = obj.optLong("scheduleEpochMs", 0L)
            )
        }
    }
}

sealed interface TriggerEvent {
    val nowMs: Long

    data class Manual(
        val scriptId: Long,
        override val nowMs: Long = System.currentTimeMillis()
    ) : TriggerEvent

    data class ScheduleTick(
        override val nowMs: Long = System.currentTimeMillis()
    ) : TriggerEvent

    data class TextAppears(
        val packageName: String,
        val visibleTexts: List<String>,
        override val nowMs: Long = System.currentTimeMillis()
    ) : TriggerEvent
}

/**
 * Pure-JVM boundary for atomic SQLite cooldown claims.
 */
interface TriggerCooldownStore {
    suspend fun tryClaimFire(
        scriptId: Long,
        cooldownMs: Long,
        nowMs: Long
    ): Boolean
}

/**
 * Production Room 2.7 transactional cooldown store using `useWriterConnection` + `immediateTransaction`.
 */
class RoomTriggerCooldownStore(
    private val db: AgentOsDatabase
) : TriggerCooldownStore {
    override suspend fun tryClaimFire(
        scriptId: Long,
        cooldownMs: Long,
        nowMs: Long
    ): Boolean = db.useWriterConnection { transactor ->
        transactor.immediateTransaction {
            val enabled = db.scriptDao().getEnabledScripts()
            val target = enabled.firstOrNull { it.scriptId == scriptId } ?: return@immediateTransaction false
            val effectiveCooldown = cooldownMs.coerceAtLeast(0L)
            if (target.lastFiredAtMs > 0L && (nowMs - target.lastFiredAtMs) < effectiveCooldown) {
                return@immediateTransaction false
            }
            db.scriptDao().upsertScript(target.copy(lastFiredAtMs = nowMs, updatedAtMs = nowMs))
            true
        }
    }
}

class ScriptTriggerEngine(
    private val cooldownStore: TriggerCooldownStore
) {

    suspend fun evaluate(
        event: TriggerEvent,
        scripts: List<MicroScriptRecord>
    ): List<MicroScriptRecord> {
        val fired = mutableListOf<MicroScriptRecord>()

        for (script in scripts) {
            if (!script.isEnabled || script.healState == "PAUSED_FAILS") continue
            val type = runCatching {
                ScriptTriggerType.valueOf(script.triggerType.uppercase(Locale.US))
            }.getOrNull() ?: continue

            val config = TriggerConfig.fromJson(script.triggerConfigJson)
            val matched = when (event) {
                is TriggerEvent.Manual -> type == ScriptTriggerType.MANUAL && script.scriptId == event.scriptId
                is TriggerEvent.ScheduleTick -> type == ScriptTriggerType.SCHEDULE &&
                    config.scheduleEpochMs > 0L &&
                    event.nowMs >= config.scheduleEpochMs
                is TriggerEvent.TextAppears -> type == ScriptTriggerType.ON_TEXT_APPEARS &&
                    matchesTextEvent(event, config)
            }

            if (matched && cooldownStore.tryClaimFire(script.scriptId, script.cooldownMs, event.nowMs)) {
                fired.add(script.copy(lastFiredAtMs = event.nowMs))
            }
        }
        return fired
    }

    private fun matchesTextEvent(
        event: TriggerEvent.TextAppears,
        config: TriggerConfig
    ): Boolean {
        val pkg = event.packageName.trim()
        if (pkg.isEmpty() || isProtectedFinancialPackage(pkg)) return false
        if (config.packageWhitelist.isEmpty() || pkg !in config.packageWhitelist) return false
        if (config.pattern.isBlank() || event.visibleTexts.isEmpty()) return false

        return when (config.matchMode) {
            TextMatchMode.EXACT -> event.visibleTexts.any { text ->
                text.trim().equals(config.pattern.trim(), ignoreCase = config.ignoreCase)
            }
            TextMatchMode.CONTAINS -> event.visibleTexts.any { text ->
                text.contains(config.pattern, ignoreCase = config.ignoreCase)
            }
            TextMatchMode.REGEX -> matchSafeRegex(config.pattern, config.ignoreCase, event.visibleTexts)
        }
    }

    private fun matchSafeRegex(
        rawPattern: String,
        ignoreCase: Boolean,
        texts: List<String>
    ): Boolean {
        if (rawPattern.length > TriggerConfig.MAX_REGEX_LENGTH) return false
        val regex = try {
            if (ignoreCase) Regex(rawPattern, RegexOption.IGNORE_CASE) else Regex(rawPattern)
        } catch (_: PatternSyntaxException) {
            return false
        }
        return texts.any { regex.containsMatchIn(it) }
    }

    companion object {
        private val protectedPackageKeywords = listOf(
            "upi", "paytm", "phonepe", "gpay", "tez", "bhim", "cred",
            "bank", "sbi", "hdfc", "icici", "axis", "kotak", "pnb",
            "wallet", "razorpay", "stripe", "authenticator", "paisa", "npci"
        )

        fun isProtectedFinancialPackage(packageName: String): Boolean {
            val lower = packageName.lowercase(Locale.US)
            return protectedPackageKeywords.any { lower.contains(it) }
        }
    }
}
