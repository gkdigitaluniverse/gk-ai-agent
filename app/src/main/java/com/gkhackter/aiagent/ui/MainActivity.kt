package com.gkhackter.aiagent.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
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
import com.gkhackter.aiagent.ui.theme.ElectricIndigoSoft
import com.gkhackter.aiagent.ui.theme.GkAiAgentTheme
import com.gkhackter.aiagent.ui.theme.JarvisBlue
import com.gkhackter.aiagent.ui.theme.JarvisCrimson
import com.gkhackter.aiagent.ui.theme.JarvisCyan
import com.gkhackter.aiagent.ui.theme.JarvisEmerald
import com.gkhackter.aiagent.ui.theme.JarvisGold
import com.gkhackter.aiagent.ui.theme.ObsidianBg
import com.gkhackter.aiagent.ui.theme.ObsidianSurface
import com.gkhackter.aiagent.ui.theme.TextMuted
import com.gkhackter.aiagent.ui.theme.TextPrimary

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
    val activeKeyLabel by viewModel.activeKeyLabel.collectAsState()
    val appLanguage by viewModel.appLanguage.collectAsState()
    val isEn = appLanguage == "en"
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
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "GK",
                            color = TextPrimary,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 19.sp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(statusDotColor)
                        )
                        if (activeKeyLabel.isNotBlank()) {
                            Spacer(modifier = Modifier.width(10.dp))
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = ElectricIndigoSoft.copy(alpha = 0.7f)
                            ) {
                                Text(
                                    text = activeKeyLabel.take(16),
                                    color = JarvisCyan,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                },
                actions = {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ElectricIndigoSoft,
                        modifier = Modifier
                            .padding(end = 12.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { viewModel.setAppLanguage(if (isEn) "hi" else "en") }
                    ) {
                        Text(
                            text = if (isEn) "EN • हिं" else "हिं • EN",
                            color = JarvisCyan,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = ObsidianSurface,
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
}
