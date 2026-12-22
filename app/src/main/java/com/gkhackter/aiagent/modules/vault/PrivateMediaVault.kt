package com.gkhackter.aiagent.modules.vault

import com.gkhackter.aiagent.core.database.OsVaultDao
import com.gkhackter.aiagent.core.database.OsVaultMediaEntity
import com.gkhackter.aiagent.core.tools.ToolContext
import com.gkhackter.aiagent.core.tools.ToolModule
import com.gkhackter.aiagent.core.tools.ToolParamSpec
import com.gkhackter.aiagent.core.tools.ToolResult
import com.gkhackter.aiagent.core.tools.ToolRiskLevel
import com.gkhackter.aiagent.core.tools.ToolSpec
import java.io.File
import java.security.MessageDigest
import java.util.Base64
import java.util.Locale

/**
 * Module C — Private Internal Media Vault.
 *
 * Design guarantees:
 * 1. All captured screenshots/videos live strictly inside `filesDir/vault/` (never public MediaStore).
 * 2. Every saved item records its SHA-256 digest, normalized tags, sessionId, and expiry timestamp
 *    in `os_vault_media` (behind a pure-JVM repository interface for Robolectric/JVM testing).
 * 3. External sharing is strictly opt-in via a read-only FileProvider spec (no auto-upload).
 * 4. Expired items are cleaned atomically (file + DB row) by `sweepExpired` / WorkManager.
 */
object VaultConstants {
    const val MODULE_ID = "module-c-vault"
    const val VAULT_DIR_NAME = "vault"
    const val TYPE_SCREENSHOT = "SCREENSHOT"
    const val TYPE_VIDEO = "VIDEO"
    const val MIME_PNG = "image/png"
    const val MIME_MP4 = "video/mp4"
    const val DEFAULT_RETENTION_MS = 7L * 24L * 60L * 60L * 1000L
    const val MAX_SINGLE_FILE_BYTES = 50L * 1024L * 1024L
    const val FILE_PROVIDER_SUFFIX = ".vaultprovider"
    const val GRANT_READ_URI_PERMISSION_FLAG = 1 // Intent.FLAG_GRANT_READ_URI_PERMISSION
}

data class VaultMediaRecord(
    val mediaId: Long = 0L,
    val type: String,
    val internalUri: String,
    val sha256: String,
    val tagsCsv: String = "",
    val sessionId: String = "",
    val createdAtMs: Long,
    val expiresAtMs: Long
) {
    fun toEntity(): OsVaultMediaEntity = OsVaultMediaEntity(
        mediaId = mediaId,
        type = type,
        internalUri = internalUri,
        sha256 = sha256,
        tagsCsv = tagsCsv,
        sessionId = sessionId,
        createdAtMs = createdAtMs,
        expiresAtMs = expiresAtMs
    )

    companion object {
        fun fromEntity(entity: OsVaultMediaEntity): VaultMediaRecord = VaultMediaRecord(
            mediaId = entity.mediaId,
            type = entity.type,
            internalUri = entity.internalUri,
            sha256 = entity.sha256,
            tagsCsv = entity.tagsCsv,
            sessionId = entity.sessionId,
            createdAtMs = entity.createdAtMs,
            expiresAtMs = entity.expiresAtMs
        )
    }
}

sealed interface VaultSaveResult {
    data class Saved(val record: VaultMediaRecord, val fileSizeBytes: Long) : VaultSaveResult
    data class Rejected(val errorCode: String, val reason: String) : VaultSaveResult
}

data class VaultSweepReport(
    val expiredFound: Int,
    val filesDeleted: Int,
    val recordsDeleted: Int,
    val missingFiles: Int
)

data class VaultShareSpec(
    val mediaId: Long,
    val authority: String,
    val fileName: String,
    val mimeType: String,
    val contentUriString: String,
    val grantFlags: Int = VaultConstants.GRANT_READ_URI_PERMISSION_FLAG,
    val userInitiatedOnly: Boolean = true
)

/**
 * Pure-JVM repository boundary so tests never trigger Android-only BundledSQLiteDriver JNI loads.
 */
interface VaultMediaRepository {
    suspend fun insert(record: VaultMediaRecord): Long
    suspend fun findExpired(nowMs: Long): List<VaultMediaRecord>
    suspend fun deleteById(mediaId: Long)
}

/**
 * Production Room-backed implementation using the locked `OsVaultDao` contract.
 */
class RoomVaultMediaRepository(
    private val dao: OsVaultDao
) : VaultMediaRepository {
    override suspend fun insert(record: VaultMediaRecord): Long =
        dao.insertMedia(record.toEntity())

    override suspend fun findExpired(nowMs: Long): List<VaultMediaRecord> =
        dao.getExpiredMedia(nowMs).map(VaultMediaRecord::fromEntity)

    override suspend fun deleteById(mediaId: Long) {
        dao.deleteById(mediaId)
    }
}

/**
 * Storage abstraction strictly scoped to `filesDir/vault/`.
 */
interface VaultFileStorage {
    val rootCanonicalPath: String
    fun writeBytes(fileName: String, bytes: ByteArray): String
    fun resolveSafePath(uriOrFileName: String): String?
    fun deleteByUri(internalUri: String): Boolean
    fun existsByUri(internalUri: String): Boolean
}

class InternalVaultFileStorage(
    private val vaultDir: File
) : VaultFileStorage {

    init {
        if (!vaultDir.exists()) {
            vaultDir.mkdirs()
        }
    }

    override val rootCanonicalPath: String
        get() = vaultDir.canonicalPath

    override fun writeBytes(fileName: String, bytes: ByteArray): String {
        val safeName = VaultCryptoUtil.requireSafeFileName(fileName)
        val target = File(vaultDir, safeName)
        val rootPrefix = rootCanonicalPath + File.separator
        require(target.canonicalPath.startsWith(rootPrefix)) {
            "Vault path traversal blocked for: $fileName"
        }
        if (!vaultDir.exists()) {
            vaultDir.mkdirs()
        }
        target.writeBytes(bytes)
        return target.toURI().toString()
    }

    override fun resolveSafePath(uriOrFileName: String): String? {
        if (uriOrFileName.isBlank()) return null
        val candidate = when {
            uriOrFileName.startsWith("file:") -> runCatching { File(java.net.URI(uriOrFileName)) }.getOrNull()
            else -> File(vaultDir, uriOrFileName)
        } ?: return null

        val canonical = runCatching { candidate.canonicalPath }.getOrNull() ?: return null
        val rootPrefix = rootCanonicalPath + File.separator
        return if (canonical.startsWith(rootPrefix)) canonical else null
    }

    override fun deleteByUri(internalUri: String): Boolean {
        val safePath = resolveSafePath(internalUri) ?: return false
        val file = File(safePath)
        return if (file.exists()) file.delete() else false
    }

    override fun existsByUri(internalUri: String): Boolean {
        val safePath = resolveSafePath(internalUri) ?: return false
        return File(safePath).exists()
    }
}

object VaultCryptoUtil {
    private val unsafeFileChars = Regex("[^a-zA-Z0-9._-]")
    private val unsafeTagChars = Regex("[^a-z0-9_-]")

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            sb.append(String.format(Locale.US, "%02x", b))
        }
        return sb.toString()
    }

    fun normalizeTagsCsv(tags: List<String>): String =
        tags.asSequence()
            .map { it.trim().lowercase(Locale.US).replace(unsafeTagChars, "") }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(16)
            .joinToString(",")

    fun sanitizeFileName(baseName: String, extension: String): String {
        val cleanBase = baseName.trim()
            .replace("..", "")
            .replace(unsafeFileChars, "_")
            .trim('_', '.')
            .ifEmpty { "vault_item" }
        val cleanExt = extension.trim().trimStart('.').lowercase(Locale.US)
            .replace(unsafeFileChars, "")
            .ifEmpty { "bin" }
        return "$cleanBase.$cleanExt"
    }

    fun requireSafeFileName(fileName: String): String {
        require(fileName.isNotBlank()) { "Vault filename cannot be blank" }
        require(!fileName.contains('/') && !fileName.contains('\\') && !fileName.contains("..")) {
            "Path traversal or directory separator blocked in vault filename: $fileName"
        }
        return fileName
    }
}

class PrivateMediaVault(
    private val storage: VaultFileStorage,
    private val repository: VaultMediaRepository,
    private val defaultRetentionMs: Long = VaultConstants.DEFAULT_RETENTION_MS
) {

    /**
     * Persists a RAM-held screenshot directly into `filesDir/vault/` without touching MediaStore.
     */
    suspend fun saveScreenshotFromRam(
        bytes: ByteArray,
        sessionId: String,
        tags: List<String> = emptyList(),
        retentionMs: Long = defaultRetentionMs,
        nowMs: Long = System.currentTimeMillis()
    ): VaultSaveResult {
        if (bytes.isEmpty()) {
            return VaultSaveResult.Rejected(
                errorCode = "EMPTY_BYTES",
                reason = "Screenshot byte buffer is empty."
            )
        }
        if (bytes.size.toLong() > VaultConstants.MAX_SINGLE_FILE_BYTES) {
            return VaultSaveResult.Rejected(
                errorCode = "FILE_TOO_LARGE",
                reason = "Screenshot exceeds ${VaultConstants.MAX_SINGLE_FILE_BYTES} byte vault cap."
            )
        }

        val sha256 = VaultCryptoUtil.sha256Hex(bytes)
        val shortHash = sha256.take(12)
        val fileName = VaultCryptoUtil.sanitizeFileName("shot_${nowMs}_$shortHash", "png")
        val internalUri = runCatching { storage.writeBytes(fileName, bytes) }.getOrElse { ex ->
            return VaultSaveResult.Rejected(
                errorCode = "VAULT_WRITE_FAILED",
                reason = ex.message ?: "Failed to write screenshot into private vault."
            )
        }

        val expiresAtMs = if (retentionMs > 0L) nowMs + retentionMs else 0L
        val record = VaultMediaRecord(
            type = VaultConstants.TYPE_SCREENSHOT,
            internalUri = internalUri,
            sha256 = sha256,
            tagsCsv = VaultCryptoUtil.normalizeTagsCsv(tags),
            sessionId = sessionId.trim(),
            createdAtMs = nowMs,
            expiresAtMs = expiresAtMs
        )
        val insertedId = repository.insert(record)
        return VaultSaveResult.Saved(
            record = record.copy(mediaId = insertedId),
            fileSizeBytes = bytes.size.toLong()
        )
    }

    /**
     * Builds a read-only `FileProvider` share descriptor strictly for vault-resident media.
     */
    fun buildShareSpec(
        record: VaultMediaRecord,
        authority: String
    ): VaultShareSpec? {
        val safePath = storage.resolveSafePath(record.internalUri) ?: return null
        val fileName = File(safePath).name
        val mimeType = when (record.type.uppercase(Locale.US)) {
            VaultConstants.TYPE_VIDEO -> VaultConstants.MIME_MP4
            else -> VaultConstants.MIME_PNG
        }
        val cleanAuthority = authority.trim().ifEmpty { return null }
        val contentUri = "content://$cleanAuthority/vault_media/$fileName"
        return VaultShareSpec(
            mediaId = record.mediaId,
            authority = cleanAuthority,
            fileName = fileName,
            mimeType = mimeType,
            contentUriString = contentUri,
            grantFlags = VaultConstants.GRANT_READ_URI_PERMISSION_FLAG,
            userInitiatedOnly = true
        )
    }

    /**
     * Deletes all expired vault media files and their matching `os_vault_media` rows.
     */
    suspend fun sweepExpired(nowMs: Long = System.currentTimeMillis()): VaultSweepReport {
        val expired = repository.findExpired(nowMs)
        var filesDeleted = 0
        var missingFiles = 0
        var recordsDeleted = 0

        for (item in expired) {
            if (storage.existsByUri(item.internalUri)) {
                if (storage.deleteByUri(item.internalUri)) {
                    filesDeleted++
                }
            } else {
                missingFiles++
            }
            repository.deleteById(item.mediaId)
            recordsDeleted++
        }

        return VaultSweepReport(
            expiredFound = expired.size,
            filesDeleted = filesDeleted,
            recordsDeleted = recordsDeleted,
            missingFiles = missingFiles
        )
    }
}

/**
 * ToolModule exposure for Module C (`module-c-vault`).
 * Destructive/share actions remain fail-closed when `untrustedInputTainted == true`.
 */
class VaultToolModule(
    private val vault: PrivateMediaVault,
    private val shareAuthority: String
) : ToolModule {

    override val moduleId: String = VaultConstants.MODULE_ID

    override val specs: List<ToolSpec> = listOf(
        ToolSpec(
            name = TOOL_SAVE_SCREENSHOT,
            moduleId = moduleId,
            description = "Saves a RAM-held PNG screenshot strictly inside the private internal vault.",
            params = listOf(
                ToolParamSpec("base64Bytes", "string", "Base64-encoded PNG bytes from RAM."),
                ToolParamSpec("tags", "string", "Optional comma-separated tags.", required = false)
            ),
            defaultRisk = ToolRiskLevel.SAFE,
            allowWhenTainted = true
        ),
        ToolSpec(
            name = TOOL_SWEEP_EXPIRED,
            moduleId = moduleId,
            description = "Deletes expired files and DB records from the private internal vault.",
            params = emptyList(),
            defaultRisk = ToolRiskLevel.DELETE,
            allowWhenTainted = false
        ),
        ToolSpec(
            name = TOOL_BUILD_SHARE_SPEC,
            moduleId = moduleId,
            description = "Builds a read-only FileProvider share spec for a user-initiated export.",
            params = listOf(
                ToolParamSpec("mediaId", "integer", "Vault media ID."),
                ToolParamSpec("internalUri", "string", "Internal vault file URI."),
                ToolParamSpec("type", "string", "Media type (SCREENSHOT or VIDEO).", required = false)
            ),
            defaultRisk = ToolRiskLevel.SEND,
            allowWhenTainted = false
        )
    )

    override suspend fun run(
        name: String,
        args: Map<String, Any?>,
        context: ToolContext
    ): ToolResult {
        val spec = specs.firstOrNull { it.name == name }
            ?: return ToolResult.error("UNKNOWN_TOOL", "Unknown vault tool: $name")

        if (context.untrustedInputTainted && !spec.allowWhenTainted) {
            return ToolResult.error(
                errorCode = "TAINTED_SESSION_BLOCKED",
                message = "Tool $name is blocked while session is tainted by untrusted external data."
            )
        }

        return when (name) {
            TOOL_SAVE_SCREENSHOT -> handleSaveScreenshot(args, context)
            TOOL_SWEEP_EXPIRED -> handleSweepExpired(context)
            TOOL_BUILD_SHARE_SPEC -> handleBuildShareSpec(args, context)
            else -> ToolResult.error("UNKNOWN_TOOL", "Unknown vault tool: $name")
        }
    }

    private suspend fun handleSaveScreenshot(
        args: Map<String, Any?>,
        context: ToolContext
    ): ToolResult {
        val base64 = args["base64Bytes"] as? String
            ?: return ToolResult.error("MISSING_PARAM", "base64Bytes is required.")
        val bytes = runCatching { Base64.getDecoder().decode(base64) }.getOrElse {
            return ToolResult.error("INVALID_BASE64", "Could not decode screenshot bytes.")
        }
        val tags = (args["tags"] as? String)
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?: emptyList()

        return when (val result = vault.saveScreenshotFromRam(bytes, context.sessionId, tags, nowMs = context.timestampMs)) {
            is VaultSaveResult.Saved -> ToolResult.ok(
                output = "Saved screenshot mediaId=${result.record.mediaId} sha256=${result.record.sha256}",
                metadata = mapOf(
                    "mediaId" to result.record.mediaId.toString(),
                    "sha256" to result.record.sha256,
                    "internalUri" to result.record.internalUri,
                    "tagsCsv" to result.record.tagsCsv
                )
            )
            is VaultSaveResult.Rejected -> ToolResult.error(result.errorCode, result.reason)
        }
    }

    private suspend fun handleSweepExpired(context: ToolContext): ToolResult {
        val report = vault.sweepExpired(context.timestampMs)
        return ToolResult.ok(
            output = "Swept ${report.recordsDeleted}/${report.expiredFound} expired vault entries.",
            metadata = mapOf(
                "expiredFound" to report.expiredFound.toString(),
                "filesDeleted" to report.filesDeleted.toString(),
                "recordsDeleted" to report.recordsDeleted.toString(),
                "missingFiles" to report.missingFiles.toString()
            )
        )
    }

    private fun handleBuildShareSpec(
        args: Map<String, Any?>,
        context: ToolContext
    ): ToolResult {
        val mediaId = (args["mediaId"] as? Number)?.toLong()
            ?: return ToolResult.error("MISSING_PARAM", "mediaId is required.")
        val internalUri = args["internalUri"] as? String
            ?: return ToolResult.error("MISSING_PARAM", "internalUri is required.")
        val type = (args["type"] as? String)?.ifBlank { null } ?: VaultConstants.TYPE_SCREENSHOT

        val record = VaultMediaRecord(
            mediaId = mediaId,
            type = type,
            internalUri = internalUri,
            sha256 = "",
            sessionId = context.sessionId,
            createdAtMs = context.timestampMs,
            expiresAtMs = 0L
        )
        val shareSpec = vault.buildShareSpec(record, shareAuthority)
            ?: return ToolResult.error("OUTSIDE_VAULT", "Refusing to share URI outside private vault.")

        return ToolResult.ok(
            output = shareSpec.contentUriString,
            metadata = mapOf(
                "contentUri" to shareSpec.contentUriString,
                "mimeType" to shareSpec.mimeType,
                "grantFlags" to shareSpec.grantFlags.toString(),
                "userInitiatedOnly" to shareSpec.userInitiatedOnly.toString()
            )
        )
    }

    companion object {
        const val TOOL_SAVE_SCREENSHOT = "vault_save_screenshot"
        const val TOOL_SWEEP_EXPIRED = "vault_sweep_expired"
        const val TOOL_BUILD_SHARE_SPEC = "vault_build_share_spec"
    }
}
