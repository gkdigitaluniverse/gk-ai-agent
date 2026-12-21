package com.gkhackter.aiagent.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gkhackter.aiagent.controller.HitlRequest
import com.gkhackter.aiagent.security.RiskLevel
import com.gkhackter.aiagent.ui.theme.GkDesignTokens

/**
 * PHASE 2 — STEP 17: Reusable Material 3 HITL Resume / Skip Approval Card.
 * Built with UI/UX Pro Max Industrial Slate + Signal Emerald tokens and >=48dp touch targets.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HitlHandoffCard(
    request: HitlRequest,
    remainingSeconds: Long,
    onResume: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pillTone = when (request.riskLevel) {
        RiskLevel.HARD_BLOCK -> GkStatusTone.DANGER
        RiskLevel.STRONG_CONFIRM, RiskLevel.WEAK_HINT -> GkStatusTone.WARNING
        RiskLevel.SAFE -> GkStatusTone.ACTIVE
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(GkDesignTokens.Radii.Card),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.65f))
    ) {
        Column(
            modifier = Modifier.padding(GkDesignTokens.Spacing.Md),
            verticalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xs)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                GkStatusPill(
                    label = "PAUSED • ${remainingSeconds}s",
                    tone = pillTone,
                    icon = Icons.Default.PauseCircle
                )
                Text(
                    text = request.riskLevel.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = request.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = request.reason,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xs),
                verticalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xs)
            ) {
                Button(
                    onClick = onResume,
                    shape = RoundedCornerShape(GkDesignTokens.Radii.Pill),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.defaultMinSize(minHeight = GkDesignTokens.Spacing.MinTouchTarget)
                ) {
                    Text("जारी रखें (Resume)", style = MaterialTheme.typography.labelLarge)
                }
                OutlinedButton(
                    onClick = onSkip,
                    shape = RoundedCornerShape(GkDesignTokens.Radii.Pill),
                    modifier = Modifier.defaultMinSize(minHeight = GkDesignTokens.Spacing.MinTouchTarget)
                ) {
                    Text("छोड़ें (Skip)", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
