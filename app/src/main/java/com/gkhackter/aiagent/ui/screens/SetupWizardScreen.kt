package com.gkhackter.aiagent.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.gkhackter.aiagent.ui.MainViewModel
import com.gkhackter.aiagent.ui.theme.BrandGreen
import com.gkhackter.aiagent.ui.theme.BrandGreenSoft
import com.gkhackter.aiagent.ui.theme.ElectricIndigo
import com.gkhackter.aiagent.ui.theme.NeonCyan
import com.gkhackter.aiagent.ui.theme.ObsidianBg
import com.gkhackter.aiagent.ui.theme.ObsidianBorder
import com.gkhackter.aiagent.ui.theme.ObsidianCard
import com.gkhackter.aiagent.ui.theme.TextMuted
import com.gkhackter.aiagent.ui.theme.TextPrimary

@Composable
fun SetupWizardScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val perms by viewModel.permissions.collectAsState()
    val blackOverlay by viewModel.blackOverlayEnabled.collectAsState()

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { viewModel.refreshPermissions() }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { viewModel.refreshPermissions() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = ObsidianCard),
            border = BorderStroke(1.dp, ObsidianBorder)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("सिस्टम परमिशन सेटअप", color = TextPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
                    Text(
                        "${perms.readyCount}/${perms.totalCount}",
                        color = if (perms.allReady) BrandGreen else NeonCyan,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp
                    )
                }
                LinearProgressIndicator(
                    progress = { perms.readyCount.toFloat() / perms.totalCount.toFloat() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(8.dp)),
                    color = if (perms.allReady) BrandGreen else ElectricIndigo,
                    trackColor = ObsidianBg
                )
                Text(
                    "नीचे हर बटन पर टैप करके सेटिंग चालू करें—वापस आने पर स्टेटस अपने-आप अपडेट होगा।",
                    color = TextMuted,
                    fontSize = 12.sp
                )
            }
        }

        PermissionRowCard(
            title = "1. स्क्रीन कंट्रोल (Accessibility)",
            subtitle = "ऐप खोलने, टैप व स्क्रॉल करने के लिए अनिवार्य",
            granted = perms.accessibilityEnabled,
            buttonTag = "btn_perm_accessibility",
            onGrant = {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
        )

        PermissionRowCard(
            title = "2. ऊपर दिखाने की अनुमति (Overlay)",
            subtitle = "अन्य ऐप्स के ऊपर फ्लोटिंग स्टेटस पिल के लिए",
            granted = perms.overlayEnabled,
            buttonTag = "btn_perm_overlay",
            onGrant = {
                runCatching {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:${context.packageName}")
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
        )

        PermissionRowCard(
            title = "3. माइक्रोफ़ोन अनुमति",
            subtitle = "लाइव वॉइस बातचीत के लिए",
            granted = perms.micEnabled,
            buttonTag = "btn_perm_mic",
            onGrant = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) }
        )

        PermissionRowCard(
            title = "4. नोटिफ़िकेशन अनुमति",
            subtitle = "लाइव स्टेटस व सुरक्षा अलर्ट दिखाने के लिए",
            granted = perms.notificationsEnabled,
            buttonTag = "btn_perm_notifications",
            onGrant = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        )

        PermissionRowCard(
            title = "5. सटीक अलार्म (Exact Alarm)",
            subtitle = "शेड्यूल्ड कार्य ठीक समय पर चलाने के लिए",
            granted = perms.exactAlarmEnabled,
            buttonTag = "btn_perm_alarm",
            onGrant = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
            }
        )

        PermissionRowCard(
            title = "6. बैटरी अनरिस्ट्रिक्टेड",
            subtitle = "बैकग्राउंड में एजेंट को बंद होने से बचाने के लिए",
            granted = perms.batteryUnrestricted,
            buttonTag = "btn_perm_battery",
            onGrant = {
                runCatching {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:${context.packageName}")
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
        )

        PermissionRowCard(
            title = "7. लॉक-स्क्रीन वेक (Full-Screen Intent)",
            subtitle = "रात के ऑटो-शेड्यूल के समय स्क्रीन जगाने के लिए",
            granted = perms.fullScreenIntentEnabled,
            buttonTag = "btn_perm_fsi",
            onGrant = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    runCatching {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                                Uri.parse("package:${context.packageName}")
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
            }
        )

        // Night-only Black Overlay toggle
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = ObsidianCard),
            border = BorderStroke(1.dp, ObsidianBorder)
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "0% ब्लैक ओवरले (केवल रात के शेड्यूल हेतु)",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Text(
                        "मैनुअल वॉइस सेशन में स्क्रीन काली नहीं होगी—सिर्फ़ शेड्यूल्ड कामों में बैटरी बचाएगा।",
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                }
                Switch(
                    checked = blackOverlay,
                    onCheckedChange = { viewModel.setBlackOverlayEnabled(it) },
                    modifier = Modifier.testTag("switch_black_overlay"),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = ElectricIndigo
                    )
                )
            }
        }

        OutlinedButton(
            onClick = { viewModel.refreshPermissions() },
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("btn_refresh_permissions"),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, ObsidianBorder)
        ) {
            Text("स्टेटस दोबारा जाँचें", color = NeonCyan, fontWeight = FontWeight.Bold)
        }
        Spacer(modifier = Modifier.height(14.dp))
    }
}

@Composable
private fun PermissionRowCard(
    title: String,
    subtitle: String,
    granted: Boolean,
    buttonTag: String,
    onGrant: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (granted) BrandGreenSoft.copy(alpha = 0.35f) else ObsidianCard
        ),
        border = BorderStroke(1.dp, if (granted) BrandGreen.copy(alpha = 0.5f) else ObsidianBorder)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (granted) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (granted) BrandGreen else TextMuted
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(subtitle, color = TextMuted, fontSize = 12.sp)
            }
            Spacer(modifier = Modifier.width(8.dp))
            if (granted) {
                Text("चालू ✓", color = BrandGreen, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            } else {
                Button(
                    onClick = onGrant,
                    modifier = Modifier.testTag(buttonTag),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
                ) {
                    Text("चालू करें", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
        }
    }
}
