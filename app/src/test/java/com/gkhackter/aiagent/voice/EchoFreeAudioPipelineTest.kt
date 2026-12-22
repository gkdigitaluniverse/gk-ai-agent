package com.gkhackter.aiagent.voice

import android.media.AudioManager
import android.media.MediaRecorder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EchoFreeAudioPipelineTest {

    private class RecordingAudioDriver(
        private val aecSupported: Boolean = true,
        private val nsSupported: Boolean = true,
        private val allocatedSessionId: Int = 42
    ) : DuplexAudioDriver {
        val events = mutableListOf<String>()
        var trackSessionId: Int = -1
        var trackSampleRate: Int = -1

        override fun setAudioMode(mode: Int) {
            events.add("SET_MODE:$mode")
        }

        override fun openAudioRecord(sampleRateHz: Int, audioSource: Int): Int {
            events.add("OPEN_RECORD:$sampleRateHz:$audioSource")
            return allocatedSessionId
        }

        override fun attachHardwareAec(audioSessionId: Int): Boolean {
            events.add("ATTACH_AEC:$audioSessionId:$aecSupported")
            return aecSupported
        }

        override fun attachHardwareNs(audioSessionId: Int): Boolean {
            events.add("ATTACH_NS:$audioSessionId:$nsSupported")
            return nsSupported
        }

        override fun openAudioTrack(sampleRateHz: Int, audioSessionId: Int): Boolean {
            trackSampleRate = sampleRateHz
            trackSessionId = audioSessionId
            events.add("OPEN_TRACK:$sampleRateHz:$audioSessionId")
            return true
        }

        override fun releaseAll() {
            events.add("RELEASE_ALL")
        }
    }

    private class FakeWebRtcApm : WebRtcApmProcessor {
        var processCalls: Int = 0
        override fun isAvailable(): Boolean = true
        override fun processCaptureFrame(
            nearEndPcm16: ShortArray,
            farEndReferencePcm16: ShortArray?
        ): ShortArray {
            processCalls++
            // Simulate echo suppression halving amplitude
            return ShortArray(nearEndPcm16.size) { i -> (nearEndPcm16[i] / 2).toShort() }
        }
    }

    @Test
    fun `sets MODE_IN_COMMUNICATION strictly before opening 16kHz AudioRecord and binds 24kHz AudioTrack to same sessionId`() {
        val driver = RecordingAudioDriver(aecSupported = true, nsSupported = true, allocatedSessionId = 77)
        val pipeline = EchoFreeAudioPipeline(driver)

        val state = pipeline.start()

        assertTrue(state.isRunning)
        assertTrue(state.modeSetBeforeRecord)
        assertTrue(state.hardwareAecAttached)
        assertTrue(state.hardwareNsAttached)
        assertFalse(state.usingWebRtcApmFallback)
        assertEquals(77, state.audioSessionId)
        assertEquals(24_000, driver.trackSampleRate)
        assertEquals(77, driver.trackSessionId)

        assertEquals(
            listOf(
                "SET_MODE:${AudioManager.MODE_IN_COMMUNICATION}",
                "OPEN_RECORD:16000:${MediaRecorder.AudioSource.VOICE_COMMUNICATION}",
                "ATTACH_AEC:77:true",
                "ATTACH_NS:77:true",
                "OPEN_TRACK:24000:77"
            ),
            driver.events
        )
    }

    @Test
    fun `falls back to WebRTC APM when hardware AEC is unavailable`() {
        val driver = RecordingAudioDriver(aecSupported = false, nsSupported = true, allocatedSessionId = 99)
        val apm = FakeWebRtcApm()
        val pipeline = EchoFreeAudioPipeline(driver, webRtcApm = apm)

        val state = pipeline.start()
        assertFalse(state.hardwareAecAttached)
        assertTrue(state.usingWebRtcApmFallback)

        val raw = shortArrayOf(1000, -1000, 400)
        val cleaned = pipeline.processCapturedPcm16(raw, shortArrayOf(500, 500, 500))
        assertEquals(1, apm.processCalls)
        assertArrayEquals(shortArrayOf(500, -500, 200), cleaned)
    }

    @Test
    fun `stop releases resources and restores MODE_NORMAL`() {
        val driver = RecordingAudioDriver()
        val pipeline = EchoFreeAudioPipeline(driver)

        pipeline.start()
        pipeline.stop()

        assertFalse(pipeline.sessionState.isRunning)
        assertEquals("RELEASE_ALL", driver.events[driver.events.size - 2])
        assertEquals("SET_MODE:${AudioManager.MODE_NORMAL}", driver.events.last())
    }
}
