package com.gkhackter.aiagent.voice

import kotlin.math.sqrt

/**
 * Execution provider for sherpa-onnx Zipformer KWS & Silero VAD.
 */
enum class KwsExecutionProvider {
    CPU,
    NNAPI,
    QNN_NPU
}

/**
 * Configuration for offline streaming Zipformer Keyword Spotting (KWS).
 */
data class SherpaKwsConfig(
    val sampleRateHz: Int = REQUIRED_SAMPLE_RATE_HZ,
    val frameSizeSamples: Int = 512,
    val keywords: List<String> = listOf("जय श्री राम", "hey gk"),
    val keywordsThreshold: Float = 0.25f,
    val keywordsScore: Float = 1.5f,
    val preferredProvider: KwsExecutionProvider = KwsExecutionProvider.QNN_NPU,
    val numThreads: Int = 2,
    val triggerCooldownMs: Long = 1_500L,
    val bypassVadGatingForKws: Boolean = true
) {
    companion object {
        const val REQUIRED_SAMPLE_RATE_HZ: Int = 16_000
    }
}

/**
 * Configuration for Silero VAD streaming speech-activity tracking.
 */
data class SileroVadConfig(
    val sampleRateHz: Int = SherpaKwsConfig.REQUIRED_SAMPLE_RATE_HZ,
    val windowSizeSamples: Int = 512,
    val speechThreshold: Float = 0.50f,
    val minSpeechDurationMs: Long = 120L,
    val minSilenceDurationMs: Long = 350L
)

/**
 * Speech activity transition reported alongside KWS evaluation.
 */
enum class VadSpeechState {
    SILENCE,
    SPEECH_START,
    SPEECH_ACTIVE,
    SPEECH_END
}

/**
 * Result of initializing the sherpa-onnx execution provider.
 */
data class ProviderInitResult(
    val activeProvider: KwsExecutionProvider,
    val fellBackToCpu: Boolean,
    val detail: String
)

/**
 * Per-frame result emitted by [SherpaOnnxKwsVadPipeline.feedPcm16].
 */
data class KwsVadFrameResult(
    val kwsFedUnconditionally: Boolean,
    val detectedKeyword: String?,
    val keywordSuppressedByCooldown: Boolean,
    val speechProbability: Float,
    val vadState: VadSpeechState
)

/**
 * Decoupled Zipformer KWS backend interface (backed by `sherpa-onnx` JNI in production).
 */
interface OfflineKwsBackend {
    fun initialize(provider: KwsExecutionProvider, config: SherpaKwsConfig): Boolean
    fun acceptWaveform(sampleRateHz: Int, samples: FloatArray)
    fun pollDetectedKeyword(): String?
    fun resetStream()
}

/**
 * Decoupled Silero VAD backend interface (backed by `sherpa-onnx` Silero VAD in production).
 */
interface OfflineVadBackend {
    fun computeSpeechProbability(sampleRateHz: Int, samples: FloatArray): Float
    fun reset()
}

/**
 * Lightweight deterministic energy-based fallback VAD used when ONNX model assets
 * have not yet been unpacked on disk.
 */
class EnergyFallbackVadBackend : OfflineVadBackend {
    override fun computeSpeechProbability(sampleRateHz: Int, samples: FloatArray): Float {
        if (samples.isEmpty()) return 0f
        var sumSq = 0.0
        for (s in samples) {
            sumSq += s * s
        }
        val rms = sqrt(sumSq / samples.size).toFloat()
        return (rms * 4.0f).coerceIn(0f, 1f)
    }

    override fun reset() = Unit
}

/**
 * Phase 6 — Step 53: Offline Streaming Zipformer KWS + Silero VAD Pipeline.
 *
 * Guarantees:
 * 1. Continuous 16 kHz PCM16 -> Float32 feed directly to Zipformer KWS with ZERO VAD-gating lag.
 * 2. Parallel Silero VAD state machine tracking speech onset/offset for downstream streaming.
 * 3. Optional Qualcomm QNN NPU acceleration with automatic CPU fallback.
 * 4. Cooldown debounce protecting wake-word triggers (including frozen `"जय श्री राम"`).
 */
class SherpaOnnxKwsVadPipeline(
    private val kwsBackend: OfflineKwsBackend,
    private val vadBackend: OfflineVadBackend = EnergyFallbackVadBackend(),
    val kwsConfig: SherpaKwsConfig = SherpaKwsConfig(),
    val vadConfig: SileroVadConfig = SileroVadConfig()
) {
    var activeProvider: KwsExecutionProvider = KwsExecutionProvider.CPU
        private set

    private var lastTriggerMs: Long = Long.MIN_VALUE
    private var inSpeech: Boolean = false
    private var speechAccumMs: Long = 0L
    private var silenceAccumMs: Long = 0L

    fun initialize(isQnnNpuAvailable: Boolean, isNnapiAvailable: Boolean = false): ProviderInitResult {
        require(kwsConfig.sampleRateHz == SherpaKwsConfig.REQUIRED_SAMPLE_RATE_HZ) {
            "Zipformer KWS requires 16 kHz PCM audio."
        }

        val chosen = when (kwsConfig.preferredProvider) {
            KwsExecutionProvider.QNN_NPU -> if (isQnnNpuAvailable) KwsExecutionProvider.QNN_NPU else KwsExecutionProvider.CPU
            KwsExecutionProvider.NNAPI -> if (isNnapiAvailable) KwsExecutionProvider.NNAPI else KwsExecutionProvider.CPU
            KwsExecutionProvider.CPU -> KwsExecutionProvider.CPU
        }

        val initOk = kwsBackend.initialize(chosen, kwsConfig)
        if (initOk) {
            activeProvider = chosen
            val fellBack = chosen != kwsConfig.preferredProvider
            return ProviderInitResult(
                activeProvider = chosen,
                fellBackToCpu = fellBack,
                detail = if (fellBack) "Preferred ${kwsConfig.preferredProvider} unavailable; using CPU." else "Initialized on $chosen."
            )
        }

        // Final fallback to CPU if hardware delegate init threw/returned false
        kwsBackend.initialize(KwsExecutionProvider.CPU, kwsConfig)
        activeProvider = KwsExecutionProvider.CPU
        return ProviderInitResult(
            activeProvider = KwsExecutionProvider.CPU,
            fellBackToCpu = true,
            detail = "Provider $chosen init failed; fell back to CPU."
        )
    }

    /**
     * Feeds a continuous 16 kHz PCM16 frame to BOTH Zipformer KWS (unconditionally, zero VAD lag)
     * and Silero VAD in parallel.
     */
    fun feedPcm16(pcm16: ShortArray, timestampMs: Long): KwsVadFrameResult {
        if (pcm16.isEmpty()) {
            return KwsVadFrameResult(
                kwsFedUnconditionally = false,
                detectedKeyword = null,
                keywordSuppressedByCooldown = false,
                speechProbability = 0f,
                vadState = if (inSpeech) VadSpeechState.SPEECH_ACTIVE else VadSpeechState.SILENCE
            )
        }

        val floats = pcm16ToNormalizedFloat(pcm16)
        val frameDurationMs = ((pcm16.size * 1000L) / kwsConfig.sampleRateHz).coerceAtLeast(1L)

        // Step 1: ALWAYS feed KWS directly — NEVER gate behind VAD to eliminate onset lag.
        kwsBackend.acceptWaveform(kwsConfig.sampleRateHz, floats)
        val rawKeyword = kwsBackend.pollDetectedKeyword()?.trim()?.takeIf { it.isNotEmpty() }

        var emittedKeyword: String? = null
        var suppressed = false
        if (rawKeyword != null) {
            val elapsed = if (lastTriggerMs == Long.MIN_VALUE) Long.MAX_VALUE else (timestampMs - lastTriggerMs)
            if (elapsed >= kwsConfig.triggerCooldownMs) {
                emittedKeyword = rawKeyword
                lastTriggerMs = timestampMs
                kwsBackend.resetStream()
            } else {
                suppressed = true
            }
        }

        // Step 2: Run Silero VAD in parallel for speech segmentation.
        val prob = vadBackend.computeSpeechProbability(vadConfig.sampleRateHz, floats).coerceIn(0f, 1f)
        val vadState = updateVadState(prob, frameDurationMs)

        return KwsVadFrameResult(
            kwsFedUnconditionally = true,
            detectedKeyword = emittedKeyword,
            keywordSuppressedByCooldown = suppressed,
            speechProbability = prob,
            vadState = vadState
        )
    }

    private fun updateVadState(prob: Float, frameDurationMs: Long): VadSpeechState {
        val isSpeechFrame = prob >= vadConfig.speechThreshold
        return if (!inSpeech) {
            if (isSpeechFrame) {
                speechAccumMs += frameDurationMs
                silenceAccumMs = 0L
                if (speechAccumMs >= vadConfig.minSpeechDurationMs) {
                    inSpeech = true
                    VadSpeechState.SPEECH_START
                } else {
                    VadSpeechState.SILENCE
                }
            } else {
                speechAccumMs = 0L
                VadSpeechState.SILENCE
            }
        } else {
            if (isSpeechFrame) {
                silenceAccumMs = 0L
                VadSpeechState.SPEECH_ACTIVE
            } else {
                silenceAccumMs += frameDurationMs
                if (silenceAccumMs >= vadConfig.minSilenceDurationMs) {
                    inSpeech = false
                    speechAccumMs = 0L
                    silenceAccumMs = 0L
                    VadSpeechState.SPEECH_END
                } else {
                    VadSpeechState.SPEECH_ACTIVE
                }
            }
        }
    }

    fun reset() {
        lastTriggerMs = Long.MIN_VALUE
        inSpeech = false
        speechAccumMs = 0L
        silenceAccumMs = 0L
        kwsBackend.resetStream()
        vadBackend.reset()
    }

    companion object {
        fun pcm16ToNormalizedFloat(pcm16: ShortArray): FloatArray {
            val out = FloatArray(pcm16.size)
            for (i in pcm16.indices) {
                out[i] = (pcm16[i] / 32768.0f).coerceIn(-1.0f, 1.0f)
            }
            return out
        }
    }
}
