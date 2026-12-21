package com.gkhackter.aiagent.modules.memory

import com.gkhackter.aiagent.core.database.OsFtsQueries
import com.gkhackter.aiagent.core.database.OsMemoryDao
import com.gkhackter.aiagent.core.database.OsMemoryItemEntity
import com.gkhackter.aiagent.core.tools.ToolContext
import com.gkhackter.aiagent.core.tools.ToolModule
import com.gkhackter.aiagent.core.tools.ToolParamSpec
import com.gkhackter.aiagent.core.tools.ToolResult
import com.gkhackter.aiagent.core.tools.ToolRiskLevel
import com.gkhackter.aiagent.core.tools.ToolSpec

enum class MemoryCategory {
    PROFILE,
    COMMUNICATION,
    PROJECT,
    PEOPLE,
    WORKFLOW,
    APP_TIP;

    companion object {
        fun parse(raw: String?): MemoryCategory? =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) }
    }
}

enum class MemoryTier {
    EPISODIC,
    SEMANTIC,
    TIP,
    SHORTCUT;

    companion object {
        fun parse(raw: String?): MemoryTier? =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) }
    }
}

enum class MemoryTrustLevel {
    USER_VERIFIED,
    OBSERVED;

    companion object {
        fun parse(raw: String?): MemoryTrustLevel? =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) }
    }
}

interface MemoryRepository {
    suspend fun insert(item: OsMemoryItemEntity): Long
    suspend fun getByCategory(category: String, limit: Int): List<OsMemoryItemEntity>
    suspend fun getVerified(limit: Int): List<OsMemoryItemEntity>
    suspend fun searchFts(query: String, limit: Int): List<OsMemoryItemEntity>
    suspend fun deleteById(id: Long)
}

class RoomMemoryRepository(
    private val dao: OsMemoryDao
) : MemoryRepository {
    override suspend fun insert(item: OsMemoryItemEntity): Long = dao.insertMemory(item)
    override suspend fun getByCategory(category: String, limit: Int): List<OsMemoryItemEntity> =
        dao.getByCategory(category, limit)
    override suspend fun getVerified(limit: Int): List<OsMemoryItemEntity> =
        dao.getVerifiedMemories(limit)
    override suspend fun searchFts(query: String, limit: Int): List<OsMemoryItemEntity> =
        dao.searchFtsRaw(OsFtsQueries.memorySearch(query, limit))
    override suspend fun deleteById(id: Long) = dao.deleteById(id)
}

/**
 * Security & anti-poisoning guard for Module I Smart Memory.
 */
object SmartMemoryGuard {

    private val secretPatterns = listOf(
        Regex("AIza[0-9A-Za-z_-]{20,}"),
        Regex("sk-[0-9A-Za-z_-]{16,}"),
        Regex("ck_[0-9A-Za-z_-]{16,}"),
        Regex("(?i)(password|passwd|upi\\s*pin|mpin|cvv|otp)\\s*[:=]?\\s*\\S{3,}")
    )

    private val protectedCategories = setOf(
        MemoryCategory.PROFILE,
        MemoryCategory.COMMUNICATION,
        MemoryCategory.PROJECT,
        MemoryCategory.PEOPLE,
        MemoryCategory.WORKFLOW
    )

    data class WriteCheck(val allowed: Boolean, val code: String = "OK", val reason: String = "")

    fun containsSecret(content: String): Boolean =
        secretPatterns.any { it.containsMatchIn(content) }

    fun evaluateWrite(
        category: MemoryCategory,
        trustLevel: MemoryTrustLevel,
        content: String,
        untrustedInputTainted: Boolean,
        explicitUserConfirmed: Boolean
    ): WriteCheck {
        if (content.isBlank()) {
            return WriteCheck(false, "EMPTY_CONTENT", "Memory content must not be blank.")
        }
        if (containsSecret(content)) {
            return WriteCheck(
                false,
                "SECRET_BLOCKED",
                "Refused to store potential credential, OTP, API key, or password in memory."
            )
        }
        if (untrustedInputTainted && !explicitUserConfirmed) {
            if (trustLevel == MemoryTrustLevel.USER_VERIFIED || category in protectedCategories) {
                return WriteCheck(
                    false,
                    "MEMORY_POISONING_BLOCKED",
                    "Blocked memory write while context is tainted by untrusted screen/web input."
                )
            }
        }
        return WriteCheck(true)
    }
}

/**
 * PHASE 2 — STEP 20: Module I — Gemini/ChatGPT-Style Smart Categorized Memory.
 *
 * Supports 6 structured categories (`PROFILE`, `COMMUNICATION`, `PROJECT`, `PEOPLE`,
 * `WORKFLOW`, `APP_TIP`), 3+ memory tiers (`EPISODIC`, `SEMANTIC`, `TIP`, `SHORTCUT`),
 * trust levels (`USER_VERIFIED`, `OBSERVED`), and strict anti-poisoning gating when
 * `context.untrustedInputTainted` is true.
 */
class SmartMemoryModule(
    private val repository: MemoryRepository
) : ToolModule {

    override val moduleId: String = MODULE_ID

    override val specs: List<ToolSpec> = listOf(
        ToolSpec(
            name = TOOL_SAVE,
            moduleId = MODULE_ID,
            description = "Save a categorized memory item with anti-poisoning and secret checks.",
            params = listOf(
                ToolParamSpec("category", "string", "PROFILE, COMMUNICATION, PROJECT, PEOPLE, WORKFLOW, APP_TIP"),
                ToolParamSpec("tier", "string", "EPISODIC, SEMANTIC, TIP, SHORTCUT"),
                ToolParamSpec("content", "string", "Concise factual memory text"),
                ToolParamSpec("trustLevel", "string", "USER_VERIFIED or OBSERVED", required = false),
                ToolParamSpec("appPackage", "string", "Optional package for APP_TIP", required = false),
                ToolParamSpec("explicitUserConfirmed", "boolean", "True only if user explicitly confirmed", required = false)
            ),
            defaultRisk = ToolRiskLevel.SAFE,
            allowWhenTainted = false
        ),
        ToolSpec(
            name = TOOL_SEARCH_FTS,
            moduleId = MODULE_ID,
            description = "Search saved memories using offline FTS5 full-text search.",
            params = listOf(
                ToolParamSpec("query", "string", "Search query"),
                ToolParamSpec("limit", "int", "Max results (default 10)", required = false)
            ),
            defaultRisk = ToolRiskLevel.SAFE,
            allowWhenTainted = true
        ),
        ToolSpec(
            name = TOOL_LIST_CATEGORY,
            moduleId = MODULE_ID,
            description = "List recent memories in a given category.",
            params = listOf(
                ToolParamSpec("category", "string", "Memory category name"),
                ToolParamSpec("limit", "int", "Max results (default 20)", required = false)
            ),
            defaultRisk = ToolRiskLevel.SAFE,
            allowWhenTainted = true
        ),
        ToolSpec(
            name = TOOL_LIST_VERIFIED,
            moduleId = MODULE_ID,
            description = "List USER_VERIFIED durable memories.",
            params = listOf(
                ToolParamSpec("limit", "int", "Max results (default 50)", required = false)
            ),
            defaultRisk = ToolRiskLevel.SAFE,
            allowWhenTainted = true
        ),
        ToolSpec(
            name = TOOL_DELETE,
            moduleId = MODULE_ID,
            description = "Delete a saved memory item by ID.",
            params = listOf(
                ToolParamSpec("id", "long", "Memory row ID")
            ),
            defaultRisk = ToolRiskLevel.CONFIRM,
            allowWhenTainted = false
        )
    )

    override suspend fun run(
        name: String,
        args: Map<String, Any?>,
        context: ToolContext
    ): ToolResult {
        return when (name) {
            TOOL_SAVE -> handleSave(args, context)
            TOOL_SEARCH_FTS -> handleSearch(args)
            TOOL_LIST_CATEGORY -> handleListCategory(args)
            TOOL_LIST_VERIFIED -> handleListVerified(args)
            TOOL_DELETE -> handleDelete(args, context)
            else -> ToolResult.error("UNKNOWN_TOOL", "Module I does not expose tool '$name'.")
        }
    }

    private suspend fun handleSave(args: Map<String, Any?>, context: ToolContext): ToolResult {
        val category = MemoryCategory.parse(args["category"]?.toString())
            ?: return ToolResult.error("INVALID_CATEGORY", "Unknown memory category.")
        val tier = MemoryTier.parse(args["tier"]?.toString())
            ?: return ToolResult.error("INVALID_TIER", "Unknown memory tier.")
        val content = args["content"]?.toString()?.trim().orEmpty()
        val trustLevel = MemoryTrustLevel.parse(args["trustLevel"]?.toString())
            ?: if (context.untrustedInputTainted) MemoryTrustLevel.OBSERVED else MemoryTrustLevel.USER_VERIFIED
        val explicitConfirmed = (args["explicitUserConfirmed"] as? Boolean) ?: false
        val appPackage = args["appPackage"]?.toString()?.trim().orEmpty()

        val check = SmartMemoryGuard.evaluateWrite(
            category = category,
            trustLevel = trustLevel,
            content = content,
            untrustedInputTainted = context.untrustedInputTainted,
            explicitUserConfirmed = explicitConfirmed
        )
        if (!check.allowed) {
            return ToolResult.error(check.code, check.reason)
        }

        val id = repository.insert(
            OsMemoryItemEntity(
                tier = tier.name,
                category = category.name,
                trustLevel = trustLevel.name,
                appPackage = appPackage,
                content = content,
                updatedAtMs = context.timestampMs
            )
        )
        return ToolResult.ok(
            output = "Saved ${category.name} (${tier.name}/${trustLevel.name}) memory #$id.",
            metadata = mapOf(
                "id" to id.toString(),
                "category" to category.name,
                "tier" to tier.name,
                "trustLevel" to trustLevel.name
            )
        )
    }

    private suspend fun handleSearch(args: Map<String, Any?>): ToolResult {
        val query = args["query"]?.toString()?.trim().orEmpty()
        if (query.isEmpty()) {
            return ToolResult.error("EMPTY_QUERY", "query must not be blank.")
        }
        val limit = (args["limit"] as? Number)?.toInt()?.coerceIn(1, 50) ?: 10
        val matches = repository.searchFts(query, limit)
        val output = if (matches.isEmpty()) {
            "No memories matched '$query'."
        } else {
            matches.joinToString("\n") { "- [${it.category}/${it.tier}] ${it.content}" }
        }
        return ToolResult.ok(output, mapOf("count" to matches.size.toString()))
    }

    private suspend fun handleListCategory(args: Map<String, Any?>): ToolResult {
        val category = MemoryCategory.parse(args["category"]?.toString())
            ?: return ToolResult.error("INVALID_CATEGORY", "Unknown memory category.")
        val limit = (args["limit"] as? Number)?.toInt()?.coerceIn(1, 100) ?: 20
        val items = repository.getByCategory(category.name, limit)
        val output = if (items.isEmpty()) {
            "No memories in ${category.name}."
        } else {
            items.joinToString("\n") { "- #${it.id} (${it.trustLevel}) ${it.content}" }
        }
        return ToolResult.ok(output, mapOf("count" to items.size.toString(), "category" to category.name))
    }

    private suspend fun handleListVerified(args: Map<String, Any?>): ToolResult {
        val limit = (args["limit"] as? Number)?.toInt()?.coerceIn(1, 100) ?: 50
        val items = repository.getVerified(limit)
        val output = if (items.isEmpty()) {
            "No verified memories found."
        } else {
            items.joinToString("\n") { "- [${it.category}] ${it.content}" }
        }
        return ToolResult.ok(output, mapOf("count" to items.size.toString()))
    }

    private suspend fun handleDelete(args: Map<String, Any?>, context: ToolContext): ToolResult {
        if (context.untrustedInputTainted) {
            return ToolResult.error("MEMORY_POISONING_BLOCKED", "Cannot delete memory while tainted.")
        }
        val id = (args["id"] as? Number)?.toLong()
            ?: return ToolResult.error("INVALID_ID", "id must be a numeric row ID.")
        repository.deleteById(id)
        return ToolResult.ok("Deleted memory #$id.", mapOf("deletedId" to id.toString()))
    }

    companion object {
        const val MODULE_ID = "module-i-memory"
        const val TOOL_SAVE = "memory_save"
        const val TOOL_SEARCH_FTS = "memory_search_fts"
        const val TOOL_LIST_CATEGORY = "memory_list_category"
        const val TOOL_LIST_VERIFIED = "memory_list_verified"
        const val TOOL_DELETE = "memory_delete"
    }
}
