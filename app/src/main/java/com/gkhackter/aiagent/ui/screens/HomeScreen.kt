package com.gkhackter.aiagent.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gkhackter.aiagent.agent.AgentFeedItem
import com.gkhackter.aiagent.agent.FeedItemType
import com.gkhackter.aiagent.agent.JarvisVisualState
import com.gkhackter.aiagent.agent.MissionStepUi
import com.gkhackter.aiagent.ui.MainViewModel
import com.gkhackter.aiagent.ui.theme.BrandAmber
import com.gkhackter.aiagent.ui.theme.BrandAmberSoft
import com.gkhackter.aiagent.ui.theme.BrandGreen
import com.gkhackter.aiagent.ui.theme.BrandGreenSoft
import com.gkhackter.aiagent.ui.theme.BrandRed
import com.gkhackter.aiagent.ui.theme.BrandRedSoft
import com.gkhackter.aiagent.ui.theme.ElectricIndigoSoft
import com.gkhackter.aiagent.ui.theme.GlassBorderHighlight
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
import com.gkhackter.aiagent.ui.theme.TextMuted
import com.gkhackter.aiagent.ui.theme.TextPrimary
import com.gkhackter.aiagent.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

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
    val activeModel by viewModel.activeModel.collectAsState()
    val activeKeyLabel by viewModel.activeKeyLabel.collectAsState()
    val isSessionActive by viewModel.isSessionActive.collectAsState()
    val isMicMuted by viewModel.isMicMuted.collectAsState()
    val isSilentLibrary by viewModel.isSilentLibraryMode.collectAsState()
    val isAntiTheft by viewModel.isAntiTheftEnabled.collectAsState()
    val audioAmplitude by viewModel.audioAmplitude.collectAsState()
    val missionSteps by viewModel.missionSteps.collectAsState()
    val feed by viewModel.liveFeed.collectAsState()
    val mode1 by viewModel.mode1Enabled.collectAsState()
    val mode2 by viewModel.mode2Enabled.collectAsState()
    val wakeWordEnabled by viewModel.wakeWordEnabled.collectAsState()
    val activeChatTitle by viewModel.activeChatTitle.collectAsState()
    val queue by viewModel.taskQueue.collectAsState()
    val perms by viewModel.permissions.collectAsState()
    val apiKey by viewModel.geminiApiKey.collectAsState()
    val appLanguage by viewModel.appLanguage.collectAsState()
    val isEn = appLanguage == "en"

    var commandInput by remember { mutableStateOf("") }
    val uiScope = rememberCoroutineScope()

    val (primaryAccent, secondaryAccent) = when (visualState) {
        JarvisVisualState.CONNECTED_LISTENING -> JarvisBlue to JarvisCyan
        JarvisVisualState.THINKING_ACTING -> JarvisPurple to JarvisGold
        JarvisVisualState.SPEAKING -> JarvisEmerald to JarvisCyan
        JarvisVisualState.TAMPER_ALERT -> JarvisCrimson to JarvisGold
        JarvisVisualState.PAUSED_MUTED -> JarvisBlue to JarvisSlate
    }

    val smoothAmp by animateFloatAsState(
        targetValue = if (isSessionActive) audioAmplitude else 0.08f,
        animationSpec = tween(90),
        label = "jarvis_amp"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "jarvis_orb_anim")
    val ringRotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (isSessionActive) 2200 else 6500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ring_rotation"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Setup / API Readiness Banner
        if (apiKey.isBlank() || !perms.coreLiveReady) {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = BrandAmberSoft),
                border = BorderStroke(1.dp, BrandAmber.copy(alpha = 0.55f))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = BrandAmber)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (apiKey.isBlank()) "Gemini API Key अभी सेव नहीं है" else "मुख्य अनुमतियाँ बाकी हैं (${perms.readyCount}/${perms.totalCount})",
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            fontSize = 14.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (apiKey.isBlank()) {
                            "GK शुरू करने के लिए सेटिंग्स में अपनी Gemini API Keys डालें।"
                        } else {
                            "Accessibility, Overlay और Mic चालू करें ताकि GK स्क्रीन के ऊपर नीले ऑर्ब के साथ काम कर सके।"
                        },
                        color = TextSecondary,
                        fontSize = 12.5.sp
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = if (apiKey.isBlank()) onOpenSettings else onOpenSetup,
                        colors = ButtonDefaults.buttonColors(containerColor = BrandAmber),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = if (apiKey.isBlank()) "सेटिंग्स खोलें" else "अनुमतियाँ चालू करें",
                            color = Color.Black,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // 2. Telemetry Status Bar + Active Chat Pill
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("card_live_status"),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = ObsidianCard),
            border = BorderStroke(
                1.dp,
                if (isSessionActive) secondaryAccent.copy(alpha = 0.65f) else ObsidianBorder
            )
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Box(
                            modifier = Modifier
                                .size(11.dp)
                                .clip(CircleShape)
                                .background(secondaryAccent)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = statusBanner,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                fontSize = 14.sp
                            )
                            val sub = buildString {
                                append("💬 $activeChatTitle")
                                if (activeModel.isNotBlank()) append(" • $activeModel")
                                if (activeKeyLabel.isNotBlank()) append(" • $activeKeyLabel")
                            }
                            Text(text = sub, color = TextMuted, fontSize = 11.sp)
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(
                            onClick = { viewModel.setSilentLibraryMode(!isSilentLibrary) },
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(if (isSilentLibrary) ElectricIndigoSoft else ObsidianCardAlt)
                        ) {
                            Icon(
                                imageVector = if (isSilentLibrary) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                                contentDescription = "लाइब्रेरी साइलेंट मोड",
                                tint = if (isSilentLibrary) JarvisCyan else TextPrimary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        if (isSessionActive) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (isMicMuted) BrandGreen else BrandRed,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { viewModel.toggleMicMute() }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isMicMuted) Icons.Default.Mic else Icons.Default.MicOff,
                                        contentDescription = "माइक चालू या बंद करें",
                                        tint = Color.White,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = if (isMicMuted) (if (isEn) "Turn Mic ON" else "माइक चालू करें") else (if (isEn) "Turn Mic OFF" else "माइक बंद करें"),
                                        color = Color.White,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                // Telemetry Badges Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSilentLibrary) ElectricIndigoSoft else ObsidianCardAlt
                    ) {
                        Text(
                            text = if (isSilentLibrary) "🔇 लाइब्रेरी साइलेंट" else "🔊 फुल लाउडस्पीकर",
                            color = if (isSilentLibrary) JarvisCyan else TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isAntiTheft) BrandGreenSoft else ObsidianCardAlt
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                Icons.Default.Shield,
                                contentDescription = null,
                                tint = if (isAntiTheft) JarvisEmerald else TextMuted,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (isAntiTheft) "एंटी-थेफ़्ट लॉक ऑन" else "एंटी-थेफ़्ट ऑफ़",
                                color = if (isAntiTheft) JarvisEmerald else TextMuted,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }

        // 3. Hero Live Audio Waveform GK Orb
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(26.dp),
            colors = CardDefaults.cardColors(containerColor = ObsidianCard),
            border = BorderStroke(1.dp, if (isSessionActive) GlassBorderHighlight else ObsidianBorder)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 22.dp, horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(188.dp)
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val baseR = size.minDimension * 0.34f

                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    secondaryAccent.copy(alpha = 0.28f + smoothAmp * 0.22f),
                                    Color.Transparent
                                ),
                                center = center,
                                radius = size.minDimension * (0.48f + smoothAmp * 0.08f)
                            ),
                            radius = size.minDimension * 0.50f,
                            center = center
                        )

                        val barCount = 24
                        for (i in 0 until barCount) {
                            val angleRad = (i * (360.0 / barCount) + ringRotation * 0.4) * PI / 180.0
                            val waveBoost = (0.35f + 0.65f * kotlin.math.abs(sin(angleRad * 3.0)).toFloat()) * smoothAmp
                            val inner = baseR + 10.dp.toPx()
                            val outer = inner + (6.dp.toPx() + 18.dp.toPx() * waveBoost)
                            val start = Offset(
                                center.x + (inner * cos(angleRad)).toFloat(),
                                center.y + (inner * sin(angleRad)).toFloat()
                            )
                            val end = Offset(
                                center.x + (outer * cos(angleRad)).toFloat(),
                                center.y + (outer * sin(angleRad)).toFloat()
                            )
                            drawLine(
                                color = if (i % 2 == 0) secondaryAccent.copy(alpha = 0.85f) else primaryAccent.copy(alpha = 0.65f),
                                start = start,
                                end = end,
                                strokeWidth = 3.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }

                        rotate(degrees = ringRotation, pivot = center) {
                            drawCircle(
                                brush = Brush.sweepGradient(
                                    colors = listOf(primaryAccent, secondaryAccent, Color.White, primaryAccent),
                                    center = center
                                ),
                                radius = baseR + 4.dp.toPx(),
                                center = center,
                                style = Stroke(width = 3.5.dp.toPx())
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(116.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    colors = if (isSessionActive) {
                                        listOf(BrandRed, Color(0xFF7F1D1D))
                                    } else {
                                        listOf(primaryAccent, Color(0xFF0A1633))
                                    }
                                )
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
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = if (isSessionActive) Icons.Default.Stop else Icons.Default.GraphicEq,
                                contentDescription = "GK शुरू या बंद करें",
                                tint = Color.White,
                                modifier = Modifier.size(38.dp)
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = if (isSessionActive) (if (isEn) "Stop GK" else "GK बंद करें") else (if (isEn) "Start GK" else "GK शुरू करें"),
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 13.sp
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = if (isSessionActive) {
                        if (isEn) "GK is live — continuous control until you tap Stop" else "GK सक्रिय है — जब तक आप बंद न करें, यह लगातार काम करता रहेगा"
                    } else {
                        if (isEn) "Tap to minimize and activate the floating GK Orb + RGB Glow" else "टैप करते ही ऐप मिनिमाइज़ होगा और स्क्रीन पर नीला GK ऑर्ब + RGB ग्लो चालू हो जाएगा"
                    },
                    color = TextSecondary,
                    fontSize = 12.5.sp,
                    textAlign = TextAlign.Center
                )
            }
        }

        // 4. Quick Text Command Input Bar
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = ObsidianCard),
            border = BorderStroke(1.dp, ObsidianBorder)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = commandInput,
                    onValueChange = { commandInput = it },
                    placeholder = {
                        Text(
                            if (isEn) "Type a command (e.g. Schedule YouTube research at 10 PM)" else "लिखकर काम दें (जैसे: रात 10 बजे का शेड्यूल सेट करो)",
                            color = TextMuted,
                            fontSize = 12.5.sp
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
                        unfocusedTextColor = TextPrimary
                    ),
                    shape = RoundedCornerShape(14.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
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
                        .size(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(JarvisBlue)
                        .testTag("btn_send_command")
                ) {
                    Icon(Icons.Default.Send, contentDescription = "भेजें", tint = Color.White)
                }
            }
        }

        // 5. Multi-Step Mission Timeline Card
        if (missionSteps.isNotEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = ObsidianCard),
                border = BorderStroke(1.dp, JarvisPurple.copy(alpha = 0.5f))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "सक्रिय मिशन टाइमलाइन (${missionSteps.count { it.status == "DONE" }}/${missionSteps.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = JarvisCyan
                    )
                    missionSteps.forEach { step ->
                        MissionStepRow(step)
                    }
                }
            }
        }

        // 6. Live Conversation & Chat Transcript Feed
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = ObsidianCard),
            border = BorderStroke(1.dp, ObsidianBorder)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isEn) "Live Chat & Activity" else "लाइव चैट और गतिविधि",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    if (feed.isNotEmpty()) {
                        Text(
                            text = if (isEn) "Clear" else "साफ़ करें",
                            color = JarvisCyan,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { viewModel.clearLiveFeed() }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                if (feed.isEmpty()) {
                    Text(
                        text = if (isEn) {
                            "Every live reply, action step, and saved chat transcript appears here."
                        } else {
                            "यहाँ GK के हर लाइव जवाब, एक्शन स्टेप्स और इस चैट की पूरी बातचीत दिखेगी।"
                        },
                        color = TextMuted,
                        fontSize = 13.sp
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        feed.takeLast(12).forEach { item ->
                            FeedBubble(item)
                        }
                    }
                }
            }
        }

        // 7. Independent Engines + Hands-Free "OK GK" Wake-Word
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = ObsidianCard),
            border = BorderStroke(1.dp, ObsidianBorder)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    if (isEn) "Independent Engines & Wake-Word" else "स्वतंत्र इंजन और 'OK GK' वेक-वर्ड",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (isEn) "Mode 1: GK Live AI Screen Control" else "मोड 1: GK लाइव AI स्क्रीन कंट्रोल",
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            fontSize = 14.sp
                        )
                        Text(
                            if (isEn) "Turn OFF to spend 0 API tokens while Watchdog runs alone" else "रात को 0 API खर्च के लिए इसे बंद रखकर सिर्फ़ वॉचडॉग चला सकते हैं",
                            fontSize = 12.sp,
                            color = TextMuted
                        )
                    }
                    Switch(
                        checked = mode1,
                        onCheckedChange = { viewModel.setMode1(it) },
                        modifier = Modifier.testTag("switch_mode1"),
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = JarvisBlue)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (mode2) BrandGreenSoft.copy(alpha = 0.55f) else ObsidianCardAlt,
                    border = BorderStroke(1.dp, if (mode2) BrandGreen.copy(alpha = 0.7f) else ObsidianBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isEn) "⚡ Gemini Permission Watchdog (0 API Cost)" else "⚡ Gemini परमिशन वॉचडॉग (0 API खर्च)",
                                fontWeight = FontWeight.ExtraBold,
                                color = if (mode2) JarvisEmerald else TextPrimary,
                                fontSize = 14.sp
                            )
                            Text(
                                text = if (mode2) {
                                    "चालू • 'Permission dein' / 'Zulassen' / 'Allow' अपने-आप दबाएगा (ऑफ़लाइन)"
                                } else {
                                    "बंद • बिना AI और बिना पैसे के Gemini परमिशन पॉपअप के लिए ऑन करें"
                                },
                                fontSize = 11.5.sp,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = mode2,
                            onCheckedChange = { viewModel.setMode2(it) },
                            modifier = Modifier.testTag("switch_mode2"),
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = BrandGreen)
                        )
                    }
                }
                // Phase 3: Hands-Free "OK GK" Background Wake-Word Toggle
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (wakeWordEnabled) ElectricIndigoSoft.copy(alpha = 0.55f) else ObsidianCardAlt,
                    border = BorderStroke(1.dp, if (wakeWordEnabled) JarvisCyan.copy(alpha = 0.7f) else ObsidianBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isEn) "🎙️ Hands-Free \"OK GK\" Wake-Word" else "🎙️ हैंड्स-फ़्री \"OK GK\" वेक-वर्ड",
                                fontWeight = FontWeight.ExtraBold,
                                color = if (wakeWordEnabled) JarvisCyan else TextPrimary,
                                fontSize = 14.sp
                            )
                            Text(
                                text = if (wakeWordEnabled) {
                                    if (isEn) "Listening • Wakes unlocked phone immediately; prompts to unlock if locked" else "सक्रिय • अनलॉक फ़ोन तुरंत जगाएगा; लॉक होने पर अनलॉक करने को बोलेगा"
                                } else {
                                    if (isEn) "Turn ON to wake GK hands-free by saying \"OK GK\"" else "\"OK GK\" बोलकर बिना छुए GK चालू करने के लिए ऑन करें"
                                },
                                fontSize = 11.5.sp,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = wakeWordEnabled,
                            onCheckedChange = { viewModel.setWakeWordEnabled(it) },
                            modifier = Modifier.testTag("switch_wake_word"),
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = JarvisCyan)
                        )
                    }
                }
            }
        }

        // 8. Scheduler Queue Quick Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = ObsidianCard),
            border = BorderStroke(1.dp, ObsidianBorder)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Schedule, contentDescription = null, tint = JarvisCyan, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("24×7 ऑटो-शेड्यूलर", fontWeight = FontWeight.Bold, color = TextPrimary, fontSize = 15.sp)
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (queue.isEmpty()) "कोई कार्य प्रतीक्षा में नहीं है" else "कतार में सक्रिय/प्रतीक्षारत: ${queue.size}",
                        color = TextMuted,
                        fontSize = 12.5.sp
                    )
                }
                OutlinedButton(
                    onClick = onOpenScheduler,
                    border = BorderStroke(1.dp, JarvisBlue),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("खोलें", color = JarvisCyan, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun MissionStepRow(step: MissionStepUi) {
    val (tint, badge) = when (step.status) {
        "DONE" -> JarvisEmerald to "✓"
        "IN_PROGRESS" -> JarvisGold to "●"
        "BLOCKED" -> JarvisCrimson to "!"
        else -> TextMuted to "○"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(ObsidianCardAlt)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = badge, color = tint, fontWeight = FontWeight.Black, fontSize = 14.sp)
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "${step.stepOrder}. ${step.instruction}",
                color = if (step.status == "DONE") TextMuted else TextPrimary,
                fontSize = 13.sp,
                fontWeight = if (step.status == "IN_PROGRESS") FontWeight.Bold else FontWeight.Normal
            )
            if (step.resultNote.isNotBlank()) {
                Text(text = step.resultNote, color = tint, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun FeedBubble(item: AgentFeedItem) {
    val (bg, border, label, labelColor) = when (item.type) {
        FeedItemType.USER_VOICE, FeedItemType.USER_TEXT -> Quad(
            ElectricIndigoSoft.copy(alpha = 0.7f),
            JarvisBlue.copy(alpha = 0.55f),
            "आप • ${item.timestamp}",
            JarvisCyan
        )
        FeedItemType.AI_REPLY -> Quad(
            BrandGreenSoft.copy(alpha = 0.6f),
            BrandGreen.copy(alpha = 0.45f),
            "GK • ${item.timestamp}",
            BrandGreen
        )
        FeedItemType.ACTION_MILESTONE -> Quad(
            ObsidianCardAlt,
            ObsidianBorder,
            "माइलस्टोन • ${item.timestamp}",
            TextMuted
        )
        FeedItemType.SYSTEM_ALERT -> Quad(
            BrandRedSoft.copy(alpha = 0.7f),
            BrandRed.copy(alpha = 0.55f),
            "अलर्ट • ${item.timestamp}",
            BrandAmber
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(14.dp))
            .padding(10.dp)
    ) {
        Text(text = label, color = labelColor, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Spacer(modifier = Modifier.height(3.dp))
        Text(text = item.text, color = TextPrimary, fontSize = 13.sp)
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
