package com.example.ui.agent

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Emergency
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.android.accessibility.AssistantAccessibilityService
import com.example.android.notifications.AssistantNotificationListenerService
import com.example.core.model.RiskPolicy
import com.example.core.model.ToolRiskLevel
import com.example.ui.theme.RiskHighColor
import com.example.ui.theme.RiskLowColor
import com.example.ui.theme.RiskMediumColor
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentToolsScreen(
  uiState: AgentUiState,
  onBack: () -> Unit,
  onSetAgentEnabled: (Boolean) -> Unit,
  onEmergencyDisable: () -> Unit,
  onSetToolEnabled: (String, Boolean) -> Unit,
  onSetRiskPolicy: (RiskPolicy?, RiskPolicy?, RiskPolicy?) -> Unit,
  onAddAuthorizedFolder: (android.net.Uri) -> Unit,
  onRemoveAuthorizedFolder: (String) -> Unit,
  onClearLogs: () -> Unit,
  onOpenSystemPermissionScreen: (String) -> Unit,
  onOpenDeviceControlCenter: () -> Unit = {},
  onClearStatus: () -> Unit,
) {
  val context = LocalContext.current
  val snackbarHostState = remember { SnackbarHostState() }
  var selectedTab by remember { mutableIntStateOf(0) }

  val folderPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
      if (uri != null) onAddAuthorizedFolder(uri)
    }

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
        title = { Text("Agent & Permissions") },
      )
    },
  ) { innerPadding ->
    Column(
      modifier = Modifier.fillMaxSize().padding(innerPadding),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      TabRow(selectedTabIndex = selectedTab, modifier = Modifier.widthIn(max = 720.dp)) {
        Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Tools & Safety") })
        Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Folders & Integrations") })
        Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Action History") })
      }

      when (selectedTab) {
        0 -> {
          LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxSize(),
          ) {
            item {
              AgentMasterControlCard(
                uiState = uiState,
                onSetAgentEnabled = onSetAgentEnabled,
                onEmergencyDisable = onEmergencyDisable,
                onOpenDeviceControlCenter = onOpenDeviceControlCenter,
                modifier = Modifier.widthIn(max = 720.dp),
              )
            }
            item {
              RiskPolicyCard(
                uiState = uiState,
                onSetRiskPolicy = onSetRiskPolicy,
                modifier = Modifier.widthIn(max = 720.dp),
              )
            }
            items(uiState.tools, key = { it.name }) { tool ->
              val enabled = uiState.toolStates[tool.name] ?: tool.defaultEnabled
              val riskColor =
                when (tool.riskLevel) {
                  ToolRiskLevel.LOW -> RiskLowColor
                  ToolRiskLevel.MEDIUM -> RiskMediumColor
                  ToolRiskLevel.HIGH -> RiskHighColor
                }
              Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier =
                  Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(14.dp),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Row(
                      verticalAlignment = Alignment.CenterVertically,
                      horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                      Text(
                        text = tool.name,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                      )
                      Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = riskColor.copy(alpha = 0.14f),
                      ) {
                        Text(
                          text = tool.riskLevel.label,
                          color = riskColor,
                          style = MaterialTheme.typography.labelSmall,
                          modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                      }
                      Surface(
                        shape = RoundedCornerShape(6.dp),
                        color =
                          if (tool.isOnlineTool) MaterialTheme.colorScheme.primaryContainer
                          else MaterialTheme.colorScheme.surfaceContainer,
                      ) {
                        Text(
                          text = if (tool.isOnlineTool) "Online" else "Local",
                          color =
                            if (tool.isOnlineTool) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                          style = MaterialTheme.typography.labelSmall,
                          modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                      }
                    }
                    Text(
                      text = tool.description,
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                      text = "${tool.category} • ${tool.permissionRequirement}",
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                  Switch(
                    checked = enabled,
                    onCheckedChange = { onSetToolEnabled(tool.name, it) },
                    modifier = Modifier.testTag("tool_switch_${tool.name}"),
                  )
                }
              }
            }
          }
        }
        1 -> {
          val notifEnabled = AssistantNotificationListenerService.isEnabledInSystem(context)
          val accessEnabled = AssistantAccessibilityService.isEnabledInSystem(context)
          LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxSize(),
          ) {
            item {
              Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth(),
              ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                  Text("Authorized SAF Folders", style = MaterialTheme.typography.titleMedium)
                  Text(
                    "Grant folder access explicitly via Android's Storage Access Framework so file tools only touch folders you select.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                  Button(onClick = { folderPicker.launch(null) }) {
                    Icon(Icons.Outlined.CreateNewFolder, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Authorize Folder")
                  }
                }
              }
            }

            items(uiState.authorizedFolders, key = { it.treeUri }) { folder ->
              Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth(),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(14.dp),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(folder.displayName, style = MaterialTheme.typography.titleSmall)
                    Text(
                      folder.treeUri,
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                      maxLines = 1,
                    )
                  }
                  IconButton(onClick = { onRemoveAuthorizedFolder(folder.treeUri) }) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Revoke folder", tint = MaterialTheme.colorScheme.error)
                  }
                }
              }
            }

            item {
              OptionalIntegrationCard(
                title = "Notification Listener (Optional)",
                status = if (notifEnabled) "Enabled in Android Settings" else "Disabled by default",
                description =
                  "Allows the assistant to summarize active notification headers ONLY when you explicitly invoke the notification tool. Notifications are never passively collected or stored.",
                onOpenSettings = { onOpenSystemPermissionScreen("notification_listener") },
                modifier = Modifier.widthIn(max = 720.dp),
              )
            }

            item {
              OptionalIntegrationCard(
                title = "Accessibility Navigation (Optional)",
                status = if (accessEnabled) "Enabled in Android Settings" else "Disabled by default",
                description =
                  "Strictly limited to explicit user-confirmed navigation actions (Back, Home, Recents). Window content reading is disabled; never captures passwords or bypasses security.",
                onOpenSettings = { onOpenSystemPermissionScreen("accessibility") },
                modifier = Modifier.widthIn(max = 720.dp),
              )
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
              Row(
                modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                  Icon(Icons.Outlined.History, null)
                  Spacer(Modifier.width(8.dp))
                  Text("Audit Log (${uiState.actionLogs.size})", style = MaterialTheme.typography.titleMedium)
                }
                if (uiState.actionLogs.isNotEmpty()) {
                  OutlinedButton(onClick = onClearLogs) { Text("Clear History") }
                }
              }
            }
            if (uiState.actionLogs.isEmpty()) {
              item {
                Text(
                  "No agent tool executions recorded yet.",
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.padding(24.dp),
                )
              }
            } else {
              items(uiState.actionLogs, key = { it.id }) { log ->
                Card(
                  shape = RoundedCornerShape(12.dp),
                  colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                  modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth(),
                ) {
                  Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                      modifier = Modifier.fillMaxWidth(),
                      horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                      Text(
                        "${log.toolName} (${log.decision})",
                        style = MaterialTheme.typography.titleSmall,
                        color =
                          if (log.success) MaterialTheme.colorScheme.primary
                          else MaterialTheme.colorScheme.error,
                      )
                      Text(
                        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                          .format(Date(log.timestamp)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                    }
                    Text(log.resultSummary, style = MaterialTheme.typography.bodySmall)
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

@Composable
private fun AgentMasterControlCard(
  uiState: AgentUiState,
  onSetAgentEnabled: (Boolean) -> Unit,
  onEmergencyDisable: () -> Unit,
  onOpenDeviceControlCenter: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Card(
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    modifier =
      modifier
        .fillMaxWidth()
        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
  ) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text("Enable Android Agent Controller", style = MaterialTheme.typography.titleMedium)
          Text(
            when {
              uiState.settings.emergencyDisableAgent ->
                "Blocked by emergency kill switch. Toggle on to re-enable."
              uiState.settings.strictOfflineMode ->
                "Strict Offline Mode is active: only local device tools are exposed. Enable Hybrid Online Tools in Settings to unlock web tools."
              !uiState.connectivityStatus.isOnline ->
                "Device is currently offline (${uiState.connectivityStatus.transportLabel}). Local tools run normally; online web tools will resume when connected."
              else ->
                "Hybrid ready (${uiState.connectivityStatus.transportLabel}): local Gemma orchestrates both device and HTTPS web tools."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Switch(
          checked = uiState.settings.agentEnabled && !uiState.settings.emergencyDisableAgent,
          onCheckedChange = onSetAgentEnabled,
          modifier = Modifier.testTag("agent_master_switch"),
        )
      }
      OutlinedButton(
        onClick = onOpenDeviceControlCenter,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("Open Device Control & Optimization Agent")
      }
      Button(
        onClick = onEmergencyDisable,
        colors = ButtonDefaults.buttonColors(containerColor = RiskHighColor),
        modifier = Modifier.fillMaxWidth().testTag("emergency_disable_button"),
      ) {
        Icon(Icons.Outlined.Emergency, null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("Emergency Agent Disable")
      }
    }
  }
}

@Composable
private fun RiskPolicyCard(
  uiState: AgentUiState,
  onSetRiskPolicy: (RiskPolicy?, RiskPolicy?, RiskPolicy?) -> Unit,
  modifier: Modifier = Modifier,
) {
  Card(
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    modifier = modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Text("Risk Confirmation Policies", style = MaterialTheme.typography.titleMedium)

      Text("Low Risk (info, read, open app)", style = MaterialTheme.typography.labelLarge)
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
          selected = uiState.settings.lowRiskPolicy == RiskPolicy.AUTO_IF_ENABLED,
          onClick = { onSetRiskPolicy(RiskPolicy.AUTO_IF_ENABLED, null, null) },
          label = { Text("Auto if enabled") },
        )
        FilterChip(
          selected = uiState.settings.lowRiskPolicy == RiskPolicy.CONFIRM_FIRST,
          onClick = { onSetRiskPolicy(RiskPolicy.CONFIRM_FIRST, null, null) },
          label = { Text("Ask confirmation") },
        )
      }

      Text("Medium Risk (create, rename, copy, clipboard)", style = MaterialTheme.typography.labelLarge)
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
          selected = uiState.settings.mediumRiskPolicy == RiskPolicy.AUTO_IF_ENABLED,
          onClick = { onSetRiskPolicy(null, RiskPolicy.AUTO_IF_ENABLED, null) },
          label = { Text("Auto if enabled") },
        )
        FilterChip(
          selected = uiState.settings.mediumRiskPolicy == RiskPolicy.CONFIRM_FIRST,
          onClick = { onSetRiskPolicy(null, RiskPolicy.CONFIRM_FIRST, null) },
          label = { Text("Ask confirmation") },
        )
      }

      Text("High Risk (delete files, irreversible actions)", style = MaterialTheme.typography.labelLarge)
      Text(
        "Strictly locked to explicit confirmation immediately before execution.",
        style = MaterialTheme.typography.bodySmall,
        color = RiskHighColor,
      )
    }
  }
}

@Composable
private fun OptionalIntegrationCard(
  title: String,
  status: String,
  description: String,
  onOpenSettings: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Card(
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    modifier = modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text(title, style = MaterialTheme.typography.titleMedium)
      Text(status, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
      Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      OutlinedButton(onClick = onOpenSettings) {
        Icon(Icons.Outlined.Settings, null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text("Open System Settings")
      }
    }
  }
}
