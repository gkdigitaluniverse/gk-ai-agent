package com.gkhackter.aiagent

import com.gkhackter.aiagent.perception.IdleOutcome
import com.gkhackter.aiagent.perception.IdleWaiter
import com.gkhackter.aiagent.perception.ScreenSample
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IdleWaiterTest {

    @Test
    fun fastNoop_returnsAfter600msWhenNothingChanges() = runBlocking {
        var now = 1_000L
        val waiter = IdleWaiter(clockMs = { now }, delayFn = { now += it })
        val result = waiter.waitForIdle(initialHash = 42L) {
            ScreenSample(treeHash = 42L, hasProgressSpinner = false, lastChangeEventMs = 900L)
        }
        assertEquals(IdleOutcome.FAST_NOOP, result.outcome)
        assertEquals(600L, result.waitedMs)
        assertFalse(result.isScreenBusy)
    }

    @Test
    fun quietWindow_returnsAfter150msQuietPostChange() = runBlocking {
        var now = 1_000L
        val waiter = IdleWaiter(clockMs = { now }, delayFn = { now += it })
        val result = waiter.waitForIdle(initialHash = 1L) {
            ScreenSample(treeHash = 2L, hasProgressSpinner = false, lastChangeEventMs = 1_040L)
        }
        assertEquals(IdleOutcome.QUIET_WINDOW, result.outcome)
        assertTrue(result.waitedMs >= 190L)
        assertEquals(2L, result.finalHash)
    }

    @Test
    fun twinHashMatch_returnsAfter120msWithIdenticalHashEvenWithRecentEvent() = runBlocking {
        var now = 1_000L
        val waiter = IdleWaiter(clockMs = { now }, delayFn = { now += it })
        val result = waiter.waitForIdle(initialHash = 10L) {
            // Keep firing a fresh event timestamp every poll, while treeHash stays stable at 20L.
            ScreenSample(treeHash = 20L, hasProgressSpinner = false, lastChangeEventMs = now)
        }
        assertEquals(IdleOutcome.TWIN_HASH_MATCH, result.outcome)
        assertEquals(120L, result.waitedMs)
        assertEquals(20L, result.finalHash)
    }

    @Test
    fun ceilingTimeout_stopsAt1500msWhenTreeKeepsMutating() = runBlocking {
        var now = 1_000L
        var tick = 0L
        val waiter = IdleWaiter(clockMs = { now }, delayFn = { now += it })
        val result = waiter.waitForIdle(initialHash = 0L) {
            tick++
            ScreenSample(treeHash = tick, hasProgressSpinner = false, lastChangeEventMs = now)
        }
        assertEquals(IdleOutcome.CEILING_TIMEOUT, result.outcome)
        assertTrue(result.waitedMs >= 1_500L)
        assertFalse(result.isScreenBusy)
    }

    @Test
    fun screenBusy_detectsPersistentSpinnerAtCeiling() = runBlocking {
        var now = 1_000L
        val waiter = IdleWaiter(clockMs = { now }, delayFn = { now += it })
        val result = waiter.waitForIdle(initialHash = 99L) {
            ScreenSample(treeHash = 99L, hasProgressSpinner = true, lastChangeEventMs = 999L)
        }
        assertEquals(IdleOutcome.SCREEN_BUSY, result.outcome)
        assertTrue(result.isScreenBusy)
        assertTrue(result.waitedMs >= 1_500L)
    }
}
