package com.gkhackter.aiagent.modules.vault

import java.io.File
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Android 14–16 (API 34–36) compliant MediaProjection video recording controller for Module C.
 *
 * Enforces:
 * 1. Recording CANNOT start unless `resultCode == RESULT_OK (-1)`, non-null permission token
 *    data is supplied, and the caller holds a `mediaProjection` foreground service type.
 * 2. When `MediaProjection.Callback.onStop()` fires (e.g., screen lock, user revokes cast, or
 *    system kill), `onProjectionStopped()` executes an idempotent clean MP4 flush and persists
 *    the finalized file's SHA-256 + metadata into `os_vault_media` (`type = VIDEO`).
 */
enum class RecordingState {
    IDLE,
    STARTING,
    RECORDING,
    STOPPING_FLUSH,
    COMPLETED,
    ERROR
}

enum class RecordingStopReason {
    USER_STOP,
    PROJECTION_CALLBACK_ON_STOP,
    SCREEN_LOCKED,
    MAX_DURATION_REACHED,
    ERROR_ABORT
}

data class RecordingConfig(
    val width: Int = 720,
    val height: Int = 1600,
    val densityDpi: Int = 320,
    val videoBitRate: Int = 2_500_000,
    val frameRate: Int = 24,
    val maxDurationMs: Long = 10L * 60L * 1000L
)

data class ProjectionStartRequest(
    val resultCode: Int,
    val hasResultData: Boolean,
    val hasForegroundProjectionType: Boolean,
    val sessionId: String,
    val tags: List<String> = emptyList(),
    val retentionMs: Long = VaultConstants.DEFAULT_RETENTION_MS
) {
    companion object {
        const val ANDROID_RESULT_OK = -1 // Activity.RESULT_OK
        const val ANDROID_RESULT_CANCELED = 0 // Activity.RESULT_CANCELED
    }
}

sealed interface RecordingStartResult {
    data class Started(val outputFileName: String, val outputUri: String) : RecordingStartResult
    data class Rejected(val errorCode: String, val reason: String) : RecordingStartResult
}

data class RecordingStopResult(
    val state: RecordingState,
    val stopReason: RecordingStopReason,
    val savedRecord: VaultMediaRecord? = null,
    val errorCode: String? = null
)

data class RecordingUiSnapshot(
    val state: RecordingState = RecordingState.IDLE,
    val activeFileName: String? = null,
    val lastStopReason: RecordingStopReason? = null,
    val lastError: String? = null,
    val lastSavedMediaId: Long? = null
)

/**
 * Pure-JVM boundary over MediaProjection + MediaRecorder + VirtualDisplay so unit tests can
 * deterministically simulate `Callback.onStop()`, screen lock, and MP4 flush outcomes.
 */
interface MediaProjectionSessionDriver {
    fun beginCapture(targetFileName: String, config: RecordingConfig, onSystemStop: () -> Unit): Boolean
    fun flushAndReleaseMp4(): ByteArray?
    fun abortAndRelease()
}

class MediaProjectionRecorderController(
    private val storage: VaultFileStorage,
    private val repository: VaultMediaRepository,
    private val driver: MediaProjectionSessionDriver,
    private val config: RecordingConfig = RecordingConfig()
) {

    private val _snapshot = MutableStateFlow(RecordingUiSnapshot())
    val snapshot: StateFlow<RecordingUiSnapshot> = _snapshot.asStateFlow()

    private var activeRequest: ProjectionStartRequest? = null
    private var activeFileName: String? = null
    private var activeStartedAtMs: Long = 0L
    private var lastCompletedResult: RecordingStopResult? = null

    fun validateStart(request: ProjectionStartRequest): RecordingStartResult.Rejected? {
        if (_snapshot.value.state == RecordingState.STARTING ||
            _snapshot.value.state == RecordingState.RECORDING ||
            _snapshot.value.state == RecordingState.STOPPING_FLUSH
        ) {
            return RecordingStartResult.Rejected(
                errorCode = "ALREADY_RECORDING",
                reason = "A MediaProjection recording session is already active."
            )
        }
        if (request.resultCode != ProjectionStartRequest.ANDROID_RESULT_OK) {
            return RecordingStartResult.Rejected(
                errorCode = "MISSING_RESULT_OK",
                reason = "Android 14–16 requires Activity.RESULT_OK before starting MediaProjection."
            )
        }
        if (!request.hasResultData) {
            return RecordingStartResult.Rejected(
                errorCode = "MISSING_PROJECTION_TOKEN",
                reason = "MediaProjection permission Intent data is missing."
            )
        }
        if (!request.hasForegroundProjectionType) {
            return RecordingStartResult.Rejected(
                errorCode = "MISSING_FGS_TYPE",
                reason = "mediaProjection foregroundServiceType must be active before capture."
            )
        }
        return null
    }

    fun startRecording(
        request: ProjectionStartRequest,
        nowMs: Long = System.currentTimeMillis(),
        onUnexpectedStop: (() -> Unit)? = null
    ): RecordingStartResult {
        validateStart(request)?.let { rejected ->
            _snapshot.value = _snapshot.value.copy(
                state = RecordingState.ERROR,
                lastError = rejected.errorCode
            )
            return rejected
        }

        val fileName = VaultCryptoUtil.sanitizeFileName("rec_${nowMs}_${request.sessionId.take(8)}", "mp4")
        _snapshot.value = RecordingUiSnapshot(
            state = RecordingState.STARTING,
            activeFileName = fileName
        )

        val started = runCatching {
            driver.beginCapture(fileName, config) {
                onUnexpectedStop?.invoke()
            }
        }.getOrDefault(false)

        if (!started) {
            runCatching { driver.abortAndRelease() }
            _snapshot.value = RecordingUiSnapshot(
                state = RecordingState.ERROR,
                lastStopReason = RecordingStopReason.ERROR_ABORT,
                lastError = "DRIVER_START_FAILED"
            )
            return RecordingStartResult.Rejected(
                errorCode = "DRIVER_START_FAILED",
                reason = "Failed to initialize MediaProjection virtual display or MediaRecorder."
            )
        }

        activeRequest = request
        activeFileName = fileName
        activeStartedAtMs = nowMs
        lastCompletedResult = null
        val previewUri = File(storage.rootCanonicalPath, fileName).toURI().toString()
        _snapshot.value = RecordingUiSnapshot(
            state = RecordingState.RECORDING,
            activeFileName = fileName
        )
        return RecordingStartResult.Started(outputFileName = fileName, outputUri = previewUri)
    }

    /**
     * Clean, idempotent MP4 flush invoked by user stop OR `MediaProjection.Callback.onStop()`.
     */
    suspend fun stopAndFlush(
        reason: RecordingStopReason,
        nowMs: Long = System.currentTimeMillis()
    ): RecordingStopResult {
        val currentState = _snapshot.value.state
        if (currentState != RecordingState.RECORDING) {
            return lastCompletedResult ?: RecordingStopResult(
                state = currentState,
                stopReason = reason,
                errorCode = "NOT_RECORDING"
            )
        }

        val request = activeRequest
        val fileName = activeFileName
        _snapshot.value = _snapshot.value.copy(
            state = RecordingState.STOPPING_FLUSH,
            lastStopReason = reason
        )

        val mp4Bytes = runCatching { driver.flushAndReleaseMp4() }.getOrNull()
        activeRequest = null
        activeFileName = null

        if (request == null || fileName.isNullOrBlank() || mp4Bytes == null || mp4Bytes.isEmpty()) {
            val result = RecordingStopResult(
                state = RecordingState.ERROR,
                stopReason = reason,
                errorCode = "EMPTY_OR_FAILED_FLUSH"
            )
            lastCompletedResult = result
            _snapshot.value = RecordingUiSnapshot(
                state = RecordingState.ERROR,
                lastStopReason = reason,
                lastError = result.errorCode
            )
            return result
        }

        if (mp4Bytes.size.toLong() > VaultConstants.MAX_SINGLE_FILE_BYTES) {
            val result = RecordingStopResult(
                state = RecordingState.ERROR,
                stopReason = reason,
                errorCode = "VIDEO_TOO_LARGE"
            )
            lastCompletedResult = result
            _snapshot.value = RecordingUiSnapshot(
                state = RecordingState.ERROR,
                lastStopReason = reason,
                lastError = result.errorCode
            )
            return result
        }

        val internalUri = runCatching { storage.writeBytes(fileName, mp4Bytes) }.getOrElse {
            val result = RecordingStopResult(
                state = RecordingState.ERROR,
                stopReason = reason,
                errorCode = "VAULT_WRITE_FAILED"
            )
            lastCompletedResult = result
            _snapshot.value = RecordingUiSnapshot(
                state = RecordingState.ERROR,
                lastStopReason = reason,
                lastError = result.errorCode
            )
            return result
        }

        val sha256 = VaultCryptoUtil.sha256Hex(mp4Bytes)
        val expiresAtMs = if (request.retentionMs > 0L) nowMs + request.retentionMs else 0L
        val record = VaultMediaRecord(
            type = VaultConstants.TYPE_VIDEO,
            internalUri = internalUri,
            sha256 = sha256,
            tagsCsv = VaultCryptoUtil.normalizeTagsCsv(
                request.tags + reason.name.lowercase(Locale.US)
            ),
            sessionId = request.sessionId.trim(),
            createdAtMs = activeStartedAtMs.takeIf { it > 0L } ?: nowMs,
            expiresAtMs = expiresAtMs
        )
        val mediaId = repository.insert(record)
        val persisted = record.copy(mediaId = mediaId)
        val result = RecordingStopResult(
            state = RecordingState.COMPLETED,
            stopReason = reason,
            savedRecord = persisted
        )
        lastCompletedResult = result
        _snapshot.value = RecordingUiSnapshot(
            state = RecordingState.COMPLETED,
            lastStopReason = reason,
            lastSavedMediaId = mediaId
        )
        return result
    }
}
