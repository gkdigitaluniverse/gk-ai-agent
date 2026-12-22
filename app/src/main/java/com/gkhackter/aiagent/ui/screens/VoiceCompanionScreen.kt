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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gkhackter.aiagent.ui.theme.GkDesignTokens
import com.gkhackter.aiagent.voice.VoiceCompanionMode
import com.gkhackter.aiagent.voice.VoiceCompanionUiState

/**
 * Voice Companion UI (Step 57).
 *
 * Displays live full-duplex voice state, KWS/VAD hardware provider badge, barge-in control,
 * and async Tier 0–2 FIFO dispatched phone tasks.
 */
@Composable
fun VoiceCompanionScreen(
    uiState: VoiceCompanionUiState,
    onToggleListening: () -> Unit = {},
    onBargeIn: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val statusColor = when (uiState.mode) {
        VoiceCompanionMode.LISTENING -> GkDesignTokens.Colors.SignalEmerald
        VoiceCompanionMode.SPEAKING -> GkDesignTokens.Colors.StatusInfo
        VoiceCompanionMode.BARGED_IN -> GkDesignTokens.Colors.StatusWarning
        VoiceCompanionMode.THINKING -> GkDesignTokens.Colors.StatusWarning
        VoiceCompanionMode.IDLE -> GkDesignTokens.Colors.SlateSecondary
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = GkDesignTokens.Spacing.ScreenHorizontal)
            .testTag("voice_companion_screen"),
        verticalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Sm)
    ) {
        item {
            Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Xs))
            Text(
                text = "Voice Companion",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Mode: ${uiState.mode.name} • KWS: ${uiState.activeProviderLabel} • " +
                    if (uiState.isSocketHealthy) "Live Connected" else "Reconnecting",
                style = MaterialTheme.typography.bodySmall,
                color = statusColor,
                modifier = Modifier.testTag("voice_mode_badge")
            )
        }

        item {
            Surface(
                shape = RoundedCornerShape(GkDesignTokens.Radii.Input),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, statusColor),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(GkDesignTokens.Spacing.Md),
                    verticalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xs)
                ) {
                    Text(
                        text = if (uiState.liveTranscript.isBlank()) {
                            "Say \"जय श्री राम\" or tap Listen to start."
                        } else {
                            uiState.liveTranscript
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.testTag("voice_transcript_text")
                    )
                    uiState.lastInstantReply?.let { reply ->
                        Text(
                            text = reply,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xs),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = onToggleListening,
                            colors = ButtonDefaults.buttonColors(containerColor = GkDesignTokens.Colors.SignalEmerald),
                            shape = RoundedCornerShape(GkDesignTokens.Radii.Button),
                            modifier = Modifier.testTag("voice_listen_button")
                        ) {
                            Text(if (uiState.mode == VoiceCompanionMode.LISTENING) "Stop" else "Listen")
                        }
                        OutlinedButton(
                            onClick = onBargeIn,
                            shape = RoundedCornerShape(GkDesignTokens.Radii.Button),
                            modifier = Modifier.testTag("voice_barge_in_button")
                        ) {
                            Text("Interrupt")
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = "Async FIFO Queue (${uiState.dispatchedTasks.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.testTag("voice_queue_header")
            )
        }

        itemsIndexed(uiState.dispatchedTasks) { _, task ->
            Card(
                shape = RoundedCornerShape(GkDesignTokens.Radii.Input),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(GkDesignTokens.Spacing.Md)) {
                    Text(
                        text = "#${task.enqueueSeq} • ${task.tier.name} • ${task.statusLabel}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (task.accepted) GkDesignTokens.Colors.SignalEmerald else GkDesignTokens.Colors.StatusWarning
                    )
                    Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Xxs))
                    Text(
                        text = task.utterance,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Lg))
        }
    }
}
