package com.gkhackter.aiagent.modules.notepad

import com.gkhackter.aiagent.core.database.OsNotepadDocEntity

/**
 * Structured Markdown block types rendered by [com.gkhackter.aiagent.ui.screens.InternalNotepadScreen].
 */
sealed class MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock()
    data class Bullet(val text: String) : MarkdownBlock()
    data class CodeBlock(val language: String, val code: String) : MarkdownBlock()
    data class Paragraph(val text: String) : MarkdownBlock()
    data object Divider : MarkdownBlock()
}

/**
 * PHASE 2 — STEP 19: Pure Kotlin Markdown parser, FTS5 search highlighter,
 * and explicit user-only exporter for Module D's isolated internal notepad.
 */
object MarkdownHighlightParser {

    /**
     * Parses raw Markdown into lightweight renderable blocks without external web views.
     */
    fun parseBlocks(markdown: String): List<MarkdownBlock> {
        if (markdown.isBlank()) return emptyList()
        val lines = markdown.replace("\r\n", "\n").lines()
        val blocks = mutableListOf<MarkdownBlock>()
        var inCode = false
        var codeLang = ""
        val codeBuffer = mutableListOf<String>()

        for (rawLine in lines) {
            val trimmed = rawLine.trim()
            if (trimmed.startsWith("```")) {
                if (inCode) {
                    blocks.add(MarkdownBlock.CodeBlock(codeLang, codeBuffer.joinToString("\n")))
                    codeBuffer.clear()
                    codeLang = ""
                    inCode = false
                } else {
                    inCode = true
                    codeLang = trimmed.removePrefix("```").trim()
                }
                continue
            }
            if (inCode) {
                codeBuffer.add(rawLine)
                continue
            }
            when {
                trimmed.isEmpty() -> Unit
                trimmed == "---" || trimmed == "***" -> blocks.add(MarkdownBlock.Divider)
                trimmed.startsWith("### ") -> blocks.add(MarkdownBlock.Heading(3, trimmed.removePrefix("### ").trim()))
                trimmed.startsWith("## ") -> blocks.add(MarkdownBlock.Heading(2, trimmed.removePrefix("## ").trim()))
                trimmed.startsWith("# ") -> blocks.add(MarkdownBlock.Heading(1, trimmed.removePrefix("# ").trim()))
                trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                    blocks.add(MarkdownBlock.Bullet(trimmed.drop(2).trim()))
                }
                else -> blocks.add(MarkdownBlock.Paragraph(trimmed))
            }
        }
        if (inCode && codeBuffer.isNotEmpty()) {
            blocks.add(MarkdownBlock.CodeBlock(codeLang, codeBuffer.joinToString("\n")))
        }
        return blocks
    }

    /**
     * Finds sorted, non-overlapping case-insensitive match ranges for FTS5 query tokens.
     * Supports English and Devanagari Unicode tokens safely.
     */
    fun findHighlightRanges(text: String, query: String): List<IntRange> {
        if (text.isEmpty() || query.isBlank()) return emptyList()
        val tokens = query.trim()
            .split(Regex("\\s+"))
            .map { it.trim('"', '\'', ',', '.', ':', ';', '(', ')') }
            .filter { it.length >= 2 }
            .distinct()
        if (tokens.isEmpty()) return emptyList()

        val lowerText = text.lowercase()
        val rawRanges = mutableListOf<IntRange>()
        for (token in tokens) {
            val lowerToken = token.lowercase()
            var startIdx = 0
            while (startIdx < lowerText.length) {
                val found = lowerText.indexOf(lowerToken, startIdx)
                if (found < 0) break
                val endInclusive = found + lowerToken.length - 1
                rawRanges.add(found..endInclusive)
                startIdx = found + lowerToken.length
            }
        }
        if (rawRanges.isEmpty()) return emptyList()

        val sorted = rawRanges.sortedWith(compareBy<IntRange> { it.first }.thenByDescending { it.last })
        val merged = mutableListOf<IntRange>()
        for (range in sorted) {
            val last = merged.lastOrNull()
            if (last == null || range.first > last.last) {
                merged.add(range)
            } else if (range.last > last.last) {
                merged[merged.lastIndex] = last.first..range.last
            }
        }
        return merged
    }

    /**
     * Explicit user-only Markdown export formatter.
     * Strictly blocks automated/background exports when [userInitiated] is false.
     */
    fun exportNoteAsMarkdown(
        doc: OsNotepadDocEntity,
        userInitiated: Boolean
    ): Result<String> {
        if (!userInitiated) {
            return Result.failure(
                SecurityException("Module D internal notes can only be exported by explicit user action.")
            )
        }
        val payload = buildString {
            append("# ").append(doc.title.ifBlank { doc.docKey }).append('\n')
            append("<!-- docKey: ").append(doc.docKey)
                .append(" | source: ").append(doc.sourceModule)
                .append(" | isolated: true -->\n\n")
            append(doc.markdownBody)
            if (!doc.markdownBody.endsWith("\n")) append('\n')
        }
        return Result.success(payload)
    }
}
