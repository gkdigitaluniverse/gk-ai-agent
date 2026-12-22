package com.gkhackter.aiagent.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SherpaOnnxKwsVadPipelineTest {

    private class FakeKwsBackend(
        private val failProviders: Set<KwsExecutionProvider> = emptySet()
    ) : OfflineKwsBackend {
        var fedFrames: Int = 0
        var resetCount: Int = 0
        var nextKeyword: String? = null
        var initializedProvider: KwsExecutionProvider? = null

        override fun initialize(provider: KwsExecutionProvider, config: SherpaKwsConfig): Boolean {
            if (provider in failProviders) return false
            initializedProvider = provider
            return true
        }

        override fun acceptWaveform(sampleRateHz: Int, samples: FloatArray) {
            assertEquals(16_000, sampleRateHz)
            fedFrames++
        }

        override fun pollDetectedKeyword(): String? {
            val k = nextKeyword
            nextKeyword = null
            return k
        }

        override fun resetStream() {
            resetCount++
        }
    }

    private class ScriptedVadBackend(private val probs: MutableList<Float>) : OfflineVadBackend {
        override fun computeSpeechProbability(sampleRateHz: Int, samples: FloatArray): Float {
            return if (probs.isNotEmpty()) probs.removeAt(0) else 0f
        }

        override fun reset() {
            probs.clear()
        }
    }

    @Test
    fun `QNN NPU is selected when available and falls back cleanly to CPU when absent`() {
        val kws = FakeKwsBackend()
        val pipeline = SherpaOnnxKwsVadPipeline(kws)

        val npuResult = pipeline.initialize(isQnnNpuAvailable = true)
        assertEquals(KwsExecutionProvider.QNN_NPU, npuResult.activeProvider)
        assertFalse(npuResult.fellBackToCpu)

        val cpuFallback = pipeline.initialize(isQnnNpuAvailable = false)
        assertEquals(KwsExecutionProvider.CPU, cpuFallback.activeProvider)
        assertTrue(cpuFallback.fellBackToCpu)
    }

    @Test
    fun `continuous 16 kHz PCM reaches KWS even when Silero VAD is 0_0 proving zero VAD-gating lag`() {
        val kws = FakeKwsBackend()
        val vad = ScriptedVadBackend(mutableListOf(0.0f, 0.0f))
        val pipeline = SherpaOnnxKwsVadPipeline(kws, vad)
        pipeline.initialize(isQnnNpuAvailable = false)

        val silentFrame = ShortArray(512) { 0 }
        kws.nextKeyword = "जय श्री राम"

        val frameResult = pipeline.feedPcm16(silentFrame, timestampMs = 10_000L)
        assertTrue(frameResult.kwsFedUnconditionally)
        assertEquals(1, kws.fedFrames)
        assertEquals("जय श्री राम", frameResult.detectedKeyword)
        assertEquals(VadSpeechState.SILENCE, frameResult.vadState)
        assertEquals(1, kws.resetCount)
    }

    @Test
    fun `wake-word cooldown suppresses duplicate triggers within 1500ms`() {
        val kws = FakeKwsBackend()
        val pipeline = SherpaOnnxKwsVadPipeline(kws, ScriptedVadBackend(mutableListOf(0.8f, 0.8f, 0.8f)))
        pipeline.initialize(isQnnNpuAvailable = false)

        val frame = ShortArray(512) { 1000 }
        kws.nextKeyword = "जय श्री राम"
        val first = pipeline.feedPcm16(frame, timestampMs = 5_000L)
        assertEquals("जय श्री राम", first.detectedKeyword)
        assertFalse(first.keywordSuppressedByCooldown)

        kws.nextKeyword = "जय श्री राम"
        val duplicate = pipeline.feedPcm16(frame, timestampMs = 5_400L)
        assertNull(duplicate.detectedKeyword)
        assertTrue(duplicate.keywordSuppressedByCooldown)

        kws.nextKeyword = "जय श्री राम"
        val afterCooldown = pipeline.feedPcm16(frame, timestampMs = 6_600L)
        assertEquals("जय श्री राम", afterCooldown.detectedKeyword)
        assertFalse(afterCooldown.keywordSuppressedByCooldown)
    }

    @Test
    fun `Silero VAD transitions SILENCE to SPEECH_START to SPEECH_ACTIVE to SPEECH_END`() {
        val kws = FakeKwsBackend()
        // 512 samples at 16 kHz = 32 ms per frame
        val probs = mutableListOf(
            0.8f, 0.8f, 0.8f, 0.8f, // 128 ms >= 120 ms -> SPEECH_START on 4th frame
            0.85f,                  // SPEECH_ACTIVE
            0.1f, 0.1f, 0.1f, 0.1f, 0.1f, 0.1f, 0.1f, 0.1f, 0.1f, 0.1f, 0.1f // 11 * 32 = 352 ms >= 350 ms -> SPEECH_END
        )
        val pipeline = SherpaOnnxKwsVadPipeline(kws, ScriptedVadBackend(probs))
        pipeline.initialize(isQnnNpuAvailable = false)

        val frame = ShortArray(512) { 500 }
        var ts = 1_000L
        val states = mutableListOf<VadSpeechState>()
        repeat(16) {
            states.add(pipeline.feedPcm16(frame, ts).vadState)
            ts += 32L
        }

        assertEquals(VadSpeechState.SPEECH_START, states[3])
        assertEquals(VadSpeechState.SPEECH_ACTIVE, states[4])
        assertEquals(VadSpeechState.SPEECH_END, states.last())
    }

    @Test
    fun `PCM16 to Float32 normalization stays strictly within -1 to 1`() {
        val floats = SherpaOnnxKwsVadPipeline.pcm16ToNormalizedFloat(
            shortArrayOf(Short.MIN_VALUE, 0, Short.MAX_VALUE)
        )
        assertEquals(-1.0f, floats[0], 0.001f)
        assertEquals(0.0f, floats[1], 0.001f)
        assertTrue(floats[2] in 0.999f..1.0f)
    }
}
