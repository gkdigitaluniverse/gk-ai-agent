package com.gkhackter.aiagent.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.gkhackter.aiagent.GkAiAgentApp
import com.gkhackter.aiagent.agent.AgentRuntimeState
import com.gkhackter.aiagent.agent.FeedItemType
import com.gkhackter.aiagent.controller.HumanAlertSpeaker
import com.gkhackter.aiagent.controller.KillSwitchColorState
import com.gkhackter.aiagent.controller.Mode2ActionType
import com.gkhackter.aiagent.controller.Mode2AutoPermissionEngine
import com.gkhackter.aiagent.controller.OverlayController
import com.gkhackter.aiagent.controller.UiNodeSnapshot
import com.gkhackter.aiagent.security.SecurePreferences
import com.gkhackter.aiagent.security.SecurityGuardrail
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import kotlin.random.Random

/**
 * Crash-proof On-Device AccessibilityService:
 * - Every entry point is wrapped in try/catch so Android NEVER kills or disables the service.
 * - Throttles Mode 2 tree scans (350ms) and only scans Gemini packages to prevent ANR/battery kills.
 * - Captures screenshots via API 30+ AccessibilityService.takeScreenshot() with safe Main-thread overlay hiding.
 */
class AgentAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mode2Engine = Mode2AutoPermissionEngine()
    private var overlayController: OverlayController? = null
    private var alertSpeaker: HumanAlertSpeaker? = null
    private var fallbackPrefs: SecurePreferences? = null

    @Volatile
    private var lastScreenshotMs: Long = 0L
    @Volatile
    private var lastMode2ScanMs: Long = 0L

    private fun safePrefs(): SecurePreferences {
        return try {
            GkAiAgentApp.instance.securePrefs
        } catch (_: Throwable) {
            fallbackPrefs ?: SecurePreferences(applicationContext).also { fallbackPrefs = it }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        try {
            instance = this
            alertSpeaker = HumanAlertSpeaker(this)
            overlayController = OverlayController(this) {
                AgentForegroundService.stopAll(this)
                hideAllOverlays()
            }
        } catch (_: Throwable) {
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        try {
            val pkg = event?.packageName?.toString() ?: return
            val prefs = safePrefs()

            if (SecurityGuardrail.isPackageBlocked(pkg, prefs.setupCompleted)) {
                return
            }

            if (prefs.mode2Enabled && pkg in Mode2AutoPermissionEngine.ALLOWED_GEMINI_PACKAGES) {
                val now = System.currentTimeMillis()
                if (now - lastMode2ScanMs >= 350L) {
                    lastMode2ScanMs = now
                    processMode2OfflineAutoPermission(pkg, prefs)
                }
            }
        } catch (_: Throwable) {
            // Never allow an uncaught exception in AccessibilityService (Android would toggle it OFF)
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        try {
            overlayController?.hideBlackOverlay()
            overlayController?.removeKillSwitch()
            alertSpeaker?.shutdown()
            serviceScope.cancel()
        } catch (_: Throwable) {
        }
        if (instance === this) instance = null
        super.onDestroy()
    }

    /** Launches an installed Android app by name (e.g. "Instagram", "YouTube", "Chrome") or package name. */
    fun openAppByName(appName: String): Pair<Boolean, String> {
        return try {
            val query = appName.trim().lowercase()
            val pm = packageManager

            val aliasPkg = COMMON_APP_ALIASES[query]
                ?: COMMON_APP_ALIASES.entries.firstOrNull { query.contains(it.key) }?.value

            val resolvedPkg = aliasPkg ?: run {
                val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                }
                val apps = pm.queryIntentActivities(mainIntent, 0)
                apps.firstOrNull { ri ->
                    val label = ri.loadLabel(pm)?.toString()?.lowercase().orEmpty()
                    val pkg = ri.activityInfo.packageName.lowercase()
                    label == query || label.contains(query) || pkg == query || pkg.contains(query)
                }?.activityInfo?.packageName
            }

            if (resolvedPkg.isNullOrBlank()) {
                return false to "'$appName' ऐप फ़ोन में नहीं मिला।"
            }

            val guard = SecurityGuardrail.evaluateScreenAndAction(
                packageName = resolvedPkg,
                visibleText = appName,
                setupCompleted = safePrefs().setupCompleted
            )
            if (!guard.isAllowed) {
                return false to guard.reason
            }

            val launchIntent = pm.getLaunchIntentForPackage(resolvedPkg)
                ?: return false to "'$appName' ($resolvedPkg) लॉन्च नहीं हो सका।"
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(launchIntent)
            true to "$appName खोल दिया गया।"
        } catch (t: Throwable) {
            false to "$appName खोलने में त्रुटि: ${t.message}"
        }
    }

    fun showFloatingPill(statusLabel: String, state: KillSwitchColorState = KillSwitchColorState.GREEN_ACTIVE) {
        serviceScope.launch {
            try {
                overlayController?.showKillSwitch(state, statusLabel, useAccessibilityOverlay = true)
            } catch (_: Throwable) {
            }
        }
    }

    fun updateFloatingPill(statusLabel: String, state: KillSwitchColorState = KillSwitchColorState.GREEN_ACTIVE) {
        serviceScope.launch {
            try {
                overlayController?.updateKillSwitchState(state, statusLabel)
            } catch (_: Throwable) {
            }
        }
    }

    fun showBlackOverlayForUnattended(statusLabel: String = "अटेंडेड-मुक्त शेड्यूल चालू") {
        serviceScope.launch {
            try {
                overlayController?.showBlackOverlay(useAccessibilityOverlay = true)
                overlayController?.showKillSwitch(KillSwitchColorState.GREEN_ACTIVE, statusLabel, useAccessibilityOverlay = true)
            } catch (_: Throwable) {
            }
        }
    }

    fun hideAllOverlays() {
        serviceScope.launch {
            try {
                overlayController?.hideBlackOverlay()
                overlayController?.removeKillSwitch()
            } catch (_: Throwable) {
            }
        }
    }

    fun setKillSwitchPaused(reason: String = "Captcha/OTP पर रुका") {
        serviceScope.launch {
            try {
                overlayController?.updateKillSwitchState(KillSwitchColorState.YELLOW_PAUSED_NEEDS_HUMAN, reason)
                alertSpeaker?.speakVerificationPause(safePrefs().userDisplayName)
            } catch (_: Throwable) {
            }
        }
    }

    /** Called ONLY after unattended scheduled queue empties — NEVER on manual voice/text sessions. */
    fun lockScreenAutoSleep(): Boolean {
        return try {
            hideAllOverlays()
            performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        } catch (_: Throwable) {
            false
        }
    }

    fun pressBackGlobal(): Boolean = try {
        performGlobalAction(GLOBAL_ACTION_BACK)
    } catch (_: Throwable) {
        false
    }

    fun pressHomeGlobal(): Boolean = try {
        performGlobalAction(GLOBAL_ACTION_HOME)
    } catch (_: Throwable) {
        false
    }

    fun captureCompressedScreenshot(
        maxDimensionPx: Int = 384,
        onResult: (ByteArray?) -> Unit
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            onResult(null)
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastScreenshotMs < 1_000L) {
            onResult(null)
            return
        }
        lastScreenshotMs = now

        try {
            overlayController?.setBlackOverlayMomentarilyHidden(true)
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        overlayController?.setBlackOverlayMomentarilyHidden(false)
                        try {
                            val hwBuffer = screenshot.hardwareBuffer
                            val colorSpace = screenshot.colorSpace
                            val hwBitmap = Bitmap.wrapHardwareBuffer(hwBuffer, colorSpace)
                            hwBuffer.close()
                            if (hwBitmap == null) {
                                onResult(null)
                                return
                            }
                            val swBitmap = hwBitmap.copy(Bitmap.Config.ARGB_8888, false)
                            hwBitmap.recycle()

                            val scale = maxDimensionPx.toFloat() / maxOf(swBitmap.width, swBitmap.height).toFloat()
                            val scaled = if (scale < 1f) {
                                Bitmap.createScaledBitmap(
                                    swBitmap,
                                    (swBitmap.width * scale).toInt().coerceAtLeast(1),
                                    (swBitmap.height * scale).toInt().coerceAtLeast(1),
                                    true
                                )
                            } else swBitmap

                            val baos = ByteArrayOutputStream()
                            scaled.compress(Bitmap.CompressFormat.JPEG, 70, baos)
                            if (scaled !== swBitmap) scaled.recycle()
                            swBitmap.recycle()
                            onResult(baos.toByteArray())
                        } catch (_: Throwable) {
                            onResult(null)
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        overlayController?.setBlackOverlayMomentarilyHidden(false)
                        onResult(null)
                    }
                }
            )
        } catch (_: Throwable) {
            overlayController?.setBlackOverlayMomentarilyHidden(false)
            onResult(null)
        }
    }

    fun performHumanTap(xPx: Float, yPx: Float) {
        try {
            val path = Path().apply { moveTo(xPx.coerceAtLeast(1f), yPx.coerceAtLeast(1f)) }
            val duration = Random.nextLong(65L, 140L)
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0L, duration))
                .build()
            dispatchGesture(gesture, null, null)
        } catch (_: Throwable) {
        }
    }

    fun performCurvedSwipe(x1: Float, y1: Float, x2: Float, y2: Float) {
        try {
            val midX = ((x1 + x2) / 2f + Random.nextFloat() * 48f - 24f).coerceAtLeast(1f)
            val midY = ((y1 + y2) / 2f + Random.nextFloat() * 30f - 15f).coerceAtLeast(1f)
            val path = Path().apply {
                moveTo(x1.coerceAtLeast(1f), y1.coerceAtLeast(1f))
                quadTo(midX, midY, x2.coerceAtLeast(1f), y2.coerceAtLeast(1f))
            }
            val duration = Random.nextLong(260L, 480L)
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0L, duration))
                .build()
            dispatchGesture(gesture, null, null)
        } catch (_: Throwable) {
        }
    }

    fun typeTextIntoFocusedNode(text: String): Boolean {
        return try {
            val root = rootInActiveWindow ?: return false
            val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
            if (focused.isPassword) {
                setKillSwitchPaused("पासवर्ड फ़ील्ड पर सुरक्षित विराम")
                return false
            }
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        } catch (_: Throwable) {
            false
        }
    }

    fun readVisibleScreenText(): String {
        return try {
            val root = rootInActiveWindow ?: return ""
            collectAllText(root)
        } catch (_: Throwable) {
            ""
        }
    }

    private fun processMode2OfflineAutoPermission(pkg: String, prefs: SecurePreferences) {
        val root = rootInActiveWindow ?: return
        val warningNode = findNodeContainingText(root, Mode2AutoPermissionEngine.FLAGGED_WARNING_TEXT)
            ?: return

        val cardContainer = warningNode.parent ?: root
        val cardText = collectAllText(cardContainer)

        val buttonNodes = mutableMapOf<String, AccessibilityNodeInfo>()
        val buttonSnapshots = mutableListOf<UiNodeSnapshot>()
        collectClickableButtons(cardContainer, buttonNodes, buttonSnapshots)

        val scrollArrowPair = findScrollToBottomArrow(root)
        val decision = mode2Engine.evaluate(
            packageName = pkg,
            warningCardText = cardText,
            cardButtons = buttonSnapshots,
            scrollToBottomArrow = scrollArrowPair?.second
        )

        when (decision.action) {
            Mode2ActionType.CLICK_SCROLL_TO_BOTTOM -> {
                scrollArrowPair?.first?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                serviceScope.launch {
                    delay(1000L)
                    try {
                        processMode2OfflineAutoPermission(pkg, prefs)
                    } catch (_: Throwable) {
                    }
                }
            }
            Mode2ActionType.CLICK_TOP_PERMISSION_BUTTON -> {
                val target = decision.targetNodeId?.let { buttonNodes[it] }
                if (target != null && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    val count = prefs.incrementAutoPermissionClicks()
                    AgentRuntimeState.addFeedItem(
                        FeedItemType.ACTION_MILESTONE,
                        "⚡ मोड 2 ऑटो-परमिशन क्लिक (#$count)"
                    )
                }
            }
            Mode2ActionType.PAUSED_BY_GUARDRAIL -> {
                setKillSwitchPaused("सुरक्षा गार्डरेल विराम")
                AgentRuntimeState.addFeedItem(FeedItemType.SYSTEM_ALERT, decision.reason)
            }
            else -> Unit
        }
    }

    private fun findNodeContainingText(node: AccessibilityNodeInfo, needle: String): AccessibilityNodeInfo? {
        if (node.text?.toString()?.contains(needle, ignoreCase = true) == true) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            findNodeContainingText(child, needle)?.let { return it }
        }
        return null
    }

    private fun collectAllText(node: AccessibilityNodeInfo): String {
        val sb = StringBuilder()
        fun walk(n: AccessibilityNodeInfo, depth: Int) {
            if (depth > 25 || sb.length > 4000) return
            n.text?.toString()?.takeIf { it.isNotBlank() }?.let { sb.append(it).append(' ') }
            n.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { sb.append(it).append(' ') }
            for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it, depth + 1) }
        }
        walk(node, 0)
        return sb.toString().trim()
    }

    private fun collectClickableButtons(
        container: AccessibilityNodeInfo,
        nodeMap: MutableMap<String, AccessibilityNodeInfo>,
        snapshots: MutableList<UiNodeSnapshot>
    ) {
        var idx = 0
        fun walk(n: AccessibilityNodeInfo, depth: Int) {
            if (depth > 20) return
            val cls = n.className?.toString().orEmpty()
            val isButtonLike = n.isClickable && (cls.contains("Button", true) || n.text?.isNotBlank() == true)
            if (isButtonLike) {
                val rect = Rect()
                n.getBoundsInScreen(rect)
                val key = "btn_${idx++}"
                nodeMap[key] = n
                snapshots.add(
                    UiNodeSnapshot(
                        id = key,
                        text = n.text?.toString().orEmpty(),
                        contentDescription = n.contentDescription?.toString().orEmpty(),
                        className = cls,
                        isClickable = n.isClickable,
                        isVisibleToUser = n.isVisibleToUser,
                        top = rect.top,
                        left = rect.left,
                        right = rect.right,
                        bottom = rect.bottom
                    )
                )
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it, depth + 1) }
        }
        walk(container, 0)
    }

    private fun findScrollToBottomArrow(root: AccessibilityNodeInfo): Pair<AccessibilityNodeInfo, UiNodeSnapshot>? {
        val screenHeight = resources.displayMetrics.heightPixels
        val screenWidth = resources.displayMetrics.widthPixels
        var match: Pair<AccessibilityNodeInfo, UiNodeSnapshot>? = null
        fun walk(n: AccessibilityNodeInfo, depth: Int) {
            if (match != null || depth > 20) return
            if (n.isClickable && n.isVisibleToUser) {
                val cd = n.contentDescription?.toString().orEmpty().lowercase()
                val rect = Rect()
                n.getBoundsInScreen(rect)
                val isCenterX = rect.centerX() in (screenWidth / 3)..(2 * screenWidth / 3)
                val isLower = rect.centerY() > (screenHeight * 0.55f)
                if ((cd.contains("scroll") && cd.contains("bottom")) || (cd.contains("down") && isCenterX && isLower)) {
                    match = n to UiNodeSnapshot(
                        id = "scroll_bottom_arrow",
                        text = n.text?.toString().orEmpty(),
                        contentDescription = cd,
                        className = n.className?.toString().orEmpty(),
                        isClickable = true,
                        isVisibleToUser = true,
                        top = rect.top,
                        left = rect.left,
                        right = rect.right,
                        bottom = rect.bottom
                    )
                    return
                }
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it, depth + 1) }
        }
        walk(root, 0)
        return match
    }

    companion object {
        @Volatile
        var instance: AgentAccessibilityService? = null
            private set

        private val COMMON_APP_ALIASES = mapOf(
            "instagram" to "com.instagram.android",
            "इंस्टाग्राम" to "com.instagram.android",
            "youtube" to "com.google.android.youtube",
            "यूट्यूब" to "com.google.android.youtube",
            "chrome" to "com.android.chrome",
            "क्रोम" to "com.android.chrome",
            "whatsapp" to "com.whatsapp",
            "व्हाट्सएप" to "com.whatsapp",
            "gemini" to "com.google.android.apps.bard",
            "जेमिनी" to "com.google.android.apps.bard",
            "telegram" to "org.telegram.messenger",
            "maps" to "com.google.android.apps.maps",
            "google maps" to "com.google.android.apps.maps",
            "gmail" to "com.google.android.gm",
            "play store" to "com.android.vending",
            "drive" to "com.google.android.apps.docs",
            "calendar" to "com.google.android.calendar",
            "calculator" to "com.google.android.calculator",
            "camera" to "com.android.camera",
            "spotify" to "com.spotify.music",
            "x" to "com.twitter.android",
            "twitter" to "com.twitter.android"
        )
    }
}
