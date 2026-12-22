package com.gkhackter.aiagent.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gkhackter.aiagent.modules.knowledge.RagChunkHit
import com.gkhackter.aiagent.ui.theme.GkDesignTokens
import java.util.Locale

/**
 * Module F — Offline Knowledge Base UI (Step 43).
 *
 * Allows users to grant SAF folders (`ACTION_OPEN_DOCUMENT_TREE`), run 100% offline
 * hybrid RAG searches (FTS5 BM25 + local vector + RRF), and inspect ranked citations.
 */
@Composable
fun KnowledgeBaseScreen(
    grantedFolderCount: Int,
    results: List<RagChunkHit>,
    onGrantFolder: () -> Unit = {},
    onSearch: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var query by remember { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = GkDesignTokens.Spacing.ScreenHorizontal, vertical = GkDesignTokens.Spacing.Sm)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Offline Knowledge Base",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "$grantedFolderCount SAF folder(s) granted · 100% offline",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OutlinedButton(
                onClick = onGrantFolder,
                modifier = Modifier.testTag("kb_grant_folder_btn")
            ) {
                Text("Grant Folder")
            }
        }

        Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Sm))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xs)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search PDFs, DOCX, notes offline...") },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("kb_search_input")
            )
            Button(
                onClick = { onSearch(query.trim()) },
                enabled = query.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = GkDesignTokens.Colors.SignalEmerald),
                modifier = Modifier.testTag("kb_search_btn")
            ) {
                Text("Search")
            }
        }

        Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Sm))

        if (results.isEmpty()) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("kb_empty_state"),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(GkDesignTokens.Spacing.Lg)) {
                    Text(
                        text = "Airplane-mode hybrid search ready",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Xxs))
                    Text(
                        text = "Combines Room FTS5 BM25 keyword matching with local vector similarity via Reciprocal Rank Fusion.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("kb_results_list"),
                verticalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xs)
            ) {
                itemsIndexed(
                    items = results,
                    key = { idx, item -> "${item.chunk.id}_$idx" }
                ) { idx, hit ->
                    KnowledgeHitCard(index = idx, hit = hit)
                }
            }
        }
    }
}

@Composable
private fun KnowledgeHitCard(index: Int, hit: RagChunkHit) {
    val fileName = remember(hit.chunk.sourceFileUri) {
        hit.chunk.sourceFileUri.substringAfterLast('/').substringAfterLast("%2F")
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("kb_hit_$index"),
        shape = RoundedCornerShape(GkDesignTokens.Radii.Button),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(GkDesignTokens.Spacing.Sm)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = fileName,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(GkDesignTokens.Spacing.Xs))
                Surface(
                    shape = RoundedCornerShape(GkDesignTokens.Radii.Chip),
                    color = GkDesignTokens.Colors.SignalEmeraldContainerDark
                ) {
                    Text(
                        text = "RRF ${String.format(Locale.US, "%.3f", hit.rrfScore)}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = GkDesignTokens.Colors.SignalEmeraldLight,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Xxs))
            Text(
                text = hit.chunk.ocrText,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Xxs))
            Text(
                text = "${hit.chunk.pageOrRegion} · BM25:${hit.bm25Rank ?: "-"} · Vec:${hit.vectorRank ?: "-"}",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
