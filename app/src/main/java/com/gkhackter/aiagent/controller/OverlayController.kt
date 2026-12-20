package com.gkhackter.aiagent.controller

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.WindowManager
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
 * Thread-safe WindowManager overlay controller:
 * - Always runs WindowManager operations on the Main thread inside try/catch so AccessibilityService NEVER crashes.
 * - Prefers TYPE_APPLICATION_OVERLAY when SYSTEM_ALERT_WINDOW is granted (prevents OEM AccessibilityService kills),
 *   falling back to TYPE_ACCESSIBILITY_OVERLAY only when needed.
 */
class OverlayController(
    private val context: Context,
    private val onEmergencyStopClicked: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var blackOverlayView: View? = null
    private var pillContainer: LinearLayout? = null
    private var statusDotView: View? = null
    private var statusLabelView: TextView? = null

    private val _killSwitchState = MutableStateFlow(KillSwitchColorState.RED_STOPPED)
    val killSwitchState: StateFlow<KillSwitchColorState> = _killSwitchState.asStateFlow()

    private val _blackOverlayVisible = MutableStateFlow(false)
    val blackOverlayVisible: StateFlow<Boolean> = _blackOverlayVisible.asStateFlow()

    fun canDrawOverlays(): Boolean = try {
        Settings.canDrawOverlays(context)
    } catch (_: Throwable) {
        false
    }

    private fun resolveOverlayType(allowAccessibilityFallback: Boolean): Int? {
        return when {
            canDrawOverlays() -> WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            allowAccessibilityFallback -> WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            else -> null
        }
    }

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
            try {
                blackOverlayView?.visibility = if (hidden) View.INVISIBLE else View.VISIBLE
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
        statusLabel: String = "GK एजेंट सक्रिय",
        useAccessibilityOverlay: Boolean = false
    ) {
        mainHandler.post {
            _killSwitchState.value = state
            if (pillContainer != null) {
                updatePillUi(state, statusLabel)
                return@post
            }
            val type = resolveOverlayType(useAccessibilityOverlay) ?: return@post

            val d = context.resources.displayMetrics.density
            val container = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((12 * d).toInt(), (8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt())
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 24 * d
                    setColor(Color.parseColor("#E60F172A"))
                    setStroke((1.2f * d).toInt(), Color.parseColor("#6366F1"))
                }
            }

            val dot = View(context).apply {
                val size = (10 * d).toInt()
                layoutParams = LinearLayout.LayoutParams(size, size).apply {
                    marginEnd = (8 * d).toInt()
                }
            }

            val label = TextView(context).apply {
                text = statusLabel
                textSize = 12f
                setTextColor(Color.parseColor("#F8FAFC"))
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                maxWidth = (180 * d).toInt()
            }

            val stopBtn = TextView(context).apply {
                text = "बंद"
                textSize = 11f
                setTextColor(Color.WHITE)
                setPadding((10 * d).toInt(), (4 * d).toInt(), (10 * d).toInt(), (4 * d).toInt())
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 14 * d
                    setColor(Color.parseColor("#DC2626"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginStart = (10 * d).toInt()
                }
                setOnClickListener {
                    updateKillSwitchState(KillSwitchColorState.RED_STOPPED, "बंद किया गया")
                    onEmergencyStopClicked()
                }
            }

            container.addView(dot)
            container.addView(label)
            container.addView(stopBtn)

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = (42 * d).toInt()
            }

            try {
                windowManager.addView(container, params)
                pillContainer = container
                statusDotView = dot
                statusLabelView = label
                updatePillUi(state, statusLabel)
            } catch (_: Throwable) {
            }
        }
    }

    fun updateKillSwitchState(state: KillSwitchColorState, statusLabel: String? = null) {
        mainHandler.post {
            _killSwitchState.value = state
            updatePillUi(state, statusLabel)
        }
    }

    fun removeKillSwitch() {
        mainHandler.post {
            pillContainer?.let {
                try {
                    windowManager.removeView(it)
                } catch (_: Throwable) {
                }
            }
            pillContainer = null
            statusDotView = null
            statusLabelView = null
            _killSwitchState.value = KillSwitchColorState.RED_STOPPED
        }
    }

    private fun updatePillUi(state: KillSwitchColorState, statusLabel: String?) {
        val dotColor = when (state) {
            KillSwitchColorState.GREEN_ACTIVE -> Color.parseColor("#22C55E")
            KillSwitchColorState.YELLOW_PAUSED_NEEDS_HUMAN -> Color.parseColor("#F59E0B")
            KillSwitchColorState.RED_STOPPED -> Color.parseColor("#EF4444")
        }
        statusDotView?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(dotColor)
        }
        if (!statusLabel.isNullOrBlank()) {
            statusLabelView?.text = statusLabel
        }
    }
}
