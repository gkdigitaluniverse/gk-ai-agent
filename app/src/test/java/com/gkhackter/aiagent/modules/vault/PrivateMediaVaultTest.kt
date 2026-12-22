package com.gkhackter.aiagent.modules.vault

import com.gkhackter.aiagent.core.tools.ToolContext
import java.io.File
import java.nio.file.Files
import java.util.Base64
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PrivateMediaVaultTest {

    private lateinit var tempDir: File
    private lateinit var vaultDir: File
    private lateinit var storage: InternalVaultFileStorage
    private lateinit var fakeRepo: FakeVaultMediaRepository
    private lateinit var vault: PrivateMediaVault
    private lateinit var toolModule: VaultToolModule

    private val shareAuthority = "com.gkhackter.aiagent.vaultprovider"

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("gk_vault_test_").toFile()
        vaultDir = File(tempDir, VaultConstants.VAULT_DIR_NAME)
        storage = InternalVaultFileStorage(vaultDir)
        fakeRepo = FakeVaultMediaRepository()
        vault = PrivateMediaVault(storage, fakeRepo)
        toolModule = VaultToolModule(vault, shareAuthority)
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun saveScreenshotFromRam_storesInsidePrivateVaultWithSha256AndNormalizedTags() = runBlocking {
        val sampleBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3, 4)
        val expectedSha = VaultCryptoUtil.sha256Hex(sampleBytes)

        val result = vault.saveScreenshotFromRam(
            bytes = sampleBytes,
            sessionId = "session_1",
            tags = listOf(" Proof! ", "STEP-33", "proof", "  "),
            retentionMs = 1_000L,
            nowMs = 5_000L
        )

        assertTrue(result is VaultSaveResult.Saved)
        val saved = result as VaultSaveResult.Saved
        assertEquals(1L, saved.record.mediaId)
        assertEquals(expectedSha, saved.record.sha256)
        assertEquals("proof,step-33", saved.record.tagsCsv)
        assertEquals(6_000L, saved.record.expiresAtMs)
        assertTrue(storage.existsByUri(saved.record.internalUri))
        assertNotNull(storage.resolveSafePath(saved.record.internalUri))
        assertTrue(saved.record.internalUri.contains("/vault/"))
    }

    @Test
    fun saveScreenshotFromRam_rejectsEmptyBytesWithoutPersisting() = runBlocking {
        val result = vault.saveScreenshotFromRam(
            bytes = ByteArray(0),
            sessionId = "session_1"
        )

        assertTrue(result is VaultSaveResult.Rejected)
        assertEquals("EMPTY_BYTES", (result as VaultSaveResult.Rejected).errorCode)
        assertEquals(0, fakeRepo.records.size)
        assertTrue(vaultDir.listFiles().isNullOrEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun internalVaultFileStorage_blocksPathTraversalOnWrite() {
        storage.writeBytes("../escape.png", byteArrayOf(1, 2, 3))
    }

    @Test
    fun buildShareSpec_allowsVaultFileAndRejectsOutsideUri() = runBlocking {
        val saved = vault.saveScreenshotFromRam(
            bytes = byteArrayOf(10, 20, 30),
            sessionId = "s2",
            nowMs = 100L
        ) as VaultSaveResult.Saved

        val spec = vault.buildShareSpec(saved.record, shareAuthority)
        assertNotNull(spec)
        assertTrue(spec!!.contentUriString.startsWith("content://$shareAuthority/vault_media/"))
        assertEquals(VaultConstants.MIME_PNG, spec.mimeType)
        assertEquals(VaultConstants.GRANT_READ_URI_PERMISSION_FLAG, spec.grantFlags)
        assertTrue(spec.userInitiatedOnly)

        val outsideFile = File(tempDir, "secret.png").apply { writeBytes(byteArrayOf(9)) }
        val tampered = saved.record.copy(internalUri = outsideFile.toURI().toString())
        assertNull(vault.buildShareSpec(tampered, shareAuthority))
    }

    @Test
    fun sweepExpired_deletesOnlyExpiredAndCountsMissingFiles() = runBlocking {
        val expiredSaved = vault.saveScreenshotFromRam(
            bytes = byteArrayOf(1, 1, 1),
            sessionId = "s1",
            retentionMs = 500L,
            nowMs = 1_000L
        ) as VaultSaveResult.Saved

        val activeSaved = vault.saveScreenshotFromRam(
            bytes = byteArrayOf(2, 2, 2),
            sessionId = "s1",
            retentionMs = 5_000L,
            nowMs = 1_000L
        ) as VaultSaveResult.Saved

        val missingFileRecord = fakeRepo.insert(
            VaultMediaRecord(
                type = VaultConstants.TYPE_SCREENSHOT,
                internalUri = File(vaultDir, "already_gone.png").toURI().toString(),
                sha256 = "deadbeef",
                createdAtMs = 1_000L,
                expiresAtMs = 1_200L
            )
        )

        val report = vault.sweepExpired(nowMs = 2_000L)
        assertEquals(2, report.expiredFound)
        assertEquals(1, report.filesDeleted)
        assertEquals(1, report.missingFiles)
        assertEquals(2, report.recordsDeleted)
        assertFalse(storage.existsByUri(expiredSaved.record.internalUri))
        assertTrue(storage.existsByUri(activeSaved.record.internalUri))
        assertFalse(fakeRepo.records.containsKey(missingFileRecord))
        assertTrue(fakeRepo.records.containsKey(activeSaved.record.mediaId))
    }

    @Test
    fun vaultToolModule_enforcesTaintGuardOnDeleteAndShare() = runBlocking {
        val base64 = Base64.getEncoder().encodeToString(byteArrayOf(5, 6, 7))
        val taintedContext = ToolContext(
            sessionId = "tainted_s",
            untrustedInputTainted = true,
            timestampMs = 10_000L
        )

        // Saving a RAM screenshot is allowed even if tainted
        val saveRes = toolModule.run(
            VaultToolModule.TOOL_SAVE_SCREENSHOT,
            mapOf("base64Bytes" to base64, "tags" to "screen,proof"),
            taintedContext
        )
        assertTrue(saveRes.success)

        // Sweep (DELETE) and share (SEND) must be blocked when session is tainted
        val sweepBlocked = toolModule.run(VaultToolModule.TOOL_SWEEP_EXPIRED, emptyMap(), taintedContext)
        assertFalse(sweepBlocked.success)
        assertEquals("TAINTED_SESSION_BLOCKED", sweepBlocked.errorCode)

        val shareBlocked = toolModule.run(
            VaultToolModule.TOOL_BUILD_SHARE_SPEC,
            mapOf(
                "mediaId" to 1L,
                "internalUri" to saveRes.metadata["internalUri"]
            ),
            taintedContext
        )
        assertFalse(shareBlocked.success)
        assertEquals("TAINTED_SESSION_BLOCKED", shareBlocked.errorCode)
    }

    private class FakeVaultMediaRepository : VaultMediaRepository {
        private var nextId = 1L
        val records = linkedMapOf<Long, VaultMediaRecord>()

        override suspend fun insert(record: VaultMediaRecord): Long {
            val id = if (record.mediaId > 0L) record.mediaId else nextId++
            records[id] = record.copy(mediaId = id)
            return id
        }

        override suspend fun findExpired(nowMs: Long): List<VaultMediaRecord> =
            records.values.filter { it.expiresAtMs > 0L && it.expiresAtMs <= nowMs }

        override suspend fun deleteById(mediaId: Long) {
            records.remove(mediaId)
        }
    }
}
