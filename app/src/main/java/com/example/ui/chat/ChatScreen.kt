package com.example.ui.chat

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.agent.controller.PendingToolConfirmation
import com.example.core.model.ChatMessage
import com.example.core.model.Personality
import com.example.core.model.ToolRiskLevel
import com.example.ui.theme.RiskHighColor
import com.example.ui.theme.RiskLowColor
import com.example.ui.theme.RiskMediumColor

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(
  uiState: ChatUiState,
  personalities: List<Personality>,
  onOpenDrawer: () -> Unit,
  onNewChat: () -> Unit,
  onOpenModels: () -> Unit,
  onOpenAgentTools: () -> Unit,
  onComposerChange: (String) -> Unit,
  onSend: () -> Unit,
  onStopGeneration: () -> Unit,
  onAttachUri: (android.net.Uri) -> Unit,
  onRemoveAttachment: (String) -> Unit,
  onRegenerate: (ChatMessage) -> Unit,
  onRetryFailed: (ChatMessage) -> Unit = onRegenerate,
  onEditAndResend: (ChatMessage, String) -> Unit,
  onToggleSaveMessage: (ChatMessage) -> Unit,
  onSwitchPersonality: (String) -> Unit,
  onResolveToolConfirmation: (Boolean) -> Unit,
  onStartVoice: () -> Unit,
  onStopVoice: () -> Unit,
  onOpenVoiceSession: () -> Unit = {},
  onEditVoicePreview: (String) -> Unit,
  onApplyVoicePreview: (Boolean) -> Unit,
  onDismissVoicePreview: () -> Unit,
  onSpeakMessage: (ChatMessage) -> Unit,
  onPauseSpeech: () -> Unit,
  onResumeSpeech: () -> Unit,
  onStopSpeech: () -> Unit,
  onShareText: (String) -> Unit,
  onSnackbarConsumed: () -> Unit,
  onShowMessage: (String) -> Unit,
) {
  val context = LocalContext.current
  val snackbarHostState = remember { SnackbarHostState() }
  val listState = rememberLazyListState()

  var showAttachChooser by remember { mutableStateOf(false) }
  var showPersonalityMenu by remember { mutableStateOf(false) }
  var editingMessage by remember { mutableStateOf<ChatMessage?>(null) }
  var editingText by remember { mutableStateOf("") }
  var pendingVoiceLaunchAfterPerm by remember { mutableStateOf(false) }

  val documentPickerLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
      uris.forEach { onAttachUri(it) }
    }

  val photoPickerLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      if (uri != null) onAttachUri(uri)
    }

  val micPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      val launchSession = pendingVoiceLaunchAfterPerm
      pendingVoiceLaunchAfterPerm = false
      if (granted) {
        if (launchSession) onOpenVoiceSession() else onStartVoice()
      } else {
        onShowMessage("Microphone permission denied. Voice mode requires microphone access.")
      }
    }

  fun launchVoiceWithPermission(forFullSession: Boolean) {
    val granted =
      ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED
    if (granted) {
      if (forFullSession) onOpenVoiceSession() else onStartVoice()
    } else {
      pendingVoiceLaunchAfterPerm = forFullSession
      micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }
  }

  LaunchedEffect(uiState.snackbarMessage) {
    val msg = uiState.snackbarMessage
    if (msg != null) {
      snackbarHostState.showSnackbar(msg)
      onSnackbarConsumed()
    }
  }

  LaunchedEffect(uiState.messages.size, uiState.streamingContent) {
    val total = uiState.messages.size + if (uiState.isGenerating) 1 else 0
    if (total > 0) {
      listState.animateScrollToItem(total - 1)
    }
  }

  Scaffold(
    snackbarHost = { SnackbarHost(snackbarHostState) },
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    topBar = {
      TopAppBar(
        colors =
          TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
          ),
        navigationIcon = {
          IconButton(
            onClick = onOpenDrawer,
            modifier = Modifier.testTag("top_menu_button"),
          ) {
            Icon(Icons.Outlined.Menu, contentDescription = "Open sidebar")
          }
        },
        title = {
          Column(modifier = Modifier.clickable { showPersonalityMenu = true }) {
            Text(
              text = uiState.activeConversation?.title ?: "Offline Chat",
              style = MaterialTheme.typography.titleMedium,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
              Text(
                text = uiState.loadedModel?.displayName ?: "No model loaded",
                style = MaterialTheme.typography.labelSmall,
                color =
                  if (uiState.loadedModel != null) MaterialTheme.colorScheme.primary
                  else MaterialTheme.colorScheme.error,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = " • ${uiState.activePersonality?.name ?: "General"}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
              )
              DropdownMenu(
                expanded = showPersonalityMenu,
                onDismissRequest = { showPersonalityMenu = false },
              ) {
                personalities.forEach { p ->
                  DropdownMenuItem(
                    text = {
                      Column {
                        Text(p.name, fontWeight = FontWeight.Medium)
                        Text(p.description, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                      }
                    },
                    leadingIcon = { Icon(Icons.Outlined.Face, null) },
                    onClick = {
                      showPersonalityMenu = false
                      onSwitchPersonality(p.id)
                    },
                  )
                }
              }
            }
          }
        },
        actions = {
          val onlineReady =
            uiState.settings.agentEnabled &&
              !uiState.settings.emergencyDisableAgent &&
              !uiState.settings.strictOfflineMode &&
              uiState.settings.onlineToolsEnabled &&
              uiState.connectivityStatus.isOnline
          val modeLabel =
            when {
              uiState.settings.strictOfflineMode -> "Offline"
              onlineReady -> "Hybrid"
              uiState.settings.onlineToolsEnabled && !uiState.connectivityStatus.isOnline -> "No Net"
              else -> "Local"
            }
          Surface(
            shape = RoundedCornerShape(14.dp),
            color =
              if (onlineReady) MaterialTheme.colorScheme.primaryContainer
              else MaterialTheme.colorScheme.surfaceContainer,
            modifier =
              Modifier
                .clickable(onClick = onOpenAgentTools)
                .testTag("connectivity_mode_pill"),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Icon(
                imageVector =
                  when {
                    onlineReady -> Icons.Outlined.Public
                    uiState.settings.onlineToolsEnabled && !uiState.connectivityStatus.isOnline ->
                      Icons.Outlined.CloudOff
                    else -> Icons.Outlined.Shield
                  },
                contentDescription = "Connection and tool mode: $modeLabel",
                modifier = Modifier.size(14.dp),
                tint =
                  if (onlineReady) MaterialTheme.colorScheme.primary
                  else MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Text(
                text = modeLabel,
                style = MaterialTheme.typography.labelSmall,
                color =
                  if (onlineReady) MaterialTheme.colorScheme.primary
                  else MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
          if (uiState.settings.agentEnabled && !uiState.settings.emergencyDisableAgent) {
            IconButton(onClick = onOpenAgentTools) {
              Icon(
                Icons.Outlined.Build,
                contentDescription = "Agent tools enabled",
                tint = MaterialTheme.colorScheme.primary,
              )
            }
          }
          IconButton(
            onClick = onNewChat,
            modifier = Modifier.testTag("top_new_chat_button"),
          ) {
            Icon(Icons.Outlined.EditNote, contentDescription = "New conversation")
          }
        },
      )
    },
    bottomBar = {
      Box(
        modifier = Modifier.fillMaxWidth().imePadding().navigationBarsPadding(),
        contentAlignment = Alignment.Center,
      ) {
        MessageComposer(
          text = uiState.composerText,
          onTextChange = onComposerChange,
          attachments = uiState.pendingAttachments,
          isProcessingAttachment = uiState.isProcessingAttachment,
          isGenerating = uiState.isGenerating,
          voiceInputState = uiState.voiceInputState,
          voicePreviewText = uiState.voiceTranscriptionPreview,
          onVoicePreviewEdit = onEditVoicePreview,
          onApplyVoicePreview = onApplyVoicePreview,
          onDismissVoicePreview = onDismissVoicePreview,
          onStartVoice = { launchVoiceWithPermission(forFullSession = false) },
          onStopVoice = onStopVoice,
          onOpenVoiceSession = { launchVoiceWithPermission(forFullSession = true) },
          onAttachClick = { showAttachChooser = true },
          onRemoveAttachment = onRemoveAttachment,
          onSendClick = onSend,
          onStopGenerationClick = onStopGeneration,
          modifier = Modifier.widthIn(max = 760.dp),
        )
      }
    },
  ) { innerPadding ->
    Box(
      modifier = Modifier.fillMaxSize().padding(innerPadding),
      contentAlignment = Alignment.TopCenter,
    ) {
      if (uiState.messages.isEmpty() && !uiState.isGenerating) {
        EmptyChatState(
          uiState = uiState,
          onOpenModels = onOpenModels,
          onOpenVoiceSession = { launchVoiceWithPermission(forFullSession = true) },
          onPromptSuggestion = { suggestion -> onComposerChange(suggestion) },
          modifier = Modifier.widthIn(max = 720.dp),
        )
      } else {
        LazyColumn(
          state = listState,
          contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
          modifier = Modifier.widthIn(max = 760.dp).fillMaxSize(),
        ) {
          items(uiState.messages, key = { it.id }) { msg ->
            MessageBubble(
              message = msg,
              voiceOutputStatus = uiState.voiceOutputStatus,
              onCopy = { onShowMessage("Copied to clipboard") },
              onRegenerate = { onRegenerate(msg) },
              onRetryFailed = { onRetryFailed(msg) },
              onEditUserMessage = {
                editingMessage = msg
                editingText = msg.content
              },
              onShare = { onShareText(msg.content) },
              onReadAloud = { onSpeakMessage(msg) },
              onPauseSpeech = onPauseSpeech,
              onResumeSpeech = onResumeSpeech,
              onStopSpeech = onStopSpeech,
              onToggleSave = { onToggleSaveMessage(msg) },
            )
          }

          if (uiState.isGenerating) {
            item(key = "streaming_assistant") {
              StreamingAssistantCard(
                streamingText = uiState.streamingContent,
                agentStatus = uiState.activeAgentStatus,
                modelName = uiState.loadedModel?.displayName ?: "Local Gemma",
              )
            }
          }
        }
      }
    }
  }

  if (showAttachChooser) {
    AlertDialog(
      onDismissRequest = { showAttachChooser = false },
      title = { Text("Attach local file") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            "Files are processed strictly on-device. Supported: TXT, MD, PDF, DOCX, CSV, JSON, source code, and images.",
            style = MaterialTheme.typography.bodySmall,
          )
          OutlinedButton(
            onClick = {
              showAttachChooser = false
              documentPickerLauncher.launch(arrayOf("*/*"))
            },
            modifier = Modifier.fillMaxWidth(),
          ) {
            Icon(Icons.AutoMirrored.Outlined.InsertDriveFile, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Choose document (PDF, DOCX, TXT, HTML, XML, Code)")
          }
          OutlinedButton(
            onClick = {
              showAttachChooser = false
              photoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
              )
            },
            modifier = Modifier.fillMaxWidth(),
          ) {
            Icon(Icons.Outlined.Image, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Choose image via Photo Picker")
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showAttachChooser = false }) { Text("Close") }
      },
    )
  }

  editingMessage?.let { target ->
    AlertDialog(
      onDismissRequest = { editingMessage = null },
      title = { Text("Edit and resend") },
      text = {
        OutlinedTextField(
          value = editingText,
          onValueChange = { editingText = it },
          modifier = Modifier.fillMaxWidth(),
          maxLines = 6,
        )
      },
      confirmButton = {
        Button(
          onClick = {
            val text = editingText
            editingMessage = null
            onEditAndResend(target, text)
          }
        ) {
          Text("Resend")
        }
      },
      dismissButton = {
        TextButton(onClick = { editingMessage = null }) { Text("Cancel") }
      },
    )
  }

  uiState.pendingConfirmation?.let { pending ->
    AgentConfirmationDialog(
      pending = pending,
      onApprove = { onResolveToolConfirmation(true) },
      onDeny = { onResolveToolConfirmation(false) },
    )
  }
}

@Composable
private fun StreamingAssistantCard(
  streamingText: String,
  agentStatus: String?,
  modelName: String,
) {
  Column(
    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
      Text(
        text = agentStatus ?: "$modelName is generating...",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
      )
    }
    if (streamingText.isNotBlank()) {
      MarkdownRenderer(markdown = streamingText)
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmptyChatState(
  uiState: ChatUiState,
  onOpenModels: () -> Unit,
  onOpenVoiceSession: () -> Unit,
  onPromptSuggestion: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier.fillMaxSize().padding(24.dp),
    verticalArrangement = Arrangement.Center,
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    if (uiState.availableModels.isEmpty() || uiState.loadedModel == null) {
      Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier =
          Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp)),
      ) {
        Column(
          modifier = Modifier.padding(20.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Image(
            painter = painterResource(id = R.drawable.img_local_model_setup_1796470034418),
            contentDescription = "On-device private Gemma setup illustration",
            contentScale = ContentScale.Crop,
            modifier =
              Modifier
                .fillMaxWidth()
                .height(150.dp)
                .clip(RoundedCornerShape(14.dp)),
          )
          Text(
            text =
              if (uiState.availableModels.isEmpty()) "Set Up Local Gemma Model"
              else "Load a Local Model to Chat",
            style = MaterialTheme.typography.titleLarge,
          )
          Text(
            text =
              if (uiState.availableModels.isEmpty())
                "Offline Chat runs 100% locally using llama.cpp. Import a compatible Gemma GGUF model (such as Gemma 2 2B or Gemma 3 1B/4B Q4_K_M) from your device storage."
              else
                "You have ${uiState.availableModels.size} local model(s) imported. Open Model Manager to load one into memory.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Button(
            onClick = onOpenModels,
            modifier = Modifier.fillMaxWidth().testTag("setup_open_models_button"),
          ) {
            Icon(Icons.Outlined.Memory, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(
              if (uiState.availableModels.isEmpty()) "Import Gemma GGUF Model"
              else "Open Model Manager"
            )
          }
        }
      }
    } else {
      Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.size(56.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            Icons.Outlined.AutoAwesome,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(28.dp),
          )
        }
      }
      Spacer(Modifier.height(16.dp))
      Text(
        text = "Private Offline Assistant",
        style = MaterialTheme.typography.headlineMedium,
      )
      Spacer(Modifier.height(6.dp))
      Text(
        text =
          uiState.activePersonality?.greeting?.ifBlank { null }
            ?: "Running ${uiState.loadedModel.displayName} locally on your device.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Spacer(Modifier.height(20.dp))
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        val prompts =
          listOf(
            "Summarize key ideas cleanly",
            "Write a Kotlin coroutine example",
            "Check my battery and storage",
            "Draft a concise email offline",
          )
        prompts.forEach { sample ->
          AssistChip(
            onClick = { onPromptSuggestion(sample) },
            label = { Text(sample) },
          )
        }
      }
      Spacer(Modifier.height(14.dp))
      OutlinedButton(
        onClick = onOpenVoiceSession,
        modifier = Modifier.testTag("empty_start_voice_button"),
      ) {
        Icon(Icons.Outlined.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("Start Offline Voice Chat")
      }
      Spacer(Modifier.height(12.dp))
      val onlineReady =
        uiState.settings.agentEnabled &&
          !uiState.settings.emergencyDisableAgent &&
          !uiState.settings.strictOfflineMode &&
          uiState.settings.onlineToolsEnabled &&
          uiState.connectivityStatus.isOnline
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          imageVector = if (onlineReady) Icons.Outlined.Public else Icons.Outlined.Shield,
          contentDescription = null,
          modifier = Modifier.size(15.dp),
          tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.width(6.dp))
        Text(
          text =
            if (onlineReady)
              "Local Gemma brain • Online web tools ready (${uiState.connectivityStatus.transportLabel})"
            else
              "Local Gemma inference • Strict offline mode",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}

@Composable
fun AgentConfirmationDialog(
  pending: PendingToolConfirmation,
  onApprove: () -> Unit,
  onDeny: () -> Unit,
) {
  val riskColor =
    when (pending.riskLevel) {
      ToolRiskLevel.LOW -> RiskLowColor
      ToolRiskLevel.MEDIUM -> RiskMediumColor
      ToolRiskLevel.HIGH -> RiskHighColor
    }

  AlertDialog(
    onDismissRequest = onDeny,
    icon = {
      Icon(
        Icons.Outlined.WarningAmber,
        contentDescription = "Confirmation required",
        tint = riskColor,
      )
    },
    title = {
      Text(if (pending.isOnlineTool) "Confirm Online Web Action" else "Confirm Device Action")
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          Surface(
            shape = RoundedCornerShape(8.dp),
            color = riskColor.copy(alpha = 0.14f),
          ) {
            Text(
              text = "${pending.riskLevel.label} • ${pending.toolName}",
              color = riskColor,
              style = MaterialTheme.typography.labelLarge,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
          }
          Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
          ) {
            Text(
              text = if (pending.isOnlineTool) "Online HTTPS" else "Local Device",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
          }
        }
        Text(text = pending.description, style = MaterialTheme.typography.bodyMedium)
        Text(
          text = pending.reason,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Surface(
          shape = RoundedCornerShape(8.dp),
          color = MaterialTheme.colorScheme.surfaceContainer,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = pending.argumentsJson,
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(10.dp),
          )
        }
      }
    },
    confirmButton = {
      Button(
        onClick = onApprove,
        colors = ButtonDefaults.buttonColors(containerColor = riskColor),
        modifier = Modifier.testTag("confirm_tool_allow_button"),
      ) {
        Text("Allow once")
      }
    },
    dismissButton = {
      TextButton(
        onClick = onDeny,
        modifier = Modifier.testTag("confirm_tool_deny_button"),
      ) {
        Text("Deny")
      }
    },
  )
}
