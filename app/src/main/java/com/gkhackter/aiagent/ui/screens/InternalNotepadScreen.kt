package com.gkhackter.aiagent.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gkhackter.aiagent.core.database.OsNotepadDocEntity
import com.gkhackter.aiagent.modules.notepad.MarkdownBlock
import com.gkhackter.aiagent.modules.notepad.MarkdownHighlightParser
import com.gkhackter.aiagent.ui.theme.GkDesignTokens

/**
 * PHASE 2 — STEP 19: Module D — Isolated Internal Notepad Compose Viewer.
 *
 * Features:
 * - 100% isolated internal indicator (never syncs with Google Keep/Notion/Obsidian).
 * - Offline FTS5 search bar with highlighted match spans (English + Devanagari).
 * - Lightweight native Markdown block renderer (headings, bullets, code blocks, dividers).
 * - Explicit user-only `.md` export trigger button.
 */
@Composable
fun InternalNotepadScreen(
    docs: List<OsNotepadDocEntity>,
    searchQuery: String,
    selectedDocKey: String?,
    onSearchQueryChange: (String) -> Unit,
    onSelectDoc: (OsNotepadDocEntity) -> Unit,
    onUserExportClick: (OsNotepadDocEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val selectedDoc = remember(docs, selectedDocKey) {
        docs.firstOrNull { it.docKey == selectedDocKey } ?: docs.firstOrNull()
    }
    val highlightBg = GkDesignTokens.Colors.SignalEmeraldContainerDark
    val highlightFg = GkDesignTokens.Colors.SignalEmeraldLight

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(GkDesignTokens.Spacing.Md),
        verticalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Sm)
    ) {
        // Header + Isolation Badge
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Internal Notepad",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Surface(
                shape = RoundedCornerShape(GkDesignTokens.Radii.Pill),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Text(
                    text = "Isolated • Local Only",
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }

        // Offline FTS5 search input
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("notepad_search_input"),
            label = { Text("Search internal notes (FTS5)") },
            singleLine = true,
            shape = RoundedCornerShape(GkDesignTokens.Radii.Input)
        )

        if (docs.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(GkDesignTokens.Radii.Card),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Text(
                    text = if (searchQuery.isBlank()) {
                        "No internal notes yet."
                    } else {
                        "No internal notes matched '$searchQuery'."
                    },
                    modifier = Modifier.padding(GkDesignTokens.Spacing.Md),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            return@Column
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag("notepad_docs_list"),
            verticalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Sm)
        ) {
            items(docs, key = { it.docKey }) { doc ->
                val isSelected = selectedDoc?.docKey == doc.docKey
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectDoc(doc) }
                        .testTag("notepad_item_${doc.docKey}"),
                    shape = RoundedCornerShape(GkDesignTokens.Radii.Card),
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.surfaceVariant
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                    border = BorderStroke(
                        width = if (isSelected) 1.5.dp else 1.dp,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outline
                        }
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(GkDesignTokens.Spacing.Sm),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = buildHighlightedText(doc.title, searchQuery, highlightBg, highlightFg),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = buildHighlightedText(
                                doc.markdownBody.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty(),
                                searchQuery,
                                highlightBg,
                                highlightFg
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (selectedDoc != null) {
                item(key = "selected_markdown_viewer") {
                    Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Xs))
                    MarkdownViewerCard(
                        doc = selectedDoc,
                        searchQuery = searchQuery,
                        onUserExportClick = { onUserExportClick(selectedDoc) }
                    )
                }
            }
        }
    }
}

@Composable
private fun MarkdownViewerCard(
    doc: OsNotepadDocEntity,
    searchQuery: String,
    onUserExportClick: () -> Unit
) {
    val blocks = remember(doc.markdownBody) {
        MarkdownHighlightParser.parseBlocks(doc.markdownBody)
    }
    val highlightBg = GkDesignTokens.Colors.SignalEmeraldContainerDark
    val highlightFg = GkDesignTokens.Colors.SignalEmeraldLight

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("notepad_markdown_viewer"),
        shape = RoundedCornerShape(GkDesignTokens.Radii.Card),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(GkDesignTokens.Spacing.Md),
            verticalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xs)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = doc.title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.width(GkDesignTokens.Spacing.Xs))
                Button(
                    onClick = onUserExportClick,
                    modifier = Modifier.testTag("notepad_export_button"),
                    shape = RoundedCornerShape(GkDesignTokens.Radii.Button),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary
                    )
                ) {
                    Text("Export .md")
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)

            blocks.forEach { block ->
                when (block) {
                    is MarkdownBlock.Heading -> {
                        val style = when (block.level) {
                            1 -> MaterialTheme.typography.titleLarge
                            2 -> MaterialTheme.typography.titleMedium
                            else -> MaterialTheme.typography.bodyLarge
                        }
                        Text(
                            text = buildHighlightedText(block.text, searchQuery, highlightBg, highlightFg),
                            style = style,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    is MarkdownBlock.Bullet -> {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "• ",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = buildHighlightedText(block.text, searchQuery, highlightBg, highlightFg),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    is MarkdownBlock.CodeBlock -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    shape = RoundedCornerShape(GkDesignTokens.Radii.Chip)
                                )
                                .padding(GkDesignTokens.Spacing.Sm)
                        ) {
                            Text(
                                text = buildHighlightedText(block.code, searchQuery, highlightBg, highlightFg),
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    is MarkdownBlock.Paragraph -> {
                        Text(
                            text = buildHighlightedText(block.text, searchQuery, highlightBg, highlightFg),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    MarkdownBlock.Divider -> {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }
}

private fun buildHighlightedText(
    text: String,
    query: String,
    background: androidx.compose.ui.graphics.Color,
    foreground: androidx.compose.ui.graphics.Color
): AnnotatedString {
    val ranges = MarkdownHighlightParser.findHighlightRanges(text, query)
    if (ranges.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        for (range in ranges) {
            addStyle(
                style = SpanStyle(
                    background = background,
                    color = foreground,
                    fontWeight = FontWeight.SemiBold
                ),
                start = range.first,
                end = (range.last + 1).coerceAtMost(text.length)
            )
        }
    }
}
