package com.gkhackter.aiagent.perception

enum class IdleOutcome {
    FAST_NOOP,
    QUIET_WINDOW,
    TWIN_HASH_MATCH,
    CEILING_TIMEOUT,
    SCREEN_BUSY
}

data class ScreenSample(
    val treeHash: Long,
    val hasProgressSpinner: Boolean,
    val lastChangeEventMs: Long
)

data class IdleWaitResult(
    val outcome: IdleOutcome,
    val waitedMs: Long,
    val finalHash: Long,
    val polls: Int,
    val isScreenBusy: Boolean
)

data class IdleWaiterConfig(
    val fastNoopMs: Long = 600L,
    val quietWindowMs: Long = 150L,
    val twinHashMs: Long = 120L,
    val ceilingMs: Long = 1_500L,
    val pollIntervalMs: Long = 40L
)

/**
 * PHASE 3 — STEP 23: 4-condition `IdleWaiter` + `ScreenBusy` spinner detector.
 *
 * Waits deterministically for the Android screen to settle after an action:
 * 1. Fast no-op: no tree hash change, no events, and no spinner for `600 ms`.
 * 2. Quiet window: after a UI change, no new events and no spinner for `150 ms`.
 * 3. Twin-hash match: identical consecutive tree hash sustained for `120 ms` (no spinner).
 * 4. Hard ceiling: stops at `1,500 ms` (`SCREEN_BUSY` if a spinner is still active, else `CEILING_TIMEOUT`).
 */
class IdleWaiter(
    private val config: IdleWaiterConfig = IdleWaiterConfig(),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val delayFn: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) }
) {

    suspend fun waitForIdle(
        initialHash: Long,
        sampler: suspend () -> ScreenSample
    ): IdleWaitResult {
        val startMs = clockMs()
        var sawChange = false
        var lastHash = initialHash
        var stableSinceMs = startMs
        var polls = 0

        while (true) {
            val nowMs = clockMs()
            val sample = sampler()
            polls++

            val elapsedMs = (nowMs - startMs).coerceAtLeast(0L)
            val hashChangedFromPrev = sample.treeHash != lastHash
            val eventAfterStart = sample.lastChangeEventMs > startMs

            if (sample.treeHash != initialHash || eventAfterStart) {
                sawChange = true
            }

            if (hashChangedFromPrev) {
                lastHash = sample.treeHash
                stableSinceMs = nowMs
            }

            val quietElapsedMs = (nowMs - maxOf(startMs, sample.lastChangeEventMs)).coerceAtLeast(0L)
            val twinElapsedMs = (nowMs - stableSinceMs).coerceAtLeast(0L)

            if (!sample.hasProgressSpinner) {
                // Condition 1: 600 ms fast no-op
                if (!sawChange && elapsedMs >= config.fastNoopMs) {
                    return IdleWaitResult(
                        outcome = IdleOutcome.FAST_NOOP,
                        waitedMs = elapsedMs,
                        finalHash = sample.treeHash,
                        polls = polls,
                        isScreenBusy = false
                    )
                }
                // Condition 2: 150 ms quiet window after UI activity
                if (sawChange && quietElapsedMs >= config.quietWindowMs) {
                    return IdleWaitResult(
                        outcome = IdleOutcome.QUIET_WINDOW,
                        waitedMs = elapsedMs,
                        finalHash = sample.treeHash,
                        polls = polls,
                        isScreenBusy = false
                    )
                }
                // Condition 3: 120 ms twin-hash match
                if (sawChange && !hashChangedFromPrev && twinElapsedMs >= config.twinHashMs && sample.lastChangeEventMs >= nowMs - config.pollIntervalMs) {
                    return IdleWaitResult(
                        outcome = IdleOutcome.TWIN_HASH_MATCH,
                        waitedMs = elapsedMs,
                        finalHash = sample.treeHash,
                        polls = polls,
                        isScreenBusy = false
                    )
                }
            }

            // Condition 4: 1,500 ms hard ceiling + ScreenBusy spinner detection
            if (elapsedMs >= config.ceilingMs) {
                return IdleWaitResult(
                    outcome = if (sample.hasProgressSpinner) IdleOutcome.SCREEN_BUSY else IdleOutcome.CEILING_TIMEOUT,
                    waitedMs = elapsedMs,
                    finalHash = sample.treeHash,
                    polls = polls,
                    isScreenBusy = sample.hasProgressSpinner
                )
            }

            delayFn(config.pollIntervalMs)
        }
    }
}
