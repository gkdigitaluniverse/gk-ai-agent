package com.gkhackter.aiagent.controller

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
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
 * 1. Pure black (#000000) 0% brightness full-screen AMOLED-safe overlay with momentary hide for takeScreenshot().
 * 2. Always-visible 3-color Floating Kill-Switch (Green=Active, Yellow=Captcha/OTP Pause, Red=1-Tap Emergency Stop).
 */
class OverlayController(
    private val context: Context,
    private val onEmergencyStopClicked: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var blackOverlayView: View? = null
    private var killSwitchView: TextView? = null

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
            screenBrightness = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) 0.01f else 0.01f
        }
        try {
            windowManager.addView(view, params)
            blackOverlayView = view
            _blackOverlayVisible.value = true
        } catch (_: Throwable) {
        }
    }

    /** Momentarily hides black overlay around AccessibilityService.takeScreenshot(). */
    fun setBlackOverlayMomentarilyHidden(hidden: Boolean) {
        blackOverlayView?.visibility = if (hidden) View.INVISIBLE else View.VISIBLE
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

    fun showKillSwitch(state: KillSwitchColorState, useAccessibilityOverlay: Boolean = false) {
        _killSwitchState.value = state
        if (killSwitchView != null) {
            applyKillSwitchStyle(killSwitchView!!, state)
            return
        }
        if (!useAccessibilityOverlay && !canDrawOverlays()) return

        val btn = TextView(context).apply {
            gravity = Gravity.CENTER
            textSize = 18f
            setTextColor(Color.WHITE)
            setOnClickListener {
                updateKillSwitchState(KillSwitchColorState.RED_STOPPED)
                onEmergencyStopClicked()
            }
        }
        applyKillSwitchStyle(btn, state)

        val sizePx = (52 * context.resources.displayMetrics.density).toInt()
        val type = if (useAccessibilityOverlay) {
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        }
        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            x = 16
        }
        try {
            windowManager.addView(btn, params)
            killSwitchView = btn
        } catch (_: Throwable) {
        }
    }

    fun updateKillSwitchState(state: KillSwitchColorState) {
        _killSwitchState.value = state
        killSwitchView?.let { applyKillSwitchStyle(it, state) }
    }

    fun removeKillSwitch() {
        killSwitchView?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Throwable) {
            }
        }
        killSwitchView = null
    }

    private fun applyKillSwitchStyle(view: TextView, state: KillSwitchColorState) {
        val bgColor = when (state) {
            KillSwitchColorState.GREEN_ACTIVE -> Color.parseColor("#16A34A")
            KillSwitchColorState.YELLOW_PAUSED_NEEDS_HUMAN -> Color.parseColor("#EAB308")
            KillSwitchColorState.RED_STOPPED -> Color.parseColor("#DC2626")
        }
        view.text = when (state) {
            KillSwitchColorState.GREEN_ACTIVE -> "●"
            KillSwitchColorState.YELLOW_PAUSED_NEEDS_HUMAN -> "!"
            KillSwitchColorState.RED_STOPPED -> "■"
        }
        view.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(bgColor)
            setStroke(6, Color.WHITE)
        }
    }
}
