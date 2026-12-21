package com.gkhackter.aiagent.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gkhackter.aiagent.core.database.OsMemoryItemEntity
import com.gkhackter.aiagent.modules.memory.MemoryCategory
import com.gkhackter.aiagent.modules.memory.MemoryTrustLevel
import com.gkhackter.aiagent.ui.theme.GkDesignTokens

/**
 * PHASE 2 — STEP 22: Module I — Smart Memory Viewer & Editor UI.
 *
 * Allows GK HACKTER to inspect, filter by category, search, edit, or delete
 * long-term memories and trigger an atomic "Reset Chat (Keep Memory)" action.
 */
@Composable
fun MemoryViewerScreen(
    memories: List<OsMemoryItemEntity>,
    selectedCategory: String?,
    searchQuery: String,
    onCategorySelected: (String?) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onEditClick: (OsMemoryItemEntity) -> Unit,
    onDeleteClick: (OsMemoryItemEntity) -> Unit,
    onResetChatKeepMemory: () -> Unit,
    modifier: Modifier = Modifier
) {
    val categories = listOf(null) + MemoryCategory.entries.map { it.name }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(GkDesignTokens.Spacing.Md),
        verticalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Sm)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Smart Memory",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground
            )
            OutlinedButton(
                onClick = onResetChatKeepMemory,
                modifier = Modifier.testTag("memory_reset_chat_button"),
                shape = RoundedCornerShape(GkDesignTokens.Radii.Button)
            ) {
                Text("Reset Chat", maxLines = 1)
            }
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("memory_search_input"),
            label = { Text("Search memories (FTS5)") },
            singleLine = true,
            shape = RoundedCornerShape(GkDesignTokens.Radii.Input)
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xs)
        ) {
            categories.forEach { cat ->
                FilterChip(
                    selected = selectedCategory == cat,
                    onClick = { onCategorySelected(cat) },
                    label = { Text(cat ?: "ALL") },
                    modifier = Modifier.testTag("memory_chip_${cat ?: "ALL"}")
                )
            }
        }

        if (memories.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(GkDesignTokens.Radii.Card),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Text(
                    text = "No memories in this view.",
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
                .testTag("memory_items_list"),
            verticalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Sm)
        ) {
            items(memories, key = { it.id }) { item ->
                val isVerified = item.trustLevel == MemoryTrustLevel.USER_VERIFIED.name
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("memory_card_${item.id}"),
                    shape = RoundedCornerShape(GkDesignTokens.Radii.Card),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.padding(GkDesignTokens.Spacing.Sm),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${item.category} • ${item.tier}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Surface(
                                shape = RoundedCornerShape(GkDesignTokens.Radii.Pill),
                                color = if (isVerified) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    GkDesignTokens.Colors.StatusWarningContainerDark
                                }
                            ) {
                                Text(
                                    text = if (isVerified) "VERIFIED" else "OBSERVED",
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isVerified) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        GkDesignTokens.Colors.StatusWarning
                                    }
                                )
                            }
                        }
                        Text(
                            text = item.content,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(
                                onClick = { onEditClick(item) },
                                modifier = Modifier.testTag("memory_edit_${item.id}")
                            ) {
                                Text("Edit")
                            }
                            Spacer(modifier = Modifier.width(4.dp))
                            Button(
                                onClick = { onDeleteClick(item) },
                                modifier = Modifier.testTag("memory_delete_${item.id}"),
                                shape = RoundedCornerShape(GkDesignTokens.Radii.Button),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error
                                )
                            ) {
                                Text("Delete")
                            }
                        }
                    }
                }
            }
        }
    }
}
