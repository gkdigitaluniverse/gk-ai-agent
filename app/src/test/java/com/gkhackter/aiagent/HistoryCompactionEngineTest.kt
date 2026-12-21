package com.gkhackter.aiagent

import com.gkhackter.aiagent.controller.AgentTurnRecord
import com.gkhackter.aiagent.controller.HistoryCompactionEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryCompactionEngineTest {

    @Test
    fun compactAndBuildPayload_keepsFullTreeAndScreenshotOnlyOnLatestTurn() {
        val engine = HistoryCompactionEngine()
        val bigTree = "0|Button|Open|500,900\n".repeat(30)
        val history = listOf(
            AgentTurnRecord(1, "com.app.one", "tap Open", "opened", bigTree, hasScreenshot = true),
            AgentTurnRecord(2, "com.app.one", "tap Search", "ready", bigTree, hasScreenshot = true),
            AgentTurnRecord(3, "com.app.two", "type query", "typing", "0|EditText|Search|500,300", hasScreenshot = true)
        )

        val payload = engine.compactAndBuildPayload("SYSTEM_RULES_V1", history)
        assertFalse(payload.cacheHit)
        assertEquals(3, payload.turns.size)

        assertFalse(payload.turns[0].includesFullTree)
        assertFalse(payload.turns[0].includesScreenshot)
        assertFalse(payload.turns[0].renderedText.contains("\n"))

        assertFalse(payload.turns[1].includesFullTree)
        assertFalse(payload.turns[1].includesScreenshot)
        assertFalse(payload.turns[1].renderedText.contains("\n"))

        assertTrue(payload.turns[2].isLatest)
        assertTrue(payload.turns[2].includesFullTree)
        assertTrue(payload.turns[2].includesScreenshot)
        assertTrue(payload.estimatedTokensSaved > 0)
    }

    @Test
    fun promptCache_tracksStablePrefixHitsAndInvalidation() {
        val engine = HistoryCompactionEngine()
        val turn = listOf(AgentTurnRecord(1, "com.app", "tap A", "ok", "tree"))

        val first = engine.compactAndBuildPayload("PREFIX_A", turn)
        assertFalse(first.cacheHit)

        val second = engine.compactAndBuildPayload("PREFIX_A", turn)
        assertTrue(second.cacheHit)
        assertEquals(first.stablePrefixHash, second.stablePrefixHash)

        val third = engine.compactAndBuildPayload("PREFIX_B", turn)
        assertFalse(third.cacheHit)
    }

    @Test
    fun maxOlderDigests_capsRetainedHistoryCleanly() {
        val engine = HistoryCompactionEngine(maxOlderDigests = 2)
        val history = (1..6).map {
            AgentTurnRecord(it, "com.app", "action $it", "ok", "tree $it")
        }
        val payload = engine.compactAndBuildPayload("SYS", history)
        assertEquals(3, payload.turns.size) // 2 older digests + 1 latest
        assertEquals(listOf(4, 5, 6), payload.turns.map { it.turnIndex })
    }
}
