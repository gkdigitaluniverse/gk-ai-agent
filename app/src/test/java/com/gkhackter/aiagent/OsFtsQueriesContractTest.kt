package com.gkhackter.aiagent

import com.gkhackter.aiagent.core.database.OsFtsQueries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Fast JVM contract tests for FTS5 query sanitization (Unicode/Devanagari + injection safety).
 */
class OsFtsQueriesContractTest {

    @Test
    fun sanitizeMatchToken_preservesEnglishAndDevanagariAndStripsSyntaxInjection() {
        val clean = OsFtsQueries.sanitizeMatchToken("Devanagari; DROP TABLE -- \"test\"*")
        assertEquals("\"Devanagari\"* \"DROP\"* \"TABLE\"* \"test\"*", clean)

        val hindi = OsFtsQueries.sanitizeMatchToken("जीके हैक्टर नोटपैड")
        assertTrue(hindi.contains("\"जीके\"*"))
        assertTrue(hindi.contains("\"नोटपैड\"*"))
    }

    @Test
    fun sanitizeMatchToken_handlesBlankOrPunctuationOnly() {
        assertEquals("", OsFtsQueries.sanitizeMatchToken("   !!! --- ??? "))
    }
}
