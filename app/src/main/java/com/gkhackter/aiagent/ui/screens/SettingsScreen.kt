package com.gkhackter.aiagent.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gkhackter.aiagent.api.ApiKeyHealth
import com.gkhackter.aiagent.security.SecurePreferences
import com.gkhackter.aiagent.ui.MainViewModel
import com.gkhackter.aiagent.ui.theme.BrandAmber
import com.gkhackter.aiagent.ui.theme.BrandAmberSoft
import com.gkhackter.aiagent.ui.theme.BrandGreen
import com.gkhackter.aiagent.ui.theme.BrandGreenSoft
import com.gkhackter.aiagent.ui.theme.BrandRed
import com.gkhackter.aiagent.ui.theme.BrandRedSoft
import com.gkhackter.aiagent.ui.theme.ElectricIndigoSoft
import com.gkhackter.aiagent.ui.theme.JarvisBlue
import com.gkhackter.aiagent.ui.theme.JarvisCyan
import com.gkhackter.aiagent.ui.theme.JarvisEmerald
import com.gkhackter.aiagent.ui.theme.ObsidianBg
import com.gkhackter.aiagent.ui.theme.ObsidianBorder
import com.gkhackter.aiagent.ui.theme.ObsidianCard
import com.gkhackter.aiagent.ui.theme.ObsidianCardAlt
import com.gkhackter.aiagent.ui.theme.TextMuted
import com.gkhackter.aiagent.ui.theme.TextPrimary
import com.gkhackter.aiagent.ui.theme.TextSecondary

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(viewModel: MainViewModel) {
    val savedName by viewModel.userDisplayName.collectAsState()
    val savedApiKey by viewModel.geminiApiKey.collectAsState()
    val apiKeyStatuses by viewModel.apiKeyStatuses.collectAsState()
    val selectedVoice by viewModel.selectedVoiceName.collectAsState()
    val isSilentLibrary by viewModel.isSilentLibraryMode.collectAsState()
    val isAntiTheft by viewModel.isAntiTheftEnabled.collectAsState()
    val antiTheftSens by viewModel.antiTheftSensitivity.collectAsState()
    val savedSupaUrl by viewModel.supabaseUrl.collectAsState()
    val savedSupaAnon by viewModel.supabaseAnonKey.collectAsState()
    val savedLiveModels by viewModel.liveModelsCsv.collectAsState()
    val savedPlannerModels by viewModel.plannerModelsCsv.collectAsState()
    val apiTestMsg by viewModel.apiTestMessage.collectAsState()
    val bridgeTestMsg by viewModel.bridgeTestMessage.collectAsState()
    val memoryText by viewModel.memoryText.collectAsState()
    val autoClicks by viewModel.autoPermissionClicks.collectAsState()

    var name by remember(savedName) { mutableStateOf(savedName) }
    var apiKey by remember(savedApiKey) { mutableStateOf(savedApiKey) }
    var newKeyLabel by remember { mutableStateOf("") }
    var newKeyValue by remember { mutableStateOf("") }
    var supaUrl by remember(savedSupaUrl) { mutableStateOf(savedSupaUrl) }
    var supaAnon by remember(savedSupaAnon) { mutableStateOf(savedSupaAnon) }
    var liveModels by remember(savedLiveModels) { mutableStateOf(savedLiveModels) }
    var plannerModels by remember(savedPlannerModels) { mutableStateOf(savedPlannerModels) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = JarvisCyan,
        unfocusedBorderColor = ObsidianBorder,
        focusedTextColor = TextPrimary,
        unfocusedTextColor = TextPrimary,
        focusedLabelColor = JarvisCyan,
        unfocusedLabelColor = TextMuted
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Jarvis कमांड सेटिंग्स", style = MaterialTheme.typography.titleLarge, color = TextPrimary)

        // 1. Multi-Account API Key Pool Manager (3+ Subscription Keys)
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = ObsidianCard),
            border = BorderStroke(1.dp, JarvisBlue.copy(alpha = 0.5f))
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Key, contentDescription = null, tint = JarvisCyan, modifier = Modifier.size(19.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("मल्टी-अकाउंट API Key पूल (ऑटो-रोटेशन)", fontWeight = FontWeight.Bold, color = TextPrimary, fontSize = 15.sp)
                }
                Text(
                    text = "अपने 3 या अधिक सब्सक्रिप्शन अकाउंट्स की Keys जोड़ें—429 कोटा/लिमिट आने पर Jarvis अपने आप अगली Key पर स्विच हो जाएगा।",
                    fontSize = 12.sp,
                    color = TextSecondary
                )

                // Existing Pool Entries with Live Health Badges
                apiKeyStatuses.forEach { snap ->
                    val (badgeText, badgeBg, badgeFg) = when (snap.health) {
                        ApiKeyHealth.ACTIVE -> Triple("ACTIVE", BrandGreenSoft, JarvisEmerald)
                        ApiKeyHealth.READY -> Triple("READY", ElectricIndigoSoft, JarvisCyan)
                        ApiKeyHealth.COOLDOWN -> Triple("429 (${snap.cooldownRemainingSec}s)", BrandAmberSoft, BrandAmber)
                        ApiKeyHealth.AUTH_ERROR -> Triple("INVALID", BrandRedSoft, BrandRed)
                        ApiKeyHealth.DISABLED -> Triple("OFF", ObsidianCardAlt, TextMuted)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ObsidianCardAlt, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(snap.label, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text(snap.maskedSuffix, color = TextMuted, fontSize = 11.5.sp, fontFamily = FontFamily.Monospace)
                        }
                        Surface(shape = RoundedCornerShape(8.dp), color = badgeBg) {
                            Text(
                                text = badgeText,
                                color = badgeFg,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                        IconButton(onClick = { viewModel.removeApiKeyFromPool(snap.id) }) {
                            Icon(Icons.Default.Delete, contentDescription = "हटाएँ", tint = TextMuted, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                // Add Additional Subscription Key Row
                OutlinedTextField(
                    value = newKeyLabel,
                    onValueChange = { newKeyLabel = it },
                    label = { Text("नया अकाउंट नाम (जैसे: Account 2 / Account 3)") },
                    singleLine = true,
                    colors = fieldColors,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = newKeyValue,
                    onValueChange = { newKeyValue = it },
                    label = { Text("नई Gemini API Key पेस्ट करें") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    colors = fieldColors,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (newKeyValue.isNotBlank()) {
                                viewModel.addApiKeyToPool(newKeyLabel, newKeyValue)
                                newKeyLabel = ""
                                newKeyValue = ""
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = JarvisBlue),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("पूल में जोड़ें", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = { viewModel.testAllApiKeys() },
                        border = BorderStroke(1.dp, JarvisCyan),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("सभी Keys टेस्ट करें", color = JarvisCyan, fontWeight = FontWeight.Bold)
                    }
                }
                if (apiTestMsg.isNotBlank()) {
                    Text(apiTestMsg, color = BrandGreen, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                }
            }
        }

        // 2. Jarvis Voice & Library Silent Mode
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = ObsidianCard),
            border = BorderStroke(1.dp, ObsidianBorder)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.RecordVoiceOver, contentDescription = null, tint = JarvisCyan, modifier = Modifier.size(19.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Jarvis आवाज़ और लाइब्रेरी मोड", fontWeight = FontWeight.Bold, color = TextPrimary, fontSize = 15.sp)
                }
                Text("Gemini Live प्रीबिल्ट वॉइस चुनें (Charon डिफ़ॉल्ट Jarvis आवाज़ है):", fontSize = 12.sp, color = TextSecondary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecurePreferences.ALLOWED_VOICES.forEach { voice ->
                        FilterChip(
                            selected = selectedVoice == voice,
                            onClick = { viewModel.setSelectedVoice(voice) },
                            label = { Text(voice) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = JarvisBlue,
                                selectedLabelColor = Color.White,
                                containerColor = ObsidianCardAlt,
                                labelColor = TextSecondary
                            )
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("लाइब्रेरी / साइलेंट मोड", fontWeight = FontWeight.Bold, color = TextPrimary, fontSize = 14.sp)
                        Text(
                            "आवाज़ बंद रखकर सिर्फ़ फ़्लोटिंग कैप्शन पिल में लाइव जवाब देखें",
                            fontSize = 12.sp,
                            color = TextMuted
                        )
                    }
                    Switch(
                        checked = isSilentLibrary,
                        onCheckedChange = { viewModel.setSilentLibraryMode(it) },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = JarvisCyan)
                    )
                }
            }
        }

        // 3. Smart Anti-Theft / Human-Tamper Guard
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = ObsidianCard),
            border = BorderStroke(1.dp, BrandGreen.copy(alpha = 0.45f))
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.Shield, contentDescription = null, tint = JarvisEmerald, modifier = Modifier.size(19.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text("स्मार्ट एंटी-थेफ़्ट ऑटो-लॉक", fontWeight = FontWeight.Bold, color = TextPrimary, fontSize = 15.sp)
                            Text(
                                "शेड्यूल के समय कोई अनजान फ़ोन उठाए या स्क्रीन छुए तो तुरंत लॉक करे",
                                fontSize = 12.sp,
                                color = TextSecondary
                            )
                        }
                    }
                    Switch(
                        checked = isAntiTheft,
                        onCheckedChange = { viewModel.setAntiTheftEnabled(it) },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = JarvisEmerald)
                    )
                }
                if (isAntiTheft) {
                    Text("सेंसर सेंसिटिविटी:", fontSize = 12.sp, color = TextMuted)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("LOW" to "कम", "MEDIUM" to "मध्यम", "HIGH" to "तेज़").forEach { (code, label) ->
                            FilterChip(
                                selected = antiTheftSens == code,
                                onClick = { viewModel.setAntiTheftSensitivity(code) },
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = JarvisEmerald,
                                    selectedLabelColor = Color.Black,
                                    containerColor = ObsidianCardAlt,
                                    labelColor = TextSecondary
                                )
                            )
                        }
                    }
                }
                Surface(shape = RoundedCornerShape(10.dp), color = BrandGreenSoft) {
                    Text(
                        text = "🔒 UPI, बैंकिंग, OTP और पासवर्ड ऐप्स हमेशा हार्ड-ब्लॉक सुरक्षित हैं",
                        color = JarvisEmerald,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // 4. Primary Profile, Legacy Key & Model Failover Settings
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = ObsidianCard),
            border = BorderStroke(1.dp, ObsidianBorder)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("प्रोफ़ाइल, मुख्य Key और मॉडल फ़ेलओवर", fontWeight = FontWeight.Bold, color = TextPrimary)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("आपका कस्टम नाम (वॉइस अलर्ट के लिए)") },
                    singleLine = true,
                    colors = fieldColors,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("input_user_name")
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("प्राइमरी Gemini API Key") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    colors = fieldColors,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("input_api_key")
                )
                OutlinedTextField(
                    value = liveModels,
                    onValueChange = { liveModels = it },
                    label = { Text("Live मॉडल फ़ेलओवर चेन (CSV)") },
                    colors = fieldColors,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = plannerModels,
                    onValueChange = { plannerModels = it },
                    label = { Text("Planner/Flash-Lite मॉडल चेन (CSV)") },
                    colors = fieldColors,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { viewModel.saveSettings(name, apiKey, supaUrl, supaAnon, liveModels, plannerModels) },
                        colors = ButtonDefaults.buttonColors(containerColor = JarvisBlue),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("btn_save_settings")
                    ) {
                        Text("सेटिंग्स सेव करें", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = { viewModel.testGeminiApiKey(apiKey) },
                        border = BorderStroke(1.dp, JarvisCyan),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("टेस्ट करें", color = JarvisCyan, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // 5. Supabase Bridge
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = ObsidianCard),
            border = BorderStroke(1.dp, ObsidianBorder)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Supabase रिमोट ब्रिज (वैकल्पिक)", fontWeight = FontWeight.Bold, color = TextPrimary)
                OutlinedTextField(
                    value = supaUrl,
                    onValueChange = { supaUrl = it },
                    label = { Text("Supabase Project URL") },
                    singleLine = true,
                    colors = fieldColors,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = supaAnon,
                    onValueChange = { supaAnon = it },
                    label = { Text("Supabase Anon Key") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    colors = fieldColors,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = { viewModel.testSupabaseBridge() },
                    border = BorderStroke(1.dp, ObsidianBorder),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("btn_test_bridge")
                ) {
                    Text("ब्रिज टेस्ट करें", color = TextPrimary)
                }
                if (bridgeTestMsg.isNotBlank()) {
                    Text(bridgeTestMsg, color = TextSecondary, fontSize = 12.5.sp)
                }
            }
        }

        // 6. Mode 2 Counter & 3-Layer Memory Viewer
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = ObsidianCard),
            border = BorderStroke(1.dp, ObsidianBorder)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("मोड 2 ऑटो-परमिशन कुल क्लिक्स: $autoClicks", fontWeight = FontWeight.Bold, color = BrandGreen)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("3-लेयर स्थायी मेमोरी (memory.txt)", fontWeight = FontWeight.Bold, color = TextPrimary)
                    OutlinedButton(
                        onClick = { viewModel.clearMemory() },
                        border = BorderStroke(1.dp, BrandRed),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("btn_clear_memory")
                    ) {
                        Text("साफ़ करें", color = BrandRed, fontSize = 12.sp)
                    }
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ObsidianBg,
                    border = BorderStroke(1.dp, ObsidianBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = memoryText,
                        color = TextSecondary,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier
                            .padding(12.dp)
                            .testTag("memory_viewer_text")
                    )
                }
            }
        }
    }
}
