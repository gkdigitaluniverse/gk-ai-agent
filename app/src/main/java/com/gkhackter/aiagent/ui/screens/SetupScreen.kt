package com.gkhackter.aiagent.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gkhackter.aiagent.ui.MainViewModel
import com.gkhackter.aiagent.ui.theme.AmoledBlack
import com.gkhackter.aiagent.ui.theme.GlassBorder
import com.gkhackter.aiagent.ui.theme.GlassCard
import com.gkhackter.aiagent.ui.theme.JarvisCyan
import com.gkhackter.aiagent.ui.theme.JarvisEmerald
import com.gkhackter.aiagent.ui.theme.JarvisGold
import com.gkhackter.aiagent.ui.theme.TextMuted
import com.gkhackter.aiagent.ui.theme.TextPrimary

/**
 * GK v5.0 Unified Permissions & Setup Screen (replaces legacy duplicate Onboarding + SetupWizard).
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

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(AmoledBlack)
            .padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(vertical = 14.dp)
    ) {
        item {
            Text("GK v5.0 अनुमतियाँ और सेटअप", color = TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "तैयार अनुमतियाँ: ${perms.readyCount} / 6 — बेहतर 24×7 ऑटोमेशन के लिए सभी चालू करें।",
                color = TextMuted,
                fontSize = 12.5.sp
            )
        }

        item {
            PermissionRowCard(
                title = "Accessibility Service",
                subtitle = "स्क्रीन पढ़ने, 0-API माइक्रो-स्क्रिप्ट और क्लिक करने के लिए",
                granted = perms.accessibilityEnabled,
                onAction = { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            )
        }

        item {
            PermissionRowCard(
                title = "Display Over Other Apps (Overlay)",
                subtitle = "फ्लोटिंग कंट्रोल और AMOLED ब्लैक कवर के लिए",
                granted = perms.overlayEnabled,
                onAction = {
                    val i = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                    ctx.startActivity(i)
                }
            )
        }

        item {
            PermissionRowCard(
                title = "Microphone & Notifications",
                subtitle = "लाइव वॉइस और \"जय श्री राम\" वेक-वर्ड के लिए",
                granted = perms.micEnabled && perms.notificationsEnabled,
                onAction = onRequestRuntimePermissions
            )
        }

        item {
            PermissionRowCard(
                title = "Exact Alarms (24×7 शेड्यूल)",
                subtitle = "सटीक समय पर डेली टास्क चलाने के लिए",
                granted = perms.exactAlarmEnabled,
                onAction = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        ctx.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM))
                    }
                }
            )
        }

        item {
            PermissionRowCard(
                title = "Battery Optimization Unrestricted",
                subtitle = "10-घंटे के बैकग्राउंड टास्क बिना रुके चलाने के लिए",
                granted = perms.batteryUnrestricted,
                onAction = {
                    val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))
                    ctx.startActivity(i)
                }
            )
        }

        item {
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = { viewModel.refreshPermissions() },
                    shape = RoundedCornerShape(50)
                ) {
                    Text("रिफ्रेश करें")
                }
                if (onDone != null) {
                    Button(
                        onClick = {
                            viewModel.completeOnboarding()
                            onDone()
                        },
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(containerColor = JarvisCyan, contentColor = AmoledBlack)
                    ) {
                        Text("GK v5.0 शुरू करें", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionRowCard(
    title: String,
    subtitle: String,
    granted: Boolean,
    onAction: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = GlassCard,
        border = BorderStroke(1.dp, if (granted) JarvisEmerald.copy(alpha = 0.45f) else GlassBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                Text(title, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(subtitle, color = TextMuted, fontSize = 11.5.sp)
            }
            if (granted) {
                Text("सक्रिय", color = JarvisEmerald, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
            } else {
                Button(
                    onClick = onAction,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = JarvisGold, contentColor = AmoledBlack),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("चालू करें", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
        }
    }
}
