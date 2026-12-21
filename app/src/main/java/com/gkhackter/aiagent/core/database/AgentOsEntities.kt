package com.gkhackter.aiagent.core.database

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Unified Room + BundledSQLiteDriver Entities (Phase 0 Step 4).
 * Decoupled from legacy v5.0.3 AgentDatabase so frozen features remain 100% untouched.
 */

@Entity(tableName = "os_chat_sessions")
data class OsChatSessionEntity(
    @PrimaryKey val sessionId: String,
    val title: String,
    val status: String = "ACTIVE", // ACTIVE, PAUSED_HITL, ARCHIVED
    val activePlanJson: String = "[]",
    val stepCount: Int = 0,
    val untrustedInputTainted: Boolean = false,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

@Entity(
    tableName = "os_chat_messages",
    foreignKeys = [
        ForeignKey(
            entity = OsChatSessionEntity::class,
            parentColumns = ["sessionId"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["sessionId"])]
)
data class OsChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val messageId: Long = 0L,
    val sessionId: String,
    val role: String, // USER, ASSISTANT, TOOL, SYSTEM
    val content: String,
    val compactDigest: String = "",
    val isUntrusted: Boolean = false,
    val createdAtMs: Long
)

@Entity(
    tableName = "os_memory_items",
    indices = [
        Index(value = ["category"]),
        Index(value = ["tier"]),
        Index(value = ["trustLevel"]),
        Index(value = ["appPackage"])
    ]
)
data class OsMemoryItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val tier: String,       // EPISODIC, SEMANTIC, TIP, SHORTCUT
    val category: String,   // PROFILE, COMMUNICATION, PROJECT, PEOPLE, WORKFLOW, APP_TIP
    val trustLevel: String, // USER_VERIFIED, OBSERVED
    val appPackage: String = "",
    val content: String,
    val embeddingBlob: ByteArray? = null,
    val updatedAtMs: Long
)

@Entity(
    tableName = "os_micro_scripts",
    indices = [Index(value = ["triggerType"]), Index(value = ["isEnabled"])]
)
data class OsMicroScriptEntity(
    @PrimaryKey(autoGenerate = true) val scriptId: Long = 0L,
    val name: String,
    val dslJson: String,
    val quickJsSource: String = "",
    val triggerType: String, // MANUAL, SCHEDULE, ON_TEXT_APPEARS
    val triggerConfigJson: String = "{}",
    val cooldownMs: Long = 5_000L,
    val lastFiredAtMs: Long = 0L,
    val failCount: Int = 0,
    val healState: String = "HEALTHY", // HEALTHY, HEALING_REQUIRED, PAUSED_FAILS
    val isEnabled: Boolean = true,
    val updatedAtMs: Long
)

@Entity(
    tableName = "os_script_run_logs",
    foreignKeys = [
        ForeignKey(
            entity = OsMicroScriptEntity::class,
            parentColumns = ["scriptId"],
            childColumns = ["scriptId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["scriptId"])]
)
data class OsScriptRunLogEntity(
    @PrimaryKey(autoGenerate = true) val runId: Long = 0L,
    val scriptId: Long,
    val status: String, // SUCCESS, HEALED, FAILED
    val durationMs: Long,
    val detail: String,
    val createdAtMs: Long
)

@Entity(
    tableName = "os_vault_media",
    indices = [Index(value = ["sessionId"]), Index(value = ["expiresAtMs"])]
)
data class OsVaultMediaEntity(
    @PrimaryKey(autoGenerate = true) val mediaId: Long = 0L,
    val type: String, // SCREENSHOT, VIDEO
    val internalUri: String,
    val sha256: String,
    val tagsCsv: String = "",
    val sessionId: String = "",
    val createdAtMs: Long,
    val expiresAtMs: Long
)

@Entity(
    tableName = "os_notepad_docs",
    indices = [Index(value = ["sessionId"]), Index(value = ["docKey"], unique = true)]
)
data class OsNotepadDocEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val docKey: String,
    val sessionId: String = "",
    val title: String,
    val markdownBody: String,
    val sourceModule: String = "module-d-notepad",
    val updatedAtMs: Long
)

@Entity(
    tableName = "os_knowledge_chunks",
    indices = [Index(value = ["sourceFileUri"])]
)
data class OsKnowledgeChunkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val sourceFileUri: String,
    val mimeType: String,
    val pageOrRegion: String = "",
    val ocrText: String,
    val vectorId: Long = 0L,
    val indexedAtMs: Long
)

@Entity(
    tableName = "os_scheduled_tasks",
    indices = [Index(value = ["state"]), Index(value = ["triggerAtEpochMs"])]
)
data class OsScheduledTaskEntity(
    @PrimaryKey(autoGenerate = true) val enqueueSeq: Long = 0L,
    val taskKey: String,
    val triggerAtEpochMs: Long,
    val state: String = "QUEUED", // QUEUED, RUNNING, PAUSED_HITL, DONE, FAILED
    val retryCount: Int = 0,
    val payloadJson: String,
    val updatedAtMs: Long
)

@Entity(tableName = "os_relay_rules")
data class OsRelayRuleEntity(
    @PrimaryKey(autoGenerate = true) val ruleId: Long = 0L,
    val name: String,
    val packageAllowlist: String,
    val pattern: String,
    val isRegex: Boolean = false,
    val cooldownMs: Long = 10_000L,
    val lastFiredAtMs: Long = 0L,
    val maxPerHour: Int = 30,
    val isEnabled: Boolean = true
)

@Entity(
    tableName = "os_audit_actions",
    indices = [Index(value = ["sessionId"]), Index(value = ["timestampMs"])]
)
data class OsAuditActionEntity(
    @PrimaryKey(autoGenerate = true) val auditId: Long = 0L,
    val sessionId: String,
    val timestampMs: Long,
    val foregroundPkg: String,
    val actionType: String,
    val riskLabel: String,
    val gateDecision: String,
    val beforeTreeHash: String = "",
    val afterTreeHash: String = ""
)
