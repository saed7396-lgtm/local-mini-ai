package com.example.ui.devicecontrol

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.android.device.DeviceHealthDiagnostics
import com.example.devicecontrol.engine.DeviceControlCommandLibrary
import com.example.devicecontrol.model.DeviceControlExecutionReport
import com.example.devicecontrol.model.DeviceControlPlan
import com.example.devicecontrol.model.DeviceOperationHistoryItem
import com.example.ui.theme.RiskHighColor
import com.example.ui.theme.RiskLowColor
import com.example.ui.theme.RiskMediumColor
import java.text.DateFormat
import java.util.Date
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val PrettyDevicePlanJson = Json { prettyPrint = true; encodeDefaults = true }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DeviceControlScreen(
  uiState: DeviceControlUiState,
  onBack: () -> Unit,
  onRefreshDiagnostics: () -> Unit,
  onRequestChange: (String) -> Unit,
  onGeneratePlan: (String) -> Unit,
  onExecutePlan: (Boolean) -> Unit,
  onScheduleBackground: (Boolean) -> Unit,
  onCancelBackground: () -> Unit,
  onDismissConfirmDialog: () -> Unit,
  onUndoLast: () -> Unit,
  onUndoSession: () -> Unit,
  onRestoreBattery: () -> Unit,
  onRestoreNotifications: () -> Unit,
  onUndoOperationById: (String) -> Unit,
  onOpenPermissionScreen: (String) -> Unit,
  onClearHistory: () -> Unit,
  onClearStatus: () -> Unit,
) {
  val snackbarHostState = remember { SnackbarHostState() }
  var selectedTab by remember { mutableIntStateOf(0) }
  var showRawJson by remember { mutableStateOf(false) }

  LaunchedEffect(uiState.statusMessage) {
    uiState.statusMessage?.let {
      snackbarHostState.showSnackbar(it)
      onClearStatus()
    }
  }

  Scaffold(
    snackbarHost = { SnackbarHost(snackbarHostState) },
    topBar = {
      TopAppBar(
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
          }
        },
        title = { Text("Device Control Agent") },
        actions = {
          IconButton(onClick = onRefreshDiagnostics) {
            Icon(Icons.Outlined.Refresh, contentDescription = "Refresh device diagnostics")
          }
        },
      )
    },
  ) { innerPadding ->
    Column(
      modifier = Modifier.fillMaxSize().padding(innerPadding),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      TabRow(selectedTabIndex = selectedTab, modifier = Modifier.widthIn(max = 760.dp)) {
        Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Control Agent") })
        Tab(
          selected = selectedTab == 1,
          onClick = { selectedTab = 1 },
          text = { Text("History (${uiState.history.size})") },
        )
        Tab(
          selected = selectedTab == 2,
          onClick = { selectedTab = 2 },
          text = { Text("Command Library") },
        )
      }

      when (selectedTab) {
        0 -> {
          LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxSize().testTag("device_control_list"),
          ) {
            uiState.diagnostics?.let { diag ->
              item {
                DiagnosticsSummaryCard(
                  diag = diag,
                  onOpenPermissionScreen = onOpenPermissionScreen,
                  modifier = Modifier.widthIn(max = 760.dp),
                )
              }
            }

            item {
              PromptComposerCard(
                requestInput = uiState.requestInput,
                isPlanning = uiState.isPlanning,
                onRequestChange = onRequestChange,
                onGeneratePlan = onGeneratePlan,
                modifier = Modifier.widthIn(max = 760.dp),
              )
            }

            uiState.backgroundStatus?.let { bgStatus ->
              item {
                Card(
                  shape = RoundedCornerShape(14.dp),
                  colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                  modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
                ) {
                  Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Text(bgStatus, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    if (uiState.activeWorkId != null) {
                      IconButton(onClick = onCancelBackground) {
                        Icon(Icons.Outlined.Cancel, contentDescription = "Cancel background task")
                      }
                    }
                  }
                }
              }
            }

            uiState.currentPlan?.let { plan ->
              item {
                PlanPreviewCard(
                  plan = plan,
                  isExecuting = uiState.isExecuting,
                  showRawJson = showRawJson,
                  onToggleJson = { showRawJson = !showRawJson },
                  onExecuteNow = { onExecutePlan(false) },
                  onScheduleWorker = { onScheduleBackground(false) },
                  modifier = Modifier.widthIn(max = 760.dp),
                )
              }
            }

            uiState.lastReport?.let { report ->
              item {
                ExecutionReportCard(
                  report = report,
                  onUndoSession = onUndoSession,
                  modifier = Modifier.widthIn(max = 760.dp),
                )
              }
            }
          }
        }

        1 -> {
          LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxSize(),
          ) {
            item {
              Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier =
                  Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
              ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Text("Operation Rollback & Audit", style = MaterialTheme.typography.titleMedium)
                    if (uiState.history.isNotEmpty()) {
                      IconButton(onClick = onClearHistory) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Clear history")
                      }
                    }
                  }
                  FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                  ) {
                    Button(
                      onClick = onUndoLast,
                      modifier = Modifier.testTag("undo_last_button"),
                    ) {
                      Icon(Icons.AutoMirrored.Outlined.Undo, null, modifier = Modifier.size(16.dp))
                      Spacer(Modifier.width(6.dp))
                      Text("Undo Last")
                    }
                    OutlinedButton(onClick = onUndoSession) { Text("Undo Session") }
                    OutlinedButton(onClick = onRestoreBattery) { Text("Restore Battery") }
                    OutlinedButton(onClick = onRestoreNotifications) { Text("Restore DND") }
                  }
                }
              }
            }

            if (uiState.history.isEmpty()) {
              item {
                Text(
                  "No device control operations recorded yet.",
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.padding(24.dp),
                )
              }
            } else {
              items(uiState.history, key = { it.id }) { item ->
                HistoryOperationCard(
                  item = item,
                  onRollback = { onUndoOperationById(item.id) },
                  modifier = Modifier.widthIn(max = 760.dp),
                )
              }
            }
          }
        }

        else -> {
          LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxSize(),
          ) {
            item {
              Text(
                "Categories A–L + Rollback (${uiState.commandLibraryCount} core templates, plus dynamic discovery for unseen requests & ${uiState.learnedTemplates.size} learned templates).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
              )
            }
            items(DeviceControlCommandLibrary.commandLibrary, key = { it.id }) { entry ->
              Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier =
                  Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
              ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Text(
                      entry.title,
                      style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    )
                    RiskBadge(riskLevel = entry.riskLevel)
                  }
                  Text(
                    entry.domain.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                  )
                  Text(
                    entry.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                  FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                  ) {
                    entry.sampleRequests.forEach { sample ->
                      AssistChip(
                        onClick = {
                          onRequestChange(sample)
                          onGeneratePlan(sample)
                          selectedTab = 0
                        },
                        label = { Text(sample, style = MaterialTheme.typography.labelSmall) },
                      )
                    }
                  }
                }
              }
            }
          }
        }
      }
    }
  }

  uiState.pendingConfirmPlan?.let { confirmPlan ->
    AlertDialog(
      onDismissRequest = onDismissConfirmDialog,
      icon = { Icon(Icons.Outlined.Security, contentDescription = null, tint = RiskHighColor) },
      title = { Text("Confirm Level ${confirmPlan.riskLevel} Operation") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text(confirmPlan.intentSummary)
          Text(
            "Expected result: ${confirmPlan.expectedResult}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          if (confirmPlan.protectedApps.isNotEmpty()) {
            Text(
              "Protected apps excluded: ${confirmPlan.protectedApps.joinToString()}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.primary,
            )
          }
        }
      },
      confirmButton = {
        Button(
          onClick = { onExecutePlan(true) },
          colors = ButtonDefaults.buttonColors(containerColor = RiskHighColor),
        ) { Text("Confirm & Execute") }
      },
      dismissButton = {
        TextButton(onClick = onDismissConfirmDialog) { Text("Cancel") }
      },
    )
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DiagnosticsSummaryCard(
  diag: DeviceHealthDiagnostics,
  onOpenPermissionScreen: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  Card(
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    modifier = modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          "${diag.oemProfile.manufacturer} ${diag.oemProfile.model} • ${diag.oemProfile.osFlavour}",
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        )
        Text(
          "Patch ${diag.oemProfile.securityPatch}",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      Text(
        "RAM: ${diag.availableRamMb}/${diag.totalRamMb} MB free • Storage: ${diag.storageAvailableGb}/${diag.storageTotalGb} GB free • Battery: ${diag.batteryPercent}% (${diag.batteryTemperatureCelsius}C, ${diag.thermalStatusLabel})",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        if (!diag.permissions.canWriteSystemSettings) {
          AssistChip(
            onClick = { onOpenPermissionScreen("write_settings") },
            label = { Text("Grant Modify Settings", style = MaterialTheme.typography.labelSmall) },
          )
        }
        if (!diag.permissions.hasUsageStatsAccess) {
          AssistChip(
            onClick = { onOpenPermissionScreen("usage_access") },
            label = { Text("Grant Usage Access", style = MaterialTheme.typography.labelSmall) },
          )
        }
        if (!diag.permissions.hasDndPolicyAccess) {
          AssistChip(
            onClick = { onOpenPermissionScreen("dnd_access") },
            label = { Text("Grant DND Access", style = MaterialTheme.typography.labelSmall) },
          )
        }
        if (diag.oemProfile.isXiaomiFamily || diag.oemProfile.detectedLockscreenContentPackages.isNotEmpty()) {
          AssistChip(
            onClick = { onOpenPermissionScreen("xiaomi_wallpaper_carousel") },
            label = { Text("Xiaomi Lockscreen Stories", style = MaterialTheme.typography.labelSmall) },
          )
        }
      }
    }
  }
}

@Composable
private fun PromptComposerCard(
  requestInput: String,
  isPlanning: Boolean,
  onRequestChange: (String) -> Unit,
  onGeneratePlan: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val quickSuggestions =
    listOf(
      "Make my phone faster without deleting my pictures",
      "Save battery when I sleep",
      "Stop those annoying stories on my lock screen",
      "Audit camera & microphone permissions",
      "Optimize everything but don't affect WhatsApp",
      "Undo the last optimization",
    )

  Card(
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    modifier = modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Text("Natural-Language Device Request", style = MaterialTheme.typography.titleMedium)
      }

      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        quickSuggestions.forEach { suggestion ->
          AssistChip(
            onClick = {
              onRequestChange(suggestion)
              onGeneratePlan(suggestion)
            },
            label = { Text(suggestion, style = MaterialTheme.typography.labelSmall) },
          )
        }
      }

      OutlinedTextField(
        value = requestInput,
        onValueChange = onRequestChange,
        label = { Text("Describe what you want your phone to do") },
        placeholder = { Text("e.g., Reduce screen brightness to 30% or optimize phone except Spotify") },
        minLines = 2,
        maxLines = 4,
        modifier = Modifier.fillMaxWidth().testTag("device_control_prompt_input"),
      )

      Button(
        onClick = { onGeneratePlan(requestInput) },
        enabled = !isPlanning && requestInput.isNotBlank(),
        modifier = Modifier.fillMaxWidth().testTag("generate_plan_button"),
      ) {
        if (isPlanning) {
          CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
          Spacer(Modifier.width(8.dp))
          Text("Synthesizing Plan...")
        } else {
          Icon(Icons.Outlined.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(8.dp))
          Text("Generate Execution Plan")
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlanPreviewCard(
  plan: DeviceControlPlan,
  isExecuting: Boolean,
  showRawJson: Boolean,
  onToggleJson: () -> Unit,
  onExecuteNow: () -> Unit,
  onScheduleWorker: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val prettyJson = remember(plan) {
    PrettyDevicePlanJson.encodeToString(plan)
  }

  Card(
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    modifier = modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(plan.intent, style = MaterialTheme.typography.titleMedium)
          Text(
            plan.domain.label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
          )
        }
        RiskBadge(riskLevel = plan.riskLevel)
      }

      Text(plan.intentSummary, style = MaterialTheme.typography.bodyMedium)

      if (plan.blockedReason != null) {
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = RiskHighColor.copy(alpha = 0.14f),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = "BLOCKED: ${plan.blockedReason}",
            color = RiskHighColor,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier.padding(10.dp),
          )
        }
      }

      if (plan.protectedApps.isNotEmpty() || plan.excludedCategories.isNotEmpty()) {
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          if (plan.protectedApps.isNotEmpty()) {
            Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.primaryContainer) {
              Text(
                "Protected: ${plan.protectedApps.joinToString()}",
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              )
            }
          }
          if (plan.excludedCategories.isNotEmpty()) {
            Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
              Text(
                "Preserved: ${plan.excludedCategories.joinToString()}",
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              )
            }
          }
        }
      }

      plan.operations.forEach { op ->
        Row(
          modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
          verticalAlignment = Alignment.Top,
        ) {
          Surface(
            shape = RoundedCornerShape(6.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
          ) {
            Text(
              "${op.stepOrder}. ${op.tool}",
              style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
              modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            )
          }
          Spacer(Modifier.width(8.dp))
          Text(
            op.description.ifBlank { op.action },
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
          )
        }
      }

      HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Button(
          onClick = onExecuteNow,
          enabled = !isExecuting && plan.blockedReason == null && plan.riskLevel < 4 && plan.operations.isNotEmpty(),
          modifier = Modifier.weight(1f).testTag("execute_plan_button"),
        ) {
          if (isExecuting) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(6.dp))
            Text("Running...")
          } else {
            Icon(Icons.Outlined.PlayArrow, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (plan.requiresConfirmation) "Confirm & Run" else "Execute Plan")
          }
        }
        OutlinedButton(
          onClick = onScheduleWorker,
          enabled = !isExecuting && plan.blockedReason == null && plan.riskLevel < 3 && plan.operations.isNotEmpty(),
          modifier = Modifier.testTag("schedule_worker_button"),
        ) {
          Icon(Icons.Outlined.Schedule, null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(6.dp))
          Text("Background")
        }
      }

      Row(
        modifier =
          Modifier
            .fillMaxWidth()
            .clickable { onToggleJson() }
            .padding(vertical = 12.dp)
            .testTag("toggle_json_preview"),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Icon(Icons.Outlined.Code, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(
          if (showRawJson) "Hide Structured JSON Plan" else "View Structured JSON Plan",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.primary,
        )
      }

      if (showRawJson) {
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = MaterialTheme.colorScheme.surfaceContainer,
          modifier = Modifier.fillMaxWidth().testTag("raw_json_preview"),
        ) {
          Text(
            text = prettyJson,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            modifier = Modifier.padding(10.dp),
          )
        }
      }
    }
  }
}

@Composable
private fun ExecutionReportCard(
  report: DeviceControlExecutionReport,
  onUndoSession: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Card(
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    modifier = modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          if (report.overallSuccess) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
          contentDescription = null,
          tint = if (report.overallSuccess) RiskLowColor else RiskHighColor,
        )
        Spacer(Modifier.width(8.dp))
        Text("Execution & Verification Report", style = MaterialTheme.typography.titleMedium)
      }
      Text(report.summary, style = MaterialTheme.typography.bodySmall)
      report.stepOutcomes.forEach { step ->
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = MaterialTheme.colorScheme.surfaceContainer,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
              "Step ${step.stepOrder}: ${step.toolName} • ${if (step.verified) "Verified" else if (step.success) "Done" else "Failed"}",
              style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            )
            Text(
              step.verificationDetails.ifBlank { step.outputSummary },
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
      if (report.reversibleOperationsCount > 0) {
        OutlinedButton(onClick = onUndoSession, modifier = Modifier.fillMaxWidth()) {
          Icon(Icons.AutoMirrored.Outlined.Undo, null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(6.dp))
          Text("Undo Changes From This Run")
        }
      }
    }
  }
}

@Composable
private fun HistoryOperationCard(
  item: DeviceOperationHistoryItem,
  onRollback: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Card(
    shape = RoundedCornerShape(14.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    modifier = modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
  ) {
    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          item.toolName,
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
          RiskBadge(item.riskLevel)
          Text(
            DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(item.timestamp)),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
      Text(item.userRequest, style = MaterialTheme.typography.bodySmall)
      Text(
        item.verificationResult.ifBlank { item.executionSummary },
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      if (item.rolledBack) {
        Text("Status: Rolled Back & Verified", style = MaterialTheme.typography.labelSmall, color = RiskMediumColor)
      } else if (item.rollbackAvailable && item.executionSuccess) {
        Spacer(Modifier.height(4.dp))
        OutlinedButton(onClick = onRollback) {
          Icon(Icons.AutoMirrored.Outlined.Undo, null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(6.dp))
          Text("Revert Change")
        }
      }
    }
  }
}

@Composable
private fun RiskBadge(riskLevel: Int) {
  val color: Color =
    when (riskLevel) {
      0, 1 -> RiskLowColor
      2 -> RiskMediumColor
      else -> RiskHighColor
    }
  Surface(shape = RoundedCornerShape(6.dp), color = color.copy(alpha = 0.14f)) {
    Text(
      text = "Level $riskLevel",
      color = color,
      style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
      modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
    )
  }
}
