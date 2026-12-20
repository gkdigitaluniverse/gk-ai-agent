package com.gkhackter.aiagent.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gkhackter.aiagent.ui.MainViewModel
import com.gkhackter.aiagent.ui.theme.BrandGreen
import com.gkhackter.aiagent.ui.theme.BrandRed
import com.gkhackter.aiagent.ui.theme.BrandRedSoft
import com.gkhackter.aiagent.ui.theme.TextMuted

@Composable
fun SettingsScreen(viewModel: MainViewModel) {
    val savedName by viewModel.userDisplayName.collectAsState()
    val savedApiKey by viewModel.geminiApiKey.collectAsState()
    val savedSupaUrl by viewModel.supabaseUrl.collectAsState()
    val savedSupaKey by viewModel.supabaseAnonKey.collectAsState()
    val savedLiveModels by viewModel.liveModelsCsv.collectAsState()
    val savedPlannerModels by viewModel.plannerModelsCsv.collectAsState()
    val apiStatus by viewModel.apiTestMessage.collectAsState()
    val bridgeStatus by viewModel.bridgeTestMessage.collectAsState()
    val memoryText by viewModel.memoryText.collectAsState()
    val clicks by viewModel.autoPermissionClicks.collectAsState()

    var nameInput by remember(savedName) { mutableStateOf(savedName) }
    var apiKeyInput by remember(savedApiKey) { mutableStateOf(savedApiKey) }
    var supaUrlInput by remember(savedSupaUrl) { mutableStateOf(savedSupaUrl) }
    var supaKeyInput by remember(savedSupaKey) { mutableStateOf(savedSupaKey) }
    var liveModelsInput by remember(savedLiveModels) { mutableStateOf(savedLiveModels) }
    var plannerModelsInput by remember(savedPlannerModels) { mutableStateOf(savedPlannerModels) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Card 1: Name + Gemini API Key + Supabase Bridge
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("सुरक्षित सेटिंग्स (EncryptedStorage)", style = MaterialTheme.typography.titleMedium)

                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text("आपका नाम (ऑडियो अलर्ट के लिए)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("input_user_name")
                )

                OutlinedTextField(
                    value = apiKeyInput,
                    onValueChange = { apiKeyInput = it },
                    label = { Text("Google AI Studio Gemini API Key") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("input_api_key")
                )

                OutlinedTextField(
                    value = supaUrlInput,
                    onValueChange = { supaUrlInput = it },
                    label = { Text("Supabase Bridge URL (वैकल्पिक)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("input_supabase_url")
                )

                OutlinedTextField(
                    value = supaKeyInput,
                    onValueChange = { supaKeyInput = it },
                    label = { Text("Supabase Anon Key (वैकल्पिक)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("input_supabase_key")
                )

                OutlinedTextField(
                    value = liveModelsInput,
                    onValueChange = { liveModelsInput = it },
                    label = { Text("Live मॉडल फ़ेलओवर सूची (संपादन योग्य)") },
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = plannerModelsInput,
                    onValueChange = { plannerModelsInput = it },
                    label = { Text("Planner मॉडल फ़ेलओवर सूची") },
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { viewModel.testGeminiApiKey(apiKeyInput) },
                        modifier = Modifier.weight(1f).testTag("btn_test_api"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("API टेस्ट")
                    }
                    Button(
                        onClick = {
                            viewModel.saveSettings(
                                name = nameInput,
                                apiKey = apiKeyInput,
                                supabaseUrl = supaUrlInput,
                                supabaseAnonKey = supaKeyInput,
                                liveModels = liveModelsInput,
                                plannerModels = plannerModelsInput
                            )
                        },
                        modifier = Modifier.weight(1f).testTag("btn_save_settings"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("सेव करें", fontWeight = FontWeight.Bold)
                    }
                }

                if (apiStatus.isNotBlank()) {
                    Text(apiStatus, color = BrandGreen, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }

                OutlinedButton(
                    onClick = { viewModel.testSupabaseBridge() },
                    modifier = Modifier.fillMaxWidth().testTag("btn_test_bridge"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Supabase टू-वे ब्रिज टेस्ट करें")
                }
                if (bridgeStatus.isNotBlank()) {
                    Text(bridgeStatus, color = TextMuted, fontSize = 12.sp)
                }
            }
        }

        // Card 2: Mode 2 Offline Click Counter + memory.txt Viewer/Clearer
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("मोड 2 ऑटो-परमिशन क्लिक्स", fontWeight = FontWeight.Bold)
                    Text(
                        "$clicks बार",
                        fontWeight = FontWeight.ExtraBold,
                        color = BrandGreen,
                        fontSize = 16.sp
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("memory.txt लाइव व्यूअर", style = MaterialTheme.typography.titleMedium)
                    Button(
                        onClick = { viewModel.clearMemory() },
                        modifier = Modifier.testTag("btn_clear_memory"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BrandRedSoft,
                            contentColor = BrandRed
                        ),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("साफ़ करें", fontWeight = FontWeight.Bold)
                    }
                }

                Text(
                    text = memoryText,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = Color(0xFF86EFAC),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF0F172A))
                        .padding(12.dp)
                        .testTag("memory_viewer_text")
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}
