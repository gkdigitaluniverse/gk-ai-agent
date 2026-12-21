package com.gkhackter.aiagent.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.gkhackter.aiagent.ui.MainViewModel
import com.gkhackter.aiagent.ui.PermissionStatusSnapshot
import com.gkhackter.aiagent.ui.components.GkSectionHeader
import com.gkhackter.aiagent.ui.components.GkStatusPill
import com.gkhackter.aiagent.ui.components.GkStatusTone
import com.gkhackter.aiagent.ui.theme.GkDesignTokens

/**
 * PHASE 1 — STEP 9: Bespoke Industrial Slate + Signal Emerald Permissions & Setup Screen.
 *
 * Preserves ON_RESUME live permission refresh, the exact "GK v5.0 शुरू करें" button label
 * required by GkVirtualPhoneInstrumentedTest, and adds an interactive Android 13–16 / HyperOS
 * Restricted Settings unblock guide.
 */
@Composable
fun SetupScreen(
    viewModel: MainViewModel,
    onRequestRuntimePermissions: () -> Unit,
    onDone: (() -> Unit)? = null
) {
    val perms by viewModel.permissions.collectAsState()
    val ctx = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    SetupScreenContent(
        perms = perms,
        showDoneButton = onDone != null,
        onOpenAccessibility = { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
        onOpenOverlay = {
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
            )
        },
        onRequestRuntimePermissions = onRequestRuntimePermissions,
        onOpenExactAlarm = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ctx.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM))
            }
        },
        onOpenBattery = {
            ctx.startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))
            )
        },
        onOpenAppInfo = {
            ctx.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
            )
        },
        onRefresh = { viewModel.refreshPermissions() },
        onDone = {
            viewModel.completeOnboarding()
            onDone?.invoke()
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SetupScreenContent(
    perms: PermissionStatusSnapshot,
    showDoneButton: Boolean,
    onOpenAccessibility: () -> Unit,
    onOpenOverlay: () -> Unit,
    onRequestRuntimePermissions: () -> Unit,
    onOpenExactAlarm: () -> Unit,
    onOpenBattery: () -> Unit,
    onOpenAppInfo: () -> Unit,
    onRefresh: () -> Unit,
    onDone: () -> Unit
) {
    var showRestrictedGuide by remember { mutableStateOf(false) }
    val progress = (perms.readyCount.coerceIn(0, 6)) / 6f

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = GkDesignTokens.Spacing.ScreenHorizontal)
            .testTag("setup_lazy_list"),
        verticalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Sm),
        contentPadding = PaddingValues(vertical = GkDesignTokens.Spacing.Md)
    ) {
        // Readiness Hero Card
        item {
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "GK v5.0 अनुमतियाँ और सेटअप",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = GkDesignTokens.Spacing.Xs),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        GkStatusPill(
                            label = "${perms.readyCount}/6",
                            tone = if (perms.readyCount >= 6) GkStatusTone.ACTIVE else GkStatusTone.WARNING
                        )
                    }
                    Text(
                        text = "तैयार अनुमतियाँ: ${perms.readyCount} / 6 — बेहतर 24×7 ऑटोमेशन के लिए सभी चालू करें।",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(GkDesignTokens.Radii.Pill)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                }
            }
        }

        item { GkSectionHeader(title = "आवश्यक सिस्टम अनुमतियाँ") }

        item {
            SetupPermissionCard(
                title = "Accessibility Service",
                subtitle = "स्क्रीन पढ़ने, 0-API माइक्रो-स्क्रिप्ट और क्लिक करने के लिए",
                icon = Icons.Default.TouchApp,
                granted = perms.accessibilityEnabled,
                onAction = onOpenAccessibility
            )
        }

        item {
            SetupPermissionCard(
                title = "Display Over Other Apps (Overlay)",
                subtitle = "फ्लोटिंग कंट्रोल और AMOLED ब्लैक कवर के लिए",
                icon = Icons.Default.Layers,
                granted = perms.overlayEnabled,
                onAction = onOpenOverlay
            )
        }

        item {
            SetupPermissionCard(
                title = "Microphone & Notifications",
                subtitle = "लाइव वॉइस और \"जय श्री राम\" वेक-वर्ड के लिए",
                icon = Icons.Default.Mic,
                granted = perms.micEnabled && perms.notificationsEnabled,
                onAction = onRequestRuntimePermissions
            )
        }

        item {
            SetupPermissionCard(
                title = "Exact Alarms (24×7 शेड्यूल)",
                subtitle = "सटीक समय पर डेली टास्क चलाने के लिए",
                icon = Icons.Default.Schedule,
                granted = perms.exactAlarmEnabled,
                onAction = onOpenExactAlarm
            )
        }

        item {
            SetupPermissionCard(
                title = "Battery Optimization Unrestricted",
                subtitle = "10-घंटे के बैकग्राउंड टास्क बिना रुके चलाने के लिए",
                icon = Icons.Default.BatteryChargingFull,
                granted = perms.batteryUnrestricted,
                onAction = onOpenBattery
            )
        }

        // Android 13–16 / Xiaomi HyperOS Restricted Settings Guide
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(GkDesignTokens.Radii.Card),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(GkDesignTokens.Spacing.Md)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = GkDesignTokens.Spacing.MinTouchTarget)
                            .clickable { showRestrictedGuide = !showRestrictedGuide },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xs),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Security,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "Android 13–16 / HyperOS Restricted Settings गाइड",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Icon(
                            imageVector = if (showRestrictedGuide) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    AnimatedVisibility(visible = showRestrictedGuide) {
                        Column(
                            modifier = Modifier.padding(top = GkDesignTokens.Spacing.Xs),
                            verticalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xs)
                        ) {
                            Text(
                                text = "1. नीचे 'App Info खोलें' दबाएँ।\n" +
                                    "2. ऊपर दाएँ तीन डॉट (⋮) → 'Allow restricted settings' चुनें।\n" +
                                    "3. Xiaomi/HyperOS में 'Autostart' चालू करें और Battery में 'No restrictions' चुनें।",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = onOpenAppInfo,
                                shape = RoundedCornerShape(GkDesignTokens.Radii.Pill),
                                modifier = Modifier.defaultMinSize(minHeight = GkDesignTokens.Spacing.MinTouchTarget)
                            ) {
                                Text(
                                    text = "App Info खोलें",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }
                }
            }
        }

        // Bottom Actions
        item {
            Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Xxs))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Sm),
                verticalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xs)
            ) {
                OutlinedButton(
                    onClick = onRefresh,
                    shape = RoundedCornerShape(GkDesignTokens.Radii.Pill),
                    modifier = Modifier.defaultMinSize(minHeight = GkDesignTokens.Spacing.MinTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "रिफ्रेश करें",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
                if (showDoneButton) {
                    Button(
                        onClick = onDone,
                        shape = RoundedCornerShape(GkDesignTokens.Radii.Pill),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier.defaultMinSize(minHeight = GkDesignTokens.Spacing.MinTouchTarget)
                    ) {
                        Text(
                            text = "GK v5.0 शुरू करें",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupPermissionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    granted: Boolean,
    onAction: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(GkDesignTokens.Radii.Card),
        color = if (granted) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(
            width = 1.dp,
            color = if (granted) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.50f)
            } else {
                MaterialTheme.colorScheme.outline
            }
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(GkDesignTokens.Spacing.Md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Sm)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (granted) {
                GkStatusPill(label = "सक्रिय", tone = GkStatusTone.ACTIVE)
            } else {
                Button(
                    onClick = onAction,
                    shape = RoundedCornerShape(GkDesignTokens.Radii.Pill),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    contentPadding = PaddingValues(horizontal = GkDesignTokens.Spacing.Sm, vertical = 8.dp),
                    modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                ) {
                    Text(
                        text = "चालू करें",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}
