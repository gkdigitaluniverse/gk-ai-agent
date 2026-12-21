package com.gkhackter.aiagent

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.gkhackter.aiagent.core.database.OsChatMessageEntity
import com.gkhackter.aiagent.core.database.OsChatSessionEntity
import com.gkhackter.aiagent.core.database.OsMemoryItemEntity
import com.gkhackter.aiagent.core.database.OsNotepadDocEntity
import com.gkhackter.aiagent.modules.memory.MemoryCategory
import com.gkhackter.aiagent.modules.memory.MemoryTier
import com.gkhackter.aiagent.modules.memory.MemoryTrustLevel
import com.gkhackter.aiagent.modules.memory.SessionResetResult
import com.gkhackter.aiagent.modules.memory.SessionResetStore
import com.gkhackter.aiagent.modules.memory.SessionResetTransaction
import com.gkhackter.aiagent.ui.screens.MemoryViewerScreen
import com.gkhackter.aiagent.ui.theme.GkTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChatIsolationAndMemoryTest {

    @get:Rule
    val composeRule = createComposeRule()

    private class FakeSessionResetStore : SessionResetStore {
        val sessions = linkedMapOf<String, OsChatSessionEntity>()
        val messages = mutableListOf<OsChatMessageEntity>()
        val memories = mutableListOf<OsMemoryItemEntity>()
        val notepadDocs = mutableListOf<OsNotepadDocEntity>()

        override suspend fun atomicReset(
            oldSessionId: String,
            newSession: OsChatSessionEntity
        ): SessionResetResult {
            sessions.remove(oldSessionId)
            messages.removeAll { it.sessionId == oldSessionId }
            sessions[newSession.sessionId] = newSession
            return SessionResetResult(
                clearedSessionId = oldSessionId,
                newSessionId = newSession.sessionId,
                preservedVerifiedMemories = memories.count { it.trustLevel == MemoryTrustLevel.USER_VERIFIED.name },
                preservedNotepadDocs = notepadDocs.size
            )
        }
    }

    @Test
    fun sessionResetTransaction_clearsChatButPreservesMemoryAndNotepad() = runBlocking {
        val store = FakeSessionResetStore()
        store.sessions["old-s"] = OsChatSessionEntity(
            sessionId = "old-s",
            title = "Old Tainted Chat",
            untrustedInputTainted = true,
            createdAtMs = 100L,
            updatedAtMs = 200L
        )
        store.messages.add(
            OsChatMessageEntity(
                sessionId = "old-s",
                role = "USER",
                content = "Hello old session",
                createdAtMs = 150L
            )
        )
        store.memories.add(
            OsMemoryItemEntity(
                tier = MemoryTier.SEMANTIC.name,
                category = MemoryCategory.PROFILE.name,
                trustLevel = MemoryTrustLevel.USER_VERIFIED.name,
                content = "GK HACKTER lives in Bhuj",
                updatedAtMs = 300L
            )
        )
        store.notepadDocs.add(
            OsNotepadDocEntity(
                docKey = "work-log",
                sessionId = "old-s",
                title = "Night Build Log",
                markdownBody = "Phase 2 Step 22 green.",
                updatedAtMs = 350L
            )
        )

        val tx = SessionResetTransaction(store)
        val result = tx.resetChatKeepMemory(
            oldSessionId = "old-s",
            newSessionId = "fresh-s",
            newTitle = "Clean Chat",
            nowMs = 500L
        )

        assertEquals("old-s", result.clearedSessionId)
        assertEquals("fresh-s", result.newSessionId)
        assertEquals(1, result.preservedVerifiedMemories)
        assertEquals(1, result.preservedNotepadDocs)

        assertNull(store.sessions["old-s"])
        assertTrue(store.messages.isEmpty())

        val fresh = store.sessions["fresh-s"]
        assertNotNull(fresh)
        assertFalse(fresh!!.untrustedInputTainted)

        assertEquals(1, store.memories.size)
        assertEquals(1, store.notepadDocs.size)
    }

    @Test
    fun memoryViewerScreen_filtersSearchesEditsDeletesAndResetsChat() {
        val sample = OsMemoryItemEntity(
            id = 42L,
            tier = MemoryTier.SEMANTIC.name,
            category = MemoryCategory.COMMUNICATION.name,
            trustLevel = MemoryTrustLevel.USER_VERIFIED.name,
            content = "Reply in Devanagari Hindi",
            updatedAtMs = 1000L
        )
        var pickedCategory: String? = "NONE"
        var searchVal = ""
        var editedId: Long? = null
        var deletedId: Long? = null
        var resetClicked = false

        composeRule.setContent {
            GkTheme(darkTheme = true) {
                MemoryViewerScreen(
                    memories = listOf(sample),
                    selectedCategory = null,
                    searchQuery = "",
                    onCategorySelected = { pickedCategory = it },
                    onSearchQueryChange = { searchVal = it },
                    onEditClick = { editedId = it.id },
                    onDeleteClick = { deletedId = it.id },
                    onResetChatKeepMemory = { resetClicked = true }
                )
            }
        }

        composeRule.onNodeWithText("Smart Memory").assertIsDisplayed()
        composeRule.onNodeWithText("VERIFIED").assertIsDisplayed()
        composeRule.onNodeWithTag("memory_search_input").performTextReplacement("Hindi")
        assertEquals("Hindi", searchVal)

        composeRule.onNodeWithTag("memory_chip_PROFILE").performScrollTo().performClick()
        assertEquals("PROFILE", pickedCategory)

        composeRule.onNodeWithTag("memory_edit_42").performClick()
        assertEquals(42L, editedId)

        composeRule.onNodeWithTag("memory_delete_42").performClick()
        assertEquals(42L, deletedId)

        composeRule.onNodeWithTag("memory_reset_chat_button").performClick()
        assertTrue(resetClicked)
    }
}
