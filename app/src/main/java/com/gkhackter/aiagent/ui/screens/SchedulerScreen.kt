package com.gkhackter.aiagent.ui.screens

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gkhackter.aiagent.data.RecurrenceType
import com.gkhackter.aiagent.ui.MainViewModel
import com.gkhackter.aiagent.ui.theme.AmoledBlack
import com.gkhackter.aiagent.ui.theme.GlassBorder
import com.gkhackter.aiagent.ui.theme.GlassCard
import com.gkhackter.aiagent.ui.theme.GlassSurface
import com.gkhackter.aiagent.ui.theme.JarvisCrimson
import com.gkhackter.aiagent.ui.theme.JarvisCyan
import com.gkhackter.aiagent.ui.theme.JarvisEmerald
import com.gkhackter.aiagent.ui.theme.JarvisGold
import com.gkhackter.aiagent.ui.theme.JarvisPurple
import com.gkhackter.aiagent.ui.theme.TextMuted
import com.gkhackter.aiagent.ui.theme.TextPrimary
import com.gkhackter.aiagent.ui.theme.TextSecondary

/**
 * GK v5.0 Step 4 & Step 5 — AMOLED Scheduler + 10-Hour Checkpoint Monitor Screen.
 */
@Composable
fun SchedulerScreen(viewModel: MainViewModel) {
    val schedules by viewModel.schedules.collectAsState()
    val queue by viewModel.taskQueue.collectAsState()
    val checkpoints by viewModel.taskCheckpoints.collectAsState()
    var showCreateDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AmoledBlack)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("शेड्यूल और 10-Hr टास्क", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("FIFO कतार + Room DB चेकपॉइंट + VERIFY_COMPLETE ऑडिट", color = TextMuted, fontSize = 11.5.sp)
            }
            Button(
                onClick = { showCreateDialog = true },
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = JarvisCyan, contentColor = AmoledBlack),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("नया शेड्यूल", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 18.dp)
        ) {
            if (checkpoints.isNotEmpty()) {
                item {
                    Text("10-घंटे टास्क चेकपॉइंट्स", color = JarvisGold, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                items(checkpoints.take(5), key = { it.checkpointId }) { cp ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = GlassSurface,
                        border = BorderStroke(1.dp, JarvisGold.copy(alpha = 0.35f))
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(cp.goal, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, modifier = Modifier.weight(1f))
                                Text(cp.status, color = if (cp.status == "COMPLETED") JarvisEmerald else JarvisGold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text("अगला चरण: ${cp.nextStep}", color = TextSecondary, fontSize = 12.sp)
                            if (cp.lastVerifyReason.isNotBlank()) {
                                Text("VERIFY_COMPLETE: ${cp.lastVerifyReason}", color = TextMuted, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }

            if (queue.isNotEmpty()) {
                item {
                    Text("सक्रिय FIFO कतार (${queue.size})", color = JarvisPurple, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                items(queue.take(5), key = { it.queueId }) { task ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = GlassSurface,
                        border = BorderStroke(1.dp, GlassBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(task.title, color = TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            Text(task.status, color = JarvisCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            item {
                Text("सेव किए गए शेड्यूल (${schedules.size})", color = JarvisCyan, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }

            if (schedules.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = GlassSurface,
                        border = BorderStroke(1.dp, GlassBorder)
                    ) {
                        Text(
                            "कोई शेड्यूल नहीं बना है। ऊपर 'नया शेड्यूल' पर टैप करें या GK से वॉइस में शेड्यूल बनवाएँ।",
                            color = TextMuted,
                            fontSize = 12.5.sp,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            } else {
                items(schedules, key = { it.scheduleId }) { sc ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = GlassCard,
                        border = BorderStroke(1.dp, GlassBorder)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(sc.title, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp)
                                    Text(
                                        "${sc.recurrenceType} • %02d:%02d • मैक्स %d मि.".format(sc.triggerHour, sc.triggerMinute, sc.maxDurationMinutes),
                                        color = JarvisCyan,
                                        fontSize = 11.5.sp
                                    )
                                }
                                Switch(
                                    checked = sc.isEnabled,
                                    onCheckedChange = { viewModel.toggleSchedule(sc, it) }
                                )
                            }
                            if (sc.promptText.isNotBlank()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(sc.promptText, color = TextSecondary, fontSize = 12.5.sp)
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Button(
                                    onClick = { viewModel.runScheduleNow(sc) },
                                    shape = RoundedCornerShape(50),
                                    colors = ButtonDefaults.buttonColors(containerColor = JarvisEmerald, contentColor = AmoledBlack),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("अभी चलाएँ", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                                IconButton(onClick = { viewModel.deleteSchedule(sc) }) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete", tint = JarvisCrimson)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        var title by remember { mutableStateOf("") }
        var prompt by remember { mutableStateOf("") }
        var hourStr by remember { mutableStateOf("09") }
        var minStr by remember { mutableStateOf("00") }
        var maxMinsStr by remember { mutableStateOf("60") }
        var recurrence by remember { mutableStateOf(RecurrenceType.DAILY) }

        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            containerColor = GlassCard,
            title = { Text("नया शेड्यूल जोड़ें", color = TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("शीर्षक") }, singleLine = true)
                    OutlinedTextField(value = prompt, onValueChange = { prompt = it }, label = { Text("कार्य का निर्देश") }, maxLines = 3)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = hourStr, onValueChange = { hourStr = it }, label = { Text("घंटा (0-23)") }, modifier = Modifier.weight(1f), singleLine = true)
                        OutlinedTextField(value = minStr, onValueChange = { minStr = it }, label = { Text("मिनट") }, modifier = Modifier.weight(1f), singleLine = true)
                    }
                    OutlinedTextField(value = maxMinsStr, onValueChange = { maxMinsStr = it }, label = { Text("मैक्स समय (मिनट, 600 तक)") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(RecurrenceType.ONCE, RecurrenceType.DAILY, RecurrenceType.WEEKLY).forEach { r ->
                            FilterChip(
                                selected = recurrence == r,
                                onClick = { recurrence = r },
                                label = { Text(r.name, fontSize = 11.sp) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.createSchedule(
                            title = title,
                            promptText = prompt,
                            recurrenceType = recurrence,
                            hour = hourStr.toIntOrNull()?.coerceIn(0, 23) ?: 9,
                            minute = minStr.toIntOrNull()?.coerceIn(0, 59) ?: 0,
                            maxDurationMinutes = maxMinsStr.toIntOrNull()?.coerceIn(5, 720) ?: 60
                        )
                        showCreateDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = JarvisCyan, contentColor = AmoledBlack)
                ) {
                    Text("सेव करें", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) { Text("रद्द करें", color = TextSecondary) }
            }
        )
    }
}
