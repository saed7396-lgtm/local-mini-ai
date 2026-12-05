package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.core.model.AppSettings
import com.example.core.model.Conversation
import com.example.ui.agent.AgentToolsScreen
import com.example.ui.agent.AgentViewModel
import com.example.ui.chat.ChatScreen
import com.example.ui.chat.ChatViewModel
import com.example.ui.devicecontrol.DeviceControlScreen
import com.example.ui.devicecontrol.DeviceControlViewModel
import com.example.ui.memory.MemoryScreen
import com.example.ui.memory.MemoryViewModel
import com.example.ui.models.ModelsScreen
import com.example.ui.models.ModelsViewModel
import com.example.ui.navigation.AgentToolsRoute
import com.example.ui.navigation.ArchivedChatsRoute
import com.example.ui.navigation.ChatRoute
import com.example.ui.navigation.DeviceControlRoute
import com.example.ui.navigation.MemoryRoute
import com.example.ui.navigation.ModelsRoute
import com.example.ui.navigation.NotesRoute
import com.example.ui.navigation.PersonalitiesRoute
import com.example.ui.navigation.SavedItemsRoute
import com.example.ui.navigation.SettingsRoute
import com.example.ui.navigation.VoiceConversationRoute
import com.example.ui.notes.NotesScreen
import com.example.ui.notes.NotesViewModel
import com.example.ui.personalities.PersonalitiesScreen
import com.example.ui.personalities.PersonalitiesViewModel
import com.example.ui.settings.SettingsScreen
import com.example.ui.settings.SettingsViewModel
import com.example.ui.sidebar.AppDrawerContent
import com.example.ui.sidebar.ArchivedChatsScreen
import com.example.ui.sidebar.SavedItemsScreen
import com.example.ui.theme.OfflineChatTheme
import com.example.ui.voice.VoiceConversationScreen
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    val container = (application as OfflineChatApp).container
    setContent {
      OfflineChatRoot(container = container)
    }
  }
}

@Composable
fun OfflineChatRoot(container: AppContainer) {
  val settings by
    container.settingsDataStore.settingsFlow.collectAsStateWithLifecycle(initialValue = AppSettings())

  OfflineChatTheme(
    themeMode = settings.themeMode,
    accentColor = settings.accentColor,
    textSize = settings.textSize,
  ) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    val chatVm: ChatViewModel = viewModel(factory = ChatViewModel.Factory(container))
    val modelsVm: ModelsViewModel = viewModel(factory = ModelsViewModel.Factory(container))
    val memoryVm: MemoryViewModel = viewModel(factory = MemoryViewModel.Factory(container))
    val notesVm: NotesViewModel = viewModel(factory = NotesViewModel.Factory(container))
    val personalitiesVm: PersonalitiesViewModel =
      viewModel(factory = PersonalitiesViewModel.Factory(container))
    val agentVm: AgentViewModel = viewModel(factory = AgentViewModel.Factory(container))
    val deviceControlVm: DeviceControlViewModel =
      viewModel(factory = DeviceControlViewModel.Factory(context, container))
    val settingsVm: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory(container))

    val chatState by chatVm.uiState.collectAsStateWithLifecycle()
    val sidebarConvs by chatVm.sidebarConversations.collectAsStateWithLifecycle()
    val archivedConvs by chatVm.archivedConversations.collectAsStateWithLifecycle()
    val savedMessages by chatVm.savedMessages.collectAsStateWithLifecycle()
    val personalities by chatVm.personalities.collectAsStateWithLifecycle()
    val searchQuery by chatVm.searchQuery.collectAsStateWithLifecycle()

    var renamingConv by remember { mutableStateOf<Conversation?>(null) }
    var renameText by remember { mutableStateOf("") }

    val importConvLauncher =
      rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val raw =
          runCatching { context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText() }
            .getOrNull()
        if (raw != null) chatVm.importConversationJson(raw)
      }

    fun shareTextContent(content: String) {
      val shareIntent =
        Intent(Intent.ACTION_SEND).apply {
          type = "text/plain"
          putExtra(Intent.EXTRA_TEXT, content)
        }
      context.startActivity(Intent.createChooser(shareIntent, "Share via"))
    }

    LaunchedEffect(Unit) {
      chatVm.shareTextEvent.collect { text -> shareTextContent(text) }
    }

    NavHost(navController = navController, startDestination = ChatRoute) {
      composable<ChatRoute> {
        ModalNavigationDrawer(
          drawerState = drawerState,
          drawerContent = {
            ModalDrawerSheet {
              AppDrawerContent(
                conversations = sidebarConvs,
                activeConversationId = chatState.activeConversation?.id,
                searchQuery = searchQuery,
                onSearchChange = chatVm::updateSearchQuery,
                onNewChat = {
                  chatVm.startNewConversation()
                  scope.launch { drawerState.close() }
                },
                onSelectConversation = { id ->
                  chatVm.selectConversation(id)
                  scope.launch { drawerState.close() }
                },
                onRenameConversation = { conv ->
                  renamingConv = conv
                  renameText = conv.title
                },
                onArchiveConversation = { id -> chatVm.archiveConversation(id, true) },
                onDeleteConversation = { id -> chatVm.deleteConversation(id) },
                onExportConversation = { id ->
                  chatVm.selectConversation(id)
                  chatVm.exportCurrentConversation(asMarkdown = true)
                  scope.launch { drawerState.close() }
                },
                onImportConversationClick = {
                  importConvLauncher.launch(arrayOf("application/json", "*/*"))
                },
                onNavigateSaved = {
                  scope.launch { drawerState.close() }
                  navController.navigate(SavedItemsRoute)
                },
                onNavigateArchived = {
                  scope.launch { drawerState.close() }
                  navController.navigate(ArchivedChatsRoute)
                },
                onNavigateNotes = {
                  scope.launch { drawerState.close() }
                  navController.navigate(NotesRoute)
                },
                onNavigateModels = {
                  scope.launch { drawerState.close() }
                  navController.navigate(ModelsRoute)
                },
                onNavigateMemory = {
                  scope.launch { drawerState.close() }
                  navController.navigate(MemoryRoute)
                },
                onNavigatePersonalities = {
                  scope.launch { drawerState.close() }
                  navController.navigate(PersonalitiesRoute)
                },
                onNavigateAgentTools = {
                  scope.launch { drawerState.close() }
                  navController.navigate(AgentToolsRoute)
                },
                onNavigateDeviceControl = {
                  scope.launch { drawerState.close() }
                  navController.navigate(DeviceControlRoute)
                },
                onNavigateSettings = {
                  scope.launch { drawerState.close() }
                  navController.navigate(SettingsRoute)
                },
              )
            }
          },
        ) {
          ChatScreen(
            uiState = chatState,
            personalities = personalities,
            onOpenDrawer = { scope.launch { drawerState.open() } },
            onNewChat = chatVm::startNewConversation,
            onOpenModels = { navController.navigate(ModelsRoute) },
            onOpenAgentTools = { navController.navigate(AgentToolsRoute) },
            onComposerChange = chatVm::updateComposerText,
            onSend = chatVm::sendMessage,
            onStopGeneration = chatVm::stopGeneration,
            onAttachUri = chatVm::attachFile,
            onRemoveAttachment = chatVm::removePendingAttachment,
            onRegenerate = chatVm::regenerateResponse,
            onRetryFailed = chatVm::retryFailedMessage,
            onEditAndResend = chatVm::editAndResendMessage,
            onToggleSaveMessage = { msg -> chatVm.toggleMessageSaved(msg.id, !msg.isSaved) },
            onSwitchPersonality = chatVm::switchPersonality,
            onResolveToolConfirmation = chatVm::resolveToolConfirmation,
            onStartVoice = chatVm::startVoiceInput,
            onStopVoice = chatVm::stopVoiceInput,
            onOpenVoiceSession = {
              chatVm.startVoiceConversation()
              navController.navigate(VoiceConversationRoute)
            },
            onEditVoicePreview = chatVm::updateVoiceTranscription,
            onApplyVoicePreview = chatVm::applyVoiceTranscriptionToComposer,
            onDismissVoicePreview = chatVm::dismissVoiceTranscription,
            onSpeakMessage = chatVm::speakMessage,
            onPauseSpeech = chatVm::pauseSpeech,
            onResumeSpeech = chatVm::resumeSpeech,
            onStopSpeech = chatVm::stopSpeech,
            onShareText = ::shareTextContent,
            onSnackbarConsumed = chatVm::consumeSnackbar,
            onShowMessage = chatVm::showMessage,
          )
        }
      }

      composable<VoiceConversationRoute> {
        VoiceConversationScreen(
          uiState = chatState,
          onPause = chatVm::pauseVoiceConversation,
          onResume = chatVm::resumeVoiceConversation,
          onStopTurn = chatVm::stopVoiceConversationTurn,
          onInterruptAndSpeak = chatVm::interruptAndSpeakInVoice,
          onSendPartialNow = chatVm::sendCurrentVoiceUtteranceNow,
          onToggleAutoListen = chatVm::toggleVoiceAutoListen,
          onRetry = chatVm::retryVoiceConversation,
          onEndSession = {
            chatVm.endVoiceConversation()
            navController.popBackStack()
          },
          onOpenModels = {
            chatVm.endVoiceConversation()
            navController.navigate(ModelsRoute) {
              popUpTo(ChatRoute)
            }
          },
          onResolveToolConfirmation = chatVm::resolveToolConfirmation,
        )
      }

      composable<ModelsRoute> {
        val state by modelsVm.uiState.collectAsStateWithLifecycle()
        ModelsScreen(
          uiState = state,
          onBack = { navController.popBackStack() },
          onImportModelUri = modelsVm::importModel,
          onLoadModel = modelsVm::loadModel,
          onUnloadModel = modelsVm::unloadModel,
          onDeleteModel = modelsVm::deleteModel,
          onSaveParams = modelsVm::updateInferenceParams,
          onRefreshStats = modelsVm::refreshStats,
          onClearStatus = modelsVm::clearStatus,
        )
      }

      composable<MemoryRoute> {
        val state by memoryVm.uiState.collectAsStateWithLifecycle()
        MemoryScreen(
          uiState = state,
          onBack = { navController.popBackStack() },
          onSearchChange = memoryVm::updateSearch,
          onSelectCategory = memoryVm::selectCategory,
          onAddMemory = memoryVm::saveMemory,
          onUpdateMemory = memoryVm::updateMemory,
          onDeleteMemory = memoryVm::deleteMemory,
          onToggleAutoMemory = memoryVm::setAutoMemoryEnabled,
          onExportJson = memoryVm::exportMemoriesJson,
          onImportJson = memoryVm::importMemoriesJson,
          onShareExport = ::shareTextContent,
          onClearStatus = memoryVm::clearStatus,
        )
      }

      composable<NotesRoute> {
        val state by notesVm.uiState.collectAsStateWithLifecycle()
        NotesScreen(
          uiState = state,
          onBack = { navController.popBackStack() },
          onSearchChange = notesVm::updateSearch,
          onCreateNote = notesVm::createNote,
          onUpdateNote = notesVm::updateNote,
          onDeleteNote = notesVm::deleteNote,
          onClearStatus = notesVm::clearStatus,
        )
      }

      composable<PersonalitiesRoute> {
        val state by personalitiesVm.uiState.collectAsStateWithLifecycle()
        PersonalitiesScreen(
          uiState = state,
          onBack = { navController.popBackStack() },
          onSavePersonality = personalitiesVm::savePersonality,
          onDeletePersonality = personalitiesVm::deletePersonality,
          onSetDefault = personalitiesVm::setDefaultPersonality,
        )
      }

      composable<AgentToolsRoute> {
        val state by agentVm.uiState.collectAsStateWithLifecycle()
        AgentToolsScreen(
          uiState = state,
          onBack = { navController.popBackStack() },
          onSetAgentEnabled = agentVm::setAgentEnabled,
          onEmergencyDisable = agentVm::triggerEmergencyDisable,
          onSetToolEnabled = agentVm::setToolEnabled,
          onSetRiskPolicy = agentVm::setRiskPolicy,
          onAddAuthorizedFolder = agentVm::addAuthorizedFolder,
          onRemoveAuthorizedFolder = agentVm::removeAuthorizedFolder,
          onClearLogs = agentVm::clearLogs,
          onOpenSystemPermissionScreen = agentVm::openSystemPermissionScreen,
          onOpenDeviceControlCenter = { navController.navigate(DeviceControlRoute) },
          onClearStatus = agentVm::clearStatus,
        )
      }

      composable<DeviceControlRoute> {
        val state by deviceControlVm.uiState.collectAsStateWithLifecycle()
        DeviceControlScreen(
          uiState = state,
          onBack = { navController.popBackStack() },
          onRefreshDiagnostics = deviceControlVm::refreshDiagnostics,
          onRequestChange = deviceControlVm::updateRequestInput,
          onGeneratePlan = deviceControlVm::generatePlan,
          onExecutePlan = deviceControlVm::executeCurrentPlan,
          onScheduleBackground = deviceControlVm::scheduleBackgroundExecution,
          onCancelBackground = deviceControlVm::cancelBackgroundWork,
          onDismissConfirmDialog = deviceControlVm::dismissConfirmDialog,
          onUndoLast = deviceControlVm::undoLast,
          onUndoSession = deviceControlVm::undoLastSession,
          onRestoreBattery = deviceControlVm::restoreBattery,
          onRestoreNotifications = deviceControlVm::restoreNotifications,
          onUndoOperationById = deviceControlVm::undoOperationById,
          onOpenPermissionScreen = deviceControlVm::openPermissionScreen,
          onClearHistory = deviceControlVm::clearHistory,
          onClearStatus = deviceControlVm::clearStatus,
        )
      }

      composable<SettingsRoute> {
        val state by settingsVm.uiState.collectAsStateWithLifecycle()
        SettingsScreen(
          uiState = state,
          onBack = { navController.popBackStack() },
          onSetThemeMode = settingsVm::setThemeMode,
          onSetAccentColor = settingsVm::setAccentColor,
          onSetTextSize = settingsVm::setTextSize,
          onSetLanguageLabel = settingsVm::setLanguageLabel,
          onSetAutoUnload = settingsVm::setAutoUnload,
          onSetVoiceSettings = settingsVm::setVoiceSettings,
          onSetStrictOffline = settingsVm::setStrictOfflineMode,
          onSetOnlineToolsEnabled = settingsVm::setOnlineToolsEnabled,
          onSetSearchProvider = settingsVm::setSearchProvider,
          onSaveApiKey = settingsVm::saveApiKey,
          onClearAllConversations = settingsVm::clearAllConversations,
          onClearAllMemories = settingsVm::clearAllMemories,
          onClearAllNotes = settingsVm::clearAllNotes,
          onOpenModels = { navController.navigate(ModelsRoute) },
          onOpenMemory = { navController.navigate(MemoryRoute) },
          onOpenNotes = { navController.navigate(NotesRoute) },
          onOpenPersonalities = { navController.navigate(PersonalitiesRoute) },
          onOpenAgentTools = { navController.navigate(AgentToolsRoute) },
          onClearStatus = settingsVm::clearStatus,
        )
      }

      composable<SavedItemsRoute> {
        SavedItemsScreen(
          savedMessages = savedMessages,
          onBack = { navController.popBackStack() },
          onOpenConversation = { id ->
            chatVm.selectConversation(id)
            navController.popBackStack()
          },
          onUnsaveMessage = { id -> chatVm.toggleMessageSaved(id, false) },
        )
      }

      composable<ArchivedChatsRoute> {
        ArchivedChatsScreen(
          archivedConversations = archivedConvs,
          onBack = { navController.popBackStack() },
          onRestoreConversation = { id -> chatVm.archiveConversation(id, false) },
          onDeleteConversation = { id -> chatVm.deleteConversation(id) },
        )
      }
    }

    renamingConv?.let { target ->
      AlertDialog(
        onDismissRequest = { renamingConv = null },
        title = { Text("Rename conversation") },
        text = {
          OutlinedTextField(
            value = renameText,
            onValueChange = { renameText = it },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
        },
        confirmButton = {
          Button(
            onClick = {
              chatVm.renameConversation(target.id, renameText)
              renamingConv = null
            }
          ) { Text("Save") }
        },
        dismissButton = {
          TextButton(onClick = { renamingConv = null }) { Text("Cancel") }
        },
      )
    }
  }
}
