package com.gkhackter.aiagent.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.gkhackter.aiagent.security.ApiKeyEntry
import com.gkhackter.aiagent.security.SecurePreferences
import com.gkhackter.aiagent.ui.MainViewModel
import com.gkhackter.aiagent.ui.components.GkChip
import com.gkhackter.aiagent.ui.components.GkSectionHeader
import com.gkhackter.aiagent.ui.components.GkStatusPill
import com.gkhackter.aiagent.ui.components.GkStatusTone
import com.gkhackter.aiagent.ui.theme.GkDesignTokens

/**
 * PHASE 1 — STEP 9: Bespoke Industrial Slate + Signal Emerald Settings Screen.
 *
 * Replaces all legacy neon/glass styling with MaterialTheme.colorScheme, MaterialTheme.typography,
 * GkDesignTokens, GkChip, GkStatusPill, and responsive FlowRow action groups while keeping 100%
 * of frozen v5.0.3 controls and Advanced/Developer settings intact.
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

    SettingsScreenContent(
        apiKeys = apiKeys,
        apiTestMsg = apiTestMsg,
        bridgeTestMsg = bridgeTestMsg,
        selectedVoice = selectedVoice,
        silentMode = silentMode,
        wakeWordEnabled = wakeWordEnabled,
        mode2Enabled = mode2Enabled,
        mode2NextStepEnabled = mode2NextStepEnabled,
        mode2AutoLockEnabled = mode2AutoLockEnabled,
        blackOverlay = blackOverlay,
        antiTheft = antiTheft,
        userName = userName,
        g1Init = g1Init,
        g2Init = g2Init,
        g3Init = g3Init,
        supaUrlInit = supaUrlInit,
        supaAnonInit = supaAnonInit,
        devIdInit = devIdInit,
        onToggleApiKey = { id, enabled -> viewModel.setApiKeyEnabled(id, enabled) },
        onRemoveApiKey = { id -> viewModel.removeApiKeyFromPool(id) },
        onAddApiKey = { label, value -> viewModel.addApiKeyToPool(label, value) },
        onTestAndVerifyModels = { viewModel.testAndAutoVerifyModels() },
        onSetWakeWord = { viewModel.setWakeWordEnabled(it) },
        onSetMode2 = { viewModel.setMode2Enabled(it) },
        onSetMode2NextStep = { viewModel.setMode2NextStepEnabled(it) },
        onSetMode2AutoLock = { viewModel.setMode2AutoLockEnabled(it) },
        onSetSilentMode = { viewModel.toggleSilentLibraryMode(it) },
        onSetBlackOverlay = { viewModel.setBlackOverlayEnabled(it) },
        onSetAntiTheft = { viewModel.setAntiTheftEnabled(it) },
        onSetUserDisplayName = { viewModel.setUserDisplayName(it) },
        onSetVoiceName = { viewModel.setVoiceName(it) },
        onSaveAdvanced = { g1, g2, g3, url, anon, devId ->
            viewModel.saveAdvancedSettings(g1, g2, g3, url, anon, devId)
        },
        onTestBridge = { viewModel.testSupabaseBridge() }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsScreenContent(
    apiKeys: List<ApiKeyEntry>,
    apiTestMsg: String,
    bridgeTestMsg: String,
    selectedVoice: String,
    silentMode: Boolean,
    wakeWordEnabled: Boolean,
    mode2Enabled: Boolean,
    mode2NextStepEnabled: Boolean,
    mode2AutoLockEnabled: Boolean,
    blackOverlay: Boolean,
    antiTheft: Boolean,
    userName: String,
    g1Init: String,
    g2Init: String,
    g3Init: String,
    supaUrlInit: String,
    supaAnonInit: String,
    devIdInit: String,
    onToggleApiKey: (String, Boolean) -> Unit,
    onRemoveApiKey: (String) -> Unit,
    onAddApiKey: (String, String) -> Unit,
    onTestAndVerifyModels: () -> Unit,
    onSetWakeWord: (Boolean) -> Unit,
    onSetMode2: (Boolean) -> Unit,
    onSetMode2NextStep: (Boolean) -> Unit,
    onSetMode2AutoLock: (Boolean) -> Unit,
    onSetSilentMode: (Boolean) -> Unit,
    onSetBlackOverlay: (Boolean) -> Unit,
    onSetAntiTheft: (Boolean) -> Unit,
    onSetUserDisplayName: (String) -> Unit,
    onSetVoiceName: (String) -> Unit,
    onSaveAdvanced: (String, String, String, String, String, String) -> Unit,
    onTestBridge: () -> Unit
) {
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
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = GkDesignTokens.Spacing.ScreenHorizontal)
            .testTag("settings_lazy_list"),
        verticalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Sm),
        contentPadding = PaddingValues(vertical = GkDesignTokens.Spacing.Md)
    ) {
        // 1. Gemini API Key Pool + 3-Gear Auto-Verify
        item {
            GkSettingsCard(title = "Gemini API Keys और 3-Gear Auto-Verify") {
                apiKeys.forEach { entry ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = GkDesignTokens.Spacing.Xxs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = GkDesignTokens.Spacing.Xs)
                        ) {
                            Text(
                                text = entry.label,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "••••${entry.apiKey.takeLast(6)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = entry.enabled,
                            onCheckedChange = { onToggleApiKey(entry.id, it) }
                        )
                        IconButton(
                            onClick = { onRemoveApiKey(entry.id) },
                            modifier = Modifier.size(GkDesignTokens.Spacing.MinTouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "Key हटाएँ",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Xxs))
                OutlinedTextField(
                    value = newKeyLabel,
                    onValueChange = { newKeyLabel = it },
                    label = { Text("अकाउंट नाम (जैसे: मुख्य)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Xs))
                OutlinedTextField(
                    value = newKeyValue,
                    onValueChange = { newKeyValue = it },
                    label = { Text("Gemini API Key पेस्ट करें") },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Xs))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xs),
                    verticalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xs)
                ) {
                    Button(
                        onClick = {
                            onAddApiKey(newKeyLabel, newKeyValue)
                            newKeyLabel = ""
                            newKeyValue = ""
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        shape = RoundedCornerShape(GkDesignTokens.Radii.Pill),
                        modifier = Modifier.defaultMinSize(minHeight = GkDesignTokens.Spacing.MinTouchTarget)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Key जोड़ें", style = MaterialTheme.typography.labelLarge)
                    }
                    OutlinedButton(
                        onClick = onTestAndVerifyModels,
                        shape = RoundedCornerShape(GkDesignTokens.Radii.Pill),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                        modifier = Modifier.defaultMinSize(minHeight = GkDesignTokens.Spacing.MinTouchTarget)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Auto-Verify",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                if (apiTestMsg.isNotBlank()) {
                    Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Xs))
                    GkStatusPill(label = apiTestMsg, tone = GkStatusTone.ACTIVE)
                }
            }
        }

        // 2. Everyday Human-Friendly Controls (Frozen Core toggles)
        item {
            GkSettingsCard(title = "स्मार्ट असिस्टेंट और सुरक्षा") {
                GkSettingToggleRow(
                    title = "\"जय श्री राम\" वेक-वर्ड",
                    subtitle = "बैकग्राउंड में हैंड्स-फ़्री लाइव सेशन शुरू करें",
                    checked = wakeWordEnabled,
                    onCheckedChange = onSetWakeWord
                )
                GkSettingToggleRow(
                    title = "Mode 2 ऑफ़लाइन 'अनुमति दें' Watchdog",
                    subtitle = "केवल गोल घेरा चालू होने पर Gemini सुरक्षा कार्ड पर 0-API क्लिक",
                    checked = mode2Enabled,
                    onCheckedChange = onSetMode2
                )
                GkSettingToggleRow(
                    title = "Auto Next Step रिले (लूप-प्रूफ़, 0 API)",
                    subtitle = "ट्रिगर: 'जय राम जी की नेक्स्ट स्टेप भेजो' → भेजता है: 'अगला स्टेप शुरू करो'",
                    checked = mode2NextStepEnabled,
                    onCheckedChange = onSetMode2NextStep
                )
                GkSettingToggleRow(
                    title = "ऑटो-लॉक (सभी स्टेप पूरे होने पर)",
                    subtitle = "ट्रिगर: 'जय राम जी की सभी स्टेप पूरे हुए मोबाइल को लॉक करो' (बैटरी सुरक्षित)",
                    checked = mode2AutoLockEnabled,
                    onCheckedChange = onSetMode2AutoLock
                )
                GkSettingToggleRow(
                    title = "साइलेंट लाइब्रेरी मोड",
                    subtitle = "वॉइस बंद रखकर केवल टेक्स्ट रिप्लाई",
                    checked = silentMode,
                    onCheckedChange = onSetSilentMode
                )
                GkSettingToggleRow(
                    title = "AMOLED ब्लैक ओवरले (शेड्यूल)",
                    subtitle = "बैकग्राउंड टास्क के समय बैटरी बचाएँ",
                    checked = blackOverlay,
                    onCheckedChange = onSetBlackOverlay
                )
                GkSettingToggleRow(
                    title = "एंटी-थेफ्ट टैम्पर गार्ड",
                    subtitle = "अनधिकृत स्पर्श पर ऑटो-लॉक",
                    checked = antiTheft,
                    onCheckedChange = onSetAntiTheft
                )
            }
        }

        // 3. Voice & Profile
        item {
            GkSettingsCard(title = "आवाज़ और प्रोफ़ाइल") {
                OutlinedTextField(
                    value = displayNameEdit,
                    onValueChange = {
                        displayNameEdit = it
                        onSetUserDisplayName(it)
                    },
                    label = { Text("आपका नाम") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Xs))
                GkSectionHeader(title = "GK की आवाज़ चुनें")
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xs),
                    verticalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xs)
                ) {
                    SecurePreferences.ALLOWED_VOICES.forEach { voice ->
                        GkChip(
                            label = voice,
                            selected = selectedVoice == voice,
                            onClick = { onSetVoiceName(voice) }
                        )
                    }
                }
            }
        }

        // 4. Hidden Expandable Advanced / Developer Section
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(GkDesignTokens.Radii.Card),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(GkDesignTokens.Spacing.Md)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = GkDesignTokens.Spacing.MinTouchTarget)
                            .clickable { showAdvanced = !showAdvanced },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Advanced / Developer",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "3-Gear Model Chains (Zero 2.5) और Supabase Bridge",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = if (showAdvanced) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }

                    AnimatedVisibility(visible = showAdvanced) {
                        Column(
                            modifier = Modifier.padding(top = GkDesignTokens.Spacing.Sm),
                            verticalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xs)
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
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xs),
                                verticalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xs)
                            ) {
                                Button(
                                    onClick = { onSaveAdvanced(g1Csv, g2Csv, g3Csv, supaUrl, supaAnon, devId) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    shape = RoundedCornerShape(GkDesignTokens.Radii.Pill),
                                    modifier = Modifier.defaultMinSize(minHeight = GkDesignTokens.Spacing.MinTouchTarget)
                                ) {
                                    Text("एडवांस्ड सेव करें", style = MaterialTheme.typography.labelLarge)
                                }
                                OutlinedButton(
                                    onClick = onTestBridge,
                                    shape = RoundedCornerShape(GkDesignTokens.Radii.Pill),
                                    modifier = Modifier.defaultMinSize(minHeight = GkDesignTokens.Spacing.MinTouchTarget)
                                ) {
                                    Text("Bridge टेस्ट", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                            if (bridgeTestMsg.isNotBlank()) {
                                Text(
                                    text = bridgeTestMsg,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GkSettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(GkDesignTokens.Radii.Card),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(GkDesignTokens.Spacing.Md)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Xs))
            content()
        }
    }
}

@Composable
private fun GkSettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = GkDesignTokens.Spacing.MinTouchTarget)
            .padding(vertical = GkDesignTokens.Spacing.Xxs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = GkDesignTokens.Spacing.Sm)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
