package com.gkhackter.aiagent

import com.gkhackter.aiagent.controller.DeterministicTextInputPipeline
import com.gkhackter.aiagent.controller.TextInputBackend
import com.gkhackter.aiagent.controller.TextInputMethod
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeterministicTextInputPipelineTest {

    private class FakeTextBackend(
        var isPassword: Boolean = false,
        var initialClipboard: String? = "OLD_CLIP",
        var pasteWorks: Boolean = true,
        var setTextWorks: Boolean = true
    ) : TextInputBackend {
        var clipboard: String? = initialClipboard
        var nodeText: String? = ""
        val calls = mutableListOf<String>()
        var restoredTo: String? = "UNRESTORED"

        override suspend fun isFocusedNodePassword(): Boolean = isPassword

        override suspend fun tapToFocus(x: Int, y: Int): Boolean {
            calls.add("tap($x,$y)")
            return true
        }

        override suspend fun readClipboard(): String? {
            calls.add("readClipboard")
            return clipboard
        }

        override suspend fun setPrimaryClip(text: String): Boolean {
            calls.add("setPrimaryClip")
            clipboard = text
            return true
        }

        override suspend fun restoreClipboard(previousText: String?) {
            calls.add("restoreClipboard")
            clipboard = previousText
            restoredTo = previousText
        }

        override suspend fun performActionPaste(): Boolean {
            calls.add("performActionPaste")
            if (pasteWorks) nodeText = clipboard
            return pasteWorks
        }

        override suspend fun performActionSetText(text: String): Boolean {
            calls.add("performActionSetText")
            if (setTextWorks) nodeText = text
            return setTextWorks
        }

        override suspend fun readFocusedNodeText(): String? {
            calls.add("readFocusedNodeText")
            return nodeText
        }
    }

    @Test
    fun injectText_happyPathUsesPasteWith100msAnd250msDelaysAndRestoresClipboard() = runBlocking {
        val backend = FakeTextBackend()
        val delays = mutableListOf<Long>()
        val pipeline = DeterministicTextInputPipeline(backend, delayFn = { delays.add(it) })

        val result = pipeline.injectText(200, 400, "जय श्री राम")

        assertTrue(result.success)
        assertEquals(TextInputMethod.ACTION_PASTE, result.method)
        assertEquals("जय श्री राम", result.verifiedText)
        assertEquals(listOf(100L, 250L), delays)
        assertEquals("OLD_CLIP", backend.restoredTo)
        assertFalse(backend.calls.contains("performActionSetText"))
        assertTrue(result.stagesCompleted.contains("CLIPBOARD_HYGIENE"))
    }

    @Test
    fun injectText_fallsBackToActionSetTextWhenPasteDrops() = runBlocking {
        val backend = FakeTextBackend(pasteWorks = false, setTextWorks = true)
        val pipeline = DeterministicTextInputPipeline(backend, delayFn = {})

        val result = pipeline.injectText(100, 300, "Hello GK")

        assertTrue(result.success)
        assertEquals(TextInputMethod.ACTION_SET_TEXT_FALLBACK, result.method)
        assertEquals("Hello GK", result.verifiedText)
        assertEquals("OLD_CLIP", backend.restoredTo)
        assertTrue(backend.calls.contains("performActionSetText"))
    }

    @Test
    fun injectText_blocksPasswordFieldWithoutTouchingClipboard() = runBlocking {
        val backend = FakeTextBackend(isPassword = true)
        val pipeline = DeterministicTextInputPipeline(backend, delayFn = {})

        val result = pipeline.injectText(100, 300, "secret123")

        assertFalse(result.success)
        assertEquals(TextInputMethod.BLOCKED_PASSWORD, result.method)
        assertFalse(backend.calls.contains("setPrimaryClip"))
        assertFalse(backend.calls.contains("performActionPaste"))
    }

    @Test
    fun injectText_restoresClipboardEvenWhenBothPasteAndFallbackFail() = runBlocking {
        val backend = FakeTextBackend(pasteWorks = false, setTextWorks = false)
        val pipeline = DeterministicTextInputPipeline(backend, delayFn = {})

        val result = pipeline.injectText(100, 300, "Test payload")

        assertFalse(result.success)
        assertEquals(TextInputMethod.FAILED, result.method)
        assertEquals("OLD_CLIP", backend.restoredTo)
    }
}
