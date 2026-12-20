package com.gkhackter.aiagent.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gkhackter.aiagent.agent.AgentFeedItem
import com.gkhackter.aiagent.agent.FeedItemType
import com.gkhackter.aiagent.agent.JarvisVisualState
import com.gkhackter.aiagent.ui.MainViewModel
import com.gkhackter.aiagent.ui.theme.BrandAmber
import com.gkhackter.aiagent.ui.theme.BrandAmberSoft
import com.gkhackter.aiagent.ui.theme.BrandGreen
import com.gkhackter.aiagent.ui.theme.BrandGreenSoft
import com.gkhackter.aiagent.ui.theme.BrandRed
import com.gkhackter.aiagent.ui.theme.BrandRedSoft
import com.gkhackter.aiagent.ui.theme.ElectricIndigoSoft
import com.gkhackter.aiagent.ui.theme.JarvisBlue
import com.gkhackter.aiagent.ui.theme.JarvisCrimson
import com.gkhackter.aiagent.ui.theme.JarvisCyan
import com.gkhackter.aiagent.ui.theme.JarvisEmerald
import com.gkhackter.aiagent.ui.theme.JarvisGold
import com.gkhackter.aiagent.ui.theme.JarvisPurple
import com.gkhackter.aiagent.ui.theme.JarvisSlate
import com.gkhackter.aiagent.ui.theme.ObsidianBg
import com.gkhackter.aiagent.ui.theme.ObsidianBorder
import com.gkhackter.aiagent.ui.theme.ObsidianCard
import com.gkhackter.aiagent.ui.theme.ObsidianCardAlt
import com.gkhackter.aiagent.ui.theme.ObsidianSurface
import com.gkhackter.aiagent.ui.theme.TextMuted
import com.gkhackter.aiagent.ui.theme.TextPrimary
import com.gkhackter.aiagent.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * GK v4.3 Ultra-Simple Gemini-Style Chat-First HomeScreen:
 * - Zero cluttered dashboard walls: full-screen conversation transcript front-and-center.
 * - Tapping any chat in Chat History immediately shows the ENTIRE prompt -> actions -> reply history.
 * - Compact 1-row quick toggles (AI, Watchdog, जय श्री राम) at the top.
 * - Fixed bottom composer bar with text input, send, and a big 1-tap Start/Stop Live Voice button.
 */
@Composable
fun HomeScreen(
    viewModel: MainViewModel,
    onOpenScheduler: () -> Unit,
    onOpenSetup: () -> Unit,
    onOpenSettings: () -> Unit,
    onMinimizeToHome: () -> Unit = {}
) {
    val visualState by viewModel.visualState.collectAsState()
    val statusBanner by viewModel.statusBanner.collectAsState()
    val isSessionActive by viewModel.isSessionActive.collectAsState()
    val isMicMuted by viewModel.isMicMuted.collectAsState()
    val isSilentLibrary by viewModel.isSilentLibraryMode.collectAsState()
    val audioAmplitude by viewModel.audioAmplitude.collectAsState()
    val missionSteps by viewModel.missionSteps.collectAsState()
    val feed by viewModel.liveFeed.collectAsState()
    val mode1 by viewModel.mode1Enabled.collectAsState()
    val mode2 by viewModel.mode2Enabled.collectAsState()
    val wakeWordEnabled by viewModel.wakeWordEnabled.collectAsState()
    val activeChatTitle by viewModel.activeChatTitle.collectAsState()
    val userName by viewModel.userDisplayName.collectAsState()
    val perms by viewModel.permissions.collectAsState()
    val apiKey by viewModel.geminiApiKey.collectAsState()
    val appLanguage by viewModel.appLanguage.collectAsState()
    val isEn = appLanguage == "en"

    var commandInput by remember { mutableStateOf("") }
    val uiScope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    LaunchedEffect(feed.size) {
        if (feed.isNotEmpty()) {
            listState.animateScrollToItem(feed.size - 1)
        }
    }

    val statusAccent = when (visualState) {
        JarvisVisualState.CONNECTED_LISTENING -> JarvisCyan
        JarvisVisualState.THINKING_ACTING -> JarvisGold
        JarvisVisualState.SPEAKING -> JarvisEmerald
        JarvisVisualState.TAMPER_ALERT -> JarvisCrimson
        JarvisVisualState.PAUSED_MUTED -> JarvisBlue
    }

    val smoothAmp by animateFloatAsState(
        targetValue = if (isSessionActive) (1f + audioAmplitude * 0.14f) else 1f,
        animationSpec = tween(100),
        label = "mic_pulse"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "welcome_glow")
    val idleGlow by infiniteTransition.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "idle_glow"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
    ) {
        // 1. Compact Slim Status Bar + Active Chat Header
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .testTag("card_live_status"),
            shape = RoundedCornerShape(16.dp),
            color = ObsidianCard,
            border = BorderStroke(1.dp, if (isSessionActive) statusAccent.copy(alpha = 0.65f) else ObsidianBorder)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(statusAccent)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = activeChatTitle,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = statusBanner,
                            color = if (isSessionActive) statusAccent else TextMuted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isSessionActive) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isMicMuted) BrandGreen else BrandRed,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { viewModel.toggleMicMute() }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            ) {
                                Icon(
                                    imageVector = if (isMicMuted) Icons.Default.Mic else Icons.Default.MicOff,
                                    contentDescription = "माइक चालू या बंद",
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (isMicMuted) (if (isEn) "Mic ON" else "माइक चालू") else (if (isEn) "Mic OFF" else "माइक बंद"),
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                    IconButton(
                        onClick = { viewModel.setSilentLibraryMode(!isSilentLibrary) },
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(if (isSilentLibrary) ElectricIndigoSoft else ObsidianCardAlt)
                    ) {
                        Icon(
                            imageVector = if (isSilentLibrary) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                            contentDescription = "साइलेंट मोड",
                            tint = if (isSilentLibrary) JarvisCyan else TextSecondary,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }
        }

        // 2. Always-Visible 3-Column Quick Toggle Pills (AI • Watchdog • जय श्री राम)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CompactEngineChip(
                label = if (isEn) "AI" else "AI कंट्रोल",
                checked = mode1,
                accentColor = JarvisBlue,
                tag = "switch_mode1",
                modifier = Modifier.weight(1f),
                onCheckedChange = { viewModel.setMode1(it) }
            )
            CompactEngineChip(
                label = if (isEn) "Watchdog" else "वॉचडॉग",
                checked = mode2,
                accentColor = BrandGreen,
                tag = "switch_mode2",
                modifier = Modifier.weight(1f),
                onCheckedChange = { viewModel.setMode2(it) }
            )
            CompactEngineChip(
                label = if (isEn) "Jai Shri Ram" else "जय श्री राम",
                checked = wakeWordEnabled,
                accentColor = JarvisCyan,
                tag = "switch_wake_word",
                modifier = Modifier.weight(1f),
                onCheckedChange = { viewModel.setWakeWordEnabled(it) }
            )
        }

        // 3. Compact Setup Warning Banner (shown ONLY when API key or core permissions missing)
        if (apiKey.isBlank() || !perms.coreLiveReady) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                shape = RoundedCornerShape(14.dp),
                color = BrandAmberSoft,
                border = BorderStroke(1.dp, BrandAmber.copy(alpha = 0.55f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            Icons.Default.Warning,
                            contentDescription = null,
                            tint = BrandAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (apiKey.isBlank()) {
                                if (isEn) "Add Gemini API Key in Settings" else "सेटिंग्स में Gemini API Key डालें"
                            } else {
                                if (isEn) "Enable permissions (${perms.readyCount}/${perms.totalCount})" else "अनुमतियाँ चालू करें (${perms.readyCount}/${perms.totalCount})"
                            },
                            color = TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Button(
                        onClick = if (apiKey.isBlank()) onOpenSettings else onOpenSetup,
                        colors = ButtonDefaults.buttonColors(containerColor = BrandAmber),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = if (apiKey.isBlank()) (if (isEn) "Settings" else "सेटिंग्स") else (if (isEn) "Setup" else "सेटअप"),
                            color = Color.Black,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.5.sp
                        )
                    }
                }
            }
        }

        // 4. Compact Mission Progress Strip (only if a multi-step plan is running)
        if (missionSteps.isNotEmpty()) {
            val doneCount = missionSteps.count { it.status == "DONE" }
            val current = missionSteps.firstOrNull { it.status == "IN_PROGRESS" }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                shape = RoundedCornerShape(12.dp),
                color = ObsidianCard,
                border = BorderStroke(1.dp, JarvisPurple.copy(alpha = 0.55f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "📋 $doneCount/${missionSteps.size}",
                        color = JarvisCyan,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 12.sp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = current?.instruction ?: missionSteps.last().instruction,
                        color = TextPrimary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // 5. FULL-SCREEN CHAT AREA (Gemini / ChatGPT style — shows ENTIRE chat history immediately!)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag("chat_transcript_area")
        ) {
            if (feed.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(84.dp)
                            .scale(idleGlow)
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    colors = listOf(JarvisBlue, Color(0xFF0C1A3D))
                                )
                            )
                            .border(2.dp, JarvisCyan.copy(alpha = 0.65f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.GraphicEq,
                            contentDescription = "GK",
                            tint = Color.White,
                            modifier = Modifier.size(40.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = if (isEn) "Hello $userName" else "नमस्ते $userName",
                        color = TextPrimary,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 22.sp,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (isEn) {
                            "Tap the blue Mic button to talk live, or type any task below."
                        } else {
                            "नीचे नीला माइक दबाकर बोलें, या कोई भी काम लिखकर भेजें।"
                        },
                        color = TextSecondary,
                        fontSize = 13.5.sp,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(22.dp))

                    val suggestions = if (isEn) {
                        listOf(
                            "🌐 Open Google Flow website",
                            "📸 Open Instagram & check my profile",
                            "🎥 Turn on Screen Recording"
                        )
                    } else {
                        listOf(
                            "🌐 Google Flow वेबसाइट खोलो",
                            "📸 इंस्टाग्राम खोलो और मेरी प्रोफ़ाइल चेक करो",
                            "🎥 स्क्रीन रिकॉर्डिंग चालू करो"
                        )
                    }
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        suggestions.forEach { prompt ->
                            val cleanPrompt = prompt.substringAfter(" ").trim()
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = ObsidianCard,
                                border = BorderStroke(1.dp, ObsidianBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        viewModel.sendTextCommand(cleanPrompt)
                                        if (perms.coreLiveReady && apiKey.isNotBlank()) {
                                            uiScope.launch {
                                                delay(220L)
                                                onMinimizeToHome()
                                            }
                                        }
                                    }
                            ) {
                                Text(
                                    text = prompt,
                                    color = TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp)
                                )
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("chat_messages_list"),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(feed, key = { it.id }) { item ->
                        GeminiStyleChatRow(item = item, isEn = isEn)
                    }
                }
            }
        }

        // 6. Fixed Bottom Gemini-Style Input + Big 1-Tap Live Voice Start/Stop Bar
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = ObsidianSurface,
            border = BorderStroke(1.dp, ObsidianBorder)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = commandInput,
                    onValueChange = { commandInput = it },
                    placeholder = {
                        Text(
                            if (isEn) "Ask GK anything..." else "GK से कुछ भी कहें या लिखें...",
                            color = TextMuted,
                            fontSize = 13.sp
                        )
                    },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("input_text_command"),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = JarvisCyan,
                        unfocusedBorderColor = ObsidianBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedContainerColor = ObsidianCard,
                        unfocusedContainerColor = ObsidianCard
                    ),
                    shape = RoundedCornerShape(24.dp)
                )

                Spacer(modifier = Modifier.width(6.dp))

                IconButton(
                    onClick = {
                        if (commandInput.isNotBlank()) {
                            viewModel.sendTextCommand(commandInput)
                            commandInput = ""
                            if (perms.coreLiveReady && apiKey.isNotBlank()) {
                                uiScope.launch {
                                    delay(220L)
                                    onMinimizeToHome()
                                }
                            }
                        }
                    },
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(if (commandInput.isNotBlank()) JarvisBlue else ObsidianCardAlt)
                        .testTag("btn_send_command")
                ) {
                    Icon(
                        imageVector = Icons.Default.Send,
                        contentDescription = "भेजें",
                        tint = if (commandInput.isNotBlank()) Color.White else TextMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))

                // Big 1-tap Live Voice Start / Stop Circle Button
                Box(
                    modifier = Modifier
                        .size(50.dp)
                        .scale(smoothAmp)
                        .clip(CircleShape)
                        .background(
                            if (isSessionActive) {
                                Brush.radialGradient(listOf(BrandRed, Color(0xFF991B1B)))
                            } else {
                                Brush.radialGradient(listOf(JarvisBlue, Color(0xFF1D4ED8)))
                            }
                        )
                        .border(1.5.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                        .clickable {
                            val started = viewModel.startOrStopManualLive()
                            if (started && perms.coreLiveReady && apiKey.isNotBlank()) {
                                uiScope.launch {
                                    delay(220L)
                                    onMinimizeToHome()
                                }
                            }
                        }
                        .testTag("btn_voice_mic"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isSessionActive) Icons.Default.Stop else Icons.Default.Mic,
                        contentDescription = if (isSessionActive) "GK बंद करें" else "GK शुरू करें",
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactEngineChip(
    label: String,
    checked: Boolean,
    accentColor: Color,
    tag: String,
    modifier: Modifier = Modifier,
    onCheckedChange: (Boolean) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (checked) accentColor.copy(alpha = 0.22f) else ObsidianCard,
        border = BorderStroke(1.dp, if (checked) accentColor.copy(alpha = 0.75f) else ObsidianBorder),
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable { onCheckedChange(!checked) }
            .testTag(tag)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 7.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (checked) accentColor else TextMuted)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                color = if (checked) TextPrimary else TextMuted,
                fontSize = 11.sp,
                fontWeight = if (checked) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun GeminiStyleChatRow(item: AgentFeedItem, isEn: Boolean) {
    when (item.type) {
        FeedItemType.USER_VOICE, FeedItemType.USER_TEXT -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Surface(
                    shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 4.dp),
                    color = JarvisBlue,
                    modifier = Modifier.widthIn(max = 300.dp)
                ) {
                    Column(modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp)) {
                        Text(
                            text = if (isEn) "You • ${item.timestamp}" else "आप • ${item.timestamp}",
                            color = Color.White.copy(alpha = 0.78f),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = item.text,
                            color = Color.White,
                            fontSize = 14.sp,
                            lineHeight = 19.sp
                        )
                    }
                }
            }
        }
        FeedItemType.AI_REPLY -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Start
            ) {
                Surface(
                    shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomEnd = 18.dp, bottomStart = 4.dp),
                    color = ObsidianCard,
                    border = BorderStroke(1.dp, JarvisEmerald.copy(alpha = 0.45f)),
                    modifier = Modifier.widthIn(max = 310.dp)
                ) {
                    Column(modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp)) {
                        Text(
                            text = "GK • ${item.timestamp}",
                            color = JarvisEmerald,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = item.text,
                            color = TextPrimary,
                            fontSize = 14.sp,
                            lineHeight = 19.sp
                        )
                    }
                }
            }
        }
        FeedItemType.ACTION_MILESTONE -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Start
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ObsidianCardAlt,
                    border = BorderStroke(1.dp, JarvisCyan.copy(alpha = 0.35f)),
                    modifier = Modifier.widthIn(max = 320.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = item.text,
                            color = JarvisCyan,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = item.timestamp,
                            color = TextMuted,
                            fontSize = 9.5.sp
                        )
                    }
                }
            }
        }
        FeedItemType.SYSTEM_ALERT -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = BrandRedSoft,
                    border = BorderStroke(1.dp, BrandRed.copy(alpha = 0.55f))
                ) {
                    Text(
                        text = "${item.text} (${item.timestamp})",
                        color = TextPrimary,
                        fontSize = 11.5.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}
