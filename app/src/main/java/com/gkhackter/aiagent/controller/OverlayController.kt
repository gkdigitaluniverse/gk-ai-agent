package com.gkhackter.aiagent.controller

import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.gkhackter.aiagent.GkAiAgentApp
import com.gkhackter.aiagent.agent.AgentRuntimeState
import com.gkhackter.aiagent.agent.JarvisVisualState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs

enum class KillSwitchColorState {
    GREEN_ACTIVE,
    YELLOW_PAUSED_NEEDS_HUMAN,
    RED_STOPPED
}

/**
 * Opensky / Jarvis Floating Overlay Controller:
 * 1. Persistent Draggable Glowing Blue Jarvis Orb (56dp) with live animated state rings
 *    (Blue-Cyan Listening, Purple-Gold Thinking/Acting, Emerald Speaking, Slate Paused, Red Tamper),
 *    edge-snap physics, and FLAG_KEEP_SCREEN_ON so active sessions NEVER auto-lock.
 * 2. Expandable Compact Quick-Control Pill (Pause/Resume, Library Silent Mode, Quick Text Command, Stop).
 * 3. Live On-Screen Response & Action Caption Pill (non-touch-blocking) at bottom safe area so
 *    multi-hour tasks can be monitored silently in a library without turning on loudspeaker volume.
 * 4. Momentarily hides ALL overlays during captureCompressedScreenshot() so vision sees clean apps.
 */
class OverlayController(
    private val context: Context,
    private val onEmergencyStopClicked: () -> Unit,
    private val onPauseResumeClicked: () -> Unit = {},
    private val onSilentToggleClicked: () -> Unit = {},
    private val onQuickCommandSubmitted: (String) -> Unit = {}
) {
    companion object {
        // Industrial Slate + Signal Emerald overlay palette (UI/UX Pro Max — zero neon purple/pink)
        const val HEX_SURFACE_DARK = "#EE0F1623"
        const val HEX_SURFACE_ELEVATED = "#161F30"
        const val HEX_BORDER_SLATE = "#273449"
        const val HEX_BORDER_EMERALD = "#059669"
        const val HEX_EMERALD = "#059669"
        const val HEX_EMERALD_BRIGHT = "#22C55E"
        const val HEX_INFO = "#0284C7"
        const val HEX_WARNING = "#D97706"
        const val HEX_DANGER = "#DC2626"
        const val HEX_DANGER_BRIGHT = HEX_DANGER_BRIGHT
        const val HEX_SLATE = "#475569"
        const val HEX_SLATE_MUTED = "#94A3B8"
        const val HEX_TEXT_PRIMARY = "#F8FAFC"

        /**
         * Pure helper for brick-safety: returns WindowManager flags guaranteed to be
         * non-touchable when screen is off or locked.
         */
        fun applyScreenOffBrickSafetyFlags(currentFlags: Int, screenIsOff: Boolean): Int {
            return if (screenIsOff) {
                currentFlags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            } else {
                currentFlags
            }
        }

        /**
         * Pure overlay window type resolver prioritizing TYPE_ACCESSIBILITY_OVERLAY
         * when requested by an AccessibilityService (Android 12–16 compliant), else
         * falling back to TYPE_APPLICATION_OVERLAY when granted.
         */
        fun pickOverlayWindowType(
            canDrawOverlays: Boolean,
            allowAccessibilityFallback: Boolean,
            preferAccessibilityOverlay: Boolean = false
        ): Int? {
            return when {
                preferAccessibilityOverlay && allowAccessibilityFallback ->
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                canDrawOverlays ->
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                allowAccessibilityFallback ->
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                else -> null
            }
        }
    }

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val overlayScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var blackOverlayView: View? = null
    private var rgbGlowView: RgbEdgeGlowView? = null
    private var orbView: JarvisOrbView? = null
    private var orbParams: WindowManager.LayoutParams? = null
    private var directStopBtnView: TextView? = null
    private var directStopParams: WindowManager.LayoutParams? = null

    private var controlPillView: LinearLayout? = null
    private var controlPillParams: WindowManager.LayoutParams? = null
    private var quickInputRow: LinearLayout? = null
    private var quickEditText: EditText? = null
    private var micStatusHeaderView: TextView? = null
    private var pauseBtnView: TextView? = null
    private var silentBtnView: TextView? = null

    private var captionPillView: LinearLayout? = null
    private var captionDotView: View? = null
    private var captionStepView: TextView? = null
    private var captionTextView: TextView? = null

    private var stateCollectorJob: Job? = null
    private var autoCollapseRunnable: Runnable? = null
    private var screenOffReceiverRegistered: Boolean = false

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                mainHandler.post {
                    collapseControlPill()
                    orbParams?.let { p ->
                        p.flags = applyScreenOffBrickSafetyFlags(p.flags, screenIsOff = true)
                        try {
                            orbView?.let { windowManager.updateViewLayout(it, p) }
                        } catch (_: Throwable) {
                        }
                    }
                    directStopParams?.let { p ->
                        p.flags = applyScreenOffBrickSafetyFlags(p.flags, screenIsOff = true)
                        try {
                            directStopBtnView?.let { windowManager.updateViewLayout(it, p) }
                        } catch (_: Throwable) {
                        }
                    }
                }
            }
        }
    }

    private fun registerScreenOffSafetyReceiver() {
        if (screenOffReceiverRegistered) return
        try {
            context.registerReceiver(screenOffReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
            screenOffReceiverRegistered = true
        } catch (_: Throwable) {
        }
    }

    private fun unregisterScreenOffSafetyReceiver() {
        if (!screenOffReceiverRegistered) return
        try {
            context.unregisterReceiver(screenOffReceiver)
        } catch (_: Throwable) {
        } finally {
            screenOffReceiverRegistered = false
        }
    }

    private val _killSwitchState = MutableStateFlow(KillSwitchColorState.RED_STOPPED)
    val killSwitchState: StateFlow<KillSwitchColorState> = _killSwitchState.asStateFlow()

    private val _blackOverlayVisible = MutableStateFlow(false)
    val blackOverlayVisible: StateFlow<Boolean> = _blackOverlayVisible.asStateFlow()

    fun isBubbleVisible(): Boolean = orbView != null

    fun canDrawOverlays(): Boolean = try {
        Settings.canDrawOverlays(context)
    } catch (_: Throwable) {
        false
    }

    private fun resolveOverlayType(allowAccessibilityFallback: Boolean): Int? =
        pickOverlayWindowType(
            canDrawOverlays = canDrawOverlays(),
            allowAccessibilityFallback = allowAccessibilityFallback,
            preferAccessibilityOverlay = allowAccessibilityFallback
        )

    /** Activates pure #000000 0% brightness full-screen overlay (ONLY for unattended scheduled runs). */
    fun showBlackOverlay(useAccessibilityOverlay: Boolean = false) {
        mainHandler.post {
            if (blackOverlayView != null) return@post
            val type = resolveOverlayType(useAccessibilityOverlay) ?: return@post
            val view = View(context).apply {
                setBackgroundColor(Color.BLACK)
                keepScreenOn = true
            }
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.OPAQUE
            ).apply {
                screenBrightness = 0.01f
            }
            try {
                windowManager.addView(view, params)
                blackOverlayView = view
                _blackOverlayVisible.value = true
            } catch (_: Throwable) {
            }
        }
    }

    fun setBlackOverlayMomentarilyHidden(hidden: Boolean) {
        mainHandler.post {
            val vis = if (hidden) View.INVISIBLE else View.VISIBLE
            try {
                blackOverlayView?.visibility = vis
                rgbGlowView?.visibility = vis
                orbView?.visibility = vis
                directStopBtnView?.visibility = vis
                captionPillView?.visibility = if (hidden) View.INVISIBLE else computeCaptionVisibility()
                if (hidden) controlPillView?.visibility = View.INVISIBLE
            } catch (_: Throwable) {
            }
        }
    }

    fun hideBlackOverlay() {
        mainHandler.post {
            blackOverlayView?.let {
                try {
                    windowManager.removeView(it)
                } catch (_: Throwable) {
                }
            }
            blackOverlayView = null
            _blackOverlayVisible.value = false
        }
    }

    fun showKillSwitch(
        state: KillSwitchColorState,
        statusLabel: String = "Jarvis सक्रिय",
        useAccessibilityOverlay: Boolean = false
    ) {
        mainHandler.post {
            _killSwitchState.value = state
            val type = resolveOverlayType(useAccessibilityOverlay) ?: return@post
            if (rgbGlowView == null) {
                addRgbEdgeGlow(type)
            }
            if (orbView == null) {
                addJarvisOrb(type)
            }
            if (directStopBtnView == null) {
                addDirectStopButton(type)
            }
            if (captionPillView == null) {
                addCaptionPill(type)
            }
            if (statusLabel.isNotBlank()) {
                captionStepView?.text = statusLabel
            }
            if (orbView != null) {
                AgentRuntimeState.setFloatingBubbleActive(true)
            }
            registerScreenOffSafetyReceiver()
            startObservingRuntimeState()
        }
    }

    fun updateKillSwitchState(state: KillSwitchColorState, statusLabel: String? = null) {
        mainHandler.post {
            _killSwitchState.value = state
            if (!statusLabel.isNullOrBlank()) {
                captionStepView?.text = statusLabel
                captionPillView?.visibility = View.VISIBLE
            }
            val mappedVisual = when (state) {
                KillSwitchColorState.GREEN_ACTIVE -> AgentRuntimeState.visualState.value
                KillSwitchColorState.YELLOW_PAUSED_NEEDS_HUMAN -> JarvisVisualState.TAMPER_ALERT
                KillSwitchColorState.RED_STOPPED -> JarvisVisualState.PAUSED_MUTED
            }
            orbView?.setVisualState(mappedVisual)
        }
    }

    fun removeKillSwitch() {
        mainHandler.post {
            autoCollapseRunnable?.let { mainHandler.removeCallbacks(it) }
            stateCollectorJob?.cancel()
            stateCollectorJob = null
            orbView?.stopAnimator()
            rgbGlowView?.stopAnimator()
            removeViewSafe(controlPillView)
            removeViewSafe(captionPillView)
            removeViewSafe(directStopBtnView)
            removeViewSafe(orbView)
            removeViewSafe(rgbGlowView)
            rgbGlowView = null
            directStopBtnView = null
            directStopParams = null
            controlPillView = null
            controlPillParams = null
            quickInputRow = null
            quickEditText = null
            captionPillView = null
            captionDotView = null
            captionStepView = null
            captionTextView = null
            orbView = null
            orbParams = null
            _killSwitchState.value = KillSwitchColorState.RED_STOPPED
            AgentRuntimeState.setFloatingBubbleActive(false)
        }
    }

    fun shutdown() {
        AgentRuntimeState.setFloatingBubbleActive(false)
        hideBlackOverlay()
        unregisterScreenOffSafetyReceiver()
        removeKillSwitch()
        overlayScope.cancel()
    }

    private fun addRgbEdgeGlow(overlayType: Int) {
        val glow = RgbEdgeGlowView(context)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        try {
            windowManager.addView(glow, params)
            rgbGlowView = glow
            glow.startAnimator()
        } catch (_: Throwable) {
        }
    }

    /** Direct 1-tap Red Stop (■) mini-button right next to the GK Orb so user can stop immediately over any app. */
    private fun addDirectStopButton(overlayType: Int) {
        val dm = context.resources.displayMetrics
        val d = dm.density
        val orbP = orbParams ?: return
        val sizePx = (32 * d).toInt()
        val orbSizePx = (56 * d).toInt()

        val stopChip = TextView(context).apply {
            text = "■"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor(HEX_DANGER))
                setStroke((1.5f * d).toInt(), Color.WHITE)
            }
            setOnClickListener {
                collapseControlPill()
                onEmergencyStopClicked()
            }
        }
        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (orbP.x + (orbSizePx - sizePx) / 2).coerceIn(0, dm.widthPixels - sizePx)
            y = (orbP.y + orbSizePx + (4 * d).toInt()).coerceIn(0, dm.heightPixels - sizePx - (40 * d).toInt())
        }
        try {
            windowManager.addView(stopChip, params)
            directStopBtnView = stopChip
            directStopParams = params
        } catch (_: Throwable) {
        }
    }

    private fun syncDirectStopPosition(orbX: Int, orbY: Int) {
        val stopV = directStopBtnView ?: return
        val stopP = directStopParams ?: return
        val dm = context.resources.displayMetrics
        val d = dm.density
        val sizePx = (32 * d).toInt()
        val orbSizePx = (56 * d).toInt()
        stopP.x = (orbX + (orbSizePx - sizePx) / 2).coerceIn(0, dm.widthPixels - sizePx)
        stopP.y = (orbY + orbSizePx + (4 * d).toInt()).coerceIn(0, dm.heightPixels - sizePx - (40 * d).toInt())
        try {
            windowManager.updateViewLayout(stopV, stopP)
        } catch (_: Throwable) {
        }
    }

    private fun addJarvisOrb(overlayType: Int) {
        val dm = context.resources.displayMetrics
        val d = dm.density
        val orbSizePx = (56 * d).toInt()
        val prefs = runCatching { GkAiAgentApp.instance.securePrefs }.getOrNull()
        val savedX = prefs?.overlayOrbX ?: -1
        val savedY = prefs?.overlayOrbY ?: -1

        val initialX = if (savedX >= 0) savedX.coerceIn(0, dm.widthPixels - orbSizePx) else dm.widthPixels - orbSizePx - (12 * d).toInt()
        val initialY = if (savedY >= 0) savedY.coerceIn((48 * d).toInt(), dm.heightPixels - (180 * d).toInt()) else (210 * d).toInt()

        val orb = JarvisOrbView(context).apply {
            keepScreenOn = true
            setMicMuted(AgentRuntimeState.isMicMuted.value)
        }
        val params = WindowManager.LayoutParams(
            orbSizePx,
            orbSizePx,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initialX
            y = initialY
        }

        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var dragged = false

        orb.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = params.x
                    startY = params.y
                    dragged = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                        dragged = true
                        collapseControlPill()
                    }
                    if (dragged) {
                        params.x = (startX + dx).coerceIn((6 * d).toInt(), dm.widthPixels - orbSizePx - (6 * d).toInt())
                        params.y = (startY + dy).coerceIn((36 * d).toInt(), dm.heightPixels - orbSizePx - (84 * d).toInt())
                        try {
                            windowManager.updateViewLayout(orb, params)
                            syncDirectStopPosition(params.x, params.y)
                        } catch (_: Throwable) {
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragged) {
                        toggleControlPill(overlayType)
                    } else {
                        val targetX = if (params.x + orbSizePx / 2 < dm.widthPixels / 2) {
                            (8 * d).toInt()
                        } else {
                            dm.widthPixels - orbSizePx - (8 * d).toInt()
                        }
                        val snapAnim = ValueAnimator.ofInt(params.x, targetX).apply {
                            duration = 180L
                            interpolator = DecelerateInterpolator()
                            addUpdateListener { anim ->
                                params.x = anim.animatedValue as Int
                                try {
                                    if (orbView != null) {
                                        windowManager.updateViewLayout(orb, params)
                                        syncDirectStopPosition(params.x, params.y)
                                    }
                                } catch (_: Throwable) {
                                }
                            }
                        }
                        snapAnim.start()
                        prefs?.overlayOrbX = targetX
                        prefs?.overlayOrbY = params.y
                    }
                    true
                }
                else -> false
            }
        }

        try {
            windowManager.addView(orb, params)
            orbView = orb
            orbParams = params
            orb.startAnimator()
        } catch (_: Throwable) {
        }
    }

    private fun toggleControlPill(overlayType: Int) {
        if (controlPillView != null) {
            collapseControlPill()
            return
        }
        val d = context.resources.displayMetrics.density
        val dm = context.resources.displayMetrics
        val orbP = orbParams ?: return

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 24 * d
                setColor(Color.parseColor(HEX_SURFACE_DARK))
                setStroke((1.2f * d).toInt(), Color.parseColor(HEX_BORDER_EMERALD))
            }
        }

        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        fun makeActionChip(label: String, bgHex: String, onClick: () -> Unit): TextView {
            return TextView(context).apply {
                text = label
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                setPadding((12 * d).toInt(), (8 * d).toInt(), (12 * d).toInt(), (8 * d).toInt())
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 16 * d
                    setColor(Color.parseColor(bgHex))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = (6 * d).toInt()
                }
                setOnClickListener {
                    scheduleAutoCollapse()
                    onClick()
                }
            }
        }

        val isMutedNow = AgentRuntimeState.isMicMuted.value
        val isSilentNow = AgentRuntimeState.isSilentLibraryMode.value

        val statusHeader = TextView(context).apply {
            text = if (isMutedNow) "🔴 माइक बंद है (म्यूट)" else "🟢 माइक चालू है (सुन रहा है)"
            textSize = 12f
            setTextColor(Color.parseColor(if (isMutedNow) "#FECACA" else HEX_EMERALD_BRIGHT))
            setPadding((4 * d).toInt(), 0, (4 * d).toInt(), (6 * d).toInt())
        }
        micStatusHeaderView = statusHeader
        root.addView(statusHeader)

        val pauseBtn = makeActionChip(
            if (isMutedNow) "🎙️ माइक चालू करें" else "🔇 माइक बंद करें",
            if (isMutedNow) "#059669" else "#991B1B"
        ) {
            onPauseResumeClicked()
        }
        pauseBtnView = pauseBtn

        val silentBtn = makeActionChip(
            if (isSilentNow) "🔊 आवाज़ चालू करें" else "🔇 आवाज़ बंद करें",
            "#1E293B"
        ) {
            onSilentToggleClicked()
        }
        silentBtnView = silentBtn

        val cmdBtn = makeActionChip("⌨ लिखें", HEX_INFO) {
            expandQuickCommandInput()
        }

        val stopBtn = makeActionChip("■ बंद", "#DC2626") {
            collapseControlPill()
            onEmergencyStopClicked()
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginEnd = 0
        }

        btnRow.addView(pauseBtn)
        btnRow.addView(silentBtn)
        btnRow.addView(cmdBtn)
        btnRow.addView(stopBtn)
        root.addView(btnRow)

        val inputRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(0, (8 * d).toInt(), 0, 0)
        }
        val edit = EditText(context).apply {
            hint = "Jarvis को कमांड लिखें..."
            setHintTextColor(Color.parseColor("#94A3B8"))
            setTextColor(Color.WHITE)
            textSize = 13f
            maxLines = 2
            imeOptions = EditorInfo.IME_ACTION_SEND
            setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 14 * d
                setColor(Color.parseColor(HEX_SURFACE_ELEVATED))
                setStroke((1f * d).toInt(), Color.parseColor("#334155"))
            }
            layoutParams = LinearLayout.LayoutParams((190 * d).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        val sendBtn = makeActionChip("भेजें", "#0284C7") {
            val txt = edit.text?.toString()?.trim().orEmpty()
            if (txt.isNotEmpty()) {
                edit.setText("")
                collapseControlPill()
                onQuickCommandSubmitted(txt)
            }
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).apply {
                marginStart = (6 * d).toInt()
                marginEnd = 0
            }
        }
        inputRow.addView(edit)
        inputRow.addView(sendBtn)
        root.addView(inputRow)
        quickInputRow = inputRow
        quickEditText = edit

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (orbP.y + (64 * d).toInt()).coerceIn((56 * d).toInt(), dm.heightPixels - (200 * d).toInt())
        }

        try {
            windowManager.addView(root, params)
            controlPillView = root
            controlPillParams = params
            scheduleAutoCollapse()
        } catch (_: Throwable) {
        }
    }

    private fun expandQuickCommandInput() {
        autoCollapseRunnable?.let { mainHandler.removeCallbacks(it) }
        val pill = controlPillView ?: return
        val params = controlPillParams ?: return
        quickInputRow?.visibility = View.VISIBLE
        params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        try {
            windowManager.updateViewLayout(pill, params)
            quickEditText?.requestFocus()
        } catch (_: Throwable) {
        }
    }

    private fun collapseControlPill() {
        autoCollapseRunnable?.let { mainHandler.removeCallbacks(it) }
        removeViewSafe(controlPillView)
        controlPillView = null
        controlPillParams = null
        quickInputRow = null
        quickEditText = null
        micStatusHeaderView = null
        pauseBtnView = null
        silentBtnView = null
    }

    private fun scheduleAutoCollapse() {
        autoCollapseRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable { collapseControlPill() }
        autoCollapseRunnable = r
        mainHandler.postDelayed(r, 8_000L)
    }

    private fun addCaptionPill(overlayType: Int) {
        val dm = context.resources.displayMetrics
        val d = dm.density

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((14 * d).toInt(), (9 * d).toInt(), (14 * d).toInt(), (9 * d).toInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 18 * d
                setColor(Color.parseColor(HEX_SURFACE_DARK))
                setStroke((1f * d).toInt(), Color.parseColor("#334155"))
            }
        }

        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val dot = View(context).apply {
            val sz = (8 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(sz, sz).apply {
                marginEnd = (8 * d).toInt()
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor(HEX_EMERALD_BRIGHT))
            }
        }

        val stepText = TextView(context).apply {
            text = AgentRuntimeState.currentStepLabel.value.ifBlank { AgentRuntimeState.statusBanner.value }
            textSize = 11.5f
            setTextColor(Color.parseColor(HEX_BORDER_EMERALD))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

        headerRow.addView(dot)
        headerRow.addView(stepText)

        val liveText = TextView(context).apply {
            text = AgentRuntimeState.liveCaption.value
            textSize = 12.5f
            setTextColor(Color.parseColor(HEX_TEXT_PRIMARY))
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, (3 * d).toInt(), 0, 0)
            visibility = if (text.isNullOrBlank()) View.GONE else View.VISIBLE
        }

        container.addView(headerRow)
        container.addView(liveText)

        val params = WindowManager.LayoutParams(
            (dm.widthPixels - (28 * d).toInt()).coerceAtLeast((240 * d).toInt()),
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (38 * d).toInt()
        }

        try {
            windowManager.addView(container, params)
            captionPillView = container
            captionDotView = dot
            captionStepView = stepText
            captionTextView = liveText
            container.visibility = computeCaptionVisibility()
        } catch (_: Throwable) {
        }
    }

    private fun computeCaptionVisibility(): Int {
        val hasContent = AgentRuntimeState.isSilentLibraryMode.value ||
            AgentRuntimeState.liveCaption.value.isNotBlank() ||
            AgentRuntimeState.currentStepLabel.value.isNotBlank() ||
            AgentRuntimeState.isSessionActive.value
        return if (hasContent) View.VISIBLE else View.GONE
    }

    private fun startObservingRuntimeState() {
        stateCollectorJob?.cancel()
        stateCollectorJob = overlayScope.launch {
            launch {
                AgentRuntimeState.visualState.collectLatest { st ->
                    orbView?.setVisualState(st)
                    val dotColor = when (st) {
                        JarvisVisualState.CONNECTED_LISTENING -> Color.parseColor(HEX_EMERALD_BRIGHT)
                        JarvisVisualState.THINKING_ACTING -> Color.parseColor(HEX_WARNING)
                        JarvisVisualState.SPEAKING -> Color.parseColor(HEX_EMERALD)
                        JarvisVisualState.PAUSED_MUTED -> Color.parseColor(HEX_SLATE)
                        JarvisVisualState.TAMPER_ALERT -> Color.parseColor(HEX_DANGER_BRIGHT)
                    }
                    (captionDotView?.background as? GradientDrawable)?.setColor(dotColor)
                }
            }
            launch {
                AgentRuntimeState.audioAmplitude.collectLatest { amp ->
                    orbView?.setAudioAmplitude(amp)
                }
            }
            launch {
                AgentRuntimeState.liveCaption.collectLatest { caption ->
                    captionTextView?.text = caption
                    captionTextView?.visibility = if (caption.isBlank()) View.GONE else View.VISIBLE
                    captionPillView?.visibility = computeCaptionVisibility()
                }
            }
            launch {
                AgentRuntimeState.currentStepLabel.collectLatest { step ->
                    val display = step.ifBlank { AgentRuntimeState.statusBanner.value }
                    captionStepView?.text = display
                    captionPillView?.visibility = computeCaptionVisibility()
                }
            }
            launch {
                AgentRuntimeState.statusBanner.collectLatest { banner ->
                    if (AgentRuntimeState.currentStepLabel.value.isBlank()) {
                        captionStepView?.text = banner
                    }
                }
            }
            launch {
                AgentRuntimeState.isMicMuted.collectLatest { muted ->
                    orbView?.setMicMuted(muted)
                    micStatusHeaderView?.text = if (muted) "🔴 माइक बंद है (म्यूट)" else "🟢 माइक चालू है (सुन रहा है)"
                    micStatusHeaderView?.setTextColor(Color.parseColor(if (muted) "#FECACA" else HEX_EMERALD_BRIGHT))
                    pauseBtnView?.text = if (muted) "🎙️ माइक चालू करें" else "🔇 माइक बंद करें"
                    (pauseBtnView?.background as? GradientDrawable)?.setColor(
                        Color.parseColor(if (muted) "#059669" else "#991B1B")
                    )
                    val baseStep = AgentRuntimeState.currentStepLabel.value.ifBlank { AgentRuntimeState.statusBanner.value }
                    captionStepView?.text = if (muted) "🔴 माइक बंद • $baseStep" else baseStep
                }
            }
            launch {
                AgentRuntimeState.isSilentLibraryMode.collectLatest { silent ->
                    silentBtnView?.text = if (silent) "🔊 आवाज़ चालू करें" else "🔇 आवाज़ बंद करें"
                    captionPillView?.visibility = computeCaptionVisibility()
                }
            }
        }
    }

    private fun removeViewSafe(view: View?) {
        view ?: return
        try {
            windowManager.removeView(view)
        } catch (_: Throwable) {
        }
    }

    /**
     * Custom Canvas-drawn Glowing Jarvis Orb with rotating SweepGradient energy ring
     * and audio-reactive core aura.
     */
    private class JarvisOrbView(context: Context) : View(context) {
        private var visualState: JarvisVisualState = JarvisVisualState.CONNECTED_LISTENING
        private var isMicMuted: Boolean = false
        private var amplitude: Float = 0f
        private var rotationDeg: Float = 0f
        private val slashBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CC090F1E")
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val slashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor(HEX_DANGER_BRIGHT)
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }

        private val auraPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        private val sweepMatrix = Matrix()

        private val animator = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 2200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                rotationDeg = it.animatedValue as Float
                invalidate()
            }
        }

        fun startAnimator() {
            if (!animator.isStarted) animator.start()
        }

        fun stopAnimator() {
            animator.cancel()
        }

        fun setVisualState(state: JarvisVisualState) {
            if (visualState == state) return
            visualState = state
            animator.duration = when (state) {
                JarvisVisualState.THINKING_ACTING -> 1100L
                JarvisVisualState.TAMPER_ALERT -> 650L
                JarvisVisualState.PAUSED_MUTED -> 4500L
                else -> 2200L
            }
            invalidate()
        }

        fun setAudioAmplitude(amp: Float) {
            amplitude = amp.coerceIn(0f, 1f)
            invalidate()
        }

        fun setMicMuted(muted: Boolean) {
            if (isMicMuted == muted) return
            isMicMuted = muted
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val maxR = minOf(cx, cy)
            if (maxR <= 2f) return

            val (primaryColor, secondaryColor) = when (visualState) {
                JarvisVisualState.CONNECTED_LISTENING -> Color.parseColor(HEX_EMERALD) to Color.parseColor(HEX_EMERALD_BRIGHT)
                JarvisVisualState.THINKING_ACTING -> Color.parseColor(HEX_INFO) to Color.parseColor(HEX_WARNING)
                JarvisVisualState.SPEAKING -> Color.parseColor(HEX_EMERALD) to Color.parseColor(HEX_EMERALD_BRIGHT)
                JarvisVisualState.PAUSED_MUTED -> Color.parseColor("#475569") to Color.parseColor("#94A3B8")
                JarvisVisualState.TAMPER_ALERT -> Color.parseColor("#DC2626") to Color.parseColor(HEX_DANGER_BRIGHT)
            }

            // Outer glowing aura
            val auraR = maxR * (0.86f + amplitude * 0.14f)
            auraPaint.shader = RadialGradient(
                cx, cy, auraR,
                intArrayOf(
                    Color.argb(130, Color.red(secondaryColor), Color.green(secondaryColor), Color.blue(secondaryColor)),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0.45f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, auraR, auraPaint)

            // Dark obsidian inner core
            val coreR = maxR * 0.64f
            corePaint.shader = RadialGradient(
                cx, cy - coreR * 0.25f, coreR * 1.15f,
                intArrayOf(primaryColor, Color.parseColor("#090D16")),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, coreR, corePaint)

            // Rotating SweepGradient energy ring
            ringPaint.strokeWidth = maxR * 0.12f
            val sweep = SweepGradient(
                cx, cy,
                intArrayOf(primaryColor, secondaryColor, Color.WHITE, primaryColor),
                floatArrayOf(0f, 0.45f, 0.72f, 1f)
            )
            sweepMatrix.reset()
            sweepMatrix.setRotate(rotationDeg, cx, cy)
            sweep.setLocalMatrix(sweepMatrix)
            ringPaint.shader = sweep
            canvas.drawCircle(cx, cy, coreR + ringPaint.strokeWidth * 0.45f, ringPaint)

            // Center emblem "GK"
            textPaint.textSize = coreR * 0.65f
            textPaint.alpha = if (isMicMuted) 175 else 255
            val textY = cy - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText("GK", cx, textY, textPaint)

            // Unmistakable diagonal red slash line (लिट्टी) across the GK Orb whenever Mic is OFF
            if (isMicMuted) {
                val offset = coreR * 0.72f
                slashBgPaint.strokeWidth = maxR * 0.19f
                slashPaint.strokeWidth = maxR * 0.11f
                canvas.drawLine(cx - offset, cy - offset, cx + offset, cy + offset, slashBgPaint)
                canvas.drawLine(cx - offset, cy - offset, cx + offset, cy + offset, slashPaint)
            }
        }
    }

    /**
     * Modern Siri/Gemini-inspired animated RGB edge-light border around the screen
     * while GK is actively running. 100% non-touch-blocking.
     */
    private class RgbEdgeGlowView(context: Context) : View(context) {
        private var angleDeg: Float = 0f
        private val glowMatrix = Matrix()
        private val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
        private val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
        private val rect = RectF()

        private val animator = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 3200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                angleDeg = it.animatedValue as Float
                invalidate()
            }
        }

        fun startAnimator() {
            if (!animator.isStarted) animator.start()
        }

        fun stopAnimator() {
            animator.cancel()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 4f || h <= 4f) return
            val d = resources.displayMetrics.density

            val sweep = SweepGradient(
                w / 2f,
                h / 2f,
                intArrayOf(
                    Color.parseColor(HEX_EMERALD_BRIGHT),
                    Color.parseColor(HEX_SLATE),
                    Color.parseColor(HEX_INFO),
                    Color.parseColor(HEX_EMERALD_BRIGHT),
                    Color.parseColor(HEX_EMERALD),
                    Color.parseColor(HEX_EMERALD_BRIGHT)
                ),
                null
            )
            glowMatrix.reset()
            glowMatrix.setRotate(angleDeg, w / 2f, h / 2f)
            sweep.setLocalMatrix(glowMatrix)

            // Soft wide halo edge
            outerPaint.shader = sweep
            outerPaint.strokeWidth = 9f * d
            outerPaint.alpha = 60
            rect.set(4.5f * d, 4.5f * d, w - 4.5f * d, h - 4.5f * d)
            canvas.drawRoundRect(rect, 24f * d, 24f * d, outerPaint)

            // Crisp bright inner neon rim
            innerPaint.shader = sweep
            innerPaint.strokeWidth = 2.6f * d
            innerPaint.alpha = 165
            rect.set(1.5f * d, 1.5f * d, w - 1.5f * d, h - 1.5f * d)
            canvas.drawRoundRect(rect, 24f * d, 24f * d, innerPaint)
        }
    }
}
