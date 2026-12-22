package com.gkhackter.aiagent.modules.vault

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.gkhackter.aiagent.ui.screens.VaultGalleryScreen
import com.gkhackter.aiagent.ui.theme.GkAiAgentTheme
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VaultVideoAndGalleryTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var tempDir: File
    private lateinit var vaultDir: File
    private lateinit var storage: InternalVaultFileStorage
    private lateinit var fakeRepo: FakeRepo
    private lateinit var fakeDriver: FakeDriver
    private lateinit var controller: MediaProjectionRecorderController

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("gk_vault_video_test_").toFile()
        vaultDir = File(tempDir, VaultConstants.VAULT_DIR_NAME)
        storage = InternalVaultFileStorage(vaultDir)
        fakeRepo = FakeRepo()
        fakeDriver = FakeDriver()
        controller = MediaProjectionRecorderController(storage, fakeRepo, fakeDriver)
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun startRecording_blocksMissingResultOkOrTokenOrFgsType() {
        val noResultOk = controller.startRecording(
            ProjectionStartRequest(
                resultCode = ProjectionStartRequest.ANDROID_RESULT_CANCELED,
                hasResultData = true,
                hasForegroundProjectionType = true,
                sessionId = "s1"
            )
        )
        assertTrue(noResultOk is RecordingStartResult.Rejected)
        assertEquals("MISSING_RESULT_OK", (noResultOk as RecordingStartResult.Rejected).errorCode)
        assertFalse(fakeDriver.started)

        val noToken = controller.startRecording(
            ProjectionStartRequest(
                resultCode = ProjectionStartRequest.ANDROID_RESULT_OK,
                hasResultData = false,
                hasForegroundProjectionType = true,
                sessionId = "s1"
            )
        )
        assertEquals("MISSING_PROJECTION_TOKEN", (noToken as RecordingStartResult.Rejected).errorCode)

        val noFgs = controller.startRecording(
            ProjectionStartRequest(
                resultCode = ProjectionStartRequest.ANDROID_RESULT_OK,
                hasResultData = true,
                hasForegroundProjectionType = false,
                sessionId = "s1"
            )
        )
        assertEquals("MISSING_FGS_TYPE", (noFgs as RecordingStartResult.Rejected).errorCode)
    }

    @Test
    fun stopAndFlush_savesValidMp4OnCallbackOnStopAndIsIdempotent() = runBlocking {
        val mp4Payload = byteArrayOf(0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70, 0x6D, 0x70, 0x34)
        fakeDriver.flushBytes = mp4Payload

        val startRes = controller.startRecording(
            ProjectionStartRequest(
                resultCode = ProjectionStartRequest.ANDROID_RESULT_OK,
                hasResultData = true,
                hasForegroundProjectionType = true,
                sessionId = "sess_video",
                tags = listOf("Proof", "Screen"),
                retentionMs = 5_000L
            ),
            nowMs = 1_000L
        )
        assertTrue(startRes is RecordingStartResult.Started)
        assertEquals(RecordingState.RECORDING, controller.snapshot.value.state)

        val stopRes = controller.stopAndFlush(RecordingStopReason.SCREEN_LOCKED, nowMs = 2_500L)
        assertEquals(RecordingState.COMPLETED, stopRes.state)
        assertNotNull(stopRes.savedRecord)
        val saved = stopRes.savedRecord!!
        assertEquals(VaultConstants.TYPE_VIDEO, saved.type)
        assertEquals(VaultCryptoUtil.sha256Hex(mp4Payload), saved.sha256)
        assertTrue(saved.tagsCsv.contains("screen_locked"))
        assertEquals(7_500L, saved.expiresAtMs)
        assertTrue(storage.existsByUri(saved.internalUri))

        // Second stop must be idempotent and never create a duplicate record
        val secondStop = controller.stopAndFlush(RecordingStopReason.PROJECTION_CALLBACK_ON_STOP, nowMs = 3_000L)
        assertEquals(saved.mediaId, secondStop.savedRecord?.mediaId)
        assertEquals(1, fakeRepo.items.size)
    }

    @Test
    fun stopAndFlush_handlesEmptyMp4GracefullyWithoutDbInsert() = runBlocking {
        fakeDriver.flushBytes = ByteArray(0)

        controller.startRecording(
            ProjectionStartRequest(
                resultCode = ProjectionStartRequest.ANDROID_RESULT_OK,
                hasResultData = true,
                hasForegroundProjectionType = true,
                sessionId = "sess_empty"
            )
        )
        val stopRes = controller.stopAndFlush(RecordingStopReason.PROJECTION_CALLBACK_ON_STOP)
        assertEquals(RecordingState.ERROR, stopRes.state)
        assertEquals("EMPTY_OR_FAILED_FLUSH", stopRes.errorCode)
        assertNull(stopRes.savedRecord)
        assertTrue(fakeRepo.items.isEmpty())
    }

    @Test
    fun vaultGalleryScreen_filtersAndDisplaysRecordingBannerAndTriggersActions() {
        var stopped = false
        var sharedId: Long? = null
        var deletedId: Long? = null

        val items = listOf(
            VaultMediaRecord(
                mediaId = 1L,
                type = VaultConstants.TYPE_SCREENSHOT,
                internalUri = File(vaultDir, "shot_1.png").toURI().toString(),
                sha256 = "aaaaaaaaaaaaaaaabbbbbbbb",
                tagsCsv = "proof,step33",
                createdAtMs = 1_000L,
                expiresAtMs = 5_000L
            ),
            VaultMediaRecord(
                mediaId = 2L,
                type = VaultConstants.TYPE_VIDEO,
                internalUri = File(vaultDir, "rec_2.mp4").toURI().toString(),
                sha256 = "ccccccccccccccccdddddddd",
                tagsCsv = "screen_locked",
                createdAtMs = 2_000L,
                expiresAtMs = 6_000L
            )
        )

        composeTestRule.setContent {
            GkAiAgentTheme {
                VaultGalleryScreen(
                    items = items,
                    recordingSnapshot = RecordingUiSnapshot(
                        state = RecordingState.RECORDING,
                        activeFileName = "rec_live.mp4"
                    ),
                    onStopRecording = { stopped = true },
                    onShareItem = { sharedId = it.mediaId },
                    onDeleteItem = { deletedId = it.mediaId }
                )
            }
        }

        composeTestRule.onNodeWithTag("vault_recording_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("vault_stop_recording_button").performClick()
        assertTrue(stopped)

        composeTestRule.onNodeWithTag("vault_gallery_list")
            .performScrollToNode(hasTestTag("vault_item_2"))
        composeTestRule.onNodeWithTag("vault_filter_video").performClick()
        composeTestRule.onNodeWithTag("vault_item_2").assertIsDisplayed()
        composeTestRule.onNodeWithTag("vault_share_2").performClick()
        composeTestRule.onNodeWithTag("vault_delete_2").performClick()

        assertEquals(2L, sharedId)
        assertEquals(2L, deletedId)
    }

    private class FakeDriver : MediaProjectionSessionDriver {
        var started = false
        var flushBytes: ByteArray? = byteArrayOf(1, 2, 3)

        override fun beginCapture(targetFileName: String, config: RecordingConfig, onSystemStop: () -> Unit): Boolean {
            started = true
            return true
        }

        override fun flushAndReleaseMp4(): ByteArray? = flushBytes

        override fun abortAndRelease() {
            started = false
        }
    }

    private class FakeRepo : VaultMediaRepository {
        private var nextId = 1L
        val items = linkedMapOf<Long, VaultMediaRecord>()

        override suspend fun insert(record: VaultMediaRecord): Long {
            val id = if (record.mediaId > 0L) record.mediaId else nextId++
            items[id] = record.copy(mediaId = id)
            return id
        }

        override suspend fun findExpired(nowMs: Long): List<VaultMediaRecord> =
            items.values.filter { it.expiresAtMs > 0L && it.expiresAtMs <= nowMs }

        override suspend fun deleteById(mediaId: Long) {
            items.remove(mediaId)
        }
    }
}
