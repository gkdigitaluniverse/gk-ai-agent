package com.gkhackter.aiagent.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InstantBargeInEngineTest {

    private class FakePlaybackTrack : PlaybackTrackController {
        val calls = mutableListOf<String>()
        var bytesWritten: Int = 0

        override fun pause() {
            calls.add("PAUSE")
        }

        override fun flush() {
            calls.add("FLUSH")
        }

        override fun play() {
            calls.add("PLAY")
        }

        override fun write(pcmBytes: ByteArray): Int {
            bytesWritten += pcmBytes.size
            calls.add("WRITE:${pcmBytes.size}")
            return pcmBytes.size
        }
    }

    @Test
    fun `serverContent interrupted triggers pause-flush-play, clears ring buffer, and fences stale audio`() {
        val track = FakePlaybackTrack()
        val engine = InstantBargeInEngine(track)
        val gen1 = engine.currentGeneration

        assertTrue(engine.enqueueModelAudio(ByteArray(1024), gen1))
        assertTrue(engine.enqueueModelAudio(ByteArray(1024), gen1))
        assertEquals(2048, engine.ringBuffer.bufferedBytes())

        val event = engine.onServerContentInterrupted(timestampMs = 10_000L)
        assertEquals(BargeInTriggerSource.SERVER_INTERRUPTED, event.source)
        assertEquals(2048, event.clearedBufferBytes)
        assertEquals(0, engine.ringBuffer.bufferedBytes())
        assertEquals(listOf("PAUSE", "FLUSH", "PLAY"), track.calls)
        assertEquals(gen1 + 1L, event.newGeneration)

        // Late-arriving chunk from interrupted generation must be dropped
        assertFalse(engine.enqueueModelAudio(ByteArray(512), gen1))
        assertEquals(0, engine.ringBuffer.bufferedBytes())

        // Fresh generation chunk is accepted cleanly
        assertTrue(engine.enqueueModelAudio(ByteArray(512), event.newGeneration))
        assertEquals(512, engine.drainNextChunk())
    }

    @Test
    fun `local energy-gated VAD triggers barge-in after two consecutive loud speech frames`() {
        val track = FakePlaybackTrack()
        val engine = InstantBargeInEngine(track)
        engine.enqueueModelAudio(ByteArray(2048), engine.currentGeneration)

        val loudSpeech = ShortArray(512) { 10_000 } // ~0.305 RMS > 0.08 threshold

        // Frame 1: builds streak, does not trigger yet
        assertNull(engine.onLocalCaptureFrame(loudSpeech, vadProbability = 0.85f, isModelSpeaking = true, timestampMs = 1_000L))
        assertTrue(track.calls.isEmpty())

        // Frame 2: triggers immediate barge-in
        val event = engine.onLocalCaptureFrame(loudSpeech, vadProbability = 0.90f, isModelSpeaking = true, timestampMs = 1_032L)
        assertNotNull(event)
        assertEquals(BargeInTriggerSource.LOCAL_ENERGY_GATED_VAD, event!!.source)
        assertEquals(2048, event.clearedBufferBytes)
        assertEquals(0, engine.ringBuffer.bufferedBytes())
        assertEquals(listOf("PAUSE", "FLUSH", "PLAY"), track.calls)
    }

    @Test
    fun `low-energy speaker bleed does not cause false barge-in even with high VAD probability`() {
        val track = FakePlaybackTrack()
        val engine = InstantBargeInEngine(track)
        engine.enqueueModelAudio(ByteArray(1024), engine.currentGeneration)

        val quietBleed = ShortArray(512) { 300 } // ~0.009 RMS < 0.08 threshold

        assertNull(engine.onLocalCaptureFrame(quietBleed, vadProbability = 0.95f, isModelSpeaking = true, timestampMs = 2_000L))
        assertNull(engine.onLocalCaptureFrame(quietBleed, vadProbability = 0.95f, isModelSpeaking = true, timestampMs = 2_032L))
        assertTrue(track.calls.isEmpty())
        assertEquals(1024, engine.ringBuffer.bufferedBytes())
    }

    @Test
    fun `local speech while model is silent does not flush playback track`() {
        val track = FakePlaybackTrack()
        val engine = InstantBargeInEngine(track)
        val loudSpeech = ShortArray(512) { 12_000 }

        assertNull(engine.onLocalCaptureFrame(loudSpeech, vadProbability = 0.95f, isModelSpeaking = false, timestampMs = 3_000L))
        assertNull(engine.onLocalCaptureFrame(loudSpeech, vadProbability = 0.95f, isModelSpeaking = false, timestampMs = 3_032L))
        assertTrue(track.calls.isEmpty())
    }
}
