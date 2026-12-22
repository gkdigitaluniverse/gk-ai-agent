package com.gkhackter.aiagent.service

/**
 * Supported OEM families with aggressive background process killers.
 */
enum class OemFamily(val displayName: String, val skinName: String) {
    XIAOMI("Xiaomi / Redmi / POCO", "HyperOS / MIUI"),
    SAMSUNG("Samsung", "One UI"),
    ONEPLUS("OnePlus", "OxygenOS"),
    OPPO("Oppo / Realme", "ColorOS / Realme UI"),
    VIVO("Vivo / iQOO", "FuntouchOS / OriginOS"),
    MOTOROLA("Motorola", "MyUX / Hello UI"),
    GENERIC("Android", "Stock / AOSP")
}

/**
 * Single guided manual setting action for an OEM survival checklist.
 */
data class OemSurvivalStep(
    val id: String,
    val title: String,
    val instruction: String,
    val settingsIntentAction: String
)

/**
 * Complete OEM-specific background survival guide.
 */
data class OemSurvivalGuide(
    val family: OemFamily,
    val steps: List<OemSurvivalStep>,
    val riskNote: String
)

/**
 * Snapshot of live survival permissions on the device.
 */
data class DeviceSurvivalSnapshot(
    val manufacturer: String,
    val isAccessibilityEnabled: Boolean,
    val isBatteryUnrestricted: Boolean,
    val canScheduleExactAlarms: Boolean,
    val areNotificationsEnabled: Boolean,
    val lastHealthyAccessibilityHeartbeatMs: Long,
    val nowMs: Long
)

/**
 * Severity for periodic Accessibility revocation checks.
 */
enum class AccessibilityAlertLevel {
    HEALTHY,
    DEGRADED_CHECK_REQUIRED,
    URGENT_REVOKED
}

/**
 * Output of evaluating a [DeviceSurvivalSnapshot].
 */
data class DeviceSurvivalReport(
    val detectedOem: OemFamily,
    val guide: OemSurvivalGuide,
    val healthScorePercent: Int,
    val alertLevel: AccessibilityAlertLevel,
    val alertMessage: String?,
    val failingChecks: List<String>
)

/**
 * Evaluates OEM-specific survival health and triggers urgent alerts on Accessibility revocation.
 */
object OemSurvivalHealthChecker {

    const val ACTION_ACCESSIBILITY_SETTINGS = "android.settings.ACCESSIBILITY_SETTINGS"
    const val ACTION_BATTERY_SETTINGS = "android.settings.IGNORE_BATTERY_OPTIMIZATION_SETTINGS"
    const val ACTION_APP_DETAILS = "android.settings.APPLICATION_DETAILS_SETTINGS"
    const val ACTION_EXACT_ALARM_SETTINGS = "android.settings.REQUEST_SCHEDULE_EXACT_ALARM"

    const val HEARTBEAT_STALE_THRESHOLD_MS: Long = 30L * 60L * 1000L // 30 minutes

    fun detectOem(manufacturer: String): OemFamily {
        val m = manufacturer.trim().lowercase()
        return when {
            m.contains("xiaomi") || m.contains("redmi") || m.contains("poco") -> OemFamily.XIAOMI
            m.contains("samsung") -> OemFamily.SAMSUNG
            m.contains("oneplus") -> OemFamily.ONEPLUS
            m.contains("oppo") || m.contains("realme") -> OemFamily.OPPO
            m.contains("vivo") || m.contains("iqoo") -> OemFamily.VIVO
            m.contains("motorola") || m.contains("moto") -> OemFamily.MOTOROLA
            else -> OemFamily.GENERIC
        }
    }

    fun getGuide(family: OemFamily): OemSurvivalGuide {
        return when (family) {
            OemFamily.XIAOMI -> OemSurvivalGuide(
                family = family,
                steps = listOf(
                    OemSurvivalStep(
                        "mi_autostart",
                        "Enable Background Autostart",
                        "Settings > Apps > Manage Apps > GK AI Agent > Autostart ON.",
                        ACTION_APP_DETAILS
                    ),
                    OemSurvivalStep(
                        "mi_battery",
                        "Set Battery Saver to No Restrictions",
                        "App Info > Battery Saver > Select 'No restrictions'.",
                        ACTION_BATTERY_SETTINGS
                    ),
                    OemSurvivalStep(
                        "mi_lock",
                        "Lock App in Recents",
                        "Open Recents, long-press GK AI Agent card, and tap the Lock icon.",
                        ACTION_APP_DETAILS
                    )
                ),
                riskNote = "HyperOS/MIUI aggressively stops Accessibility services after idle cleanup unless locked."
            )

            OemFamily.SAMSUNG -> OemSurvivalGuide(
                family = family,
                steps = listOf(
                    OemSurvivalStep(
                        "sam_never_sleep",
                        "Add to Never Sleeping Apps",
                        "Settings > Battery > Background usage limits > Never sleeping apps > Add GK AI Agent.",
                        ACTION_BATTERY_SETTINGS
                    ),
                    OemSurvivalStep(
                        "sam_unrestricted",
                        "Set Battery to Unrestricted",
                        "App Info > Battery > Select 'Unrestricted'.",
                        ACTION_APP_DETAILS
                    )
                ),
                riskNote = "One UI Deep Sleep disables scheduled alarms and revokes Accessibility listeners."
            )

            OemFamily.ONEPLUS -> OemSurvivalGuide(
                family = family,
                steps = listOf(
                    OemSurvivalStep(
                        "op_autolaunch",
                        "Allow Auto-Launch & Background Activity",
                        "App Info > Battery usage > Enable 'Allow auto-launch' and 'Allow background activity'.",
                        ACTION_APP_DETAILS
                    ),
                    OemSurvivalStep(
                        "op_opt",
                        "Disable Battery Optimization",
                        "Settings > Battery > Battery optimization > GK AI Agent > Don't optimize.",
                        ACTION_BATTERY_SETTINGS
                    )
                ),
                riskNote = "OxygenOS freezes apps overnight unless auto-launch is enabled."
            )

            OemFamily.OPPO -> OemSurvivalGuide(
                family = family,
                steps = listOf(
                    OemSurvivalStep(
                        "oppo_bg",
                        "Allow Foreground & Background Activity",
                        "App Info > Battery usage > Enable 'Allow foreground activity' and 'Allow background activity'.",
                        ACTION_APP_DETAILS
                    ),
                    OemSurvivalStep(
                        "oppo_sleep",
                        "Disable Sleep Standby Optimization",
                        "Settings > Battery > Advanced settings > Sleep standby optimization OFF.",
                        ACTION_BATTERY_SETTINGS
                    )
                ),
                riskNote = "ColorOS/Realme UI clears Accessibility bindings during deep standby."
            )

            OemFamily.VIVO -> OemSurvivalGuide(
                family = family,
                steps = listOf(
                    OemSurvivalStep(
                        "vivo_autostart",
                        "Enable Autostart Permission",
                        "Settings > Apps > Autostart > Enable GK AI Agent.",
                        ACTION_APP_DETAILS
                    ),
                    OemSurvivalStep(
                        "vivo_power",
                        "Allow High Background Power Consumption",
                        "Settings > Battery > Background power consumption management > Allow high power.",
                        ACTION_BATTERY_SETTINGS
                    )
                ),
                riskNote = "FuntouchOS/OriginOS terminates foreground services when screen stays off."
            )

            OemFamily.MOTOROLA -> OemSurvivalGuide(
                family = family,
                steps = listOf(
                    OemSurvivalStep(
                        "moto_unrestricted",
                        "Set App Battery to Unrestricted",
                        "App Info > App battery usage > Select 'Unrestricted'.",
                        ACTION_BATTERY_SETTINGS
                    ),
                    OemSurvivalStep(
                        "moto_adaptive",
                        "Exclude from Adaptive Battery",
                        "Ensure Adaptive Battery does not restrict background schedules.",
                        ACTION_BATTERY_SETTINGS
                    )
                ),
                riskNote = "MyUX respects standard Doze exemptions when Unrestricted mode is set."
            )

            OemFamily.GENERIC -> OemSurvivalGuide(
                family = family,
                steps = listOf(
                    OemSurvivalStep(
                        "gen_unrestricted",
                        "Allow Unrestricted Battery",
                        "App Info > Battery > Select 'Unrestricted'.",
                        ACTION_BATTERY_SETTINGS
                    ),
                    OemSurvivalStep(
                        "gen_a11y",
                        "Keep Accessibility Service ON",
                        "Settings > Accessibility > GK AI Agent > Toggle ON.",
                        ACTION_ACCESSIBILITY_SETTINGS
                    )
                ),
                riskNote = "Standard Android Doze requires unrestricted battery for reliable exact scheduling."
            )
        }
    }

    fun evaluate(snapshot: DeviceSurvivalSnapshot): DeviceSurvivalReport {
        val oem = detectOem(snapshot.manufacturer)
        val guide = getGuide(oem)

        val failing = mutableListOf<String>()
        if (!snapshot.isAccessibilityEnabled) failing.add("ACCESSIBILITY_REVOKED")
        if (!snapshot.isBatteryUnrestricted) failing.add("BATTERY_RESTRICTED")
        if (!snapshot.canScheduleExactAlarms) failing.add("EXACT_ALARM_DENIED")
        if (!snapshot.areNotificationsEnabled) failing.add("NOTIFICATIONS_DISABLED")

        val passedCount = 4 - failing.size
        val score = (passedCount * 100) / 4

        val heartbeatAgeMs = (snapshot.nowMs - snapshot.lastHealthyAccessibilityHeartbeatMs).coerceAtLeast(0L)
        val (alertLevel, alertMessage) = when {
            !snapshot.isAccessibilityEnabled -> AccessibilityAlertLevel.URGENT_REVOKED to
                "URGENT: Accessibility permission was revoked. Automation paused until re-enabled."

            heartbeatAgeMs >= HEARTBEAT_STALE_THRESHOLD_MS -> AccessibilityAlertLevel.DEGRADED_CHECK_REQUIRED to
                "Accessibility heartbeat is stale (>30m). Verify ${oem.displayName} (${oem.skinName}) settings."

            else -> AccessibilityAlertLevel.HEALTHY to null
        }

        return DeviceSurvivalReport(
            detectedOem = oem,
            guide = guide,
            healthScorePercent = score,
            alertLevel = alertLevel,
            alertMessage = alertMessage,
            failingChecks = failing
        )
    }

    fun allSupportedOems(): List<OemFamily> = listOf(
        OemFamily.XIAOMI,
        OemFamily.SAMSUNG,
        OemFamily.ONEPLUS,
        OemFamily.OPPO,
        OemFamily.VIVO,
        OemFamily.MOTOROLA
    )
}
