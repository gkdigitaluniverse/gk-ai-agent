package com.gkhackter.aiagent.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gkhackter.aiagent.service.ScreenCaptureService
import com.gkhackter.aiagent.ui.screens.HomeScreen
import com.gkhackter.aiagent.ui.screens.SchedulerScreen
import com.gkhackter.aiagent.ui.screens.ScriptsScreen
import com.gkhackter.aiagent.ui.screens.SettingsScreen
import com.gkhackter.aiagent.ui.screens.SetupScreen
import com.gkhackter.aiagent.ui.theme.AmoledBlack
import com.gkhackter.aiagent.ui.theme.GlassBorder
import com.gkhackter.aiagent.ui.theme.GlassCard
import com.gkhackter.aiagent.ui.theme.GlassSurface
import com.gkhackter.aiagent.ui.theme.GkAiAgentTheme
import com.gkhackter.aiagent.ui.theme.JarvisCrimson
import com.gkhackter.aiagent.ui.theme.JarvisCyan
import com.gkhackter.aiagent.ui.theme.TextMuted
import com.gkhackter.aiagent.ui.theme.TextPrimary
import com.gkhackter.aiagent.ui.theme.TextSecondary
import kotlinx.coroutines.launch

enum class GkV5Route(val label: String, val icon: ImageVector) {
    HOME("होम • लाइव GK", Icons.Default.Home),
    SCRIPTS("0-API माइक्रो-स्क्रिप्ट्स", Icons.Default.AutoFixHigh),
    SCHEDULER("शेड्यूल और 10-Hr टास्क", Icons.Default.Schedule),
    SETTINGS("सेटिंग्स", Icons.Default.Settings),
    SETUP("अनुमतियाँ और सेटअप", Icons.Default.VerifiedUser)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            GkAiAgentTheme {
                val vm: MainViewModel = viewModel()
                GkV5AppShell(viewModel = vm)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GkV5AppShell(viewModel: MainViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

    val onboardingCompleted by viewModel.onboardingCompleted.collectAsState()
    val chatSessions by viewModel.chatSessions.collectAsState()
    val activeChatId by viewModel.activeChatId.collectAsState()
    val liveScreenActive by viewModel.liveScreen1FpsActive.collectAsState()

    var currentRoute by remember { mutableStateOf(GkV5Route.HOME) }

    val runtimePermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshPermissions()
    }

    val requestRuntimePermissions: () -> Unit = {
        val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        runtimePermLauncher.launch(perms.toTypedArray())
    }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK && res.data != null) {
            ScreenCaptureService.startStream(ctx, res.resultCode, res.data!!)
        }
    }

    val toggleLiveScreen1Fps: () -> Unit = {
        if (liveScreenActive) {
            ScreenCaptureService.stopStream(ctx)
        } else {
            val mpm = ctx.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            mediaProjectionLauncher.launch(mpm.createScreenCaptureIntent())
        }
    }

    if (!onboardingCompleted) {
        SetupScreen(
            viewModel = viewModel,
            onRequestRuntimePermissions = requestRuntimePermissions,
            onDone = { currentRoute = GkV5Route.HOME }
        )
        return
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = GlassSurface,
                drawerContentColor = TextPrimary,
                modifier = Modifier.width(292.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 16.dp)
                ) {
                    Text(
                        text = "GK AI Agent v5.0",
                        color = JarvisCyan,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "3-Gear • 0-API Scripts • SoM • 1 FPS",
                        color = TextMuted,
                        fontSize = 11.5.sp
                    )
                    Spacer(modifier = Modifier.height(14.dp))

                    // New Chat Quick Action
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                viewModel.startFreshNewChat(resetUi = true)
                                currentRoute = GkV5Route.HOME
                                scope.launch { drawerState.close() }
                            },
                        shape = RoundedCornerShape(14.dp),
                        color = GlassCard,
                        border = BorderStroke(1.dp, GlassBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, tint = JarvisCyan, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("नई चैट शुरू करें", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Slide-out Drawer Navigation Items (Zero bottom bar clutter)
                    GkV5Route.entries.forEach { route ->
                        NavigationDrawerItem(
                            selected = currentRoute == route,
                            onClick = {
                                currentRoute = route
                                scope.launch { drawerState.close() }
                            },
                            icon = { Icon(route.icon, contentDescription = null, modifier = Modifier.size(20.dp)) },
                            label = { Text(route.label, fontSize = 13.5.sp) },
                            colors = NavigationDrawerItemDefaults.colors(
                                selectedContainerColor = JarvisCyan.copy(alpha = 0.14f),
                                selectedIconColor = JarvisCyan,
                                selectedTextColor = JarvisCyan,
                                unselectedContainerColor = Color.Transparent,
                                unselectedIconColor = TextSecondary,
                                unselectedTextColor = TextSecondary
                            )
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    Text("पिछली चैट्स", color = TextMuted, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(6.dp))

                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(chatSessions, key = { it.chatId }) { session ->
                            val selected = session.chatId == activeChatId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        if (selected) GlassCard else Color.Transparent,
                                        RoundedCornerShape(10.dp)
                                    )
                                    .clickable {
                                        viewModel.loadChatSession(session.chatId)
                                        currentRoute = GkV5Route.HOME
                                        scope.launch { drawerState.close() }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Default.ChatBubbleOutline,
                                    contentDescription = null,
                                    tint = if (selected) JarvisCyan else TextMuted,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = session.title,
                                    color = if (selected) TextPrimary else TextSecondary,
                                    fontSize = 12.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { viewModel.deleteChatSession(session.chatId) },
                                    modifier = Modifier.size(24.dp)
                                ) {
                                    Icon(
                                        Icons.Default.DeleteOutline,
                                        contentDescription = "Delete chat",
                                        tint = JarvisCrimson.copy(alpha = 0.8f),
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    ) {
        Scaffold(
            containerColor = AmoledBlack,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = AmoledBlack,
                        titleContentColor = TextPrimary,
                        navigationIconContentColor = TextPrimary
                    ),
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Default.Menu, contentDescription = "Menu")
                        }
                    },
                    title = {
                        Text(
                            text = currentRoute.label,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    actions = {
                        IconButton(onClick = {
                            viewModel.startFreshNewChat(resetUi = true)
                            currentRoute = GkV5Route.HOME
                        }) {
                            Icon(Icons.Default.Add, contentDescription = "New Chat", tint = JarvisCyan)
                        }
                    }
                )
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .background(AmoledBlack)
            ) {
                when (currentRoute) {
                    GkV5Route.HOME -> HomeScreen(
                        viewModel = viewModel,
                        onToggleLiveScreen1Fps = toggleLiveScreen1Fps
                    )
                    GkV5Route.SCRIPTS -> ScriptsScreen(viewModel = viewModel)
                    GkV5Route.SCHEDULER -> SchedulerScreen(viewModel = viewModel)
                    GkV5Route.SETTINGS -> SettingsScreen(viewModel = viewModel)
                    GkV5Route.SETUP -> SetupScreen(
                        viewModel = viewModel,
                        onRequestRuntimePermissions = requestRuntimePermissions
                    )
                }
            }
        }
    }
}
