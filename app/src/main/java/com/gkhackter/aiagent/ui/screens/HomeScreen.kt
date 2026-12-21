package com.gkhackter.aiagent.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gkhackter.aiagent.agent.AgentFeedItem
import com.gkhackter.aiagent.agent.FeedItemType
import com.gkhackter.aiagent.agent.JarvisVisualState
import com.gkhackter.aiagent.agent.LiveConnectionState
import com.gkhackter.aiagent.ui.MainViewModel
import com.gkhackter.aiagent.ui.components.AnimatedOrb
import com.gkhackter.aiagent.ui.components.GkChip
import com.gkhackter.aiagent.ui.components.GkStatusPill
import com.gkhackter.aiagent.ui.components.GkStatusTone
import com.gkhackter.aiagent.ui.theme.GkDesignTokens

/**
 * PHASE 1 — STEP 8: Bespoke Industrial Slate + Signal Emerald Home Screen.
 *
 * Replaces all legacy neon/glass styling with MaterialTheme.colorScheme, MaterialTheme.typography,
 * GkDesignTokens, GkStatusPill, and GkChip while keeping 100% of v5.0.3 frozen callbacks and
 * instrumented test labels intact.
 */
@Composable
fun HomeScreen(
    viewModel: MainViewModel,
    onToggleLiveScreen1Fps: () -> Unit
) {
    val connectionState by viewModel.connectionState.collectAsState()
    val visualState by viewModel.visualState.collectAsState()
    val statusText by viewModel.statusText.collectAsState()
    val activeGear by viewModel.activeGearLabel.collectAsState()
    val activeModel by viewModel.activeModel.collectAsState()
    val micMuted by viewModel.micMuted.collectAsState()
    val liveScreenActive by viewModel.liveScreen1FpsActive.collectAsState()
    val bubbleActive by viewModel.isFloatingBubbleActive.collectAsState()
    val amplitude by viewModel.audioAmplitude.collectAsState()
    val feed by viewModel.feed.collectAsState()
    val checkpointSummary by viewModel.activeCheckpointSummary.collectAsState()

    val isLive = connectionState != LiveConnectionState.DISCONNECTED &&
        connectionState != LiveConnectionState.ERROR

    HomeScreenContent(
        isLive = isLive,
        visualState = visualState,
        statusText = statusText,
        activeGear = activeGear,
        activeModel = activeModel,
        micMuted = micMuted,
        liveScreenActive = liveScreenActive,
        bubbleActive = bubbleActive,
        amplitude = amplitude,
        feed = feed,
        checkpointSummary = checkpointSummary,
        onOrbClick = {
            if (isLive) viewModel.toggleMicMute() else viewModel.startManualLiveSession("")
        },
        onPrimaryLiveToggle = {
            if (isLive) viewModel.stopAgentCompletely() else viewModel.startManualLiveSession("")
        },
        onToggleMicMute = { viewModel.toggleMicMute() },
        onToggleWatchdogBubble = { viewModel.toggleWatchdogBubble() },
        onToggleLiveScreen1Fps = onToggleLiveScreen1Fps,
        onSendCommand = { viewModel.sendLiveTextCommand(it) }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HomeScreenContent(
    isLive: Boolean,
    visualState: JarvisVisualState,
    statusText: String,
    activeGear: String,
    activeModel: String,
    micMuted: Boolean,
    liveScreenActive: Boolean,
    bubbleActive: Boolean,
    amplitude: Float,
    feed: List<AgentFeedItem>,
    checkpointSummary: String,
    onOrbClick: () -> Unit,
    onPrimaryLiveToggle: () -> Unit,
    onToggleMicMute: () -> Unit,
    onToggleWatchdogBubble: () -> Unit,
    onToggleLiveScreen1Fps: () -> Unit,
    onSendCommand: (String) -> Unit
) {
    var inputText by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(feed.size) {
        if (feed.isNotEmpty()) {
            listState.scrollToItem(feed.lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = GkDesignTokens.Spacing.ScreenHorizontal)
    ) {
        // 1. Telemetry Header Card (Gear + Active Model + Semantic Status Pill)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = GkDesignTokens.Spacing.Xs),
            shape = RoundedCornerShape(GkDesignTokens.Radii.Card),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(
                width = 1.dp,
                color = if (isLive) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.outline
                }
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = GkDesignTokens.Spacing.Md, vertical = GkDesignTokens.Spacing.Sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = GkDesignTokens.Spacing.Xs),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = activeGear.ifBlank { "GK AI OS" },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = activeModel.ifBlank { "3-Gear Router तैयार" },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                GkStatusPill(
                    label = if (isLive) "LIVE" else "IDLE",
                    tone = if (isLive) GkStatusTone.ACTIVE else GkStatusTone.IDLE
                )
            }
        }

        // 2. Compact Companion Console (Orb + Live Status + Responsive Controls Strip)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = GkDesignTokens.Spacing.Xs),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AnimatedOrb(
                visualState = visualState,
                amplitude = amplitude,
                isLiveActive = isLive,
                size = 116.dp,
                onClick = onOrbClick
            )
            Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Xxs))
            Text(
                text = statusText.ifBlank { "GK v5.0 तैयार • बोलें या टाइप करें" },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (checkpointSummary.isNotBlank()) {
                Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Xxs))
                GkStatusPill(
                    label = checkpointSummary,
                    tone = GkStatusTone.WARNING
                )
            }
            Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Xs))

            // Responsive Controls Row (wraps cleanly on compact 320dp screens)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xs, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xs)
            ) {
                Button(
                    onClick = onPrimaryLiveToggle,
                    modifier = Modifier.defaultMinSize(minHeight = GkDesignTokens.Spacing.MinTouchTarget),
                    shape = RoundedCornerShape(GkDesignTokens.Radii.Pill),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isLive) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        contentColor = if (isLive) {
                            MaterialTheme.colorScheme.onError
                        } else {
                            MaterialTheme.colorScheme.onPrimary
                        }
                    ),
                    contentPadding = PaddingValues(horizontal = GkDesignTokens.Spacing.Md, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = if (isLive) Icons.Default.Stop else Icons.Default.Mic,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isLive) "रोकें" else "लाइव शुरू",
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                if (isLive) {
                    GkChip(
                        label = if (micMuted) "म्यूट" else "माइक",
                        selected = !micMuted,
                        onClick = onToggleMicMute,
                        leadingIcon = if (micMuted) Icons.Default.MicOff else Icons.Default.Mic
                    )
                }

                GkChip(
                    label = if (bubbleActive) "⚡ घेरा ON" else "⚡ वॉचडॉग",
                    selected = bubbleActive,
                    onClick = onToggleWatchdogBubble
                )

                GkChip(
                    label = "1 FPS",
                    selected = liveScreenActive,
                    onClick = onToggleLiveScreen1Fps,
                    leadingIcon = Icons.Default.Cast
                )
            }
        }

        // 3. Live Conversation & Action Feed
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xs),
            contentPadding = PaddingValues(vertical = GkDesignTokens.Spacing.Xs)
        ) {
            if (feed.isEmpty()) {
                item {
                    WelcomeStatusCard()
                }
            } else {
                items(feed, key = { it.id }) { item ->
                    GkFeedCard(item = item)
                }
            }
        }

        // 4. Precision Command Composer Bar
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = GkDesignTokens.Spacing.Xs, bottom = GkDesignTokens.Spacing.Sm),
            shape = RoundedCornerShape(GkDesignTokens.Radii.Sheet),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = GkDesignTokens.Spacing.Sm, vertical = GkDesignTokens.Spacing.Xxs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = {
                        Text(
                            text = "GK को कोई भी कार्य दें...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("home_command_input"),
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                        cursorColor = MaterialTheme.colorScheme.primary
                    )
                )
                val canSend = inputText.isNotBlank()
                IconButton(
                    onClick = {
                        val cmd = inputText.trim()
                        if (cmd.isNotEmpty()) {
                            onSendCommand(cmd)
                            inputText = ""
                        }
                    },
                    modifier = Modifier
                        .size(GkDesignTokens.Spacing.MinTouchTarget)
                        .clip(CircleShape)
                        .background(
                            if (canSend) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surface
                            }
                        )
                ) {
                    Icon(
                        imageVector = Icons.Default.Send,
                        contentDescription = "कमांड भेजें",
                        tint = if (canSend) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun WelcomeStatusCard() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(GkDesignTokens.Radii.Card),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(GkDesignTokens.Spacing.Md),
            horizontalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Sm),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(44.dp)
                    .clip(RoundedCornerShape(GkDesignTokens.Radii.Pill))
                    .background(MaterialTheme.colorScheme.primary)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xxs)
            ) {
                Text(
                    text = "GK AI Agent v5.0",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "3-Gear Router, 0-API Micro-Agent Scripts, Set-of-Mark Clicker और 1 FPS Live Screen तैयार है। \"जय श्री राम\" बोलें या नीचे कमांड लिखें।",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun GkFeedCard(item: AgentFeedItem) {
    val isUser = item.type == FeedItemType.USER_TEXT || item.type == FeedItemType.USER_VOICE
    val containerColor = when (item.type) {
        FeedItemType.USER_TEXT, FeedItemType.USER_VOICE -> MaterialTheme.colorScheme.primaryContainer
        FeedItemType.AI_REPLY -> MaterialTheme.colorScheme.surface
        FeedItemType.ACTION_MILESTONE -> MaterialTheme.colorScheme.surfaceVariant
        FeedItemType.SYSTEM_ALERT -> MaterialTheme.colorScheme.surfaceVariant
    }
    val contentColor = when (item.type) {
        FeedItemType.USER_TEXT, FeedItemType.USER_VOICE -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    val accentColor = when (item.type) {
        FeedItemType.USER_TEXT, FeedItemType.USER_VOICE -> MaterialTheme.colorScheme.primary
        FeedItemType.AI_REPLY -> GkDesignTokens.Colors.SignalEmeraldLight
        FeedItemType.ACTION_MILESTONE -> GkDesignTokens.Colors.StatusInfo
        FeedItemType.SYSTEM_ALERT -> GkDesignTokens.Colors.StatusWarning
    }
    val senderLabel = when {
        isUser -> "आप"
        item.type == FeedItemType.AI_REPLY -> "GK v5.0"
        item.type == FeedItemType.ACTION_MILESTONE -> "एक्शन"
        else -> "सिस्टम"
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(GkDesignTokens.Radii.Card),
        color = containerColor,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier.padding(
                horizontal = GkDesignTokens.Spacing.Md,
                vertical = GkDesignTokens.Spacing.Sm
            ),
            verticalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xxs)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = senderLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = accentColor
                )
                Text(
                    text = item.timestamp,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = item.text,
                style = MaterialTheme.typography.bodyMedium,
                color = contentColor
            )
        }
    }
}
