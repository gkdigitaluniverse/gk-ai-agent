package com.gkhackter.aiagent.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gkhackter.aiagent.agent.AgentFeedItem
import com.gkhackter.aiagent.agent.FeedItemType
import com.gkhackter.aiagent.agent.LiveConnectionState
import com.gkhackter.aiagent.ui.MainViewModel
import com.gkhackter.aiagent.ui.components.AnimatedOrb
import com.gkhackter.aiagent.ui.theme.AmoledBlack
import com.gkhackter.aiagent.ui.theme.GlassBorder
import com.gkhackter.aiagent.ui.theme.GlassBorderCyan
import com.gkhackter.aiagent.ui.theme.GlassCard
import com.gkhackter.aiagent.ui.theme.GlassSurface
import com.gkhackter.aiagent.ui.theme.JarvisCrimson
import com.gkhackter.aiagent.ui.theme.JarvisCyan
import com.gkhackter.aiagent.ui.theme.JarvisEmerald
import com.gkhackter.aiagent.ui.theme.JarvisGold
import com.gkhackter.aiagent.ui.theme.JarvisPurple
import com.gkhackter.aiagent.ui.theme.TextMuted
import com.gkhackter.aiagent.ui.theme.TextPrimary
import com.gkhackter.aiagent.ui.theme.TextSecondary

/**
 * GK v5.0 Step 5 — Pure AMOLED Dark + Glass Live Companion Home Screen.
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

    var inputText by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val isLive = connectionState != LiveConnectionState.DISCONNECTED && connectionState != LiveConnectionState.ERROR

    LaunchedEffect(feed.size) {
        if (feed.isNotEmpty()) {
            listState.animateScrollToItem(feed.lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AmoledBlack)
            .padding(horizontal = 14.dp)
    ) {
        // Active Gear + Model Glass Pill
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            shape = RoundedCornerShape(16.dp),
            color = GlassSurface,
            border = BorderStroke(1.dp, if (isLive) GlassBorderCyan else GlassBorder)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = activeGear,
                        color = JarvisCyan,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = activeModel.ifBlank { "3-Gear Router तैयार" },
                        color = TextMuted,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (isLive) JarvisEmerald.copy(alpha = 0.16f) else GlassCard
                ) {
                    Text(
                        text = if (isLive) "LIVE" else "IDLE",
                        color = if (isLive) JarvisEmerald else TextMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }

        // 3D-Depth Animated Orb Hero
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AnimatedOrb(
                visualState = visualState,
                amplitude = amplitude,
                isLiveActive = isLive,
                size = 148.dp,
                onClick = {
                    if (isLive) viewModel.toggleMicMute() else viewModel.startManualLiveSession("")
                }
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = statusText.ifBlank { "GK v5.0 तैयार • बोलें या टाइप करें" },
                color = TextSecondary,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (checkpointSummary.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = checkpointSummary,
                    color = JarvisGold,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(10.dp))

            // Primary Controls Row: Live Start/Stop + Mute + 1 FPS Screen Stream
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = {
                        if (isLive) viewModel.stopAgentCompletely() else viewModel.startManualLiveSession("")
                    },
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isLive) JarvisCrimson else JarvisCyan,
                        contentColor = if (isLive) TextPrimary else AmoledBlack
                    ),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = if (isLive) Icons.Default.Stop else Icons.Default.Mic,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isLive) "रोकें" else "लाइव शुरू", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }

                if (isLive) {
                    OutlinedButton(
                        onClick = { viewModel.toggleMicMute() },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, GlassBorder),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = if (micMuted) Icons.Default.MicOff else Icons.Default.Mic,
                            contentDescription = "Mute",
                            tint = if (micMuted) JarvisCrimson else JarvisCyan,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                OutlinedButton(
                    onClick = { viewModel.toggleWatchdogBubble() },
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, if (bubbleActive) JarvisGold else GlassBorder),
                    contentPadding = PaddingValues(horizontal = 11.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = if (bubbleActive) "⚡ घेरा ON" else "⚡ वॉचडॉग",
                        color = if (bubbleActive) JarvisGold else TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                OutlinedButton(
                    onClick = onToggleLiveScreen1Fps,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, if (liveScreenActive) JarvisEmerald else GlassBorder),
                    contentPadding = PaddingValues(horizontal = 11.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Cast,
                        contentDescription = "1 FPS Screen",
                        tint = if (liveScreenActive) JarvisEmerald else TextSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (liveScreenActive) "1 FPS" else "1 FPS",
                        color = if (liveScreenActive) JarvisEmerald else TextSecondary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Live Conversation & Action Feed
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 6.dp)
        ) {
            if (feed.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = GlassSurface,
                        border = BorderStroke(1.dp, GlassBorder)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text("GK AI Agent v5.0", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                "3-Gear Router, 0-API Micro-Agent Scripts, Set-of-Mark Clicker और 1 FPS Live Screen तैयार है। \"जय श्री राम\" बोलें या नीचे कमांड लिखें।",
                                color = TextMuted,
                                fontSize = 12.5.sp
                            )
                        }
                    }
                }
            } else {
                items(feed, key = { it.id }) { item ->
                    FeedGlassBubble(item)
                }
            }
        }

        // Sleek Glass Command Input Bar
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp, bottom = 10.dp),
            shape = RoundedCornerShape(24.dp),
            color = GlassSurface,
            border = BorderStroke(1.dp, GlassBorder)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = { Text("GK को कोई भी कार्य दें...", color = TextMuted, fontSize = 13.5.sp) },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )
                IconButton(
                    onClick = {
                        val cmd = inputText.trim()
                        if (cmd.isNotEmpty()) {
                            viewModel.sendLiveTextCommand(cmd)
                            inputText = ""
                        }
                    },
                    modifier = Modifier
                        .size(40.dp)
                        .background(JarvisCyan, CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.Default.Send,
                        contentDescription = "Send",
                        tint = AmoledBlack,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun FeedGlassBubble(item: AgentFeedItem) {
    val isUser = item.type == FeedItemType.USER_TEXT || item.type == FeedItemType.USER_VOICE
    val bgColor = when (item.type) {
        FeedItemType.USER_TEXT, FeedItemType.USER_VOICE -> Color(0xFF0E293B)
        FeedItemType.AI_REPLY -> GlassCard
        FeedItemType.ACTION_MILESTONE -> Color(0xFF17122B)
        FeedItemType.SYSTEM_ALERT -> Color(0xFF24160A)
    }
    val accent = when (item.type) {
        FeedItemType.USER_TEXT, FeedItemType.USER_VOICE -> JarvisCyan
        FeedItemType.AI_REPLY -> JarvisEmerald
        FeedItemType.ACTION_MILESTONE -> JarvisPurple
        FeedItemType.SYSTEM_ALERT -> JarvisGold
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.28f))
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (isUser) "आप" else when (item.type) {
                        FeedItemType.AI_REPLY -> "GK v5.0"
                        FeedItemType.ACTION_MILESTONE -> "एक्शन"
                        else -> "सिस्टम"
                    },
                    color = accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(item.timestamp, color = TextMuted, fontSize = 10.5.sp)
            }
            Spacer(modifier = Modifier.height(3.dp))
            Text(item.text, color = TextPrimary, fontSize = 13.5.sp)
        }
    }
}
