package com.gkhackter.aiagent.ui.screens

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gkhackter.aiagent.data.RecurrenceType
import com.gkhackter.aiagent.ui.MainViewModel
import com.gkhackter.aiagent.ui.theme.BrandRed
import com.gkhackter.aiagent.ui.theme.TextMuted

@Composable
fun SchedulerScreen(viewModel: MainViewModel) {
    val schedules by viewModel.schedules.collectAsState()
    var selectedRecurrence by remember { mutableStateOf(RecurrenceType.DAILY) }
    var titleText by remember { mutableStateOf("") }
    var promptText by remember { mutableStateOf("") }
    var hour by remember { mutableIntStateOf(7) }
    var minute by remember { mutableIntStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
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
                Text("नया समय तय करें", style = MaterialTheme.typography.titleMedium)
                Text(
                    "नियम: पुराना काम चलते समय नया काम उसे नहीं काटेगा—बल्कि FIFO कतार में इंतज़ार करेगा।",
                    color = TextMuted,
                    fontSize = 12.sp
                )

                // 4 simple chips: सिर्फ़ एक बार, हर रोज़, हर सप्ताह, हर महीने
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedRecurrence == RecurrenceType.ONCE,
                        onClick = { selectedRecurrence = RecurrenceType.ONCE },
                        label = { Text("सिर्फ़ एक बार") },
                        modifier = Modifier.weight(1f).testTag("chip_once")
                    )
                    FilterChip(
                        selected = selectedRecurrence == RecurrenceType.DAILY,
                        onClick = { selectedRecurrence = RecurrenceType.DAILY },
                        label = { Text("हर रोज़") },
                        modifier = Modifier.weight(1f).testTag("chip_daily")
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedRecurrence == RecurrenceType.WEEKLY,
                        onClick = { selectedRecurrence = RecurrenceType.WEEKLY },
                        label = { Text("हर सप्ताह") },
                        modifier = Modifier.weight(1f).testTag("chip_weekly")
                    )
                    FilterChip(
                        selected = selectedRecurrence == RecurrenceType.MONTHLY,
                        onClick = { selectedRecurrence = RecurrenceType.MONTHLY },
                        label = { Text("हर महीने") },
                        modifier = Modifier.weight(1f).testTag("chip_monthly")
                    )
                }

                // Simple Hour / Minute controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = hour.toString().padStart(2, '0'),
                        onValueChange = { v -> v.toIntOrNull()?.let { hour = it.coerceIn(0, 23) } },
                        label = { Text("घंटा (0-23)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("input_hour")
                    )
                    OutlinedTextField(
                        value = minute.toString().padStart(2, '0'),
                        onValueChange = { v -> v.toIntOrNull()?.let { minute = it.coerceIn(0, 59) } },
                        label = { Text("मिनट (0-59)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("input_minute")
                    )
                }

                OutlinedTextField(
                    value = titleText,
                    onValueChange = { titleText = it },
                    label = { Text("काम का नाम (जैसे: सुबह का रिसर्च)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("input_schedule_title")
                )

                OutlinedTextField(
                    value = promptText,
                    onValueChange = { promptText = it },
                    label = { Text("AI को क्या काम करना है?") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth().testTag("input_schedule_prompt")
                )

                Button(
                    onClick = {
                        viewModel.addSchedule(
                            title = titleText,
                            promptText = promptText,
                            recurrenceType = selectedRecurrence,
                            hour = hour,
                            minute = minute
                        )
                        titleText = ""
                        promptText = ""
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("btn_save_schedule"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("शेड्यूल सेव करें", fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                }
            }
        }

        // Active Schedules List
        Text("आपके शेड्यूल (${schedules.size})", style = MaterialTheme.typography.titleMedium)
        if (schedules.isEmpty()) {
            Text("अभी कोई शेड्यूल नहीं बनाया गया है।", color = TextMuted, fontSize = 13.sp)
        } else {
            schedules.forEach { s ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(s.title, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text(
                                "${s.triggerHour.toString().padStart(2, '0')}:${s.triggerMinute.toString().padStart(2, '0')} • ${s.recurrenceType}",
                                color = TextMuted,
                                fontSize = 12.sp
                            )
                            Text(s.promptText.take(70), fontSize = 12.sp)
                        }
                        Switch(
                            checked = s.isEnabled,
                            onCheckedChange = { viewModel.toggleSchedule(s) }
                        )
                        IconButton(onClick = { viewModel.deleteSchedule(s) }) {
                            Icon(Icons.Default.Delete, contentDescription = "हटाएँ", tint = BrandRed)
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}
