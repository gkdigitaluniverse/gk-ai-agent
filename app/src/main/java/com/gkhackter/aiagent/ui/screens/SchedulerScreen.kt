package com.gkhackter.aiagent.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gkhackter.aiagent.data.RecurrenceType
import com.gkhackter.aiagent.ui.MainViewModel
import com.gkhackter.aiagent.ui.theme.BrandAmber
import com.gkhackter.aiagent.ui.theme.BrandAmberSoft
import com.gkhackter.aiagent.ui.theme.BrandGreen
import com.gkhackter.aiagent.ui.theme.BrandGreenSoft
import com.gkhackter.aiagent.ui.theme.ElectricIndigoSoft
import com.gkhackter.aiagent.ui.theme.JarvisBlue
import com.gkhackter.aiagent.ui.theme.JarvisCyan
import com.gkhackter.aiagent.ui.theme.ObsidianBg
import com.gkhackter.aiagent.ui.theme.ObsidianBorder
import com.gkhackter.aiagent.ui.theme.ObsidianCard
import com.gkhackter.aiagent.ui.theme.ObsidianCardAlt
import com.gkhackter.aiagent.ui.theme.TextMuted
import com.gkhackter.aiagent.ui.theme.TextPrimary
import com.gkhackter.aiagent.ui.theme.TextSecondary

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SchedulerScreen(viewModel: MainViewModel) {
    val schedules by viewModel.schedules.collectAsState()
    val queue by viewModel.taskQueue.collectAsState()

    var title by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf("") }
    var recurrence by remember { mutableStateOf(RecurrenceType.DAILY) }
    var hour by remember { mutableIntStateOf(7) }
    var minute by remember { mutableIntStateOf(0) }
    var daysMask by remember { mutableIntStateOf(0b1111111) }
    var dayOfMonth by remember { mutableIntStateOf(1) }
    var maxMinutes by remember { mutableIntStateOf(90) }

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
        Text("24×7 Jarvis मिशन शेड्यूलर", style = MaterialTheme.typography.titleLarge, color = TextPrimary)

        // Live FIFO Execution Queue Strip
        if (queue.isNotEmpty()) {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = ObsidianCard),
                border = BorderStroke(1.dp, JarvisCyan.copy(alpha = 0.45f))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("सक्रिय FIFO कतार (${queue.size})", fontWeight = FontWeight.Bold, color = JarvisCyan, fontSize = 14.sp)
                    queue.take(5).forEachIndexed { idx, task ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(ObsidianCardAlt, RoundedCornerShape(10.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("#${idx + 1} ${task.title}", color = TextPrimary, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (task.status == "RUNNING") BrandGreenSoft else BrandAmberSoft
                            ) {
                                Text(
                                    text = task.status,
                                    color = if (task.status == "RUNNING") BrandGreen else BrandAmber,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // New Mission Schedule Form
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = ObsidianCard),
            border = BorderStroke(1.dp, ObsidianBorder)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("नया मल्टी-स्टेप शेड्यूल जोड़ें", fontWeight = FontWeight.Bold, color = TextPrimary, fontSize = 15.sp)

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("कार्य का नाम (जैसे: रात का रिसर्च मिशन)") },
                    singleLine = true,
                    colors = fieldColors,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("input_schedule_title")
                )

                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    label = { Text("पूरा मल्टी-स्टेप निर्देश (क्या करना है, फिर क्या करना है)") },
                    minLines = 3,
                    colors = fieldColors,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("input_schedule_prompt")
                )

                // Recurrence Chips
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        RecurrenceType.ONCE to ("सिर्फ़ एक बार" to "chip_once"),
                        RecurrenceType.DAILY to ("हर रोज़" to "chip_daily"),
                        RecurrenceType.WEEKLY to ("हर सप्ताह" to "chip_weekly"),
                        RecurrenceType.MONTHLY to ("हर महीने" to "chip_monthly")
                    ).forEach { (type, pair) ->
                        FilterChip(
                            selected = recurrence == type,
                            onClick = { recurrence = type },
                            label = { Text(pair.first) },
                            modifier = Modifier.testTag(pair.second),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = JarvisBlue,
                                selectedLabelColor = Color.White,
                                containerColor = ObsidianCardAlt,
                                labelColor = TextSecondary
                            )
                        )
                    }
                }

                // Dynamic Weekly Day-of-Week Chips
                if (recurrence == RecurrenceType.WEEKLY) {
                    val days = listOf(
                        "र" to 1, "सो" to 2, "मं" to 4, "बु" to 8, "गु" to 16, "शु" to 32, "श" to 64
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        days.forEach { (lbl, bit) ->
                            val selected = (daysMask and bit) != 0
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(if (selected) JarvisBlue else ObsidianCardAlt)
                                    .clickable {
                                        val next = daysMask xor bit
                                        if (next != 0) daysMask = next
                                    }
                            ) {
                                Text(lbl, color = if (selected) Color.White else TextMuted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // Dynamic Monthly Day-of-Month Selector
                if (recurrence == RecurrenceType.MONTHLY) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("महीने की तारीख: $dayOfMonth", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = ObsidianCardAlt,
                                modifier = Modifier.clickable { dayOfMonth = (dayOfMonth - 1).coerceAtLeast(1) }
                            ) {
                                Text(" - ", color = TextPrimary, fontWeight = FontWeight.Bold, modifier = Modifier.padding(10.dp))
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = ObsidianCardAlt,
                                modifier = Modifier.clickable { dayOfMonth = (dayOfMonth + 1).coerceAtMost(31) }
                            ) {
                                Text(" + ", color = TextPrimary, fontWeight = FontWeight.Bold, modifier = Modifier.padding(10.dp))
                            }
                        }
                    }
                }

                // Sleek Digital Time Selector + Quick Presets
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = ObsidianCardAlt,
                    border = BorderStroke(1.dp, ObsidianBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Schedule, contentDescription = null, tint = JarvisCyan, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = String.format("%02d:%02d", hour, minute),
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 22.sp
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("07:00" to (7 to 0), "14:00" to (14 to 0), "23:00" to (23 to 0)).forEach { (lbl, hm) ->
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (hour == hm.first && minute == hm.second) JarvisBlue else ElectricIndigoSoft,
                                        modifier = Modifier.clickable {
                                            hour = hm.first
                                            minute = hm.second
                                        }
                                    ) {
                                        Text(
                                            lbl,
                                            color = Color.White,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = hour.toString(),
                                onValueChange = { v -> v.toIntOrNull()?.let { hour = it.coerceIn(0, 23) } },
                                label = { Text("घंटा (0-23)") },
                                singleLine = true,
                                colors = fieldColors,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("input_hour")
                            )
                            OutlinedTextField(
                                value = minute.toString(),
                                onValueChange = { v -> v.toIntOrNull()?.let { minute = it.coerceIn(0, 59) } },
                                label = { Text("मिनट (0-59)") },
                                singleLine = true,
                                colors = fieldColors,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("input_minute")
                            )
                            OutlinedTextField(
                                value = maxMinutes.toString(),
                                onValueChange = { v -> v.toIntOrNull()?.let { maxMinutes = it.coerceIn(5, 480) } },
                                label = { Text("सीमा (मि.)") },
                                singleLine = true,
                                colors = fieldColors,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                Button(
                    onClick = {
                        if (prompt.isNotBlank()) {
                            viewModel.addSchedule(
                                title = title,
                                promptText = prompt,
                                recurrenceType = recurrence,
                                hour = hour,
                                minute = minute,
                                daysOfWeekMask = daysMask,
                                dayOfMonth = dayOfMonth,
                                maxDurationMinutes = maxMinutes
                            )
                            title = ""
                            prompt = ""
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("btn_save_schedule"),
                    colors = ButtonDefaults.buttonColors(containerColor = JarvisBlue),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("शेड्यूल सेव करें", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }
            }
        }

        // Saved Schedules List
        Text("सेव किए गए शेड्यूल (${schedules.size})", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
        if (schedules.isEmpty()) {
            Text("अभी कोई शेड्यूल सेव नहीं है।", color = TextMuted, fontSize = 13.sp)
        } else {
            schedules.forEach { sc ->
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = ObsidianCard),
                    border = BorderStroke(1.dp, if (sc.isEnabled) JarvisBlue.copy(alpha = 0.5f) else ObsidianBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(sc.title, fontWeight = FontWeight.Bold, color = TextPrimary, fontSize = 14.5.sp)
                            Text(
                                text = String.format("%02d:%02d • %s • %dm", sc.triggerHour, sc.triggerMinute, sc.recurrenceType, sc.maxDurationMinutes),
                                color = JarvisCyan,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(sc.promptText, color = TextSecondary, fontSize = 12.sp, maxLines = 2)
                        }
                        Switch(
                            checked = sc.isEnabled,
                            onCheckedChange = { viewModel.toggleSchedule(sc) },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = BrandGreen)
                        )
                        IconButton(onClick = { viewModel.deleteSchedule(sc) }) {
                            Icon(Icons.Default.Delete, contentDescription = "हटाएँ", tint = TextMuted)
                        }
                    }
                }
            }
        }
    }
}
