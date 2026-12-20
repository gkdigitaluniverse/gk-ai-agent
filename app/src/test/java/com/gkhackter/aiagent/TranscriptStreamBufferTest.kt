package com.gkhackter.aiagent

import com.gkhackter.aiagent.agent.TranscriptStreamBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptStreamBufferTest {

    @Test
    fun mergesFragmentedDevanagariChunksIntoOneSentenceAndSameItemId() {
        val buf = TranscriptStreamBuffer()
        val (id1, t1) = buf.appendUserChunk("प्रॉ")
        val (id2, t2) = buf.appendUserChunk("म्प्ट")
        val (id3, t3) = buf.appendUserChunk(" टाइ")
        val (id4, t4) = buf.appendUserChunk("प करो")

        assertEquals(id1, id2)
        assertEquals(id2, id3)
        assertEquals(id3, id4)
        assertEquals("प्रॉ", t1)
        assertEquals("प्रॉम्प्ट", t2)
        assertEquals("प्रॉम्प्ट टाइ", t3)
        assertEquals("प्रॉम्प्ट टाइप करो", t4)

        val flushed = buf.flushUserTurn()
        assertEquals("प्रॉम्प्ट टाइप करो", flushed)
        assertNull(buf.flushUserTurn())
    }

    @Test
    fun keepsUserAndAssistantTurnsSeparateAndFlushesCleanly() {
        val buf = TranscriptStreamBuffer()
        buf.appendUserChunk("इंस्टाग्राम ")
        buf.appendUserChunk("खोलो")
        assertTrue(buf.hasPendingUser())

        val userTurn = buf.flushUserTurn()
        assertEquals("इंस्टाग्राम खोलो", userTurn)

        val (aiId1, _) = buf.appendAssistantChunk("जी ")
        val (aiId2, mergedAi) = buf.appendAssistantChunk("खोल रहा हूँ।")
        assertEquals(aiId1, aiId2)
        assertEquals("जी खोल रहा हूँ।", mergedAi)

        val (uAfter, aAfter) = buf.flushAll()
        assertNull(uAfter)
        assertEquals("जी खोल रहा हूँ।", aAfter)
    }
}
