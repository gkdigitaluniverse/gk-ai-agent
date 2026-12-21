package com.gkhackter.aiagent.perception

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class ScreenWatchConfig(
    val pollIntervalMs: Long = 120L,
    val maxRestarts: Int = 2
)

data class ScreenWatchResult<T>(
    val value: T,
    val finalHash: Long,
    val restarts: Int,
    val driftDetected: Boolean
)

/**
 * PHASE 3 — STEP 24: `ScreenWatch` speculative execution guard.
 *
 * Polls the live Accessibility UI tree hash every `120 ms` while an LLM planning
 * coroutine is in flight. If the screen drifts mid-request, it cancels the stale
 * coroutine immediately and restarts with the fresh tree hash (capped at `maxRestarts = 2`
 * to prevent infinite API loops).
 */
class ScreenWatch(
    private val config: ScreenWatchConfig = ScreenWatchConfig()
) {

    suspend fun <T> executeWithDriftGuard(
        treeHashProvider: suspend () -> Long,
        block: suspend (expectedHash: Long, attempt: Int) -> T
    ): ScreenWatchResult<T> {
        var restarts = 0
        var anyDrift = false
        var expectedHash = treeHashProvider()

        while (true) {
            val outcome = runSingleAttempt(
                expectedHash = expectedHash,
                attempt = restarts,
                allowCancelOnDrift = restarts < config.maxRestarts,
                treeHashProvider = treeHashProvider,
                block = block
            )
            if (outcome.driftedHash != null) {
                anyDrift = true
                expectedHash = outcome.driftedHash
                restarts++
            } else {
                @Suppress("UNCHECKED_CAST")
                return ScreenWatchResult(
                    value = outcome.value as T,
                    finalHash = expectedHash,
                    restarts = restarts,
                    driftDetected = anyDrift || outcome.sawLateDrift
                )
            }
        }
    }

    private data class AttemptOutcome<T>(
        val value: T? = null,
        val driftedHash: Long? = null,
        val sawLateDrift: Boolean = false
    )

    private suspend fun <T> runSingleAttempt(
        expectedHash: Long,
        attempt: Int,
        allowCancelOnDrift: Boolean,
        treeHashProvider: suspend () -> Long,
        block: suspend (expectedHash: Long, attempt: Int) -> T
    ): AttemptOutcome<T> = coroutineScope {
        val driftSignal = CompletableDeferred<Long>()
        var lateDrift = false

        val resultDeferred = CompletableDeferred<T>()
        val worker = launch {
            try {
                resultDeferred.complete(block(expectedHash, attempt))
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                resultDeferred.completeExceptionally(t)
            }
        }

        val watcher = launch {
            while (isActive && !resultDeferred.isCompleted) {
                delay(config.pollIntervalMs)
                if (resultDeferred.isCompleted) break
                val current = treeHashProvider()
                if (current != expectedHash) {
                    if (allowCancelOnDrift) {
                        driftSignal.complete(current)
                        worker.cancel(CancellationException("Screen drifted from $expectedHash to $current"))
                        break
                    } else {
                        lateDrift = true
                    }
                }
            }
        }

        try {
            while (true) {
                if (driftSignal.isCompleted) {
                    watcher.cancel()
                    return@coroutineScope AttemptOutcome(driftedHash = driftSignal.await())
                }
                if (resultDeferred.isCompleted) {
                    watcher.cancel()
                    return@coroutineScope AttemptOutcome(
                        value = resultDeferred.await(),
                        sawLateDrift = lateDrift
                    )
                }
                delay(10L)
            }
        } finally {
            watcher.cancel()
        }
        @Suppress("UNREACHABLE_CODE")
        error("Unreachable")
    }
}
