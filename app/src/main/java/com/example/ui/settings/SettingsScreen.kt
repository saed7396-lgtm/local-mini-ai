package com.example.ui.settings

import android.os.Build
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.core.model.AccentColorOption
import com.example.core.model.SearchProviderOption
import com.example.core.model.TextSizeOption
import com.example.core.model.ThemeMode
import com.example.data.preferences.SecureKeyStore

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
  uiState: SettingsUiState,
  onBack: () -> Unit,
  onSetThemeMode: (ThemeMode) -> Unit,
  onSetAccentColor: (AccentColorOption) -> Unit,
  onSetTextSize: (TextSizeOption) -> Unit,
  onSetLanguageLabel: (String) -> Unit,
  onSetAutoUnload: (Boolean) -> Unit,
  onSetVoiceSettings: (Boolean?, String?, Float?, Float?, Boolean?) -> Unit,
  onSetStrictOffline: (Boolean) -> Unit,
  onSetOnlineToolsEnabled: (Boolean) -> Unit = {},
  onSetSearchProvider: (SearchProviderOption) -> Unit = {},
  onSaveApiKey: (String, String) -> Unit = { _, _ -> },
  onClearAllConversations: () -> Unit,
  onClearAllMemories: () -> Unit,
  onClearAllNotes: () -> Unit = {},
  onOpenModels: () -> Unit,
  onOpenMemory: () -> Unit,
  onOpenNotes: () -> Unit = {},
  onOpenPersonalities: () -> Unit,
  onOpenAgentTools: () -> Unit,
  onClearStatus: () -> Unit,
) {
  val snackbarHostState = remember { SnackbarHostState() }
  var showLicensesDialog by remember { mutableStateOf(false) }
  var showDeleteChatsConfirm by remember { mutableStateOf(false) }
  var showDeleteMemoriesConfirm by remember { mutableStateOf(false) }
  var showDeleteNotesConfirm by remember { mutableStateOf(false) }
  var editingApiKeySlot by remember { mutableStateOf<Pair<String, String>?>(null) }
  var editingApiKeyValue by remember { mutableStateOf("") }
  var voiceMenuExpanded by remember { mutableStateOf(false) }
  var languageMenuExpanded by remember { mutableStateOf(false) }
  var searchProviderExpanded by remember { mutableStateOf(false) }

  LaunchedEffect(uiState.statusMessage) {
    uiState.statusMessage?.let {
      snackbarHostState.showSnackbar(it)
      onClearStatus()
    }
  }

  val settings = uiState.settings

  Scaffold(
    snackbarHost = { SnackbarHost(snackbarHostState) },
    topBar = {
      TopAppBar(
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
          }
        },
        title = { Text("Settings") },
      )
    },
  ) { innerPadding ->
    LazyColumn(
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      modifier = Modifier.fillMaxSize().padding(innerPadding).testTag("settings_list"),
    ) {
      // GENERAL
      item {
        SettingsSectionCard(title = "General", modifier = Modifier.widthIn(max = 720.dp)) {
          Text("Theme", style = MaterialTheme.typography.labelLarge)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.entries.forEach { mode ->
              FilterChip(
                selected = settings.themeMode == mode,
                onClick = { onSetThemeMode(mode) },
                label = { Text(mode.label) },
                modifier = Modifier.testTag("theme_chip_${mode.name}"),
              )
            }
          }

          Text("Accent Color", style = MaterialTheme.typography.labelLarge)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AccentColorOption.entries.forEach { accent ->
              FilterChip(
                selected = settings.accentColor == accent,
                onClick = { onSetAccentColor(accent) },
                label = { Text(accent.label) },
              )
            }
          }

          Text("Text Size", style = MaterialTheme.typography.labelLarge)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextSizeOption.entries.forEach { size ->
              FilterChip(
                selected = settings.textSize == size,
                onClick = { onSetTextSize(size) },
                label = { Text(size.label) },
              )
            }
          }

          ExposedDropdownMenuBox(
            expanded = languageMenuExpanded,
            onExpandedChange = { languageMenuExpanded = !languageMenuExpanded },
          ) {
            OutlinedTextField(
              value = settings.appLanguageLabel,
              onValueChange = {},
              readOnly = true,
              label = { Text("Language preference") },
              trailingIcon = {
                ExposedDropdownMenuDefaults.TrailingIcon(expanded = languageMenuExpanded)
              },
              modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
            )
            ExposedDropdownMenu(
              expanded = languageMenuExpanded,
              onDismissRequest = { languageMenuExpanded = false },
            ) {
              listOf("System Default", "English", "Español", "Français", "Deutsch", "العربية").forEach { lang ->
                DropdownMenuItem(
                  text = { Text(lang) },
                  onClick = {
                    languageMenuExpanded = false
                    onSetLanguageLabel(lang)
                  },
                )
              }
            }
          }

          SettingsLinkRow("Default Personality & Profiles", onOpenPersonalities)
          SettingsLinkRow("Default Model & Parameters", onOpenModels)
        }
      }

      // MODEL
      item {
        SettingsSectionCard(title = "Model & Performance", modifier = Modifier.widthIn(max = 720.dp)) {
          SettingsToggleRow(
            title = "Auto-cancel generation on background",
            subtitle = "Conserves battery and RAM when leaving the app.",
            checked = settings.autoUnloadOnBackground,
            onCheckedChange = onSetAutoUnload,
          )
          SettingsLinkRow("Manage GGUF Models & RAM", onOpenModels)
        }
      }

      // MEMORY & NOTES
      item {
        SettingsSectionCard(title = "Memory & Local Notes", modifier = Modifier.widthIn(max = 720.dp)) {
          SettingsLinkRow("Manage Persistent Memory & Import/Export", onOpenMemory)
          SettingsLinkRow("Manage Local Notes", onOpenNotes)
        }
      }

      // HYBRID ONLINE TOOLS & SEARCH
      item {
        SettingsSectionCard(title = "Hybrid Connectivity & Web Search", modifier = Modifier.widthIn(max = 720.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(
              imageVector =
                if (settings.onlineToolsEnabled && !settings.strictOfflineMode) Icons.Outlined.Public
                else Icons.Outlined.Shield,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
            )
            Text(
              text = "Local Gemma always remains your primary AI brain. Core chat, documents, notes, and offline tools require zero internet and zero API keys.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }

          val conn = uiState.connectivityStatus
          val netDesc =
            if (conn.isOnline) "${conn.transportLabel}${if (conn.isValidatedInternet) " (Validated)" else ""}${if (conn.isMetered) " • Metered" else ""}"
            else conn.transportLabel
          Text(
            text = "Device network status: $netDesc",
            style = MaterialTheme.typography.labelMedium,
          )

          SettingsToggleRow(
            title = "Enable Online Web Tools (Hybrid Mode)",
            subtitle = "Allows the local Gemma agent to invoke HTTPS web search, page extraction, research, and file downloads when online.",
            checked = settings.onlineToolsEnabled && !settings.strictOfflineMode,
            onCheckedChange = onSetOnlineToolsEnabled,
            switchTestTag = "online_tools_switch",
          )

          SettingsToggleRow(
            title = "Strict Offline Verification Lock",
            subtitle = "Hard-blocks all online tools and prefers offline-only speech engines.",
            checked = settings.strictOfflineMode,
            onCheckedChange = onSetStrictOffline,
            switchTestTag = "strict_offline_switch",
          )

          ExposedDropdownMenuBox(
            expanded = searchProviderExpanded,
            onExpandedChange = { searchProviderExpanded = !searchProviderExpanded },
          ) {
            OutlinedTextField(
              value = settings.searchProvider.label,
              onValueChange = {},
              readOnly = true,
              label = { Text("Web Search Provider") },
              trailingIcon = {
                ExposedDropdownMenuDefaults.TrailingIcon(expanded = searchProviderExpanded)
              },
              modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
            )
            ExposedDropdownMenu(
              expanded = searchProviderExpanded,
              onDismissRequest = { searchProviderExpanded = false },
            ) {
              SearchProviderOption.entries.forEach { option ->
                DropdownMenuItem(
                  text = { Text(option.label) },
                  onClick = {
                    searchProviderExpanded = false
                    onSetSearchProvider(option)
                  },
                )
              }
            }
          }

          HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
          Text(
            "Optional Search API Keys (Encrypted via Android Keystore)",
            style = MaterialTheme.typography.labelLarge,
          )
          Text(
            "DuckDuckGo & Wikipedia work without API keys. Add optional keys only if you prefer Brave, Tavily, or Serper.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )

          ApiKeySlotRow(
            label = "Brave Search API Key",
            configured = uiState.configuredKeys.hasBraveKey,
            onEdit = {
              editingApiKeyValue = ""
              editingApiKeySlot = SecureKeyStore.KEY_BRAVE_SEARCH to "Brave Search API Key"
            },
            onClear = { onSaveApiKey(SecureKeyStore.KEY_BRAVE_SEARCH, "") },
          )
          ApiKeySlotRow(
            label = "Tavily Search API Key",
            configured = uiState.configuredKeys.hasTavilyKey,
            onEdit = {
              editingApiKeyValue = ""
              editingApiKeySlot = SecureKeyStore.KEY_TAVILY to "Tavily Search API Key"
            },
            onClear = { onSaveApiKey(SecureKeyStore.KEY_TAVILY, "") },
          )
          ApiKeySlotRow(
            label = "Serper Google Search API Key",
            configured = uiState.configuredKeys.hasSerperKey,
            onEdit = {
              editingApiKeyValue = ""
              editingApiKeySlot = SecureKeyStore.KEY_SERPER to "Serper API Key"
            },
            onClear = { onSaveApiKey(SecureKeyStore.KEY_SERPER, "") },
          )

          SettingsLinkRow("Tool Permissions, Risk Policies & Audit Log", onOpenAgentTools)
        }
      }

      // VOICE
      item {
        SettingsSectionCard(title = "Voice (Local Speech)", modifier = Modifier.widthIn(max = 720.dp)) {
          Text(
            text = "Speech Recognition: ${uiState.voiceEngineStatus.description}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          SettingsToggleRow(
            title = "Strict offline speech engines only",
            subtitle = "Prevents falling back to network speech or TTS voices.",
            checked = settings.preferOfflineSpeech,
            onCheckedChange = { onSetVoiceSettings(it, null, null, null, null) },
          )
          SettingsToggleRow(
            title = "Auto-speak assistant responses",
            subtitle = "Automatically reads finished responses aloud using TTS.",
            checked = settings.autoSpeakResponses,
            onCheckedChange = { onSetVoiceSettings(null, null, null, null, it) },
          )

          val voices = uiState.voiceOutputStatus.availableVoices
          ExposedDropdownMenuBox(
            expanded = voiceMenuExpanded,
            onExpandedChange = { voiceMenuExpanded = !voiceMenuExpanded },
          ) {
            OutlinedTextField(
              value = settings.ttsVoiceName.ifBlank { "System Default Offline Voice" },
              onValueChange = {},
              readOnly = true,
              label = { Text("TTS Voice") },
              trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = voiceMenuExpanded) },
              modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
            )
            ExposedDropdownMenu(
              expanded = voiceMenuExpanded,
              onDismissRequest = { voiceMenuExpanded = false },
            ) {
              if (voices.isEmpty()) {
                DropdownMenuItem(
                  text = { Text("System default voice") },
                  onClick = { voiceMenuExpanded = false },
                )
              } else {
                voices.forEach { v ->
                  DropdownMenuItem(
                    text = {
                      Text("${v.localeLabel} (${if (v.isOffline) "Offline" else "Network"})")
                    },
                    onClick = {
                      voiceMenuExpanded = false
                      onSetVoiceSettings(null, v.name, null, null, null)
                    },
                  )
                }
              }
            }
          }

          Text(
            "Speech Speed: ${"%.2f".format(settings.ttsSpeechRate)}x",
            style = MaterialTheme.typography.bodySmall,
          )
          Slider(
            value = settings.ttsSpeechRate,
            onValueChange = { onSetVoiceSettings(null, null, it, null, null) },
            valueRange = 0.5f..2.0f,
          )

          Text(
            "Speech Pitch: ${"%.2f".format(settings.ttsPitch)}x",
            style = MaterialTheme.typography.bodySmall,
          )
          Slider(
            value = settings.ttsPitch,
            onValueChange = { onSetVoiceSettings(null, null, null, it, null) },
            valueRange = 0.5f..2.0f,
          )
        }
      }

      // DATA MANAGEMENT
      item {
        SettingsSectionCard(title = "Local Data & Storage", modifier = Modifier.widthIn(max = 720.dp)) {
          Text(
            "Conversations, persistent memories, local notes, and agent audit logs are stored locally inside an unbacked-up Room database.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            OutlinedButton(onClick = { showDeleteChatsConfirm = true }) {
              Text("Delete All Chats", color = MaterialTheme.colorScheme.error)
            }
            OutlinedButton(onClick = { showDeleteMemoriesConfirm = true }) {
              Text("Delete All Memory", color = MaterialTheme.colorScheme.error)
            }
            OutlinedButton(onClick = { showDeleteNotesConfirm = true }) {
              Text("Delete All Notes", color = MaterialTheme.colorScheme.error)
            }
          }
        }
      }

      // ABOUT
      item {
        SettingsSectionCard(title = "About & Diagnostics", modifier = Modifier.widthIn(max = 720.dp)) {
          Text("Offline Chat v1.1.0", style = MaterialTheme.typography.titleSmall)
          Text(
            "Device: ${Build.MANUFACTURER} ${Build.MODEL} • Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n" +
              "Engine: llama.cpp via Llamatik • Loaded: ${uiState.runtimeStats.loadedModelName.ifBlank { "None" }}\n" +
              "RAM: ${uiState.runtimeStats.availableRamMb} MB free / ${uiState.runtimeStats.totalRamMb} MB total",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          OutlinedButton(onClick = { showLicensesDialog = true }) {
            Text("Open-Source Acknowledgments & Licenses")
          }
        }
      }
    }
  }

  editingApiKeySlot?.let { (slotKey, title) ->
    AlertDialog(
      onDismissRequest = { editingApiKeySlot = null },
      title = { Text(title) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            "Stored locally using Android Keystore AES-256-GCM encryption. Never logged or shared except over HTTPS with the selected search API.",
            style = MaterialTheme.typography.bodySmall,
          )
          OutlinedTextField(
            value = editingApiKeyValue,
            onValueChange = { editingApiKeyValue = it },
            label = { Text("Enter API key") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
        }
      },
      confirmButton = {
        Button(
          onClick = {
            onSaveApiKey(slotKey, editingApiKeyValue)
            editingApiKeySlot = null
          },
          enabled = editingApiKeyValue.isNotBlank(),
        ) { Text("Save Key") }
      },
      dismissButton = {
        TextButton(onClick = { editingApiKeySlot = null }) { Text("Cancel") }
      },
    )
  }

  if (showLicensesDialog) {
    AlertDialog(
      onDismissRequest = { showLicensesDialog = false },
      title = { Text("Open-Source Acknowledgments") },
      text = {
        Text(
          "• llama.cpp / GGML (MIT License) — local GGUF inference engine\n" +
            "• Llamatik (Apache-2.0) — Kotlin/JNI llama.cpp runtime bridge\n" +
            "• Apache PDFBox-Android (Apache-2.0) — local PDF text extraction\n" +
            "• OkHttp (Apache-2.0) — TLS HTTPS client for optional online tools\n" +
            "• Jetpack Compose, Room, DataStore, WorkManager, Navigation (Apache-2.0)\n" +
            "• Coil & Kotlinx Serialization (Apache-2.0)\n\n" +
            "Gemma model weights are subject to Google's Gemma Terms of Use and are imported separately by the user.",
          style = MaterialTheme.typography.bodySmall,
        )
      },
      confirmButton = {
        TextButton(onClick = { showLicensesDialog = false }) { Text("Close") }
      },
    )
  }

  if (showDeleteChatsConfirm) {
    AlertDialog(
      onDismissRequest = { showDeleteChatsConfirm = false },
      title = { Text("Delete all conversations?") },
      text = { Text("This permanently deletes all local conversations and messages.") },
      confirmButton = {
        Button(
          onClick = { showDeleteChatsConfirm = false; onClearAllConversations() },
          colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
        ) { Text("Delete") }
      },
      dismissButton = {
        TextButton(onClick = { showDeleteChatsConfirm = false }) { Text("Cancel") }
      },
    )
  }

  if (showDeleteMemoriesConfirm) {
    AlertDialog(
      onDismissRequest = { showDeleteMemoriesConfirm = false },
      title = { Text("Delete all memories?") },
      text = { Text("This permanently clears all saved local memories.") },
      confirmButton = {
        Button(
          onClick = { showDeleteMemoriesConfirm = false; onClearAllMemories() },
          colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
        ) { Text("Delete") }
      },
      dismissButton = {
        TextButton(onClick = { showDeleteMemoriesConfirm = false }) { Text("Cancel") }
      },
    )
  }

  if (showDeleteNotesConfirm) {
    AlertDialog(
      onDismissRequest = { showDeleteNotesConfirm = false },
      title = { Text("Delete all local notes?") },
      text = { Text("This permanently deletes all local notes stored on-device.") },
      confirmButton = {
        Button(
          onClick = { showDeleteNotesConfirm = false; onClearAllNotes() },
          colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
        ) { Text("Delete") }
      },
      dismissButton = {
        TextButton(onClick = { showDeleteNotesConfirm = false }) { Text("Cancel") }
      },
    )
  }
}

@Composable
private fun ApiKeySlotRow(
  label: String,
  configured: Boolean,
  onEdit: () -> Unit,
  onClear: () -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
      Icon(Icons.Outlined.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
      Spacer(Modifier.width(8.dp))
      Column {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(
          text = if (configured) "Configured (Encrypted)" else "Not set",
          style = MaterialTheme.typography.labelSmall,
          color =
            if (configured) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
      TextButton(onClick = onEdit) {
        Text(if (configured) "Replace" else "Set")
      }
      if (configured) {
        TextButton(onClick = onClear) {
          Text("Clear", color = MaterialTheme.colorScheme.error)
        }
      }
    }
  }
}

@Composable
private fun SettingsSectionCard(
  title: String,
  modifier: Modifier = Modifier,
  content: @Composable () -> Unit,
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
      Text(
        text = title,
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.primary,
      )
      content()
    }
  }
}

@Composable
private fun SettingsToggleRow(
  title: String,
  subtitle: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  switchTestTag: String? = null,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
      Text(title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
      Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Switch(
      checked = checked,
      onCheckedChange = onCheckedChange,
      modifier = if (switchTestTag != null) Modifier.testTag(switchTestTag) else Modifier,
    )
  }
}

@Composable
private fun SettingsLinkRow(title: String, onClick: () -> Unit) {
  Row(
    modifier =
      Modifier
        .fillMaxWidth()
        .clickable(onClick = onClick)
        .padding(vertical = 8.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(title, style = MaterialTheme.typography.bodyMedium)
    Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
  }
}

