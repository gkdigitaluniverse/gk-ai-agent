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
import androidx.compose.material.icons.filled.AutoFixHigh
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
import com.gkhackter.aiagent.data.AutomationScriptEntity
import com.gkhackter.aiagent.data.ScriptTriggerType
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
 * GK v5.0 Step 2 & Step 5 — Dedicated 0-API Micro-Agent Script Manager Screen:
 * View, run (100ms/step, 0 API), toggle, delete, or create reusable local scripts with Auto Self-Healing.
 */
@Composable
fun ScriptsScreen(viewModel: MainViewModel) {
    val scripts by viewModel.automationScripts.collectAsState()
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
                Text("0-API माइक्रो-एजेंट स्क्रिप्ट्स", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("100ms/स्टेप लोकल रनर + 3s Auto Self-Healing", color = TextMuted, fontSize = 12.sp)
            }
            Button(
                onClick = { showCreateDialog = true },
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = JarvisCyan, contentColor = AmoledBlack),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("नई स्क्रिप्ट", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 18.dp)
        ) {
            if (scripts.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = GlassSurface,
                        border = BorderStroke(1.dp, GlassBorder)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text("अभी कोई माइक्रो-स्क्रिप्ट सेव नहीं है", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                "आप सीधे वॉइस में बोलकर ('इस काम की 0-API स्क्रिप्ट बना दो') या ऊपर 'नई स्क्रिप्ट' बटन से लोकल ऑटोमेशन बना सकते हैं।",
                                color = TextMuted,
                                fontSize = 12.5.sp
                            )
                        }
                    }
                }
            } else {
                items(scripts, key = { it.scriptId }) { script ->
                    ScriptGlassCard(
                        script = script,
                        onRun = { viewModel.runMicroScriptNow(script.scriptId) },
                        onToggle = { viewModel.toggleMicroScript(script, it) },
                        onDelete = { viewModel.deleteMicroScript(script) }
                    )
                }
            }
        }
    }

    if (showCreateDialog) {
        CreateScriptDialog(
            onDismiss = { showCreateDialog = false },
            onSave = { name, desc, trigger, triggerVal, pkg, steps ->
                viewModel.createMicroScript(name, desc, trigger, triggerVal, pkg, steps)
                showCreateDialog = false
            }
        )
    }
}

@Composable
private fun ScriptGlassCard(
    script: AutomationScriptEntity,
    onRun: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit
) {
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
                    Text(script.name, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    if (script.description.isNotBlank()) {
                        Text(script.description, color = TextSecondary, fontSize = 12.sp)
                    }
                }
                Switch(checked = script.isEnabled, onCheckedChange = onToggle)
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(shape = RoundedCornerShape(50), color = JarvisPurple.copy(alpha = 0.2f)) {
                    Text(
                        text = script.triggerType,
                        color = JarvisPurple,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                Surface(shape = RoundedCornerShape(50), color = JarvisEmerald.copy(alpha = 0.16f)) {
                    Text(
                        text = "रन: ${script.runCount}",
                        color = JarvisEmerald,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                if (script.selfHealCount > 0) {
                    Surface(shape = RoundedCornerShape(50), color = JarvisGold.copy(alpha = 0.18f)) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.AutoFixHigh, contentDescription = null, tint = JarvisGold, modifier = Modifier.size(12.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("Healed: ${script.selfHealCount}", color = JarvisGold, fontSize = 11.sp)
                        }
                    }
                }
            }

            if (script.lastResult.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(script.lastResult, color = TextMuted, fontSize = 11.5.sp)
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onRun,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = JarvisCyan, contentColor = AmoledBlack),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("अभी चलाएँ", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete", tint = JarvisCrimson)
                }
            }
        }
    }
}

@Composable
private fun CreateScriptDialog(
    onDismiss: () -> Unit,
    onSave: (String, String, ScriptTriggerType, String, String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    var trigger by remember { mutableStateOf(ScriptTriggerType.MANUAL_RUN) }
    var triggerVal by remember { mutableStateOf("") }
    var pkg by remember { mutableStateOf("") }
    var stepsJson by remember { mutableStateOf("""[{"action":"tap_text","targetText":"Allow"}]""") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GlassCard,
        title = { Text("नई 0-API माइक्रो-स्क्रिप्ट", color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("स्क्रिप्ट का नाम") }, singleLine = true)
                OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("विवरण") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ScriptTriggerType.entries.forEach { t ->
                        FilterChip(
                            selected = trigger == t,
                            onClick = { trigger = t },
                            label = { Text(t.name.take(8), fontSize = 10.sp) }
                        )
                    }
                }
                OutlinedTextField(value = triggerVal, onValueChange = { triggerVal = it }, label = { Text("ट्रिगर टेक्स्ट या समय (HH:mm)") }, singleLine = true)
                OutlinedTextField(value = stepsJson, onValueChange = { stepsJson = it }, label = { Text("Steps JSON") }, maxLines = 4)
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name, desc, trigger, triggerVal, pkg, stepsJson) },
                colors = ButtonDefaults.buttonColors(containerColor = JarvisCyan, contentColor = AmoledBlack)
            ) {
                Text("सेव करें", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("रद्द करें", color = TextSecondary) }
        }
    )
}
