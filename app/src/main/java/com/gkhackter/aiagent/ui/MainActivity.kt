package com.gkhackter.aiagent.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gkhackter.aiagent.agent.JarvisVisualState
import com.gkhackter.aiagent.ui.screens.HomeScreen
import com.gkhackter.aiagent.ui.screens.OnboardingScreen
import com.gkhackter.aiagent.ui.screens.SchedulerScreen
import com.gkhackter.aiagent.ui.screens.SettingsScreen
import com.gkhackter.aiagent.ui.screens.SetupWizardScreen
import com.gkhackter.aiagent.ui.theme.BrandGreen
import com.gkhackter.aiagent.ui.theme.BrandRed
import com.gkhackter.aiagent.ui.theme.ElectricIndigoSoft
import com.gkhackter.aiagent.ui.theme.GkAiAgentTheme
import com.gkhackter.aiagent.ui.theme.JarvisBlue
import com.gkhackter.aiagent.ui.theme.JarvisCrimson
import com.gkhackter.aiagent.ui.theme.JarvisCyan
import com.gkhackter.aiagent.ui.theme.JarvisEmerald
import com.gkhackter.aiagent.ui.theme.JarvisGold
import com.gkhackter.aiagent.ui.theme.ObsidianBg
import com.gkhackter.aiagent.ui.theme.ObsidianBorder
import com.gkhackter.aiagent.ui.theme.ObsidianCard
import com.gkhackter.aiagent.ui.theme.ObsidianSurface
import com.gkhackter.aiagent.ui.theme.TextMuted
import com.gkhackter.aiagent.ui.theme.TextPrimary
import com.gkhackter.aiagent.ui.theme.TextSecondary

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val minimizeToHome: () -> Unit = {
            try {
                val moved = moveTaskToBack(true)
                if (!moved) {
                    startActivity(
                        Intent(Intent.ACTION_MAIN).apply {
                            addCategory(Intent.CATEGORY_HOME)
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        }
                    )
                }
            } catch (_: Throwable) {
            }
        }
        setContent {
            GkAiAgentTheme {
                GkAiAgentRoot(onMinimizeToHome = minimizeToHome)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GkAiAgentRoot(
    viewModel: MainViewModel = viewModel(),
    onMinimizeToHome: () -> Unit = {}
) {
    val onboardingDone by viewModel.onboardingDone.collectAsState()
    val visualState by viewModel.visualState.collectAsState()
    val appLanguage by viewModel.appLanguage.collectAsState()
    val chatSessions by viewModel.chatSessions.collectAsState()
    val activeChatId by viewModel.activeChatId.collectAsState()
    val mode1 by viewModel.mode1Enabled.collectAsState()
    val mode2 by viewModel.mode2Enabled.collectAsState()
    val wakeWordEnabled by viewModel.wakeWordEnabled.collectAsState()
    val isSilentLibrary by viewModel.isSilentLibraryMode.collectAsState()
    val isEn = appLanguage == "en"
    val lifecycleOwner = LocalLifecycleOwner.current

    var showHistorySheet by remember { mutableStateOf(false) }
    var showQuickControlsSheet by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (!onboardingDone) {
        OnboardingScreen(viewModel = viewModel)
        return
    }

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    val navItemColors = NavigationBarItemDefaults.colors(
        selectedIconColor = JarvisCyan,
        selectedTextColor = TextPrimary,
        indicatorColor = ElectricIndigoSoft,
        unselectedIconColor = TextMuted,
        unselectedTextColor = TextMuted
    )

    val statusDotColor = when (visualState) {
        JarvisVisualState.CONNECTED_LISTENING -> JarvisCyan
        JarvisVisualState.THINKING_ACTING -> JarvisGold
        JarvisVisualState.SPEAKING -> JarvisEmerald
        JarvisVisualState.TAMPER_ALERT -> JarvisCrimson
        JarvisVisualState.PAUSED_MUTED -> JarvisBlue
    }

    Scaffold(
        containerColor = ObsidianBg,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(
                        onClick = { showHistorySheet = true },
                        modifier = Modifier.testTag("btn_chat_history")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Menu,
                            contentDescription = if (isEn) "Chat History" else "चैट हिस्ट्री",
                            tint = TextPrimary
                        )
                    }
                },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "GK",
                            color = TextPrimary,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 20.sp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(statusDotColor)
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            viewModel.startNewChat()
                            selectedTab = 0
                        },
                        modifier = Modifier.testTag("btn_new_chat")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = if (isEn) "New Chat" else "नई चैट",
                            tint = TextPrimary
                        )
                    }
                    IconButton(
                        onClick = { showQuickControlsSheet = true },
                        modifier = Modifier.testTag("btn_quick_controls")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = if (isEn) "Controls" else "कंट्रोल",
                            tint = JarvisCyan
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = ObsidianBg,
                    titleContentColor = TextPrimary
                )
            )
        },
        bottomBar = {
            NavigationBar(containerColor = ObsidianSurface) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Home, contentDescription = "होम") },
                    label = { Text(if (isEn) "Home" else "होम") },
                    colors = navItemColors,
                    modifier = Modifier.testTag("nav_home")
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Schedule, contentDescription = "शेड्यूल") },
                    label = { Text(if (isEn) "Schedule" else "शेड्यूल") },
                    colors = navItemColors,
                    modifier = Modifier.testTag("nav_schedule")
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = {
                        selectedTab = 2
                        viewModel.refreshPermissions()
                    },
                    icon = { Icon(Icons.Default.VerifiedUser, contentDescription = "सेटअप") },
                    label = { Text(if (isEn) "Setup" else "सेटअप") },
                    colors = navItemColors,
                    modifier = Modifier.testTag("nav_setup")
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Default.Settings, contentDescription = "सेटिंग्स") },
                    label = { Text(if (isEn) "Settings" else "सेटिंग्स") },
                    colors = navItemColors,
                    modifier = Modifier.testTag("nav_settings")
                )
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding)) {
            when (selectedTab) {
                0 -> HomeScreen(
                    viewModel = viewModel,
                    onOpenScheduler = { selectedTab = 1 },
                    onOpenSetup = {
                        selectedTab = 2
                        viewModel.refreshPermissions()
                    },
                    onOpenSettings = { selectedTab = 3 },
                    onMinimizeToHome = onMinimizeToHome
                )
                1 -> SchedulerScreen(viewModel = viewModel)
                2 -> SetupWizardScreen(viewModel = viewModel)
                3 -> SettingsScreen(viewModel = viewModel)
            }
        }
    }

    // 1-Tap Quick Controls Bottom Sheet (keeps main Home screen pure & minimal like Gemini)
    if (showQuickControlsSheet) {
        val controlsSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showQuickControlsSheet = false },
            sheetState = controlsSheetState,
            containerColor = ObsidianSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isEn) "Quick Controls" else "क्विक कंट्रोल",
                        color = TextPrimary,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 18.sp
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ElectricIndigoSoft,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { viewModel.setAppLanguage(if (isEn) "hi" else "en") }
                    ) {
                        Text(
                            text = if (isEn) "EN • हिं" else "हिं • EN",
                            color = JarvisCyan,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }

                QuickControlRow(
                    title = if (isEn) "AI Control" else "AI कंट्रोल",
                    subtitle = if (isEn) "Voice & screen agent actions" else "आवाज़ और स्क्रीन से काम करे",
                    checked = mode1,
                    accent = JarvisBlue,
                    tag = "switch_mode1",
                    onCheckedChange = { viewModel.setMode1(it) }
                )
                QuickControlRow(
                    title = if (isEn) "Watchdog (0 API)" else "वॉचडॉग (बिना इंटरनेट)",
                    subtitle = if (isEn) "Auto-tap Allow / Permission prompts" else "अनुमति दें बटन अपने आप दबाए",
                    checked = mode2,
                    accent = BrandGreen,
                    tag = "switch_mode2",
                    onCheckedChange = { viewModel.setMode2(it) }
                )
                QuickControlRow(
                    title = if (isEn) "Jai Shri Ram Wake Word" else "जय श्री राम वेक वर्ड",
                    subtitle = if (isEn) "Say 'Jai Shri Ram' to start GK" else "'जय श्री राम' बोलने पर GK चालू हो",
                    checked = wakeWordEnabled,
                    accent = JarvisCyan,
                    tag = "switch_wake_word",
                    onCheckedChange = { viewModel.setWakeWordEnabled(it) }
                )
                QuickControlRow(
                    title = if (isEn) "Silent Mode" else "साइलेंट मोड",
                    subtitle = if (isEn) "Mute GK spoken replies" else "GK की आवाज़ बंद रखें (सिर्फ़ लिखकर दिखाए)",
                    checked = isSilentLibrary,
                    accent = JarvisGold,
                    tag = "switch_silent_mode",
                    onCheckedChange = { viewModel.setSilentLibraryMode(it) }
                )

                Button(
                    onClick = { showQuickControlsSheet = false },
                    colors = ButtonDefaults.buttonColors(containerColor = JarvisBlue),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 14.dp)
                        .testTag("btn_close_quick_controls")
                ) {
                    Text(
                        text = if (isEn) "Done" else "हो गया",
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }

    // Gemini-Style Chat History Bottom Sheet
    if (showHistorySheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showHistorySheet = false },
            sheetState = sheetState,
            containerColor = ObsidianSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isEn) "Chat History" else "चैट हिस्ट्री",
                        color = TextPrimary,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 18.sp
                    )
                    Button(
                        onClick = {
                            viewModel.startNewChat()
                            selectedTab = 0
                            showHistorySheet = false
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = JarvisBlue),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (isEn) "New Chat" else "नई चैट",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (isEn) {
                        "Tap any past chat to resume with its full saved history."
                    } else {
                        "किसी भी पुरानी चैट पर टैप करके उसकी पूरी हिस्ट्री और बातचीत देखें।"
                    },
                    color = TextSecondary,
                    fontSize = 12.sp
                )
                Spacer(modifier = Modifier.height(12.dp))
                if (chatSessions.isEmpty()) {
                    Text(
                        text = if (isEn) "No saved chats yet." else "अभी कोई पुरानी चैट सेव नहीं है।",
                        color = TextMuted,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = 20.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 380.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(chatSessions, key = { it.chatId }) { session ->
                            val isSelected = session.chatId == activeChatId
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isSelected) ElectricIndigoSoft else ObsidianCard,
                                border = BorderStroke(1.dp, if (isSelected) JarvisCyan else ObsidianBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        viewModel.openChatSession(session.chatId)
                                        selectedTab = 0
                                        showHistorySheet = false
                                    }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ChatBubbleOutline,
                                        contentDescription = null,
                                        tint = if (isSelected) JarvisCyan else TextMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = session.title,
                                            color = TextPrimary,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (session.compressedMemory.isNotBlank()) {
                                            Text(
                                                text = session.compressedMemory.lines().lastOrNull().orEmpty().take(55),
                                                color = TextMuted,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { viewModel.deleteChatSession(session.chatId) },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.DeleteOutline,
                                            contentDescription = "हटाएँ",
                                            tint = BrandRed.copy(alpha = 0.8f),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun QuickControlRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    accent: Color,
    tag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = ObsidianCard,
        border = BorderStroke(1.dp, if (checked) accent.copy(alpha = 0.6f) else ObsidianBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable { onCheckedChange(!checked) }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                Text(
                    text = title,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                Text(
                    text = subtitle,
                    color = TextSecondary,
                    fontSize = 11.5.sp
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.testTag(tag),
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = accent
                )
            )
        }
    }
}
