package com.gkhackter.aiagent.ui.screens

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
fun HomeScreen(
    viewModel: MainViewModel,
    onOpenScheduler: () -> Unit
) {
    val isListening by viewModel.isListening.collectAsState()
    val mode1 by viewModel.mode1Enabled.collectAsState()
    val mode2 by viewModel.mode2Enabled.collectAsState()
    val blackOverlay by viewModel.blackOverlayEnabled.collectAsState()
    val queue by viewModel.taskQueue.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Card 1: Giant "बोलकर काम दें" Mic Button
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("mic_card")
                .clickable { viewModel.toggleVoiceListening() },
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (isListening) BrandGreen else BrandBlue
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp, horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.22f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Mic,
                        contentDescription = "बोलकर काम दें",
                        tint = Color.White,
                        modifier = Modifier.size(38.dp)
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = if (isListening) "सुन रहा हूँ... बोलिए" else "बोलकर काम दें",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (isListening) "बीच में टोकने (Barge-In) के लिए सीधे बोलें" else "1 टैप करें और हिंदी में अपना काम बताएँ",
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 13.sp
                )
            }
        }

        // Card 2: Mode 1 & Mode 2 Large ON/OFF Switches + 0% Black Overlay toggle
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                ModeSwitchRow(
                    title = "AI मोबाइल कंट्रोल (मोड 1)",
                    subtitle = "स्क्रीन देखकर काम पूरा करेगा (Gemini Live)",
                    checked = mode1,
                    testTag = "switch_mode1",
                    onCheckedChange = { viewModel.setMode1(it) }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                ModeSwitchRow(
                    title = "Gemini ऑटो-परमिशन (मोड 2)",
                    subtitle = "100% ऑफ़लाइन • 0 API खर्च • सुरक्षित लॉक",
                    checked = mode2,
                    testTag = "switch_mode2",
                    onCheckedChange = { viewModel.setMode2(it) }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                ModeSwitchRow(
                    title = "0% ब्राइटनेस ब्लैक ओवरले",
                    subtitle = "रात/स्कूल के समय AMOLED स्क्रीन सुरक्षित रखे",
                    checked = blackOverlay,
                    testTag = "switch_black_overlay",
                    onCheckedChange = { viewModel.setBlackOverlayEnabled(it) }
                )
            }
        }

        // Card 3: Scheduler Shortcut + Live FIFO Queue + Emergency Stop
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
                    Text(
                        text = "लाइव कार्य कतार (FIFO)",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Button(
                        onClick = onOpenScheduler,
                        modifier = Modifier.testTag("btn_open_scheduler"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BrandBlueSoft,
                            contentColor = BrandBlue
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("समय तय करें", fontWeight = FontWeight.Bold)
                    }
                }

                if (queue.isEmpty()) {
                    Text(
                        text = "कतार अभी खाली है। नया काम जोड़ने के लिए बोलें या समय तय करें।",
                        color = TextMuted,
                        fontSize = 13.sp
                    )
                } else {
                    queue.take(5).forEach { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFFF8FAFC))
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text(item.promptText.take(60), color = TextMuted, fontSize = 12.sp)
                            }
                            Text(
                                text = item.status,
                                color = if (item.status == "RUNNING") BrandGreen else BrandBlue,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 11.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(if (item.status == "RUNNING") BrandGreenSoft else BrandBlueSoft)
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                Button(
                    onClick = { viewModel.emergencyStopAll() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("btn_emergency_stop"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BrandRedSoft,
                        contentColor = BrandRed
                    ),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null)
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("लाल किल-स्विच: सब तुरंत बंद करें", fontWeight = FontWeight.ExtraBold)
                }
            }
        }
    }
}

@Composable
private fun ModeSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(subtitle, color = TextMuted, fontSize = 12.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = BrandGreen
            )
        )
    }
}
