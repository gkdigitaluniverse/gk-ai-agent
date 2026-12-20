package com.gkhackter.aiagent.controller

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * Smart Anti-Theft Pick-Up & Movement Detector (Layer 2 Tamper Guard):
 * - Uses TYPE_LINEAR_ACCELERATION (fallback: high-pass filtered TYPE_ACCELEROMETER) + TYPE_GYROSCOPE
 *   at battery-light SENSOR_DELAY_NORMAL (~5 Hz).
 * - Performs a 3-second stationary baseline calibration after arming so it NEVER false-triggers
 *   if the owner is already holding/carrying the phone.
 * - Once the phone is confirmed resting on a surface, any sustained unauthorized pick-up/movement
 *   fires [onTamperDetected] once so the service immediately locks the screen.
 */
class TamperGuardController(
    context: Context,
    private val onTamperDetected: (String) -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val linearAccelSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
    private val rawAccelSensor = if (linearAccelSensor == null) {
        sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    } else null
    private val gyroSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

    private val isArmed = AtomicBoolean(false)
    private val triggered = AtomicBoolean(false)

    private var armedAtMs: Long = 0L
    private var stationaryStartMs: Long = 0L
    private var isPhoneResting: Boolean = false
    private var motionStartMs: Long = 0L
    private var lastGyroMag: Float = 0f

    // High-pass gravity filter for fallback raw accelerometer
    private val gravity = FloatArray(3)
    private var gravityInit = false

    // Active sensitivity thresholds
    private var accelThreshold = 1.6f
    private var gyroThreshold = 0.45f
    private var requiredSustainedMs = 350L

    fun arm(sensitivity: String = "MEDIUM") {
        disarm()
        val sm = sensorManager ?: return
        applySensitivity(sensitivity)
        armedAtMs = System.currentTimeMillis()
        stationaryStartMs = armedAtMs
        isPhoneResting = false
        motionStartMs = 0L
        lastGyroMag = 0f
        gravityInit = false
        triggered.set(false)
        isArmed.set(true)

        try {
            (linearAccelSensor ?: rawAccelSensor)?.let {
                sm.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
            }
            gyroSensor?.let {
                sm.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
            }
        } catch (_: Throwable) {
            isArmed.set(false)
        }
    }

    fun disarm() {
        if (!isArmed.getAndSet(false)) return
        try {
            sensorManager?.unregisterListener(this)
        } catch (_: Throwable) {
        }
    }

    private fun applySensitivity(sensitivity: String) {
        when (sensitivity.uppercase()) {
            "LOW" -> {
                accelThreshold = 2.8f
                gyroThreshold = 0.90f
                requiredSustainedMs = 600L
            }
            "HIGH" -> {
                accelThreshold = 0.9f
                gyroThreshold = 0.25f
                requiredSustainedMs = 200L
            }
            else -> { // MEDIUM
                accelThreshold = 1.6f
                gyroThreshold = 0.45f
                requiredSustainedMs = 350L
            }
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (!isArmed.get() || triggered.get() || event == null) return
        val now = System.currentTimeMillis()

        // Ignore initial wake-up vibration for first 4 seconds
        if (now - armedAtMs < STARTUP_COOLDOWN_MS) return

        when (event.sensor.type) {
            Sensor.TYPE_GYROSCOPE -> {
                val gx = event.values[0]
                val gy = event.values[1]
                val gz = event.values[2]
                lastGyroMag = sqrt(gx * gx + gy * gy + gz * gz)
            }
            Sensor.TYPE_LINEAR_ACCELERATION, Sensor.TYPE_ACCELEROMETER -> {
                val mag = if (event.sensor.type == Sensor.TYPE_LINEAR_ACCELERATION) {
                    val x = event.values[0]
                    val y = event.values[1]
                    val z = event.values[2]
                    sqrt(x * x + y * y + z * z)
                } else {
                    val alpha = 0.8f
                    if (!gravityInit) {
                        gravity[0] = event.values[0]
                        gravity[1] = event.values[1]
                        gravity[2] = event.values[2]
                        gravityInit = true
                        0f
                    } else {
                        gravity[0] = alpha * gravity[0] + (1 - alpha) * event.values[0]
                        gravity[1] = alpha * gravity[1] + (1 - alpha) * event.values[1]
                        gravity[2] = alpha * gravity[2] + (1 - alpha) * event.values[2]
                        val lx = event.values[0] - gravity[0]
                        val ly = event.values[1] - gravity[1]
                        val lz = event.values[2] - gravity[2]
                        sqrt(lx * lx + ly * ly + lz * lz)
                    }
                }

                // Wait until the phone is confirmed resting flat/still for 3s before arming pick-up trigger
                if (!isPhoneResting) {
                    if (mag < RESTING_VARIANCE_MAX && lastGyroMag < 0.2f) {
                        if (now - stationaryStartMs >= STATIONARY_CALIBRATION_MS) {
                            isPhoneResting = true
                        }
                    } else {
                        stationaryStartMs = now
                    }
                    return
                }

                val isMoving = mag > accelThreshold || lastGyroMag > gyroThreshold
                if (isMoving) {
                    if (motionStartMs == 0L) motionStartMs = now
                    if (now - motionStartMs >= requiredSustainedMs) {
                        if (triggered.compareAndSet(false, true)) {
                            disarm()
                            onTamperDetected("device_pickup_motion_detected")
                        }
                    }
                } else if (mag < accelThreshold * 0.6f) {
                    motionStartMs = 0L
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        private const val STARTUP_COOLDOWN_MS = 4_000L
        private const val STATIONARY_CALIBRATION_MS = 3_000L
        private const val RESTING_VARIANCE_MAX = 0.55f
    }
}
