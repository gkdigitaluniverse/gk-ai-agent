package com.gkhackter.aiagent.ui.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gkhackter.aiagent.agent.AgentFeedItem
import com.gkhackter.aiagent.agent.FeedItemType
import com.gkhackter.aiagent.agent.LiveConnectionState
import com.gkhackter.aiagent.ui.MainViewModel
import com.gkhackter.aiagent.ui.theme.BrandAmber
import com.gkhackter.aiagent.ui.theme.BrandAmberSoft
import com.gkhackter.aiagent.ui.theme.BrandGreen
import com.gkhackter.aiagent.ui.theme.BrandRed
import com.gkhackter.aiagent.ui.theme.BrandRedSoft
import com.gkhackter.aiagent.ui.theme.ElectricIndigo
import com.gkhackter.aiagent.ui.theme.ElectricIndigoSoft
import com.gkhackter.aiagent.ui.theme.NeonCyan
import com.gkhackter.aiagent.ui.theme.ObsidianBg
import com.gkhackter.aiagent.ui.theme.ObsidianBorder
import com.gkhackter.aiagent.ui.theme.ObsidianCard
import com.gkhackter.aiagent.ui.theme.ObsidianCardAlt
import com.gkhackter.aiagent.ui.theme.TextMuted
import com.gkhackter.aiagent.ui.theme.TextPrimary
import com.gkhackter.aiagent.ui.theme.TextSecondary

@Composable
fun HomeScreen(
    viewModel: MainViewModel,
    onOpenScheduler: () -> Unit,
    onOpenSetup: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val connState by viewModel.connectionState.collectAsState()
    val statusBanner by viewModel.statusBanner.collectAsState()
    val activeModel by viewModel.activeModel.collectAsState()
    val isSessionActive by viewModel.isSessionActive.collectAsState()
    val isMicMuted by viewModel.isMicMuted.collectAsState()
    val feed by viewModel.liveFeed.collectAsState()
    val perms by viewModel.permissions.collectAsState()
    val apiKey by viewModel.geminiApiKey.collectAsState()
    val mode1 by viewModel.mode1Enabled.collectAsState()
    val mode2 by viewModel.mode2Enabled.collectAsState()
    val queue by viewModel.taskQueue.collectAsState()

    var commandInput by remember { mutableStateOf("") }

    val pulseTransition = rememberInfiniteTransition(label = "orbPulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.07f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100),
            repeatMode = RepeatMode.Reverse
        ),
        label = "scale"
    )

    val dotColor = when (connState) {
        LiveConnectionState.CONNECTED_LISTENING -> BrandGreen
        LiveConnectionState.AI_SPEAKING -> NeonCyan
        LiveConnectionState.EXECUTING_ACTION -> ElectricIndigo
        LiveConnectionState.CONNECTING, LiveConnectionState.PAUSED_NEEDS_HUMAN -> BrandAmber
        LiveConnectionState.ERROR -> BrandRed
        LiveConnectionState.DISCONNECTED -> TextMuted
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Live Status Banner Card
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("card_live_status"),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = ObsidianCard),
            border = BorderStroke(1.dp, if (isSessionActive) dotColor.copy(alpha = 0.6f) else ObsidianBorder)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(11.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = statusBanner,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (activeModel.isNotBlank()) {
                        Text(
                            text = "मॉडल: $activeModel",
                            color = TextMuted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // 2. Setup / API Key Warning Banner (only if incomplete)
        if (apiKey.isBlank() || !perms.coreLiveReady) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        if (apiKey.isBlank()) onOpenSettings() else onOpenSetup()
                    },
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = BrandAmberSoft.copy(alpha = 0.55f)),
                border = BorderStroke(1.dp, BrandAmber.copy(alpha = 0.6f))
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.WarningAmber,
                        contentDescription = null,
                        tint = BrandAmber,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (apiKey.isBlank()) "Gemini API Key सेट करें" else "कुछ ज़रूरी परमिशन बंद हैं (${perms.readyCount}/${perms.totalCount})",
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                        Text(
                            text = if (apiKey.isBlank()) "यहाँ टैप करके सेटिंग्स में API Key डालें" else "स्क्रीन कंट्रोल और वॉइस के लिए यहाँ टैप करें",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }

        // 3. Centerpiece Animated Glowing AI Voice Orb
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(26.dp),
            colors = CardDefaults.cardColors(containerColor = ObsidianCard),
            border = BorderStroke(1.dp, ObsidianBorder)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 22.dp, horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(164.dp)
                ) {
                    // Outer pulsing glow halo
                    Box(
                        modifier = Modifier
                            .size(156.dp)
                            .scale(if (isSessionActive) pulseScale else 1f)
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    colors = if (isSessionActive) {
                                        listOf(NeonCyan.copy(alpha = 0.35f), ElectricIndigo.copy(alpha = 0.08f), Color.Transparent)
                                    } else {
                                        listOf(ElectricIndigo.copy(alpha = 0.25f), Color.Transparent)
                                    }
                                )
                            )
                    )

                    // Core Interactive Orb
                    Box(
                        modifier = Modifier
                            .size(124.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    colors = when {
                                        isSessionActive && connState == LiveConnectionState.AI_SPEAKING ->
                                            listOf(NeonCyan, ElectricIndigo)
                                        isSessionActive ->
                                            listOf(BrandGreen, ElectricIndigo)
                                        else ->
                                            listOf(ElectricIndigo, Color(0xFF4338CA))
                                    }
                                )
                            )
                            .clickable { viewModel.startOrStopManualLive() }
                            .testTag("btn_voice_mic"),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = if (isSessionActive) Icons.Default.GraphicEq else Icons.Default.Mic,
                                contentDescription = "वॉइस शुरू करें",
                                tint = Color.White,
                                modifier = Modifier.size(44.dp)
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = if (isSessionActive) "लाइव चालू" else "बोलें",
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 14.sp
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = if (isSessionActive) "AI लगातार सुन रहा है • बंद करने के लिए टैप करें" else "बोलकर या नीचे लिखकर कोई भी काम करवाएँ",
                    color = TextMuted,
                    fontSize = 12.sp
                )

                // Active Session Quick Controls (Mute + Stop)
                if (isSessionActive) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { viewModel.toggleMicMute() },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isMicMuted) BrandAmberSoft else ObsidianCardAlt,
                                contentColor = if (isMicMuted) BrandAmber else TextPrimary
                            ),
                            modifier = Modifier.testTag("btn_toggle_mute")
                        ) {
                            Icon(
                                imageVector = if (isMicMuted) Icons.Default.MicOff else Icons.Default.Mic,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (isMicMuted) "माइक म्यूट है" else "माइक चालू", fontWeight = FontWeight.Bold)
                        }

                        Button(
                            onClick = { viewModel.emergencyStopAll() },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BrandRed,
                                contentColor = Color.White
                            ),
                            modifier = Modifier.testTag("btn_emergency_stop")
                        ) {
                            Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("बंद करें", fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
        }

        // 4. Direct Text Command Input Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = commandInput,
                onValueChange = { commandInput = it },
                placeholder = { Text("लिखकर काम दें (जैसे: Instagram खोलो)...", color = TextMuted, fontSize = 13.sp) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = ObsidianCard,
                    unfocusedContainerColor = ObsidianCard,
                    focusedBorderColor = ElectricIndigo,
                    unfocusedBorderColor = ObsidianBorder,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary
                ),
                modifier = Modifier
                    .weight(1f)
                    .testTag("input_text_command")
            )
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(ElectricIndigo)
                    .clickable {
                        if (commandInput.isNotBlank()) {
                            viewModel.sendTextCommand(commandInput)
                            commandInput = ""
                        }
                    }
                    .testTag("btn_send_command"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = "भेजें",
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        // 5. Live Conversation & Milestone Activity Feed
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = ObsidianCard),
            border = BorderStroke(1.dp, ObsidianBorder)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "लाइव गतिविधि और जवाब",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    if (feed.isNotEmpty()) {
                        IconButton(
                            onClick = { viewModel.clearLiveFeed() },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                Icons.Default.DeleteSweep,
                                contentDescription = "साफ़ करें",
                                tint = TextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                if (feed.isEmpty()) {
                    Text(
                        "जब आप बोलेंगे या कमांड लिखेंगे, तो AI के हर कदम (जैसे 'Instagram खोल रहा हूँ') और जवाब यहाँ लाइव दिखेंगे।",
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        feed.takeLast(20).forEach { item ->
                            FeedBubble(item)
                        }
                    }
                }
            }
        }

        // 6. Compact Mode 1 & Mode 2 Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ModeCompactCard(
                modifier = Modifier.weight(1f),
                title = "मोड 1: AI स्क्रीन",
                subtitle = "स्क्रीन देखकर खुद चलाए",
                checked = mode1,
                switchTag = "switch_mode1",
                onCheckedChange = { viewModel.setMode1(it) }
            )
            ModeCompactCard(
                modifier = Modifier.weight(1f),
                title = "मोड 2: ऑटो-अलाउ",
                subtitle = "सामान्य पॉपअप क्लिक",
                checked = mode2,
                switchTag = "switch_mode2",
                onCheckedChange = { viewModel.setMode2(it) }
            )
        }

        // 7. Night Scheduler Shortcut Card
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpenScheduler() },
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = ObsidianCard),
            border = BorderStroke(1.dp, ObsidianBorder)
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Schedule,
                    contentDescription = null,
                    tint = NeonCyan,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "24x7 ऑटो-शेड्यूलर",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Text(
                        if (queue.isEmpty()) "तय समय पर खुद जागकर काम पूरा करे" else "कतार में ${queue.size} काम प्रतीक्षारत",
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                }
                Text("खोलें →", color = NeonCyan, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun FeedBubble(item: AgentFeedItem) {
    val isUser = item.type == FeedItemType.USER_VOICE || item.type == FeedItemType.USER_TEXT
    val bgColor = when (item.type) {
        FeedItemType.USER_VOICE, FeedItemType.USER_TEXT -> ElectricIndigoSoft
        FeedItemType.AI_REPLY -> ObsidianCardAlt
        FeedItemType.ACTION_MILESTONE -> Color(0xFF0E293B)
        FeedItemType.SYSTEM_ALERT -> BrandRedSoft
    }
    val textColor = when (item.type) {
        FeedItemType.ACTION_MILESTONE -> NeonCyan
        FeedItemType.SYSTEM_ALERT -> Color(0xFFFECACA)
        else -> TextPrimary
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(bgColor)
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Text(text = item.text, color = textColor, fontSize = 13.sp)
            Text(text = item.timestamp, color = TextMuted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun ModeCompactCard(
    modifier: Modifier = Modifier,
    title: String,
    subtitle: String,
    checked: Boolean,
    switchTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = ObsidianCard),
        border = BorderStroke(1.dp, if (checked) ElectricIndigo.copy(alpha = 0.55f) else ObsidianBorder)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Switch(
                    checked = checked,
                    onCheckedChange = onCheckedChange,
                    modifier = Modifier.testTag(switchTag),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = ElectricIndigo
                    )
                )
            }
            Text(subtitle, color = TextMuted, fontSize = 11.sp)
        }
    }
}
