package com.gkhackter.aiagent.voice

import kotlin.math.sqrt

/**
 * Decoupled AudioTrack playback controller enforcing exact `pause(); flush(); play()` ordering.
 */
interface PlaybackTrackController {
    fun pause()
    fun flush()
    fun play()
    fun write(pcmBytes: ByteArray): Int
}

/**
 * Thread-safe bounded ring buffer for outgoing 24 kHz model PCM audio chunks.
 */
class PcmPlaybackRingBuffer(
    val maxBytes: Int = DEFAULT_MAX_BYTES
) {
    private val queue = ArrayDeque<ByteArray>()
    private var totalBytes: Int = 0

    @Synchronized
    fun enqueue(chunk: ByteArray): Int {
        if (chunk.isEmpty()) return totalBytes
        while (totalBytes + chunk.size > maxBytes && queue.isNotEmpty()) {
            val dropped = queue.removeFirst()
            totalBytes -= dropped.size
        }
        queue.addLast(chunk.copyOf())
        totalBytes += chunk.size
        return totalBytes
    }

    @Synchronized
    fun dequeue(): ByteArray? {
        val next = queue.removeFirstOrNull() ?: return null
        totalBytes -= next.size
        return next
    }

    @Synchronized
    fun clear(): Int {
        val cleared = totalBytes
        queue.clear()
        totalBytes = 0
        return cleared
    }

    @Synchronized
    fun bufferedBytes(): Int = totalBytes

    companion object {
        const val DEFAULT_MAX_BYTES: Int = 24_000 * 2 * 4 // 4 seconds of 24 kHz 16-bit mono PCM
    }
}

/**
 * Tuning parameters for local energy-gated VAD barge-in detection.
 */
data class BargeInConfig(
    val vadProbabilityThreshold: Float = 0.65f,
    val minRmsEnergyThreshold: Float = 0.08f,
    val consecutiveFramesRequired: Int = 2,
    val cooldownMs: Long = 300L
)

enum class BargeInTriggerSource {
    SERVER_INTERRUPTED,
    LOCAL_ENERGY_GATED_VAD
}

data class BargeInEvent(
    val source: BargeInTriggerSource,
    val timestampMs: Long,
    val clearedBufferBytes: Int,
    val newGeneration: Long
)

/**
 * Phase 6 — Step 55: Instant Barge-In Engine.
 *
 * Cuts off AI audio playback instantaneously on either:
 * 1. Gemini Live `serverContent.interrupted == true`
 * 2. Local energy-gated Silero VAD detection during active model playback
 *
 * Guarantees exact `pause(); flush(); play()` hardware sequence, atomic ring-buffer clear,
 * and generation fencing to discard late-arriving audio packets from the interrupted turn.
 */
class InstantBargeInEngine(
    private val track: PlaybackTrackController,
    val ringBuffer: PcmPlaybackRingBuffer = PcmPlaybackRingBuffer(),
    val config: BargeInConfig = BargeInConfig()
) {
    @Volatile
    var currentGeneration: Long = 1L
        private set

    private var consecutiveHotFrames: Int = 0
    private var lastBargeInMs: Long = Long.MIN_VALUE

    /**
     * Enqueues a 24 kHz model audio chunk only if its [turnGeneration] matches [currentGeneration].
     */
    fun enqueueModelAudio(pcmBytes: ByteArray, turnGeneration: Long): Boolean {
        if (turnGeneration < currentGeneration || pcmBytes.isEmpty()) {
            return false
        }
        ringBuffer.enqueue(pcmBytes)
        return true
    }

    /**
     * Drains one chunk from the ring buffer to the playback track.
     */
    fun drainNextChunk(): Int {
        val chunk = ringBuffer.dequeue() ?: return 0
        return track.write(chunk)
    }

    /**
     * Triggered immediately when Gemini Live sends `serverContent.interrupted == true`.
     */
    @Synchronized
    fun onServerContentInterrupted(timestampMs: Long): BargeInEvent {
        return executeHardInterrupt(BargeInTriggerSource.SERVER_INTERRUPTED, timestampMs)
    }

    /**
     * Evaluates local 16 kHz capture frames using BOTH Silero VAD probability and RMS energy
     * gating so faint speaker bleed never causes false barge-in.
     */
    @Synchronized
    fun onLocalCaptureFrame(
        pcm16: ShortArray,
        vadProbability: Float,
        isModelSpeaking: Boolean,
        timestampMs: Long
    ): BargeInEvent? {
        if (!isModelSpeaking || pcm16.isEmpty()) {
            consecutiveHotFrames = 0
            return null
        }

        val rms = computeNormalizedRms(pcm16)
        val passesGate = vadProbability >= config.vadProbabilityThreshold &&
            rms >= config.minRmsEnergyThreshold

        if (!passesGate) {
            consecutiveHotFrames = 0
            return null
        }

        consecutiveHotFrames++
        if (consecutiveHotFrames < config.consecutiveFramesRequired) {
            return null
        }

        val elapsed = if (lastBargeInMs == Long.MIN_VALUE) Long.MAX_VALUE else (timestampMs - lastBargeInMs)
        if (elapsed < config.cooldownMs) {
            return null
        }

        return executeHardInterrupt(BargeInTriggerSource.LOCAL_ENERGY_GATED_VAD, timestampMs)
    }

    private fun executeHardInterrupt(source: BargeInTriggerSource, timestampMs: Long): BargeInEvent {
        currentGeneration += 1L
        consecutiveHotFrames = 0
        lastBargeInMs = timestampMs

        val clearedBytes = ringBuffer.clear()
        // Exact required AudioTrack flush sequence
        track.pause()
        track.flush()
        track.play()

        return BargeInEvent(
            source = source,
            timestampMs = timestampMs,
            clearedBufferBytes = clearedBytes,
            newGeneration = currentGeneration
        )
    }

    companion object {
        fun computeNormalizedRms(pcm16: ShortArray): Float {
            if (pcm16.isEmpty()) return 0f
            var sumSq = 0.0
            for (s in pcm16) {
                val n = s / 32768.0
                sumSq += n * n
            }
            return sqrt(sumSq / pcm16.size).toFloat().coerceIn(0f, 1f)
        }
    }
}
