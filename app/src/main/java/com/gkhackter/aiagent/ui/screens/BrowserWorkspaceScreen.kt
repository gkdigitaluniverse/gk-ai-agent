package com.gkhackter.aiagent.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gkhackter.aiagent.modules.webview.BrowserRouteAction
import com.gkhackter.aiagent.modules.webview.BrowserRouteDecision
import com.gkhackter.aiagent.ui.theme.GkDesignTokens

/**
 * PHASE 3 — STEP 32: Module E — Supervised Browser Workspace Compose UI.
 *
 * Displays:
 * - HTTPS URL bar with Open trigger routed through [com.gkhackter.aiagent.modules.webview.BrowserDomainPolicy].
 * - Active route decision banner (`SUPERVISED`, `CUSTOM TAB OAUTH`, or `BLOCKED`).
 * - Domain allowlist chips + immutable banking/UPI blocklist indicator.
 * - 1-tap cookie, cache & history wipe button.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BrowserWorkspaceScreen(
    urlInput: String,
    allowedDomains: Set<String>,
    lastDecision: BrowserRouteDecision?,
    wipeConfirmationMessage: String?,
    onUrlChange: (String) -> Unit,
    onOpenUrl: () -> Unit,
    onOneTapWipe: () -> Unit,
    modifier: Modifier = Modifier
) {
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
                text = "Supervised Browser",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground
            )
            OutlinedButton(
                onClick = onOneTapWipe,
                modifier = Modifier.testTag("browser_wipe_button"),
                shape = RoundedCornerShape(GkDesignTokens.Radii.Button)
            ) {
                Text("Wipe Data", maxLines = 1)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = urlInput,
                onValueChange = onUrlChange,
                modifier = Modifier
                    .weight(1f)
                    .testTag("browser_url_input"),
                label = { Text("HTTPS URL") },
                singleLine = true,
                shape = RoundedCornerShape(GkDesignTokens.Radii.Input)
            )
            Spacer(modifier = Modifier.width(GkDesignTokens.Spacing.Xs))
            Button(
                onClick = onOpenUrl,
                modifier = Modifier.testTag("browser_open_button"),
                shape = RoundedCornerShape(GkDesignTokens.Radii.Button),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary
                )
            ) {
                Text("Open")
            }
        }

        if (lastDecision != null) {
            val isAllowed = lastDecision.action == BrowserRouteAction.ALLOW_SUPERVISED_WEBVIEW
            val isOAuth = lastDecision.action == BrowserRouteAction.HANDOFF_CUSTOM_TAB_OAUTH
            val containerColor = when {
                isAllowed -> MaterialTheme.colorScheme.primaryContainer
                isOAuth -> GkDesignTokens.Colors.StatusWarningContainerDark
                else -> GkDesignTokens.Colors.StatusDangerContainerDark
            }
            val textColor = when {
                isAllowed -> MaterialTheme.colorScheme.onPrimaryContainer
                isOAuth -> GkDesignTokens.Colors.StatusWarning
                else -> GkDesignTokens.Colors.StatusDangerLight
            }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("browser_route_banner"),
                shape = RoundedCornerShape(GkDesignTokens.Radii.Card),
                color = containerColor
            ) {
                Column(modifier = Modifier.padding(GkDesignTokens.Spacing.Sm)) {
                    Text(
                        text = lastDecision.action.name,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = textColor
                    )
                    Text(
                        text = lastDecision.reason,
                        style = MaterialTheme.typography.bodyMedium,
                        color = textColor
                    )
                }
            }
        }

        if (!wipeConfirmationMessage.isNullOrBlank()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("browser_wipe_banner"),
                shape = RoundedCornerShape(GkDesignTokens.Radii.Chip),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Text(
                    text = wipeConfirmationMessage,
                    modifier = Modifier.padding(GkDesignTokens.Spacing.Sm),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(GkDesignTokens.Radii.Card),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(
                modifier = Modifier.padding(GkDesignTokens.Spacing.Md),
                verticalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xs)
            ) {
                Text(
                    text = "Domain Allowlist",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xs),
                    verticalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xs)
                ) {
                    allowedDomains.forEach { domain ->
                        Surface(
                            shape = RoundedCornerShape(GkDesignTokens.Radii.Pill),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = domain,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
                Text(
                    text = "Banking & UPI domains are permanently blocked; OAuth opens in system Custom Tabs.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
