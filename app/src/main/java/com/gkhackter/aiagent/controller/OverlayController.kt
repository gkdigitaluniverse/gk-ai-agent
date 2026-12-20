package com.gkhackter.aiagent.controller

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class KillSwitchColorState {
    GREEN_ACTIVE,
    YELLOW_PAUSED_NEEDS_HUMAN,
    RED_STOPPED
}

/**
 * Controls:
 * 1. Pure black (#000000) 0% brightness full-screen AMOLED-safe overlay (ONLY for unattended schedules).
 * 2. Sleek Floating Live Status Pill over other apps showing current milestone text + 1-tap Red Stop button.
 */
class OverlayController(
    private val context: Context,
    private val onEmergencyStopClicked: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var blackOverlayView: View? = null
    private var pillContainer: LinearLayout? = null
    private var pillDotView: TextView? = null
    private var pillLabelView: TextView? = null

    private val _blackOverlayVisible = MutableStateFlow(false)
    val blackOverlayVisible: StateFlow<Boolean> = _blackOverlayVisible.asStateFlow()

    private val _killSwitchState = MutableStateFlow(KillSwitchColorState.RED_STOPPED)
    val killSwitchState: StateFlow<KillSwitchColorState> = _killSwitchState.asStateFlow()

    fun canDrawOverlays(): Boolean = Settings.canDrawOverlays(context)

    fun showBlackOverlay(useAccessibilityOverlay: Boolean = false) {
        if (blackOverlayView != null) {
            blackOverlayView?.visibility = View.VISIBLE
            _blackOverlayVisible.value = true
            return
        }
        if (!useAccessibilityOverlay && !canDrawOverlays()) return

        val view = FrameLayout(context).apply {
            setBackgroundColor(Color.BLACK)
        }
        val type = if (useAccessibilityOverlay) {
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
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

    fun setBlackOverlayMomentarilyHidden(hidden: Boolean) {
        Handler(Looper.getMainLooper()).post {
            blackOverlayView?.visibility = if (hidden) View.INVISIBLE else View.VISIBLE
        }
    }

    fun hideBlackOverlay() {
        blackOverlayView?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Throwable) {
            }
        }
        blackOverlayView = null
        _blackOverlayVisible.value = false
    }

    fun showKillSwitch(
        state: KillSwitchColorState,
        statusLabel: String = "GK एजेंट सक्रिय",
        useAccessibilityOverlay: Boolean = false
    ) {
        _killSwitchState.value = state
        if (pillContainer != null) {
            updatePillUi(state, statusLabel)
            return
        }
        if (!useAccessibilityOverlay && !canDrawOverlays()) return

        val d = context.resources.displayMetrics.density
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((12 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#EE0F172A"))
                cornerRadius = 999f
                setStroke((1.5f * d).toInt(), Color.parseColor("#334155"))
            }
        }

        val dot = TextView(context).apply {
            text = "●"
            textSize = 14f
            setPadding(0, 0, (6 * d).toInt(), 0)
        }
        val label = TextView(context).apply {
            text = statusLabel.take(28)
            textSize = 12f
            setTextColor(Color.WHITE)
            setPadding(0, 0, (10 * d).toInt(), 0)
        }
        val stopBtn = TextView(context).apply {
            text = "बंद"
            textSize = 11f
            setTextColor(Color.WHITE)
            setPadding((10 * d).toInt(), (4 * d).toInt(), (10 * d).toInt(), (4 * d).toInt())
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#DC2626"))
                cornerRadius = 999f
            }
            setOnClickListener {
                updateKillSwitchState(KillSwitchColorState.RED_STOPPED, "बंद किया गया")
                onEmergencyStopClicked()
            }
        }

        container.addView(dot)
        container.addView(label)
        container.addView(stopBtn)

        val type = if (useAccessibilityOverlay) {
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (44 * d).toInt()
        }
        try {
            windowManager.addView(container, params)
            pillContainer = container
            pillDotView = dot
            pillLabelView = label
            updatePillUi(state, statusLabel)
        } catch (_: Throwable) {
        }
    }

    fun updateKillSwitchState(state: KillSwitchColorState, statusLabel: String? = null) {
        _killSwitchState.value = state
        updatePillUi(state, statusLabel)
    }

    fun removeKillSwitch() {
        pillContainer?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Throwable) {
            }
        }
        pillContainer = null
        pillDotView = null
        pillLabelView = null
    }

    private fun updatePillUi(state: KillSwitchColorState, statusLabel: String?) {
        val colorHex = when (state) {
            KillSwitchColorState.GREEN_ACTIVE -> "#10B981"
            KillSwitchColorState.YELLOW_PAUSED_NEEDS_HUMAN -> "#F59E0B"
            KillSwitchColorState.RED_STOPPED -> "#EF4444"
        }
        pillDotView?.setTextColor(Color.parseColor(colorHex))
        if (!statusLabel.isNullOrBlank()) {
            pillLabelView?.text = statusLabel.take(30)
        }
    }
}
