package com.gkhackter.aiagent.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.content.Context
import android.content.ClipboardManager
import android.content.ClipData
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
import com.gkhackter.aiagent.controller.NextStepActionType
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
 * Crash-proof On-Device AccessibilityService (Jarvis v3.0):
 * - Hosts Opensky/Jarvis Floating Orb + Quick-Control Pill + Live Response Caption Pill.
 * - Tracks exact agent gesture windows so any unauthorized human touch/app-switch during
 *   unattended runs immediately triggers Smart Anti-Theft Auto-Lock.
 * - Detects FLAG_SECURE screenshot failures and reports them for safe HITL pause.
 * - Every entry point is wrapped in try/catch so Android NEVER disables the service.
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
    private var mode2WatchdogJob: kotlinx.coroutines.Job? = null

    // Layer 1 Anti-Theft Human-Tamper gesture-window tracking
    @Volatile
    private var lastAgentGestureEndMs: Long = 0L
    @Volatile
    private var lastAgentActionWindowUntilMs: Long = 0L
    @Volatile
    private var isUnattendedTamperArmed: Boolean = false
    @Volatile
    private var tamperArmedAtMs: Long = 0L
    @Volatile
    private var tamperTouchGraceMs: Long = 1_200L
    @Volatile
    private var onTamperDetectedCallback: ((String) -> Unit)? = null

    private fun safePrefs(): SecurePreferences {
        return try {
            GkAiAgentApp.instance.securePrefs
        } catch (_: Throwable) {
            fallbackPrefs ?: SecurePreferences(applicationContext).also { fallbackPrefs = it }
        }
    }

    /** Strict Active-Bubble Gate: Watchdog & Auto Next Step NEVER run when floating bubble is OFF. */
    fun isFloatingBubbleRunning(): Boolean {
        return AgentRuntimeState.isFloatingBubbleActive.value || (overlayController?.isBubbleVisible() == true)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        try {
            instance = this
            alertSpeaker = HumanAlertSpeaker(this)
            overlayController = OverlayController(
                context = this,
                onEmergencyStopClicked = {
                    AgentForegroundService.stopAll(this)
                    hideAllOverlays()
                },
                onPauseResumeClicked = {
                    AgentForegroundService.toggleMute(this)
                },
                onSilentToggleClicked = {
                    AgentForegroundService.toggleSilentLibraryMode(this)
                },
                onQuickCommandSubmitted = { cmd ->
                    AgentForegroundService.sendTextCommand(this, cmd)
                }
            )
            startMode2WatchdogLoop()
        } catch (_: Throwable) {
        }
    }

    fun armUnattendedTamperGuard(
        sensitivity: String,
        onTamper: (String) -> Unit
    ) {
        tamperTouchGraceMs = when (sensitivity.uppercase()) {
            "LOW" -> 1_800L
            "HIGH" -> 800L
            else -> 1_200L
        }
        onTamperDetectedCallback = onTamper
        tamperArmedAtMs = System.currentTimeMillis()
        markAgentActionWindow(4_000L) // Startup grace window
        isUnattendedTamperArmed = true
    }

    fun disarmUnattendedTamperGuard() {
        isUnattendedTamperArmed = false
        onTamperDetectedCallback = null
    }

    private fun markAgentActionWindow(durationMs: Long) {
        val until = System.currentTimeMillis() + durationMs
        if (until > lastAgentActionWindowUntilMs) {
            lastAgentActionWindowUntilMs = until
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        try {
            val evt = event ?: return
            val pkg = evt.packageName?.toString() ?: return
            val prefs = safePrefs()

            // Layer 1 Anti-Theft check: unexpected human click/scroll outside agent's own gesture window
            if (isUnattendedTamperArmed &&
                pkg != packageName &&
                pkg != "com.android.systemui" &&
                (evt.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED ||
                    evt.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED)
            ) {
                val now = System.currentTimeMillis()
                if (now - tamperArmedAtMs > 4_000L &&
                    now > lastAgentActionWindowUntilMs &&
                    now > lastAgentGestureEndMs + tamperTouchGraceMs
                ) {
                    isUnattendedTamperArmed = false
                    onTamperDetectedCallback?.invoke("unexpected_human_touch:$pkg")
                    return
                }
            }

            if (SecurityGuardrail.isPackageBlocked(pkg, prefs.setupCompleted)) {
                return
            }

            if (isFloatingBubbleRunning() && prefs.mode2Enabled && pkg in Mode2AutoPermissionEngine.ALLOWED_GEMINI_PACKAGES) {
                val now = System.currentTimeMillis()
                if (now - lastMode2ScanMs >= 450L) {
                    lastMode2ScanMs = now
                    val handledPermission = processMode2OfflineAutoPermission(pkg, prefs)
                    if (!handledPermission && prefs.mode2NextStepRelayEnabled) {
                        processMode2NextStepRelay(pkg, prefs)
                    }
                }
            }
        } catch (_: Throwable) {
            // Never allow uncaught exceptions in AccessibilityService
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        try {
            mode2WatchdogJob?.cancel()
            disarmUnattendedTamperGuard()
            overlayController?.shutdown()
            alertSpeaker?.shutdown()
            serviceScope.cancel()
        } catch (_: Throwable) {
        }
        if (instance === this) instance = null
        super.onDestroy()
    }

    /** Launches an installed Android app by name (e.g. "Chrome", "YouTube", "Gemini") or package name. */
    fun openAppByName(appName: String): Pair<Boolean, String> {
        return try {
            markAgentActionWindow(2_500L)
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

    /** TURBO + PHASE 4: Opens any web URL, portal name (Google Flow, Kaggle, GitHub), or Google search directly in browser. */
    fun openUrlDirectly(rawUrl: String): Pair<Boolean, String> {
        return try {
            markAgentActionWindow(2_500L)
            val normalized = resolveSmartUrl(rawUrl)
            if (normalized.isBlank()) return false to "खाली URL है।"
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(normalized)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
            true to "ब्राउज़र में खोला: $normalized"
        } catch (t: Throwable) {
            false to "URL खोलने में त्रुटि: ${t.message}"
        }
    }

    /** Phase 4: Opens Android Quick Settings shade (for Screen Recorder, Wi-Fi, Torch, Bluetooth, etc.). */
    fun openQuickSettingsGlobal(): Boolean = try {
        markAgentActionWindow(2_000L)
        performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
    } catch (_: Throwable) {
        false
    }

    /** Phase 4: Scrolls down up to maxScrolls times to locate and tap a target button/text on long pages. */
    suspend fun scrollAndFindText(query: String, maxScrolls: Int = 4): Pair<Boolean, String> {
        val clean = query.trim()
        if (clean.isBlank()) return false to "खाली टेक्स्ट।"
        val firstTry = tapElementByText(clean)
        if (firstTry.first) return firstTry

        val dm = resources.displayMetrics
        val scrolls = maxScrolls.coerceIn(1, 6)
        for (attempt in 1..scrolls) {
            performCurvedSwipe(
                dm.widthPixels * 0.5f,
                dm.heightPixels * 0.76f,
                dm.widthPixels * 0.5f,
                dm.heightPixels * 0.28f
            )
            delay(480L)
            val hit = tapElementByText(clean)
            if (hit.first) {
                return true to "स्क्रॉल #$attempt के बाद '$clean' पर क्लिक किया।"
            }
        }
        return false to "$scrolls बार स्क्रॉल करने के बाद भी '$clean' स्क्रीन पर नहीं मिला।"
    }

    /** TURBO: Instantly clicks any visible UI node matching text/contentDescription in ~50ms. */
    fun tapElementByText(query: String): Pair<Boolean, String> {
        return try {
            val needle = query.trim().lowercase()
            if (needle.isBlank()) return false to "खाली टेक्स्ट।"
            val root = rootInActiveWindow ?: return false to "सक्रिय स्क्रीन नहीं मिली।"
            var bestNode: AccessibilityNodeInfo? = null

            fun search(node: AccessibilityNodeInfo?, depth: Int) {
                if (node == null || depth > 22 || bestNode != null) return
                val t = node.text?.toString()?.trim()?.lowercase().orEmpty()
                val d = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
                if (node.isVisibleToUser && (t == needle || d == needle || t.contains(needle) || d.contains(needle))) {
                    bestNode = node
                    return
                }
                for (i in 0 until node.childCount) {
                    search(node.getChild(i), depth + 1)
                }
            }
            search(root, 0)
            val target = bestNode ?: return false to "'$query' स्क्रीन पर नहीं मिला।"

            markAgentActionWindow(1_500L)
            var clickable: AccessibilityNodeInfo? = target
            var hops = 0
            while (clickable != null && !clickable.isClickable && hops < 5) {
                clickable = clickable.parent
                hops++
            }
            if (clickable != null && clickable.isClickable && clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                lastAgentGestureEndMs = System.currentTimeMillis()
                return true to "'$query' पर तुरंत क्लिक किया।"
            }
            val rect = Rect()
            target.getBoundsInScreen(rect)
            if (rect.width() > 0 && rect.height() > 0) {
                performHumanTap(rect.exactCenterX(), rect.exactCenterY())
                return true to "'$query' पर टैप किया।"
            }
            false to "'$query' क्लिक नहीं हो सका।"
        } catch (t: Throwable) {
            false to "टैप त्रुटि: ${t.message}"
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
                if (!AgentRuntimeState.isSilentLibraryMode.value) {
                    alertSpeaker?.speakVerificationPause(safePrefs().userDisplayName)
                }
            } catch (_: Throwable) {
            }
        }
    }

    /** Called ONLY when unattended scheduled queue empties OR Smart Anti-Theft tamper fires. */
    fun lockScreenAutoSleep(): Boolean {
        return try {
            hideAllOverlays()
            performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        } catch (_: Throwable) {
            false
        }
    }

    fun pressBackGlobal(): Boolean = try {
        markAgentActionWindow(1_500L)
        performGlobalAction(GLOBAL_ACTION_BACK)
    } catch (_: Throwable) {
        false
    }

    fun pressHomeGlobal(): Boolean = try {
        markAgentActionWindow(1_500L)
        performGlobalAction(GLOBAL_ACTION_HOME)
    } catch (_: Throwable) {
        false
    }

    fun captureCompressedScreenshot(
        maxDimensionPx: Int = 768,
        onSecureWindowDetected: (() -> Unit)? = null,
        onResult: (ByteArray?) -> Unit
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            onResult(null)
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastScreenshotMs < 450L) {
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
                        // ERROR_TAKE_SCREENSHOT_SECURE_WINDOW (code 5) or NO_ACCESSIBILITY_ACCESS
                        if (errorCode == 5) {
                            onSecureWindowDetected?.invoke()
                        }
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
            val duration = Random.nextLong(35L, 65L)
            markAgentActionWindow(duration + 1_600L)
            val path = Path().apply { moveTo(xPx.coerceAtLeast(1f), yPx.coerceAtLeast(1f)) }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0L, duration))
                .build()
            dispatchGesture(gesture, object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    lastAgentGestureEndMs = System.currentTimeMillis()
                }
                override fun onCancelled(gestureDescription: GestureDescription?) {
                    lastAgentGestureEndMs = System.currentTimeMillis()
                }
            }, null)
        } catch (_: Throwable) {
        }
    }

    fun performCurvedSwipe(x1: Float, y1: Float, x2: Float, y2: Float) {
        try {
            val duration = Random.nextLong(140L, 230L)
            markAgentActionWindow(duration + 1_800L)
            val midX = ((x1 + x2) / 2f + Random.nextFloat() * 48f - 24f).coerceAtLeast(1f)
            val midY = ((y1 + y2) / 2f + Random.nextFloat() * 30f - 15f).coerceAtLeast(1f)
            val path = Path().apply {
                moveTo(x1.coerceAtLeast(1f), y1.coerceAtLeast(1f))
                quadTo(midX, midY, x2.coerceAtLeast(1f), y2.coerceAtLeast(1f))
            }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0L, duration))
                .build()
            dispatchGesture(gesture, object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    lastAgentGestureEndMs = System.currentTimeMillis()
                }
                override fun onCancelled(gestureDescription: GestureDescription?) {
                    lastAgentGestureEndMs = System.currentTimeMillis()
                }
            }, null)
        } catch (_: Throwable) {
        }
    }

    fun typeTextIntoFocusedNode(text: String, appendIfNonEmpty: Boolean = false): Pair<Boolean, String> {
        return try {
            markAgentActionWindow(2_500L)
            val root = rootInActiveWindow ?: return false to "सक्रिय स्क्रीन नहीं मिली।"

            // 1. Universal target resolution: focused input first, then fallback to visible editable node
            var target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                ?: findBestEditableNode(root)
                ?: return false to "स्क्रीन पर कोई टेक्स्ट बॉक्स नहीं मिला। पहले इनपुट बॉक्स पर टैप करें।"

            if (!target.isFocused) {
                target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                Thread.sleep(100L)
                root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let { target = it }
            }

            if (target.isPassword) {
                return false to "सुरक्षा रोक: पासवर्ड फ़ील्ड में टाइप करना बंद है।"
            }

            val pkg = root.packageName?.toString()?.lowercase().orEmpty()
            val rawExisting = target.text?.toString().orEmpty()
            val hintText = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                target.hintText?.toString().orEmpty()
            } else ""
            val isRealExistingData = rawExisting.isNotBlank() &&
                rawExisting.trim() != hintText.trim()

            // HARD ZERO-DATA-LOSS GUARD: NEVER overwrite existing user notes, docs, or API keys!
            val sensitiveKeyMarkers = listOf("aiza", "sk-", "ghp_", "eyj", "api_key", "apikey", "secret", "token", "supabase", "cloudflare", "password", "key")
            val lowerExisting = rawExisting.lowercase()
            if (isRealExistingData && sensitiveKeyMarkers.any { lowerExisting.contains(it) }) {
                AgentRuntimeState.addFeedItem(
                    FeedItemType.SYSTEM_ALERT,
                    "🛡️ सुरक्षा रोक: इस नोट में API Key/गोपनीय डेटा मिला — उसे बिल्कुल नहीं छुआ गया!"
                )
                return false to "सुरक्षा रोक: इस बॉक्स में API Key या गोपनीय डेटा है! इसे बिल्कुल न छुएँ—नई खाली नोट बनाएँ या save_internal_note से सेव करें।"
            }

            val isProtectedNoteApp = pkg.contains("keep") || pkg.contains("note") || pkg.contains("docs") || pkg.contains("notion") || pkg.contains("obsidian")
            if (isRealExistingData && isProtectedNoteApp) {
                AgentRuntimeState.addFeedItem(
                    FeedItemType.SYSTEM_ALERT,
                    "🛡️ डेटा सुरक्षा रोक: नोट ऐप में पुराना डेटा मौजूद था — ओवरराइट रोका गया!"
                )
                return false to "डेटा सुरक्षा रोक: इस नोट ऐप में पहले से यूज़र का डेटा मौजूद है (ओवरराइट मना है)। कृपया save_internal_note टूल इस्तेमाल करें या नई खाली नोट बनाएँ।"
            }

            val finalText = if (isRealExistingData && appendIfNonEmpty) {
                "$rawExisting\n$text"
            } else {
                text
            }

            val isBrowserOrWebView = pkg.contains("chrome") || pkg.contains("webview") ||
                pkg.contains("browser") || pkg.contains("firefox") || pkg.contains("brave") || pkg.contains("edge")

            // 2. Copy to clipboard for universal React/WebView/contenteditable paste support
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("gk_agent_input", finalText))

            val probeToken = finalText.trim().take(12).lowercase()
            fun verifyInserted(node: AccessibilityNodeInfo): Boolean {
                return try {
                    node.refresh()
                    val nowText = node.text?.toString().orEmpty().lowercase()
                    probeToken.isEmpty() || nowText.contains(probeToken)
                } catch (_: Throwable) {
                    false
                }
            }

            // 3. Primary for Chrome/WebView: Clipboard + ACTION_PASTE (select all when replacing)
            if (isBrowserOrWebView) {
                if (isRealExistingData && !appendIfNonEmpty) {
                    val selArgs = Bundle().apply {
                        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, rawExisting.length)
                    }
                    target.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selArgs)
                }
                val pasted = target.performAction(AccessibilityNodeInfo.ACTION_PASTE)
                if (pasted) {
                    Thread.sleep(140L)
                    if (verifyInserted(target)) {
                        return true to "टेक्स्ट क्लिपबोर्ड पेस्ट से सफलतापूर्वक लिखा और सत्यापित किया गया।"
                    }
                }
            }

            // 4. Native ACTION_SET_TEXT (works best on standard Android EditText)
            val setArgs = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, finalText)
            }
            val setOk = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, setArgs)
            if (setOk) {
                Thread.sleep(120L)
                if (verifyInserted(target)) {
                    return true to "टेक्स्ट सुरक्षित रूप से लिखा और सत्यापित किया गया।"
                }
            }

            // 5. Final universal fallback: ACTION_PASTE on any remaining node (e.g. custom Compose/React editor)
            val fallbackPaste = target.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            if (fallbackPaste) {
                Thread.sleep(140L)
                val verified = verifyInserted(target)
                return true to if (verified) {
                    "टेक्स्ट पेस्ट द्वारा लिखा और सत्यापित किया गया।"
                } else {
                    "क्लिपबोर्ड से पेस्ट कमांड भेजी गई (कृपया स्क्रीन पर देख लें)।"
                }
            }

            false to "टेक्स्ट बॉक्स ने इनपुट स्वीकार नहीं किया। टेक्स्ट क्लिपबोर्ड में कॉपी कर दिया गया है।"
        } catch (t: Throwable) {
            false to "टाइप त्रुटि: ${t.message}"
        }
    }

    private fun findBestEditableNode(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (root == null) return null
        val candidates = mutableListOf<AccessibilityNodeInfo>()
        fun walk(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 22) return
            val cls = node.className?.toString()?.lowercase().orEmpty()
            val looksEditable = node.isEditable ||
                cls.contains("edittext") ||
                cls.contains("autocompletetextview") ||
                cls.contains("textarea")
            if (looksEditable && node.isVisibleToUser && node.isEnabled) {
                candidates.add(node)
            }
            for (i in 0 until node.childCount) {
                walk(node.getChild(i), depth + 1)
            }
        }
        walk(root, 0)
        return candidates.firstOrNull { it.isFocused } ?: candidates.firstOrNull()
    }


    // --- Step 5: Indexed UI Map for pinpoint tap_id / paste_into_id across ANY app or website ---
    private data class IndexedUiNode(
        val id: Int,
        val label: String,
        val kind: String,
        val isEditable: Boolean,
        val centerX: Int,
        val centerY: Int
    )

    @Volatile
    private var lastIndexedUiMap: List<IndexedUiNode> = emptyList()

    fun buildIndexedUiMap(maxItems: Int = 45): Pair<String, String> {
        return try {
            val root = rootInActiveWindow ?: return "" to "सक्रिय स्क्रीन नहीं मिली।"
            val pkg = root.packageName?.toString().orEmpty()
            val items = mutableListOf<IndexedUiNode>()
            val seenBounds = mutableSetOf<String>()

            fun walk(node: AccessibilityNodeInfo?, depth: Int) {
                if (node == null || depth > 24 || items.size >= maxItems) return
                if (node.isVisibleToUser && node.isEnabled) {
                    val cls = node.className?.toString()?.lowercase().orEmpty()
                    val isEditable = node.isEditable ||
                        cls.contains("edittext") ||
                        cls.contains("textarea") ||
                        cls.contains("autocompletetextview")
                    val isInteractive = isEditable || node.isClickable || node.isCheckable || node.isLongClickable

                    val rawLabel = (
                        node.text?.toString()?.trim().takeUnless { it.isNullOrBlank() }
                            ?: node.contentDescription?.toString()?.trim().takeUnless { it.isNullOrBlank() }
                            ?: (if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                                node.hintText?.toString()?.trim()
                            } else null)
                    ).orEmpty().replace("\n", " ").take(48)

                    if (isInteractive && (rawLabel.isNotBlank() || isEditable)) {
                        val rect = Rect()
                        node.getBoundsInScreen(rect)
                        if (rect.width() >= 18 && rect.height() >= 18 && rect.centerX() > 0 && rect.centerY() > 0) {
                            val bKey = "${rect.centerX() / 20}_${rect.centerY() / 20}_$rawLabel"
                            if (seenBounds.add(bKey)) {
                                val kind = when {
                                    isEditable -> "INPUT"
                                    node.isCheckable -> "TOGGLE"
                                    else -> "BUTTON"
                                }
                                items.add(
                                    IndexedUiNode(
                                        id = items.size + 1,
                                        label = rawLabel.ifBlank { "(empty input)" },
                                        kind = kind,
                                        isEditable = isEditable,
                                        centerX = rect.centerX(),
                                        centerY = rect.centerY()
                                    )
                                )
                            }
                        }
                    }
                }
                for (i in 0 until node.childCount) {
                    walk(node.getChild(i), depth + 1)
                }
            }

            walk(root, 0)
            lastIndexedUiMap = items
            if (items.isEmpty()) {
                return pkg to "इस स्क्रीन पर कोई इंटरैक्टिव बटन या इनपुट बॉक्स नहीं मिला।"
            }
            val formatted = items.joinToString("\n") {
                "[${it.id}] ${it.kind} \"${it.label}\" (${it.centerX},${it.centerY})"
            }
            pkg to formatted
        } catch (t: Throwable) {
            "" to "UI मैप त्रुटि: ${t.message}"
        }
    }

    fun tapByUiId(id: Int): Pair<Boolean, String> {
        if (id <= 0) return false to "अमान्य UI ID [$id] — पहले get_ui_map कॉल करें।"
        var entry = lastIndexedUiMap.firstOrNull { it.id == id }
        if (entry == null) {
            buildIndexedUiMap()
            entry = lastIndexedUiMap.firstOrNull { it.id == id }
        }
        val target = entry ?: return false to "UI ID [$id] नहीं मिला। पहले get_ui_map कॉल करें।"
        performHumanTap(target.centerX.toFloat(), target.centerY.toFloat())
        return true to "ID [$id] (${target.label}) पर टैप किया गया।"
    }

    fun pasteIntoUiId(id: Int, text: String, appendIfNonEmpty: Boolean = false): Pair<Boolean, String> {
        var entry = lastIndexedUiMap.firstOrNull { it.id == id }
        if (entry == null) {
            buildIndexedUiMap()
            entry = lastIndexedUiMap.firstOrNull { it.id == id }
        }
        val target = entry ?: return false to "UI ID [$id] नहीं मिला। पहले get_ui_map कॉल करें।"
        performHumanTap(target.centerX.toFloat(), target.centerY.toFloat())
        Thread.sleep(220L)
        return typeTextIntoFocusedNode(text, appendIfNonEmpty)
    }

    fun readVisibleScreenText(): Pair<String, String> {
        return try {
            val root = rootInActiveWindow ?: return "" to ""
            val pkg = root.packageName?.toString().orEmpty()
            val sb = StringBuilder()
            collectText(root, sb, 0)
            pkg to sb.toString().take(3000)
        } catch (_: Throwable) {
            "" to ""
        }
    }

    private fun collectText(node: AccessibilityNodeInfo?, sb: StringBuilder, depth: Int) {
        if (node == null || depth > 24 || sb.length > 3000) return
        val t = node.text?.toString()?.trim()
        val d = node.contentDescription?.toString()?.trim()
        if (!t.isNullOrEmpty()) sb.append(t).append('\n')
        else if (!d.isNullOrEmpty()) sb.append(d).append('\n')
        for (i in 0 until node.childCount) {
            collectText(node.getChild(i), sb, depth + 1)
        }
    }

    private fun startMode2WatchdogLoop() {
        mode2WatchdogJob?.cancel()
        mode2WatchdogJob = serviceScope.launch(Dispatchers.Main) {
            while (true) {
                delay(750L)
                try {
                    // HARD GATE: Do NOTHING unless user has activated the floating bubble ("गोल घेरा")
                    if (!isFloatingBubbleRunning()) continue
                    val prefs = safePrefs()
                    if (!prefs.mode2Enabled) continue
                    val root = rootInActiveWindow ?: continue
                    val pkg = root.packageName?.toString() ?: continue
                    if (pkg in Mode2AutoPermissionEngine.ALLOWED_GEMINI_PACKAGES) {
                        val now = System.currentTimeMillis()
                        if (now - lastMode2ScanMs >= 450L) {
                            lastMode2ScanMs = now
                            val handledPermission = processMode2OfflineAutoPermission(pkg, prefs)
                            if (!handledPermission && prefs.mode2NextStepRelayEnabled) {
                                processMode2NextStepRelay(pkg, prefs)
                            }
                        }
                    }
                } catch (_: Throwable) {
                }
            }
        }
    }

    /**
     * Returns true if a Mode 2 permission action (click or scroll) was taken on an authentic Gemini safety card.
     */
    private fun processMode2OfflineAutoPermission(packageName: String, prefs: SecurePreferences): Boolean {
        if (!isFloatingBubbleRunning()) return false
        val root = rootInActiveWindow ?: return false
        val fullText = StringBuilder()
        collectText(root, fullText, 0)
        val warningText = fullText.toString()
        val lowerAll = warningText.lowercase()
        val hasAuthenticWarningCard = Mode2AutoPermissionEngine.STRICT_WARNING_MARKERS.any { lowerAll.contains(it) }
        if (!hasAuthenticWarningCard) return false

        val screenHeight = resources.displayMetrics.heightPixels
        val cardButtons = mutableListOf<UiNodeSnapshot>()
        val nodeById = mutableMapOf<String, AccessibilityNodeInfo>()
        var scrollArrow: UiNodeSnapshot? = null
        var counter = 0

        fun findClickableAncestor(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            var cur: AccessibilityNodeInfo? = node
            var hops = 0
            while (cur != null && hops < 4) {
                if (cur.isClickable) return cur
                cur = cur.parent
                hops++
            }
            return null
        }

        fun traverse(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 28 || counter > 450) return
            val rect = Rect()
            node.getBoundsInScreen(rect)
            val id = "node_${counter++}"
            val text = node.text?.toString().orEmpty()
            val desc = node.contentDescription?.toString().orEmpty()
            val cls = node.className?.toString().orEmpty()
            val lowerDesc = desc.lowercase()
            val lowerTxt = text.lowercase().trim()

            // Detect circular scroll-to-bottom ↓ arrow button
            val isScrollArrow = (lowerDesc.contains("scroll") && (lowerDesc.contains("bottom") || lowerDesc.contains("down"))) ||
                lowerDesc.contains("नीचे") ||
                lowerTxt == "↓" ||
                (cls.contains("ImageButton", true) && rect.centerY() > screenHeight * 0.55f && rect.centerY() < screenHeight * 0.88f && rect.width() in 60..200 && rect.height() in 60..200)

            val clickableTarget = if (node.isClickable) node else findClickableAncestor(node)
            val effectivelyClickable = clickableTarget != null
            val targetEnabled = clickableTarget?.isEnabled ?: node.isEnabled

            val snap = UiNodeSnapshot(
                id = id,
                text = text,
                contentDescription = desc,
                className = cls,
                isClickable = effectivelyClickable,
                isVisibleToUser = node.isVisibleToUser,
                top = rect.top,
                left = rect.left,
                right = rect.right,
                bottom = rect.bottom,
                isEnabled = targetEnabled
            )
            if (effectivelyClickable && node.isVisibleToUser) {
                nodeById[id] = clickableTarget!!
                if (isScrollArrow) {
                    scrollArrow = snap
                } else if (text.isNotBlank() || desc.isNotBlank()) {
                    cardButtons.add(snap)
                }
            }
            for (i in 0 until node.childCount) {
                traverse(node.getChild(i), depth + 1)
            }
        }
        traverse(root, 0)

        val decision = mode2Engine.evaluate(
            packageName = packageName,
            warningCardText = warningText,
            cardButtons = cardButtons,
            scrollToBottomArrow = scrollArrow,
            screenHeightPx = screenHeight,
            isFloatingBubbleActive = isFloatingBubbleRunning()
        )

        when (decision.action) {
            Mode2ActionType.CLICK_SCROLL_TO_BOTTOM -> {
                markAgentActionWindow(1_800L)
                val target = decision.targetNodeId?.let { nodeById[it] } ?: return false
                val clicked = target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                if (!clicked) {
                    val r = Rect()
                    target.getBoundsInScreen(r)
                    if (r.width() > 0 && r.height() > 0) performHumanTap(r.exactCenterX(), r.exactCenterY())
                }
                serviceScope.launch {
                    delay(700L)
                    try {
                        if (isFloatingBubbleRunning()) processMode2OfflineAutoPermission(packageName, prefs)
                    } catch (_: Throwable) {
                    }
                }
                return true
            }
            Mode2ActionType.AUTO_SCROLL_CARD_DOWN -> {
                val dm = resources.displayMetrics
                performCurvedSwipe(
                    dm.widthPixels * 0.5f,
                    dm.heightPixels * 0.72f,
                    dm.widthPixels * 0.5f,
                    dm.heightPixels * 0.32f
                )
                serviceScope.launch {
                    delay(650L)
                    try {
                        if (isFloatingBubbleRunning()) processMode2OfflineAutoPermission(packageName, prefs)
                    } catch (_: Throwable) {
                    }
                }
                return true
            }
            Mode2ActionType.CLICK_TOP_PERMISSION_BUTTON -> {
                markAgentActionWindow(1_800L)
                val target = decision.targetNodeId?.let { nodeById[it] } ?: return false
                var ok = target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                if (!ok) {
                    val r = Rect()
                    target.getBoundsInScreen(r)
                    if (r.width() > 0 && r.height() > 0) {
                        performHumanTap(r.exactCenterX(), r.exactCenterY())
                        ok = true
                    }
                }
                if (ok) {
                    val count = prefs.incrementAutoPermissionClicks()
                    val btnName = decision.matchedLabel.ifBlank { "Allow" }
                    updateFloatingPill("⚡ अनुमति दी ('$btnName' #$count)", KillSwitchColorState.GREEN_ACTIVE)
                    AgentRuntimeState.addFeedItem(
                        FeedItemType.ACTION_MILESTONE,
                        "⚡ वॉचडॉग (0 API): '$btnName' दबाया (कुल: $count)"
                    )
                }
                return ok
            }
            Mode2ActionType.PAUSED_BY_GUARDRAIL -> {
                setKillSwitchPaused(decision.reason)
                return true
            }
            else -> return false
        }
    }

    /**
     * Built-in 0-API Auto Next Step Relay inside Mode 2:
     * Runs ONLY when the floating bubble ("गोल घेरा") is active and Gemini is in foreground.
     */
    private fun processMode2NextStepRelay(packageName: String, prefs: SecurePreferences) {
        if (!isFloatingBubbleRunning() || !prefs.mode2NextStepRelayEnabled) return
        val root = rootInActiveWindow ?: return

        val responseLines = mutableListOf<String>()
        var inputNode: AccessibilityNodeInfo? = null
        var inputSnap: UiNodeSnapshot? = null
        var sendNode: AccessibilityNodeInfo? = null
        var sendSnap: UiNodeSnapshot? = null
        var scrollArrowNode: AccessibilityNodeInfo? = null
        var scrollArrowSnap: UiNodeSnapshot? = null
        val screenHeight = resources.displayMetrics.heightPixels
        var isGenerating = false
        var counter = 0

        fun traverse(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 28 || counter > 500) return
            val id = "ns_${counter++}"
            val rect = Rect()
            node.getBoundsInScreen(rect)
            val cls = node.className?.toString().orEmpty()
            val text = node.text?.toString().orEmpty()
            val desc = node.contentDescription?.toString().orEmpty()
            val lowerLabel = (text.ifBlank { desc }).trim().lowercase()

            val isEditable = node.isEditable ||
                cls.contains("EditText", true) ||
                cls.contains("AutoCompleteTextView", true)

            if (node.isVisibleToUser) {
                if (isEditable && node.isEnabled) {
                    if (inputNode == null || rect.bottom > (inputSnap?.bottom ?: 0)) {
                        inputNode = node
                        inputSnap = UiNodeSnapshot(
                            id = id,
                            text = text,
                            contentDescription = desc,
                            className = cls,
                            isClickable = node.isClickable,
                            isVisibleToUser = true,
                            top = rect.top,
                            left = rect.left,
                            right = rect.right,
                            bottom = rect.bottom,
                            isEnabled = node.isEnabled
                        )
                    }
                } else {
                    if (text.isNotBlank()) {
                        text.lines().forEach { line ->
                            val clean = line.trim()
                            if (clean.isNotEmpty()) responseLines.add(clean)
                        }
                    }
                }

                if (Mode2AutoPermissionEngine.GENERATING_STOP_KEYWORDS.any { lowerLabel.contains(it) }) {
                    isGenerating = true
                }

                // Detect circular scroll-to-bottom ↓ arrow button on long Gemini responses
                val isScrollArrow = (desc.lowercase().contains("scroll") && (desc.lowercase().contains("bottom") || desc.lowercase().contains("down"))) ||
                    desc.contains("नीचे") ||
                    text.trim() == "↓" ||
                    (cls.contains("ImageButton", true) && rect.centerY() > screenHeight * 0.55f && rect.centerY() < screenHeight * 0.88f && rect.width() in 55..210 && rect.height() in 55..210)
                if (isScrollArrow) {
                    var cur: AccessibilityNodeInfo? = node
                    var hops = 0
                    while (cur != null && !cur.isClickable && hops < 3) {
                        cur = cur.parent
                        hops++
                    }
                    if (cur != null && cur.isClickable && cur.isEnabled) {
                        scrollArrowNode = cur
                        scrollArrowSnap = UiNodeSnapshot(
                            id = id,
                            text = text,
                            contentDescription = desc,
                            className = cls,
                            isClickable = true,
                            isVisibleToUser = true,
                            top = rect.top,
                            left = rect.left,
                            right = rect.right,
                            bottom = rect.bottom,
                            isEnabled = true
                        )
                    }
                }

                if ((node.isClickable || node.parent?.isClickable == true) &&
                    Mode2AutoPermissionEngine.SEND_BUTTON_KEYWORDS.any { lowerLabel == it || lowerLabel.contains(it) }
                ) {
                    val clickable = if (node.isClickable) node else node.parent
                    if (clickable != null) {
                        sendNode = clickable
                        sendSnap = UiNodeSnapshot(
                            id = id,
                            text = text,
                            contentDescription = desc,
                            className = cls,
                            isClickable = true,
                            isVisibleToUser = true,
                            top = rect.top,
                            left = rect.left,
                            right = rect.right,
                            bottom = rect.bottom,
                            isEnabled = clickable.isEnabled
                        )
                    }
                }
            }

            for (i in 0 until node.childCount) {
                traverse(node.getChild(i), depth + 1)
            }
        }
        traverse(root, 0)

        val decision = mode2Engine.evaluateNextStepRelay(
            packageName = packageName,
            isFloatingBubbleActive = isFloatingBubbleRunning(),
            nextStepEnabled = prefs.mode2NextStepRelayEnabled,
            triggerKeyword = prefs.nextStepTriggerKeyword,
            replyText = prefs.nextStepReplyText,
            responseTextLines = responseLines,
            isGeminiGenerating = isGenerating,
            inputNode = inputSnap,
            sendButtonNode = sendSnap,
            autoLockEnabled = prefs.mode2AutoLockEnabled,
            lockTriggerKeyword = prefs.mode2LockTriggerKeyword,
            scrollToBottomArrow = scrollArrowSnap
        )

        if (decision.action == NextStepActionType.SCROLL_DOWN_TO_LATEST) {
            val targetArrow = scrollArrowNode ?: return
            markAgentActionWindow(1_500L)
            val clicked = targetArrow.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            if (!clicked) {
                val r = Rect()
                targetArrow.getBoundsInScreen(r)
                if (r.width() > 0 && r.height() > 0) performHumanTap(r.exactCenterX(), r.exactCenterY())
            }
            return
        }

        if (decision.action == NextStepActionType.LOCK_PHONE_AND_STOP) {
            AgentRuntimeState.addFeedItem(
                FeedItemType.ACTION_MILESTONE,
                "🔒 सभी स्टेप पूरे हुए — फ़ोन सुरक्षित लॉक करके गोल घेरा बंद किया गया।"
            )
            AgentForegroundService.stopAll(this)
            lockScreenAutoSleep()
            return
        }

        if (decision.action != NextStepActionType.SEND_NEXT_STEP_PROMPT) return
        val targetEdit = inputNode ?: return
        val reply = decision.replyText

        serviceScope.launch(Dispatchers.Main) {
            try {
                if (!isFloatingBubbleRunning()) return@launch
                markAgentActionWindow(3_000L)
                targetEdit.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                targetEdit.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                delay(140L)

                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("gk_next_step", reply))

                val setArgs = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, reply)
                }
                val pasted = targetEdit.performAction(AccessibilityNodeInfo.ACTION_PASTE) ||
                    targetEdit.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, setArgs)
                if (!pasted) {
                    typeTextIntoFocusedNode(reply, appendIfNonEmpty = false)
                }
                delay(280L)

                // Re-scan active window for Send button (often appears only after text is typed)
                val freshRoot = rootInActiveWindow
                var freshSend: AccessibilityNodeInfo? = null
                fun findSend(n: AccessibilityNodeInfo?, depth: Int) {
                    if (n == null || depth > 26 || freshSend != null) return
                    val lbl = (n.text?.toString()?.ifBlank { n.contentDescription?.toString().orEmpty() }
                        ?: n.contentDescription?.toString().orEmpty()).trim().lowercase()
                    if (n.isVisibleToUser && lbl.isNotEmpty() &&
                        Mode2AutoPermissionEngine.SEND_BUTTON_KEYWORDS.any { lbl == it || lbl.contains(it) }
                    ) {
                        var cur: AccessibilityNodeInfo? = n
                        var hops = 0
                        while (cur != null && !cur.isClickable && hops < 3) {
                            cur = cur.parent
                            hops++
                        }
                        if (cur != null && cur.isClickable && cur.isEnabled) {
                            freshSend = cur
                            return
                        }
                    }
                    for (i in 0 until n.childCount) {
                        findSend(n.getChild(i), depth + 1)
                    }
                }
                findSend(freshRoot, 0)
                val finalSend = freshSend ?: sendNode
                var sent = false
                if (finalSend != null) {
                    sent = finalSend.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    if (!sent) {
                        val r = Rect()
                        finalSend.getBoundsInScreen(r)
                        if (r.width() > 0 && r.height() > 0) {
                            performHumanTap(r.exactCenterX(), r.exactCenterY())
                            sent = true
                        }
                    }
                }
                if (sent) {
                    val count = prefs.incrementAutoNextStepCount()
                    updateFloatingPill("⚡ Next Step भेजा (#$count)", KillSwitchColorState.GREEN_ACTIVE)
                    AgentRuntimeState.addFeedItem(
                        FeedItemType.ACTION_MILESTONE,
                        "⚡ Auto Next Step (0 API): '$reply' भेजा गया (कुल: $count)"
                    )
                }
            } catch (_: Throwable) {
            }
        }
    }

    companion object {
        @Volatile
        var instance: AgentAccessibilityService? = null
            private set

        private val KNOWN_PORTAL_URLS = mapOf(
            "google flow" to "https://labs.google/fx/tools/flow",
            "flow" to "https://labs.google/fx/tools/flow",
            "गूगल फ्लो" to "https://labs.google/fx/tools/flow",
            "kaggle" to "https://www.kaggle.com",
            "कैगल" to "https://www.kaggle.com",
            "github trending" to "https://github.com/trending",
            "github" to "https://github.com",
            "गिटहब" to "https://github.com",
            "chatgpt" to "https://chatgpt.com",
            "gemini" to "https://gemini.google.com",
            "youtube studio" to "https://studio.youtube.com",
            "instagram" to "https://www.instagram.com",
            "canva" to "https://www.canva.com",
            "google labs" to "https://labs.google"
        )

        fun resolveSmartUrl(rawInput: String): String {
            val trimmed = rawInput.trim()
            if (trimmed.isBlank()) return ""
            val lower = trimmed.lowercase()
            KNOWN_PORTAL_URLS.entries.firstOrNull { lower == it.key || lower.contains(it.key) }?.let {
                if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
                    return it.value
                }
            }
            if (lower.startsWith("http://") || lower.startsWith("https://")) {
                return trimmed
            }
            if (!trimmed.contains(" ") && trimmed.contains(".")) {
                return "https://$trimmed"
            }
            val encoded = java.net.URLEncoder.encode(trimmed, "UTF-8")
            return "https://www.google.com/search?q=$encoded"
        }

        private val COMMON_APP_ALIASES = mapOf(
            "instagram" to "com.instagram.android",
            "insta" to "com.instagram.android",
            "इंस्टाग्राम" to "com.instagram.android",
            "youtube" to "com.google.android.youtube",
            "यूट्यूब" to "com.google.android.youtube",
            "youtube studio" to "com.google.android.apps.youtube.creator",
            "yt studio" to "com.google.android.apps.youtube.creator",
            "whatsapp" to "com.whatsapp",
            "व्हाट्सएप" to "com.whatsapp",
            "chrome" to "com.android.chrome",
            "क्रोम" to "com.android.chrome",
            "browser" to "com.android.chrome",
            "ब्राउज़र" to "com.android.chrome",
            "gemini" to "com.google.android.apps.bard",
            "जेमिनी" to "com.google.android.apps.bard",
            "chatgpt" to "com.openai.chatgpt",
            "telegram" to "org.telegram.messenger",
            "gmail" to "com.android.gm",
            "maps" to "com.google.android.apps.maps",
            "play store" to "com.android.vending",
            "keep" to "com.google.android.keep",
            "google keep" to "com.google.android.keep",
            "keep notes" to "com.google.android.keep",
            "notes" to "com.google.android.keep",
            "नोट्स" to "com.google.android.keep",
            "कीप" to "com.google.android.keep",
            "xrecorder" to "videoeditor.videorecorder.screenrecorder",
            "screen recorder" to "videoeditor.videorecorder.screenrecorder",
            "स्क्रीन रिकॉर्डर" to "videoeditor.videorecorder.screenrecorder",
            "facebook" to "com.facebook.katana",
            "फेसबुक" to "com.facebook.katana",
            "canva" to "com.canva.editor",
            "capcut" to "com.lemon.lvoverseas",
            "vn" to "com.frontrow.vlog",
            "inshot" to "com.camerasideas.instashot",
            "drive" to "com.google.android.apps.docs",
            "google drive" to "com.google.android.apps.docs",
            "photos" to "com.google.android.apps.photos",
            "spotify" to "com.spotify.music",
            "linkedin" to "com.linkedin.android",
            "snapchat" to "com.snapchat.android"
        )
    }

    // === GK v5.0 Step 2 & Step 3: Compact UI Map, Set-of-Mark Overlay, Universal Clipboard Paste & 0-API Local Step Runner ===

    fun collectIndexedUiNodes(): Pair<String, List<com.gkhackter.aiagent.agent.IndexedUiNode>> {
        val root = rootInActiveWindow ?: return ("unknown" to emptyList())
        val pkg = root.packageName?.toString().orEmpty().ifBlank { "unknown" }
        val result = mutableListOf<com.gkhackter.aiagent.agent.IndexedUiNode>()
        var idx = 1
        fun traverse(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 14 || result.size >= 45) return
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            val txt = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val cls = node.className?.toString()?.substringAfterLast('.') ?: "View"
            val visible = node.isVisibleToUser && bounds.width() > 4 && bounds.height() > 4
            if (visible && (node.isClickable || node.isEditable || txt.isNotEmpty() || desc.isNotEmpty())) {
                result.add(
                    com.gkhackter.aiagent.agent.IndexedUiNode(
                        index = idx++,
                        label = txt,
                        contentDesc = desc,
                        className = cls,
                        isClickable = node.isClickable,
                        isEditable = node.isEditable,
                        centerX = bounds.centerX(),
                        centerY = bounds.centerY(),
                        left = bounds.left,
                        top = bounds.top,
                        right = bounds.right,
                        bottom = bounds.bottom
                    )
                )
            }
            for (i in 0 until node.childCount) {
                traverse(node.getChild(i), depth + 1)
            }
        }
        traverse(root, 0)
        return pkg to result
    }

    fun buildCompactUiMapV5(): String {
        val (pkg, nodes) = collectIndexedUiNodes()
        return com.gkhackter.aiagent.agent.SetOfMarkEngine.buildCompactUiMap(pkg, nodes)
    }

    /**
     * Step 3: Captures screenshot and overlays red/yellow Set-of-Mark [1], [2], [3] boxes.
     */
    fun captureSetOfMarkJpeg(
        nodes: List<com.gkhackter.aiagent.agent.IndexedUiNode>,
        onResult: (ByteArray?) -> Unit
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            onResult(null)
            return
        }
        try {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        try {
                            val hw = Bitmap.wrapHardwareBuffer(screenshot.hardwareBuffer, screenshot.colorSpace)
                            screenshot.hardwareBuffer.close()
                            if (hw == null) {
                                onResult(null)
                                return
                            }
                            val somBmp = com.gkhackter.aiagent.agent.SetOfMarkEngine.drawSetOfMarkOverlay(hw, nodes)
                            hw.recycle()
                            val jpeg = com.gkhackter.aiagent.agent.SetOfMarkEngine.compressBitmapToJpeg(somBmp)
                            somBmp.recycle()
                            onResult(jpeg)
                        } catch (_: Throwable) {
                            onResult(null)
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        onResult(null)
                    }
                }
            )
        } catch (_: Throwable) {
            onResult(null)
        }
    }

    /**
     * Step 3: Universal Clipboard + ACTION_PASTE + Verification (Chrome, React, WebView, Kaggle).
     */
    fun universalPasteAndVerify(targetIndex: Int, text: String): Boolean {
        val (_, nodes) = collectIndexedUiNodes()
        val node = nodes.firstOrNull { it.index == targetIndex } ?: return false
        markAgentActionWindow(2_500L)
        performHumanTap(node.centerX.toFloat(), node.centerY.toFloat())
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("gk_v5_paste", text))

        val root = rootInActiveWindow ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focused != null) {
            val pasted = focused.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            if (pasted) {
                val verified = focused.text?.toString().orEmpty().contains(text.take(12), ignoreCase = true)
                if (verified) return true
            }
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            if (focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                return true
            }
        }
        return typeTextIntoFocusedNode(text).first
    }

    /**
     * Step 2: 0-API Local Micro-Agent single-step executor (runs at 100ms/step with 0 AI calls).
     */
    fun executeLocalMicroStep(step: com.gkhackter.aiagent.agent.MicroScriptStep): Boolean {
        markAgentActionWindow(1_500L)
        val w = resources.displayMetrics.widthPixels.coerceAtLeast(360).toFloat()
        val h = resources.displayMetrics.heightPixels.coerceAtLeast(640).toFloat()
        return when (step.action) {
            "tap_text" -> {
                if (step.targetText.isNotBlank() && tapElementByText(step.targetText).first) {
                    true
                } else if (step.fallbackX >= 0 && step.fallbackY >= 0) {
                    performHumanTap(step.fallbackX.toFloat(), step.fallbackY.toFloat())
                    true
                } else {
                    false
                }
            }
            "tap_desc" -> {
                step.contentDesc.isNotBlank() && tapElementByText(step.contentDesc).first
            }
            "type_text" -> {
                if (step.targetText.isNotBlank()) tapElementByText(step.targetText)
                typeTextIntoFocusedNode(step.textInput).first
            }
            "open_app" -> openAppByName(step.targetText).first
            "swipe" -> {
                when (step.targetText.ifBlank { "down" }.lowercase()) {
                    "up" -> performCurvedSwipe(w * 0.5f, h * 0.25f, w * 0.5f, h * 0.78f)
                    "left" -> performCurvedSwipe(w * 0.82f, h * 0.5f, w * 0.18f, h * 0.5f)
                    "right" -> performCurvedSwipe(w * 0.18f, h * 0.5f, w * 0.82f, h * 0.5f)
                    else -> performCurvedSwipe(w * 0.5f, h * 0.78f, w * 0.5f, h * 0.25f)
                }
                true
            }
            "wait_for_text" -> {
                if (step.targetText.isBlank()) false
                else readVisibleScreenText().second.contains(step.targetText, ignoreCase = true)
            }
            "paste_text", "send_text" -> {
                if (step.targetText.isNotBlank()) tapElementByText(step.targetText)
                typeTextIntoFocusedNode(step.textInput.ifBlank { step.targetText }).first
            }
            "press_back" -> pressBackGlobal()
            else -> false
        }
    }
}
