package com.gkhackter.aiagent.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiLiveTripleLayerWatchdogTest {

    @Test
    fun `setup and audio chunk payloads enforce contextWindowCompression and 16kHz PCM MIME`() {
        val watchdog = GeminiLiveTripleLayerWatchdog()
        val setup = watchdog.buildSetupPayloadJson(
            modelName = "models/gemini-2.5-flash-native-audio-preview",
            resumptionHandle = "handle_abc_123"
        )
        assertTrue(setup.contains(""""contextWindowCompression":{"slidingWindow":{}}"""))
        assertTrue(setup.contains(""""sessionResumption":{"handle":"handle_abc_123"}"""))

        val audioJson = watchdog.buildAudioChunkPayloadJson("AAAA")
        assertTrue(audioJson.contains(""""mimeType":"audio/pcm;rate=16000""""))
        assertTrue(audioJson.contains(""""data":"AAAA""""))
    }

    @Test
    fun `Layer 1 sends 15s ping and triggers zombie reconnect at 45s without inbound traffic`() {
        val watchdog = GeminiLiveTripleLayerWatchdog()
        watchdog.onConnected(nowMs = 0L)
        watchdog.onSessionResumptionHandle("resume_v1")

        // At 10s: healthy
        assertEquals(LiveWatchdogAction.NONE, watchdog.evaluateTick(10_000L).action)

        // At 15s: sends keepalive ping
        assertEquals(LiveWatchdogAction.SEND_PING, watchdog.evaluateTick(15_000L).action)

        // At 30s: sends second keepalive ping
        assertEquals(LiveWatchdogAction.SEND_PING, watchdog.evaluateTick(30_000L).action)

        // At 45s with no inbound pong/frame: zombie timeout triggers reconnect preserving handle
        val zombie = watchdog.evaluateTick(45_000L)
        assertEquals(LiveWatchdogAction.RECONNECT_ZOMBIE_TIMEOUT, zombie.action)
        assertEquals("resume_v1", zombie.resumptionHandle)
    }

    @Test
    fun `Layer 2 triggers proactive rotation at 8_5 minutes with stored sessionResumption handle`() {
        val watchdog = GeminiLiveTripleLayerWatchdog()
        watchdog.onConnected(nowMs = 1_000L)
        watchdog.onSessionResumptionHandle("resume_8m30s")

        // Keep inbound traffic alive right up to 8.5 min (510,000 ms)
        watchdog.onInboundActivity(nowMs = 505_000L)
        assertEquals(LiveWatchdogAction.SEND_PING, watchdog.evaluateTick(506_000L).action)

        val rotate = watchdog.evaluateTick(1_000L + 510_000L)
        assertEquals(LiveWatchdogAction.PROACTIVE_ROTATE_WITH_RESUMPTION, rotate.action)
        assertEquals("resume_8m30s", rotate.resumptionHandle)
    }

    @Test
    fun `Layer 3 drops stale handle and builds 5-turn cold summary on 1007, 1008, and 1011`() {
        for (code in listOf(1007, 1008, 1011)) {
            val watchdog = GeminiLiveTripleLayerWatchdog()
            watchdog.onConnected(nowMs = 0L)
            watchdog.onSessionResumptionHandle("stale_handle_$code")

            for (i in 1..7) {
                watchdog.recordTurn("user", "Turn message $i", i * 1_000L)
            }

            val decision = watchdog.onWebSocketClosed(code, "server_close")
            assertEquals(LiveWatchdogAction.COLD_RECONNECT_WITH_5_TURN_SUMMARY, decision.action)
            assertNull("Stale handle must be cleared on $code", decision.resumptionHandle)
            assertNull(watchdog.currentResumptionHandle())

            val summary = decision.coldSummaryPrompt
            assertNotNull(summary)
            assertFalse("Turn 1 should be trimmed", summary!!.contains("Turn message 1"))
            assertFalse("Turn 2 should be trimmed", summary.contains("Turn message 2"))
            assertTrue(summary.contains("Turn message 3"))
            assertTrue(summary.contains("Turn message 7"))
        }
    }
}
