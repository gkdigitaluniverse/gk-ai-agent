package com.gkhackter.aiagent.voice

import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaRecorder

/**
 * Immutable audio parameters for Gemini Live full-duplex voice sessions.
 */
data class DuplexAudioSpec(
    val captureSampleRateHz: Int = CAPTURE_RATE_HZ,
    val playbackSampleRateHz: Int = PLAYBACK_RATE_HZ,
    val audioSource: Int = MediaRecorder.AudioSource.VOICE_COMMUNICATION,
    val communicationMode: Int = AudioManager.MODE_IN_COMMUNICATION,
    val normalMode: Int = AudioManager.MODE_NORMAL,
    val playbackUsage: Int = AudioAttributes.USAGE_VOICE_COMMUNICATION,
    val playbackContentType: Int = AudioAttributes.CONTENT_TYPE_SPEECH
) {
    companion object {
        const val CAPTURE_RATE_HZ: Int = 16_000
        const val PLAYBACK_RATE_HZ: Int = 24_000
    }
}

/**
 * Decoupled hardware audio driver allowing strict initialization-order verification on JVM.
 */
interface DuplexAudioDriver {
    fun setAudioMode(mode: Int)
    fun openAudioRecord(sampleRateHz: Int, audioSource: Int): Int
    fun attachHardwareAec(audioSessionId: Int): Boolean
    fun attachHardwareNs(audioSessionId: Int): Boolean
    fun openAudioTrack(sampleRateHz: Int, audioSessionId: Int): Boolean
    fun releaseAll()
}

/**
 * Optional software WebRTC Audio Processing Module (APM) fallback when OEM hardware AEC is absent.
 */
interface WebRtcApmProcessor {
    fun isAvailable(): Boolean
    fun processCaptureFrame(
        nearEndPcm16: ShortArray,
        farEndReferencePcm16: ShortArray?
    ): ShortArray
}

/**
 * No-op default WebRTC APM stub when the optional native APM library is not bundled.
 */
object NoOpWebRtcApmProcessor : WebRtcApmProcessor {
    override fun isAvailable(): Boolean = false
    override fun processCaptureFrame(
        nearEndPcm16: ShortArray,
        farEndReferencePcm16: ShortArray?
    ): ShortArray = nearEndPcm16
}

/**
 * Snapshot of active duplex pipeline state and echo-cancellation topology.
 */
data class DuplexAudioSessionState(
    val isRunning: Boolean,
    val audioSessionId: Int,
    val captureRateHz: Int,
    val playbackRateHz: Int,
    val modeSetBeforeRecord: Boolean,
    val hardwareAecAttached: Boolean,
    val hardwareNsAttached: Boolean,
    val usingWebRtcApmFallback: Boolean
)

/**
 * Phase 6 — Step 54: Echo-Free 16 kHz Capture / 24 kHz Playback Pipeline.
 *
 * Enforces Android full-duplex echo-cancellation invariants:
 * 1. `AudioManager.MODE_IN_COMMUNICATION` is set strictly BEFORE creating `AudioRecord`.
 * 2. Capture uses `VOICE_COMMUNICATION` at 16 kHz.
 * 3. Hardware `AcousticEchoCanceler` and `NoiseSuppressor` attach to the capture `audioSessionId`.
 * 4. Playback `AudioTrack` opens at 24 kHz bound to the exact same `audioSessionId` so Android HAL
 *    routes the far-end reference into hardware AEC.
 * 5. Falls back automatically to optional WebRTC APM if hardware AEC is unavailable on the OEM.
 */
class EchoFreeAudioPipeline(
    private val driver: DuplexAudioDriver,
    private val webRtcApm: WebRtcApmProcessor = NoOpWebRtcApmProcessor,
    val spec: DuplexAudioSpec = DuplexAudioSpec()
) {
    var sessionState: DuplexAudioSessionState = DuplexAudioSessionState(
        isRunning = false,
        audioSessionId = -1,
        captureRateHz = spec.captureSampleRateHz,
        playbackRateHz = spec.playbackSampleRateHz,
        modeSetBeforeRecord = false,
        hardwareAecAttached = false,
        hardwareNsAttached = false,
        usingWebRtcApmFallback = false
    )
        private set

    fun start(): DuplexAudioSessionState {
        require(spec.captureSampleRateHz == DuplexAudioSpec.CAPTURE_RATE_HZ) {
            "Capture rate must be 16 kHz."
        }
        require(spec.playbackSampleRateHz == DuplexAudioSpec.PLAYBACK_RATE_HZ) {
            "Playback rate must be 24 kHz."
        }

        // Critical Step 1: Set MODE_IN_COMMUNICATION BEFORE opening AudioRecord
        driver.setAudioMode(spec.communicationMode)

        // Critical Step 2: Open 16 kHz VOICE_COMMUNICATION AudioRecord
        val sessionId = driver.openAudioRecord(
            sampleRateHz = spec.captureSampleRateHz,
            audioSource = spec.audioSource
        )
        check(sessionId > 0) { "Failed to allocate valid audioSessionId for AudioRecord." }

        // Critical Step 3: Attach hardware AcousticEchoCanceler & NoiseSuppressor
        val aecAttached = driver.attachHardwareAec(sessionId)
        val nsAttached = driver.attachHardwareNs(sessionId)
        val useApmFallback = !aecAttached && webRtcApm.isAvailable()

        // Critical Step 4: Open 24 kHz AudioTrack sharing the exact same audioSessionId
        val trackOpened = driver.openAudioTrack(
            sampleRateHz = spec.playbackSampleRateHz,
            audioSessionId = sessionId
        )
        check(trackOpened) { "Failed to open 24 kHz AudioTrack on sessionId=$sessionId." }

        sessionState = DuplexAudioSessionState(
            isRunning = true,
            audioSessionId = sessionId,
            captureRateHz = spec.captureSampleRateHz,
            playbackRateHz = spec.playbackSampleRateHz,
            modeSetBeforeRecord = true,
            hardwareAecAttached = aecAttached,
            hardwareNsAttached = nsAttached,
            usingWebRtcApmFallback = useApmFallback
        )
        return sessionState
    }

    fun processCapturedPcm16(
        nearEndPcm16: ShortArray,
        farEndReferencePcm16: ShortArray? = null
    ): ShortArray {
        if (!sessionState.isRunning || nearEndPcm16.isEmpty()) return nearEndPcm16
        return if (sessionState.usingWebRtcApmFallback) {
            webRtcApm.processCaptureFrame(nearEndPcm16, farEndReferencePcm16)
        } else {
            nearEndPcm16
        }
    }

    fun stop() {
        if (!sessionState.isRunning) return
        driver.releaseAll()
        driver.setAudioMode(spec.normalMode)
        sessionState = sessionState.copy(
            isRunning = false,
            hardwareAecAttached = false,
            hardwareNsAttached = false,
            usingWebRtcApmFallback = false
        )
    }
}
