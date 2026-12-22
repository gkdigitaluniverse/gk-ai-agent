package com.gkhackter.aiagent.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gkhackter.aiagent.modules.scripts.MicroScriptRecord
import com.gkhackter.aiagent.modules.scripts.ScriptRunLogRecord
import com.gkhackter.aiagent.modules.scripts.ScriptRunStatus
import com.gkhackter.aiagent.modules.scripts.SelfHealConstants
import com.gkhackter.aiagent.ui.theme.GkDesignTokens
import java.util.Locale

enum class ScriptStudioFilter(val label: String) {
    ALL("All"),
    HEALTHY("Healthy"),
    HEALING("Needs Heal"),
    PAUSED("Paused")
}

/**
 * Module B — Script Studio Compose UI (Step 40).
 *
 * View, edit, run, pause/resume zero-API DSL/QuickJS micro-scripts, and inspect
 * execution logs & VLM self-heal history.
 */
@Composable
fun ScriptStudioScreen(
    scripts: List<MicroScriptRecord>,
    logsByScriptId: Map<Long, List<ScriptRunLogRecord>> = emptyMap(),
    onRunScript: (MicroScriptRecord) -> Unit = {},
    onToggleEnabled: (MicroScriptRecord) -> Unit = {},
    onSaveEdit: (scriptId: Long, newName: String, newDslJson: String) -> Unit = { _, _, _ -> },
    onRollbackHeal: (MicroScriptRecord) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var selectedFilter by remember { mutableStateOf(ScriptStudioFilter.ALL) }
    var editingScript by remember { mutableStateOf<MicroScriptRecord?>(null) }
    var expandedLogScriptId by remember { mutableStateOf<Long?>(null) }

    val healthyCount = remember(scripts) {
        scripts.count { it.healState == SelfHealConstants.STATE_HEALTHY && it.isEnabled }
    }
    val pausedCount = remember(scripts) {
        scripts.count { it.healState == SelfHealConstants.STATE_PAUSED_FAILS || !it.isEnabled }
    }

    val filteredScripts = remember(scripts, selectedFilter) {
        when (selectedFilter) {
            ScriptStudioFilter.ALL -> scripts
            ScriptStudioFilter.HEALTHY -> scripts.filter {
                it.healState == SelfHealConstants.STATE_HEALTHY && it.isEnabled
            }
            ScriptStudioFilter.HEALING -> scripts.filter {
                it.healState == SelfHealConstants.STATE_HEALING_REQUIRED
            }
            ScriptStudioFilter.PAUSED -> scripts.filter {
                it.healState == SelfHealConstants.STATE_PAUSED_FAILS || !it.isEnabled
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = GkDesignTokens.Spacing.ScreenHorizontal, vertical = GkDesignTokens.Spacing.Sm)
    ) {
        Text(
            text = "0-API Script Studio",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = "${scripts.size} scripts · $healthyCount healthy · $pausedCount paused",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Sm))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xs)
        ) {
            ScriptStudioFilter.entries.forEach { filter ->
                FilterChip(
                    selected = selectedFilter == filter,
                    onClick = { selectedFilter = filter },
                    label = { Text(filter.label) },
                    modifier = Modifier.testTag("studio_filter_${filter.name.lowercase(Locale.US)}")
                )
            }
        }

        Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Sm))

        if (filteredScripts.isEmpty()) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("studio_empty_state"),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(GkDesignTokens.Spacing.Lg)) {
                    Text(
                        text = "No scripts match this filter",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Xxs))
                    Text(
                        text = "Use \"Save as 0-API Script\" after a verified task run to build reusable automations.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("script_studio_list"),
                verticalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xs)
            ) {
                items(
                    items = filteredScripts,
                    key = { it.scriptId }
                ) { script ->
                    val isLogsExpanded = expandedLogScriptId == script.scriptId
                    val logs = logsByScriptId[script.scriptId].orEmpty()
                    StudioScriptCard(
                        script = script,
                        logs = logs,
                        isLogsExpanded = isLogsExpanded,
                        onRun = { onRunScript(script) },
                        onToggleEnabled = { onToggleEnabled(script) },
                        onEdit = { editingScript = script },
                        onToggleLogs = {
                            expandedLogScriptId = if (isLogsExpanded) null else script.scriptId
                        },
                        onRollbackHeal = { onRollbackHeal(script) }
                    )
                }
            }
        }
    }

    editingScript?.let { target ->
        EditScriptDialog(
            script = target,
            onDismiss = { editingScript = null },
            onSave = { newName, newDsl ->
                onSaveEdit(target.scriptId, newName, newDsl)
                editingScript = null
            }
        )
    }
}

@Composable
private fun StudioScriptCard(
    script: MicroScriptRecord,
    logs: List<ScriptRunLogRecord>,
    isLogsExpanded: Boolean,
    onRun: () -> Unit,
    onToggleEnabled: () -> Unit,
    onEdit: () -> Unit,
    onToggleLogs: () -> Unit,
    onRollbackHeal: () -> Unit
) {
    val (stateLabel, stateColor) = when {
        script.healState == SelfHealConstants.STATE_PAUSED_FAILS ->
            "PAUSED_FAILS (${script.failCount})" to GkDesignTokens.Colors.StatusDangerLight
        !script.isEnabled ->
            "PAUSED" to GkDesignTokens.Colors.SlateSecondary
        script.healState == SelfHealConstants.STATE_HEALING_REQUIRED ->
            "HEALING_REQUIRED (${script.failCount})" to GkDesignTokens.Colors.StatusWarning
        else ->
            "HEALTHY" to GkDesignTokens.Colors.SignalEmerald
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("studio_script_${script.scriptId}"),
        shape = RoundedCornerShape(GkDesignTokens.Radii.Button),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(GkDesignTokens.Spacing.Sm)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = script.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(GkDesignTokens.Spacing.Xs))
                Text(
                    text = stateLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = stateColor,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Xxs))
            Text(
                text = "Trigger: ${script.triggerType} · Cooldown: ${script.cooldownMs}ms",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Xs))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xxs)
            ) {
                Button(
                    onClick = onRun,
                    enabled = script.isEnabled && script.healState != SelfHealConstants.STATE_PAUSED_FAILS,
                    colors = ButtonDefaults.buttonColors(containerColor = GkDesignTokens.Colors.SignalEmerald),
                    modifier = Modifier.testTag("studio_run_${script.scriptId}")
                ) {
                    Text("Run")
                }
                OutlinedButton(
                    onClick = onToggleEnabled,
                    modifier = Modifier.testTag("studio_toggle_${script.scriptId}")
                ) {
                    Text(if (script.isEnabled) "Pause" else "Enable")
                }
                OutlinedButton(
                    onClick = onEdit,
                    modifier = Modifier.testTag("studio_edit_${script.scriptId}")
                ) {
                    Text("Edit")
                }
                TextButton(
                    onClick = onToggleLogs,
                    modifier = Modifier.testTag("studio_logs_${script.scriptId}")
                ) {
                    Text(if (isLogsExpanded) "Hide Logs" else "Logs")
                }
            }

            if (isLogsExpanded) {
                Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Xs))
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("studio_logs_panel_${script.scriptId}"),
                    shape = RoundedCornerShape(GkDesignTokens.Radii.Chip),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Column(modifier = Modifier.padding(GkDesignTokens.Spacing.Sm)) {
                        Text(
                            text = "Run & Heal History (${logs.size})",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Xxs))
                        if (logs.isEmpty()) {
                            Text(
                                text = "No runs recorded yet.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            logs.forEach { log ->
                                val logColor = when (log.status.uppercase(Locale.US)) {
                                    ScriptRunStatus.SUCCESS.name -> GkDesignTokens.Colors.SignalEmerald
                                    ScriptRunStatus.HEALED.name -> GkDesignTokens.Colors.StatusWarning
                                    else -> GkDesignTokens.Colors.StatusDangerLight
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${log.status} · ${log.detail}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = logColor,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(GkDesignTokens.Spacing.Xxs))
                                    Text(
                                        text = "${log.durationMs}ms",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (logs.any { it.status.equals(ScriptRunStatus.HEALED.name, ignoreCase = true) }) {
                                Spacer(modifier = Modifier.height(GkDesignTokens.Spacing.Xxs))
                                TextButton(
                                    onClick = onRollbackHeal,
                                    modifier = Modifier.testTag("studio_rollback_${script.scriptId}")
                                ) {
                                    Text("Rollback Last Heal")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EditScriptDialog(
    script: MicroScriptRecord,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit
) {
    var name by remember(script.scriptId) { mutableStateOf(script.name) }
    var dslJson by remember(script.scriptId) { mutableStateOf(script.dslJson) }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("studio_editor_dialog"),
        title = { Text("Edit 0-API Script") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(GkDesignTokens.Spacing.Xs)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Script Name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("studio_edit_name")
                )
                OutlinedTextField(
                    value = dslJson,
                    onValueChange = { dslJson = it },
                    label = { Text("DSL JSON") },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("studio_edit_dsl")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name.trim(), dslJson.trim()) },
                enabled = name.isNotBlank() && dslJson.isNotBlank(),
                modifier = Modifier.testTag("studio_edit_save_btn")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
