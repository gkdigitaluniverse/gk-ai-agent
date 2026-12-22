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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.gkhackter.aiagent.modules.vault.RecordingState
import com.gkhackter.aiagent.modules.vault.RecordingUiSnapshot
import com.gkhackter.aiagent.modules.vault.VaultConstants
import com.gkhackter.aiagent.modules.vault.VaultMediaRecord
import com.gkhackter.aiagent.ui.theme.GkDesignTokens
import java.io.File
import java.util.Locale

enum class VaultGalleryFilter(val label: String) {
    ALL("All"),
    SCREENSHOT("Screenshots"),
    VIDEO("Videos")
}

/**
 * Private Internal Media Vault Gallery (Module C).
 * Displays only app-private `filesDir/vault/` entries with SHA-256 fingerprint,
 * tags, MediaProjection live recording status banner, and user-initiated share/delete controls.
 */
@Composable
fun VaultGalleryScreen(
    items: List<VaultMediaRecord>,
    recordingSnapshot: RecordingUiSnapshot = RecordingUiSnapshot(),
    onStopRecording: () -> Unit = {},
    onShareItem: (VaultMediaRecord) -> Unit = {},
    onDeleteItem: (VaultMediaRecord) -> Unit = {},
    onSweepExpired: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var selectedFilter by remember { mutableStateOf(VaultGalleryFilter.ALL) }

    val filteredItems = remember(items, selectedFilter) {
        when (selectedFilter) {
            VaultGalleryFilter.ALL -> items
            VaultGalleryFilter.SCREENSHOT -> items.filter {
                it.type.equals(VaultConstants.TYPE_SCREENSHOT, ignoreCase = true)
            }
            VaultGalleryFilter.VIDEO -> items.filter {
                it.type.equals(VaultConstants.TYPE_VIDEO, ignoreCase = true)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = GkDesignTokens.Spacing.ScreenHorizontal, vertical = GkDesignTokens.Spacing.Sm)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Private Media Vault",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "${items.size} private files · never indexed in Gallery",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OutlinedButton(
                onClick = onSweepExpired,
                modifier = Modifier.testTag("vault_sweep_button")
            ) {
                Text("Sweep")
            }
        }

        if (recordingSnapshot.state == RecordingState.RECORDING) {
            Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Sm))
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("vault_recording_banner"),
                shape = RoundedCornerShape(GkDesignTokens.Radius.Button),
                color = GkDesignTokens.Colors.StatusDangerContainerDark,
                border = BorderStroke(1.dp, GkDesignTokens.Colors.StatusDangerLight)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(GkDesignTokens.Spacing.Sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Screen recording active",
                            style = MaterialTheme.typography.labelLarge,
                            color = GkDesignTokens.Colors.StatusDangerLight,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = recordingSnapshot.activeFileName ?: "Saving MP4 to vault...",
                            style = MaterialTheme.typography.bodySmall,
                            color = GkDesignTokens.Colors.DarkTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(GkDesignTokens.Spacing.Xs))
                    Button(
                        onClick = onStopRecording,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = GkDesignTokens.Colors.StatusDanger
                        ),
                        modifier = Modifier.testTag("vault_stop_recording_button")
                    ) {
                        Text("Stop & Flush")
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Sm))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xs)
        ) {
            VaultGalleryFilter.entries.forEach { filter ->
                FilterChip(
                    selected = selectedFilter == filter,
                    onClick = { selectedFilter = filter },
                    label = { Text(filter.label) },
                    modifier = Modifier.testTag("vault_filter_${filter.name.lowercase(Locale.US)}")
                )
            }
        }

        Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Sm))

        if (filteredItems.isEmpty()) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("vault_empty_state"),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                )
            ) {
                Column(modifier = Modifier.padding(GkDesignTokens.Spacing.Lg)) {
                    Text(
                        text = "No private media in this filter",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Xxs))
                    Text(
                        text = "Screenshots and MediaProjection recordings stay encrypted inside the app-private vault.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("vault_gallery_list"),
                verticalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xs)
            ) {
                items(
                    items = filteredItems,
                    key = { it.mediaId }
                ) { record ->
                    VaultMediaCard(
                        record = record,
                        onShare = { onShareItem(record) },
                        onDelete = { onDeleteItem(record) }
                    )
                }
            }
        }
    }
}

@Composable
private fun VaultMediaCard(
    record: VaultMediaRecord,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    val isVideo = record.type.equals(VaultConstants.TYPE_VIDEO, ignoreCase = true)
    val badgeColor = if (isVideo) {
        GkDesignTokens.Colors.StatusWarning
    } else {
        GkDesignTokens.Colors.SignalEmerald
    }
    val displayName = remember(record.internalUri) {
        runCatching { File(java.net.URI(record.internalUri)).name }
            .getOrElse { record.internalUri.substringAfterLast('/') }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("vault_item_${record.mediaId}"),
        shape = RoundedCornerShape(GkDesignTokens.Radius.Button),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(GkDesignTokens.Spacing.Sm)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = record.type.uppercase(Locale.US),
                    style = MaterialTheme.typography.labelMedium,
                    color = badgeColor,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "#${record.mediaId}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Xxs))
            Text(
                text = displayName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "SHA-256: ${record.sha256.take(16)}…",
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (record.tagsCsv.isNotBlank()) {
                Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Xxs))
                Text(
                    text = "Tags: ${record.tagsCsv}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Xs))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                OutlinedButton(
                    onClick = onShare,
                    modifier = Modifier.testTag("vault_share_${record.mediaId}")
                ) {
                    Text("Share")
                }
                Spacer(modifier = Modifier.width(GkDesignTokens.Spacing.Xs))
                OutlinedButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = GkDesignTokens.Colors.StatusDangerLight
                    ),
                    modifier = Modifier.testTag("vault_delete_${record.mediaId}")
                ) {
                    Text("Delete")
                }
            }
        }
    }
}
