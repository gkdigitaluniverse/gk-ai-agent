package com.gkhackter.aiagent.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.gkhackter.aiagent.GkAiAgentApp
import com.gkhackter.aiagent.controller.HumanAlertSpeaker
import com.gkhackter.aiagent.controller.KillSwitchColorState
import com.gkhackter.aiagent.controller.Mode2ActionType
import com.gkhackter.aiagent.controller.Mode2AutoPermissionEngine
import com.gkhackter.aiagent.controller.OverlayController
import com.gkhackter.aiagent.controller.UiNodeSnapshot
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
 * Core On-Device AccessibilityService:
 * - Zero Root, Zero PC, Zero ADB.
 * - Runs Mode 2 (100% offline Gemini Auto-Permission with structural 2-button lock & Hard Guardrail).
 * - Captures screenshots via official AccessibilityService.takeScreenshot() (API 30+, >=333ms spacing)
 *   while momentarily hiding the 0% Black Overlay.
 * - Dispatches human-like curved gestures via GestureDescription/StrokeDescription.
 * - Sleeps device via GLOBAL_ACTION_LOCK_SCREEN (API 28+) when queue empties.
 */
class AgentAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mode2Engine = Mode2AutoPermissionEngine()
    private var overlayController: OverlayController? = null
    private var alertSpeaker: HumanAlertSpeaker? = null
    @Volatile
    private var lastScreenshotMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        alertSpeaker = HumanAlertSpeaker(this)
        overlayController = OverlayController(this) {
            AgentForegroundService.stopAll(this)
            hideBlackOverlay()
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        val prefs = GkAiAgentApp.instance.securePrefs

        // Hard Guardrail check on every active window
        if (SecurityGuardrail.isPackageBlocked(pkg, prefs.setupCompleted)) {
            return
        }

        // Mode 2: 100% Offline Gemini Auto-Permission
        if (prefs.mode2Enabled && pkg in Mode2AutoPermissionEngine.ALLOWED_GEMINI_PACKAGES) {
            processMode2OfflineAutoPermission(pkg)
        }
    }

    override fun onInterrupt() {
        // Handled gracefully
    }

    override fun onDestroy() {
        overlayController?.hideBlackOverlay()
        overlayController?.removeKillSwitch()
        alertSpeaker?.shutdown()
        serviceScope.cancel()
        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun processMode2OfflineAutoPermission(pkg: String) {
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
                    processMode2OfflineAutoPermission(pkg)
                }
            }
            Mode2ActionType.CLICK_TOP_PERMISSION_BUTTON -> {
                val target = decision.targetNodeId?.let { buttonNodes[it] }
                if (target != null && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    GkAiAgentApp.instance.securePrefs.incrementAutoPermissionClicks()
                }
            }
            Mode2ActionType.PAUSED_BY_GUARDRAIL -> {
                overlayController?.updateKillSwitchState(KillSwitchColorState.YELLOW_PAUSED_NEEDS_HUMAN)
                alertSpeaker?.speakVerificationPause(GkAiAgentApp.instance.securePrefs.userDisplayName)
            }
            else -> Unit
        }
    }

    fun showBlackOverlay() {
        overlayController?.showBlackOverlay(useAccessibilityOverlay = true)
        overlayController?.showKillSwitch(KillSwitchColorState.GREEN_ACTIVE, useAccessibilityOverlay = true)
    }

    fun hideBlackOverlay() {
        overlayController?.hideBlackOverlay()
        overlayController?.updateKillSwitchState(KillSwitchColorState.RED_STOPPED)
    }

    fun setKillSwitchPaused() {
        overlayController?.updateKillSwitchState(KillSwitchColorState.YELLOW_PAUSED_NEEDS_HUMAN)
        alertSpeaker?.speakVerificationPause(GkAiAgentApp.instance.securePrefs.userDisplayName)
    }

    fun lockScreenAutoSleep(): Boolean {
        hideBlackOverlay()
        return performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
    }

    /**
     * Takes a compressed screenshot via official AccessibilityService.takeScreenshot() (API 30+),
     * respecting the AOSP 333ms minimum interval and scaling to <=384px (1 tile = 258 tokens)
     * or 540px width (2 tiles = 516 tokens) for 12-hour token budget safety.
     */
    fun captureCompressedScreenshot(
        maxDimensionPx: Int = 384,
        onResult: (ByteArray?) -> Unit
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            onResult(null)
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastScreenshotMs < 400L) {
            onResult(null)
            return
        }
        lastScreenshotMs = now

        // Momentarily hide pure black overlay before capturing screenshot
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
                        scaled.compress(Bitmap.CompressFormat.JPEG, 72, baos)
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
    }

    fun performHumanTap(xPx: Float, yPx: Float) {
        val path = Path().apply { moveTo(xPx, yPx) }
        val duration = Random.nextLong(65L, 140L)
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, duration))
            .build()
        dispatchGesture(gesture, null, null)
    }

    fun performCurvedSwipe(x1: Float, y1: Float, x2: Float, y2: Float) {
        val midX = (x1 + x2) / 2f + Random.nextFloat() * 48f - 24f
        val midY = (y1 + y2) / 2f + Random.nextFloat() * 30f - 15f
        val path = Path().apply {
            moveTo(x1, y1)
            quadTo(midX, midY, x2, y2)
        }
        val duration = Random.nextLong(260L, 480L)
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, duration))
            .build()
        dispatchGesture(gesture, null, null)
    }

    fun typeTextIntoFocusedNode(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        // Hard Guardrail: NEVER type into password fields
        if (focused.isPassword) {
            setKillSwitchPaused()
            return false
        }
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun readVisibleScreenText(): String {
        val root = rootInActiveWindow ?: return ""
        return collectAllText(root)
    }

    private fun findNodeContainingText(
        node: AccessibilityNodeInfo,
        needle: String
    ): AccessibilityNodeInfo? {
        val txt = node.text?.toString().orEmpty()
        if (txt.contains(needle, ignoreCase = true)) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findNodeContainingText(child, needle)
            if (found != null) return found
        }
        return null
    }

    private fun collectAllText(node: AccessibilityNodeInfo): String {
        val sb = StringBuilder()
        fun walk(n: AccessibilityNodeInfo) {
            val t = n.text?.toString()
            if (!t.isNullOrBlank()) sb.append(t).append(' ')
            val cd = n.contentDescription?.toString()
            if (!cd.isNullOrBlank()) sb.append(cd).append(' ')
            for (i in 0 until n.childCount) {
                n.getChild(i)?.let { walk(it) }
            }
        }
        walk(node)
        return sb.toString().trim()
    }

    private fun collectClickableButtons(
        container: AccessibilityNodeInfo,
        nodeMap: MutableMap<String, AccessibilityNodeInfo>,
        snapshots: MutableList<UiNodeSnapshot>
    ) {
        var idx = 0
        fun walk(n: AccessibilityNodeInfo) {
            val cls = n.className?.toString().orEmpty()
            val isButtonLike = n.isClickable && (
                cls.contains("Button", ignoreCase = true) ||
                    n.text?.isNotBlank() == true
                )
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
            for (i in 0 until n.childCount) {
                n.getChild(i)?.let { walk(it) }
            }
        }
        walk(container)
    }

    private fun findScrollToBottomArrow(root: AccessibilityNodeInfo): Pair<AccessibilityNodeInfo, UiNodeSnapshot>? {
        val screenHeight = resources.displayMetrics.heightPixels
        val screenWidth = resources.displayMetrics.widthPixels
        var match: Pair<AccessibilityNodeInfo, UiNodeSnapshot>? = null

        fun walk(n: AccessibilityNodeInfo) {
            if (match != null) return
            if (n.isClickable && n.isVisibleToUser) {
                val cd = n.contentDescription?.toString().orEmpty().lowercase()
                val rect = Rect()
                n.getBoundsInScreen(rect)
                val isCenterHorizontal = rect.centerX() in (screenWidth / 3)..(2 * screenWidth / 3)
                val isLowerHalf = rect.centerY() > (screenHeight * 0.55f)
                if ((cd.contains("scroll") && cd.contains("bottom")) ||
                    (cd.contains("down") && isCenterHorizontal && isLowerHalf)
                ) {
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
            for (i in 0 until n.childCount) {
                n.getChild(i)?.let { walk(it) }
            }
        }
        walk(root)
        return match
    }

    companion object {
        @Volatile
        var instance: AgentAccessibilityService? = null
            private set
    }
}
