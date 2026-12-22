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
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gkhackter.aiagent.service.AccessibilityAlertLevel
import com.gkhackter.aiagent.service.DeviceSurvivalReport
import com.gkhackter.aiagent.service.OemFamily
import com.gkhackter.aiagent.service.OemSurvivalHealthChecker
import com.gkhackter.aiagent.ui.theme.GkDesignTokens

/**
 * OEM Device Survival Health Check UI (Step 48).
 *
 * Displays live survival health score, urgent Accessibility revocation alert banner,
 * and guided settings checklists for Xiaomi, Samsung, OnePlus, Oppo, Vivo, and Motorola.
 */
@Composable
fun DeviceSurvivalHealthScreen(
    report: DeviceSurvivalReport,
    onOpenSettingsAction: (String) -> Unit = {},
    onFixAccessibility: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var selectedOem by remember(report.detectedOem) { mutableStateOf(report.detectedOem) }
    val activeGuide = remember(selectedOem) { OemSurvivalHealthChecker.getGuide(selectedOem) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = GkDesignTokens.Spacing.ScreenHorizontal)
            .testTag("device_survival_screen"),
        verticalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Sm)
    ) {
        item {
            Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Xs))
            Text(
                text = "Device Survival Health",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Health Score: ${report.healthScorePercent}% • ${report.detectedOem.displayName}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("survival_health_score")
            )
        }

        if (report.alertLevel != AccessibilityAlertLevel.HEALTHY && report.alertMessage != null) {
            item {
                val isUrgent = report.alertLevel == AccessibilityAlertLevel.URGENT_REVOKED
                val accentColor = if (isUrgent) {
                    GkDesignTokens.Colors.StatusDanger
                } else {
                    GkDesignTokens.Colors.StatusWarning
                }
                val bgColor = if (isUrgent) {
                    GkDesignTokens.Colors.StatusDangerContainerLight
                } else {
                    GkDesignTokens.Colors.StatusWarningContainerLight
                }
                Surface(
                    shape = RoundedCornerShape(GkDesignTokens.Radii.Input),
                    color = bgColor,
                    border = BorderStroke(1.dp, accentColor),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("accessibility_alert_banner")
                ) {
                    Column(
                        modifier = Modifier.padding(GkDesignTokens.Spacing.Md),
                        verticalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xs)
                    ) {
                        Text(
                            text = if (isUrgent) "URGENT ALERT" else "CHECK REQUIRED",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = accentColor
                        )
                        Text(
                            text = report.alertMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = GkDesignTokens.Colors.LightTextPrimary
                        )
                        Button(
                            onClick = onFixAccessibility,
                            colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                            shape = RoundedCornerShape(GkDesignTokens.Radii.Button),
                            modifier = Modifier.testTag("fix_accessibility_button")
                        ) {
                            Text("Fix Accessibility Now")
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = "OEM Survival Guides",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xs),
                modifier = Modifier.testTag("oem_selector_row")
            ) {
                items(OemSurvivalHealthChecker.allSupportedOems()) { family ->
                    FilterChip(
                        selected = selectedOem == family,
                        onClick = { selectedOem = family },
                        label = { Text(family.displayName) },
                        modifier = Modifier.testTag("oem_chip_${family.name.lowercase()}")
                    )
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(GkDesignTokens.Radii.Input),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(GkDesignTokens.Spacing.Md)) {
                    Text(
                        text = "${activeGuide.family.displayName} (${activeGuide.family.skinName})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Xxs))
                    Text(
                        text = activeGuide.riskNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        items(activeGuide.steps, key = { it.id }) { step ->
            Card(
                shape = RoundedCornerShape(GkDesignTokens.Radii.Input),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(GkDesignTokens.Spacing.Md),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = step.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Xxs))
                        Text(
                            text = step.instruction,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.padding(horizontal = GkDesignTokens.Spacing.Xxs))
                    OutlinedButton(
                        onClick = { onOpenSettingsAction(step.settingsIntentAction) },
                        shape = RoundedCornerShape(GkDesignTokens.Radii.Button)
                    ) {
                        Text("Open")
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Lg))
        }
    }
}
