package com.gkhackter.aiagent.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gkhackter.aiagent.security.SecurePreferences
import com.gkhackter.aiagent.ui.MainViewModel
import com.gkhackter.aiagent.ui.theme.AmoledBlack
import com.gkhackter.aiagent.ui.theme.GlassBorder
import com.gkhackter.aiagent.ui.theme.GlassCard
import com.gkhackter.aiagent.ui.theme.GlassSurface
import com.gkhackter.aiagent.ui.theme.JarvisCrimson
import com.gkhackter.aiagent.ui.theme.JarvisCyan
import com.gkhackter.aiagent.ui.theme.JarvisEmerald
import com.gkhackter.aiagent.ui.theme.TextMuted
import com.gkhackter.aiagent.ui.theme.TextPrimary
import com.gkhackter.aiagent.ui.theme.TextSecondary

/**
 * GK v5.0 Step 5 — Clean Human-Friendly Settings Screen:
 * Simple everyday controls on top; raw 3-Gear model CSV and Supabase developer fields
 * neatly hidden inside an expandable "Advanced / Developer" section.
 */
@Composable
fun SettingsScreen(viewModel: MainViewModel) {
    val apiKeys by viewModel.apiKeyPool.collectAsState()
    val apiTestMsg by viewModel.apiTestStatus.collectAsState()
    val bridgeTestMsg by viewModel.bridgeTestStatus.collectAsState()
    val selectedVoice by viewModel.selectedVoiceName.collectAsState()
    val silentMode by viewModel.silentLibraryMode.collectAsState()
    val wakeWordEnabled by viewModel.wakeWordEnabled.collectAsState()
    val mode2Enabled by viewModel.mode2Enabled.collectAsState()
    val mode2NextStepEnabled by viewModel.mode2NextStepEnabled.collectAsState()
    val mode2AutoLockEnabled by viewModel.mode2AutoLockEnabled.collectAsState()
    val blackOverlay by viewModel.blackOverlayEnabled.collectAsState()
    val antiTheft by viewModel.antiTheftEnabled.collectAsState()
    val userName by viewModel.userDisplayName.collectAsState()

    val g1Init by viewModel.gear1ModelsCsv.collectAsState()
    val g2Init by viewModel.gear2ModelsCsv.collectAsState()
    val g3Init by viewModel.gear3LiveModelsCsv.collectAsState()
    val supaUrlInit by viewModel.supabaseUrl.collectAsState()
    val supaAnonInit by viewModel.supabaseAnon.collectAsState()
    val devIdInit by viewModel.bridgeDeviceId.collectAsState()

    var newKeyLabel by remember { mutableStateOf("") }
    var newKeyValue by remember { mutableStateOf("") }
    var displayNameEdit by remember(userName) { mutableStateOf(userName) }
    var showAdvanced by remember { mutableStateOf(false) }

    var g1Csv by remember(g1Init) { mutableStateOf(g1Init) }
    var g2Csv by remember(g2Init) { mutableStateOf(g2Init) }
    var g3Csv by remember(g3Init) { mutableStateOf(g3Init) }
    var supaUrl by remember(supaUrlInit) { mutableStateOf(supaUrlInit) }
    var supaAnon by remember(supaAnonInit) { mutableStateOf(supaAnonInit) }
    var devId by remember(devIdInit) { mutableStateOf(devIdInit) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(AmoledBlack)
            .padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(vertical = 12.dp)
    ) {
        // 1. Gemini API Key Pool + 3-Gear Auto-Verify
        item {
            SettingsGlassCard(title = "Gemini API Keys और 3-Gear Auto-Verify") {
                apiKeys.forEach { entry ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(entry.label, color = TextPrimary, fontWeight = FontWeight.Medium, fontSize = 13.5.sp)
                            Text("••••${entry.apiKey.takeLast(6)}", color = TextMuted, fontSize = 11.5.sp)
                        }
                        Switch(
                            checked = entry.enabled,
                            onCheckedChange = { viewModel.setApiKeyEnabled(entry.id, it) }
                        )
                        IconButton(onClick = { viewModel.removeApiKeyFromPool(entry.id) }) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Remove", tint = JarvisCrimson)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedTextField(
                    value = newKeyLabel,
                    onValueChange = { newKeyLabel = it },
                    label = { Text("अकाउंट नाम (जैसे: मुख्य)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedTextField(
                    value = newKeyValue,
                    onValueChange = { newKeyValue = it },
                    label = { Text("Gemini API Key पेस्ट करें") },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            viewModel.addApiKeyToPool(newKeyLabel, newKeyValue)
                            newKeyLabel = ""
                            newKeyValue = ""
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = JarvisCyan, contentColor = AmoledBlack),
                        shape = RoundedCornerShape(50)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Key जोड़ें", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                    }
                    OutlinedButton(
                        onClick = { viewModel.testAndAutoVerifyModels() },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, JarvisEmerald)
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = JarvisEmerald, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Auto-Verify", color = JarvisEmerald, fontSize = 12.5.sp)
                    }
                }
                if (apiTestMsg.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(apiTestMsg, color = JarvisEmerald, fontSize = 12.sp)
                }
            }
        }

        // 2. Everyday Human-Friendly Controls
        item {
            SettingsGlassCard(title = "स्मार्ट असिस्टेंट और सुरक्षा") {
                SettingToggleRow(
                    title = "\"जय श्री राम\" वेक-वर्ड",
                    subtitle = "बैकग्राउंड में हैंड्स-फ़्री लाइव सेशन शुरू करें",
                    checked = wakeWordEnabled,
                    onCheckedChange = { viewModel.setWakeWordEnabled(it) }
                )
                SettingToggleRow(
                    title = "Mode 2 ऑफ़लाइन 'अनुमति दें' Watchdog",
                    subtitle = "केवल गोल घेरा चालू होने पर Gemini सुरक्षा कार्ड पर 0-API क्लिक",
                    checked = mode2Enabled,
                    onCheckedChange = { viewModel.setMode2Enabled(it) }
                )
                SettingToggleRow(
                    title = "Auto Next Step रिले (लूप-प्रूफ़, 0 API)",
                    subtitle = "ट्रिगर: 'जय राम जी की नेक्स्ट स्टेप भेजो' → भेजता है: 'अगला स्टेप शुरू करो'",
                    checked = mode2NextStepEnabled,
                    onCheckedChange = { viewModel.setMode2NextStepEnabled(it) }
                )
                SettingToggleRow(
                    title = "ऑटो-लॉक (सभी स्टेप पूरे होने पर)",
                    subtitle = "ट्रिगर: 'जय राम जी की सभी स्टेप पूरे हुए मोबाइल को लॉक करो' (बैटरी सुरक्षित)",
                    checked = mode2AutoLockEnabled,
                    onCheckedChange = { viewModel.setMode2AutoLockEnabled(it) }
                )
                SettingToggleRow(
                    title = "साइलेंट लाइब्रेरी मोड",
                    subtitle = "वॉइस बंद रखकर केवल टेक्स्ट रिप्लाई",
                    checked = silentMode,
                    onCheckedChange = { viewModel.toggleSilentLibraryMode(it) }
                )
                SettingToggleRow(
                    title = "AMOLED ब्लैक ओवरले (शेड्यूल)",
                    subtitle = "बैकग्राउंड टास्क के समय बैटरी बचाएँ",
                    checked = blackOverlay,
                    onCheckedChange = { viewModel.setBlackOverlayEnabled(it) }
                )
                SettingToggleRow(
                    title = "एंटी-थेफ्ट टैम्पर गार्ड",
                    subtitle = "अनधिकृत स्पर्श पर ऑटो-लॉक",
                    checked = antiTheft,
                    onCheckedChange = { viewModel.setAntiTheftEnabled(it) }
                )
            }
        }

        // 3. Voice & Profile
        item {
            SettingsGlassCard(title = "आवाज़ और प्रोफ़ाइल") {
                OutlinedTextField(
                    value = displayNameEdit,
                    onValueChange = {
                        displayNameEdit = it
                        viewModel.setUserDisplayName(it)
                    },
                    label = { Text("आपका नाम") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text("GK की आवाज़ चुनें", color = TextSecondary, fontSize = 12.5.sp)
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SecurePreferences.ALLOWED_VOICES.forEach { voice ->
                        FilterChip(
                            selected = selectedVoice == voice,
                            onClick = { viewModel.setVoiceName(voice) },
                            label = { Text(voice, fontSize = 11.5.sp) }
                        )
                    }
                }
            }
        }

        // 4. Hidden Expandable Advanced / Developer Section
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = GlassSurface,
                border = BorderStroke(1.dp, GlassBorder)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showAdvanced = !showAdvanced },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Advanced / Developer", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp)
                            Text("3-Gear Model Chains (Zero 2.5) और Supabase Bridge", color = TextMuted, fontSize = 11.5.sp)
                        }
                        Icon(
                            imageVector = if (showAdvanced) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = JarvisCyan
                        )
                    }

                    AnimatedVisibility(visible = showAdvanced) {
                        Column(
                            modifier = Modifier.padding(top = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = g1Csv,
                                onValueChange = { g1Csv = it },
                                label = { Text("Gear 1 (Fast Clicker, Thinking OFF)") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = g2Csv,
                                onValueChange = { g2Csv = it },
                                label = { Text("Gear 2 (Deep Coder, Thinking ON)") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = g3Csv,
                                onValueChange = { g3Csv = it },
                                label = { Text("Gear 3 (Live Voice Companion)") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = supaUrl,
                                onValueChange = { supaUrl = it },
                                label = { Text("Supabase Bridge URL") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = supaAnon,
                                onValueChange = { supaAnon = it },
                                label = { Text("Supabase Anon Key") },
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = devId,
                                onValueChange = { devId = it },
                                label = { Text("Bridge Device ID") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        viewModel.saveAdvancedSettings(g1Csv, g2Csv, g3Csv, supaUrl, supaAnon, devId)
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = JarvisCyan, contentColor = AmoledBlack),
                                    shape = RoundedCornerShape(50)
                                ) {
                                    Text("एडवांस्ड सेव करें", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                                }
                                OutlinedButton(
                                    onClick = { viewModel.testSupabaseBridge() },
                                    shape = RoundedCornerShape(50)
                                ) {
                                    Text("Bridge टेस्ट", fontSize = 12.5.sp)
                                }
                            }
                            if (bridgeTestMsg.isNotBlank()) {
                                Text(bridgeTestMsg, color = TextSecondary, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsGlassCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = GlassCard,
        border = BorderStroke(1.dp, GlassBorder)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(title, color = JarvisCyan, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = TextMuted, fontSize = 11.5.sp)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
