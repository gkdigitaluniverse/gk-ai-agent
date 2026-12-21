package com.gkhackter.aiagent

import com.gkhackter.aiagent.perception.ScreenWatch
import com.gkhackter.aiagent.perception.ScreenWatchConfig
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class ScreenWatchTest {

    @Test
    fun noDrift_completesOnFirstAttemptWithoutRestart() = runBlocking {
        val watch = ScreenWatch(ScreenWatchConfig(pollIntervalMs = 20L, maxRestarts = 2))
        val attempts = AtomicInteger(0)

        val result = watch.executeWithDriftGuard(treeHashProvider = { 100L }) { expectedHash, attempt ->
            attempts.incrementAndGet()
            delay(35L)
            "ok:$expectedHash:$attempt"
        }

        assertEquals("ok:100:0", result.value)
        assertEquals(100L, result.finalHash)
        assertEquals(0, result.restarts)
        assertFalse(result.driftDetected)
        assertEquals(1, attempts.get())
    }

    @Test
    fun singleDrift_cancelsStaleAttemptAndRestartsWithNewHash() = runBlocking {
        val currentHash = AtomicLong(10L)
        val attempts = AtomicInteger(0)
        val watch = ScreenWatch(ScreenWatchConfig(pollIntervalMs = 20L, maxRestarts = 2))

        val result = watch.executeWithDriftGuard(treeHashProvider = { currentHash.get() }) { expectedHash, attempt ->
            attempts.incrementAndGet()
            if (attempt == 0) {
                delay(15L)
                currentHash.set(20L)
                delay(200L)
                "stale"
            } else {
                delay(25L)
                "fresh:$expectedHash:$attempt"
            }
        }

        assertEquals("fresh:20:1", result.value)
        assertEquals(20L, result.finalHash)
        assertEquals(1, result.restarts)
        assertTrue(result.driftDetected)
        assertEquals(2, attempts.get())
    }

    @Test
    fun continuousDrift_capsRestartsAtMaxTwo() = runBlocking {
        val currentHash = AtomicLong(1L)
        val attempts = AtomicInteger(0)
        val watch = ScreenWatch(ScreenWatchConfig(pollIntervalMs = 20L, maxRestarts = 2))

        val result = watch.executeWithDriftGuard(treeHashProvider = { currentHash.get() }) { expectedHash, attempt ->
            attempts.incrementAndGet()
            delay(15L)
            currentHash.incrementAndGet()
            delay(60L)
            "done:$expectedHash:$attempt"
        }

        assertEquals(2, result.restarts)
        assertEquals(3, attempts.get())
        assertTrue(result.driftDetected)
        assertTrue(result.value.startsWith("done:"))
    }
}
