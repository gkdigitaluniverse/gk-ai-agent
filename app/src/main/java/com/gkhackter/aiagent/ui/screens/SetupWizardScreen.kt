package com.gkhackter.aiagent.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gkhackter.aiagent.ui.MainViewModel
import com.gkhackter.aiagent.ui.theme.BrandBlue
import com.gkhackter.aiagent.ui.theme.BrandBlueSoft
import com.gkhackter.aiagent.ui.theme.BrandGreen
import com.gkhackter.aiagent.ui.theme.BrandGreenSoft
import com.gkhackter.aiagent.ui.theme.BrandRed
import com.gkhackter.aiagent.ui.theme.BrandRedSoft
import com.gkhackter.aiagent.ui.theme.TextMuted

@Composable
fun SetupWizardScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    val perms by viewModel.permissions.collectAsState()

    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshPermissions()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = BrandBlueSoft)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    "1-टैप आसान सेटअप विज़ार्ड",
                    fontWeight = FontWeight.ExtraBold,
                    color = BrandBlue,
                    fontSize = 17.sp
                )
                Text(
                    "लाल निशान पर टैप करें—सीधे सही Android सेटिंग खुलेगी। चालू होते ही यह हरा टिक (✓) बन जाएगा।",
                    fontSize = 13.sp,
                    color = Color(0xFF1E3A8A)
                )
            }
        }

        TrafficLightPermCard(
            title = "1. स्क्रीन कंट्रोल (Accessibility)",
            subtitle = "स्क्रीन पढ़ने, ऑटो-परमिशन और ऑटो-स्लीप के लिए",
            granted = perms.accessibilityEnabled,
            testTag = "perm_accessibility"
        ) {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }

        TrafficLightPermCard(
            title = "2. ब्लैक ओवरले (Display Over Apps)",
            subtitle = "0% ब्राइटनेस स्क्रीन और 3-रंग फ्लोटिंग किल-स्विच के लिए",
            granted = perms.overlayEnabled,
            testTag = "perm_overlay"
        ) {
            runCatching {
                val i = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                )
                context.startActivity(i)
            }
        }

        TrafficLightPermCard(
            title = "3. माइक अनुमति (Microphone)",
            subtitle = "बोलकर काम देने और Barge-In के लिए",
            granted = perms.micEnabled,
            testTag = "perm_mic"
        ) {
            micLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }

        TrafficLightPermCard(
            title = "4. सटीक समय (Exact Alarm)",
            subtitle = "स्कूल या रात के ठीक समय पर खुद जागने के लिए",
            granted = perms.exactAlarmEnabled,
            testTag = "perm_alarm"
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching {
                    context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM))
                }
            }
        }

        TrafficLightPermCard(
            title = "5. बैटरी बिना रोक + फुल स्क्रीन अलर्ट",
            subtitle = "12 घंटे बिना रुके चलने और लॉक स्क्रीन जगाने के लिए",
            granted = perms.batteryUnrestricted && perms.fullScreenIntentEnabled,
            testTag = "perm_battery"
        ) {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Android 13–16 Restricted Settings गाइड", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(
                    "यदि Accessibility ग्रे दिखे: पहले उसे चालू करने की कोशिश करें → फिर Settings > Apps > See all apps > GK AI एजेंट > ऊपर तीन डॉट (⋮) > Allow restricted settings चालू करें → वापस Accessibility ON करें।",
                    color = TextMuted,
                    fontSize = 12.sp
                )
            }
        }

        Button(
            onClick = { viewModel.refreshPermissions() },
            modifier = Modifier.fillMaxWidth().testTag("btn_refresh_perms"),
            shape = RoundedCornerShape(14.dp)
        ) {
            Text("सभी अनुमतियाँ दोबारा जाँचें", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun TrafficLightPermCard(
    title: String,
    subtitle: String,
    granted: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
            .clickable { onClick() },
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (granted) BrandGreenSoft else Color.White
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(subtitle, color = TextMuted, fontSize = 12.sp)
            }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(if (granted) BrandGreen else BrandRedSoft),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (granted) "✓" else "!",
                    color = if (granted) Color.White else BrandRed,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 16.sp
                )
            }
        }
    }
}
