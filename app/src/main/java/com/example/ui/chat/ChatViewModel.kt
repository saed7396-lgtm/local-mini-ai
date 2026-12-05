package com.example.ui.chat

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.agent.controller.AgentController
import com.example.agent.controller.PendingToolConfirmation
import com.example.agent.controller.ToolCallParseResult
import com.example.agent.controller.ToolStepRecord
import com.example.ai.inference.StreamChunk
import com.example.ai.prompts.PromptBuilder
import com.example.ai.streaming.StreamingResponseBuffer
import com.example.core.model.AppSettings
import com.example.core.model.ChatMessage
import com.example.core.model.Conversation
import com.example.core.model.GenerationMetadata
import com.example.core.model.LocalModelInfo
import com.example.core.model.MemoryCategory
import com.example.core.model.MessageAttachment
import com.example.core.model.MessageRole
import com.example.core.model.ModelRuntimeStats
import com.example.core.model.Personality
import com.example.network.ConnectivityStatus
import com.example.voice.TtsPlaybackState
import com.example.voice.VoiceErrorKind
import com.example.voice.VoiceInputEvent
import com.example.voice.VoiceInputState
import com.example.voice.VoiceOutputStatus
import com.example.voice.VoiceSessionPhase
import com.example.voice.VoiceSessionState
import com.example.voice.VoiceSessionTransitions
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class ChatUiState(
  val activeConversation: Conversation? = null,
  val messages: List<ChatMessage> = emptyList(),
  val composerText: String = "",
  val pendingAttachments: List<MessageAttachment> = emptyList(),
  val isProcessingAttachment: Boolean = false,
  val isGenerating: Boolean = false,
  val streamingContent: String = "",
  val activeAgentStatus: String? = null,
  val pendingConfirmation: PendingToolConfirmation? = null,
  val activePersonality: Personality? = null,
  val loadedModel: LocalModelInfo? = null,
  val availableModels: List<LocalModelInfo> = emptyList(),
  val runtimeStats: ModelRuntimeStats = ModelRuntimeStats(),
  val settings: AppSettings = AppSettings(),
  val connectivityStatus: ConnectivityStatus = ConnectivityStatus(),
  val voiceInputState: VoiceInputState = VoiceInputState.Idle,
  val voiceTranscriptionPreview: String = "",
  val voiceOutputStatus: VoiceOutputStatus = VoiceOutputStatus(),
  val voiceSessionState: VoiceSessionState = VoiceSessionState(),
  val snackbarMessage: String? = null,
)

class ChatViewModel(private val container: AppContainer) : ViewModel() {

  private val activeConversationId = MutableStateFlow<String?>(null)
  private val composerText = MutableStateFlow("")
  private val pendingAttachments = MutableStateFlow<List<MessageAttachment>>(emptyList())
  private val isProcessingAttachment = MutableStateFlow(false)
  private val isGenerating = MutableStateFlow(false)
  private val streamingContent = MutableStateFlow("")
  private val activeAgentStatus = MutableStateFlow<String?>(null)
  private val pendingConfirmation = MutableStateFlow<PendingToolConfirmation?>(null)
  private val snackbarMessage = MutableStateFlow<String?>(null)
  private val voiceSessionBase = MutableStateFlow(VoiceSessionState())

  private var generationJob: Job? = null
  private var voiceReListenJob: Job? = null
  private var confirmationDeferred: CompletableDeferred<Boolean>? = null

  private val _shareTextEvent = MutableSharedFlow<String>()
  val shareTextEvent: SharedFlow<String> = _shareTextEvent.asSharedFlow()

  val searchQuery = MutableStateFlow("")

  @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
  val sidebarConversations: StateFlow<List<Conversation>> =
    searchQuery
      .flatMapLatest { q -> container.chatRepository.observeActiveConversations(q) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  val archivedConversations: StateFlow<List<Conversation>> =
    container.chatRepository
      .observeArchivedConversations()
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  val savedConversations: StateFlow<List<Conversation>> =
    container.chatRepository
      .observeSavedConversations()
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  val savedMessages: StateFlow<List<ChatMessage>> =
    container.chatRepository
      .observeSavedMessages()
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  val personalities: StateFlow<List<Personality>> =
    container.personalityRepository
      .observePersonalities()
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
  private val activeConvFlow =
    activeConversationId.flatMapLatest { id ->
      if (id == null) flowOf(null) else container.chatRepository.observeConversation(id)
    }

  @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
  private val messagesFlow =
    activeConversationId.flatMapLatest { id ->
      if (id == null) flowOf(emptyList()) else container.chatRepository.observeMessages(id)
    }

  private val liveVoiceSessionFlow: StateFlow<VoiceSessionState> =
    combine(
      voiceSessionBase,
      container.voiceInputManager.transcription,
      container.voiceInputManager.audioLevel,
      container.voiceOutputManager.speechEnergy,
      streamingContent,
    ) { base, partialText, inputLevel, outputLevel, liveStream ->
      if (!base.isActive) {
        base
      } else {
        val computedEnergy =
          when (base.phase) {
            VoiceSessionPhase.LISTENING -> inputLevel
            VoiceSessionPhase.SPEAKING -> outputLevel
            VoiceSessionPhase.THINKING -> 0.35f
            else -> 0f
          }
        base.copy(
          livePartialTranscript =
            if (base.phase == VoiceSessionPhase.LISTENING) partialText else base.livePartialTranscript,
          streamingAssistantText =
            if (base.phase == VoiceSessionPhase.THINKING || (base.phase == VoiceSessionPhase.SPEAKING && liveStream.isNotBlank())) {
              liveStream
            } else {
              base.streamingAssistantText
            },
          audioLevel = computedEnergy,
        )
      }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), VoiceSessionState())

  val uiState: StateFlow<ChatUiState> =
    combine(
      activeConvFlow,
      messagesFlow,
      composerText,
      pendingAttachments,
      isProcessingAttachment,
      isGenerating,
      streamingContent,
      activeAgentStatus,
      pendingConfirmation,
      container.modelRepository.observeModels(),
      container.llmEngine.runtimeStats,
      container.settingsDataStore.settingsFlow,
      container.personalityRepository.observePersonalities(),
      container.voiceInputManager.state,
      container.voiceInputManager.transcription,
      container.voiceOutputManager.status,
      container.connectivityMonitor.status,
      liveVoiceSessionFlow,
      snackbarMessage,
    ) { values ->
      val conv = values[0] as Conversation?
      @Suppress("UNCHECKED_CAST")
      val msgs = values[1] as List<ChatMessage>
      val text = values[2] as String
      @Suppress("UNCHECKED_CAST")
      val attachments = values[3] as List<MessageAttachment>
      val procAtt = values[4] as Boolean
      val generating = values[5] as Boolean
      val streaming = values[6] as String
      val agentStatus = values[7] as String?
      val pendingConf = values[8] as PendingToolConfirmation?
      @Suppress("UNCHECKED_CAST")
      val models = values[9] as List<LocalModelInfo>
      val stats = values[10] as ModelRuntimeStats
      val settings = values[11] as AppSettings
      @Suppress("UNCHECKED_CAST")
      val allPersonalities = values[12] as List<Personality>
      val voiceInState = values[13] as VoiceInputState
      val voicePreview = values[14] as String
      val voiceOutStatus = values[15] as VoiceOutputStatus
      val connStatus = values[16] as ConnectivityStatus
      val voiceSession = values[17] as VoiceSessionState
      val snack = values[18] as String?

      val targetPersonalityId = conv?.personalityId ?: settings.defaultPersonalityId
      val personality =
        allPersonalities.firstOrNull { it.id == targetPersonalityId }
          ?: allPersonalities.firstOrNull()
      val loaded = models.firstOrNull { it.id == stats.loadedModelId }

      ChatUiState(
        activeConversation = conv,
        messages = msgs,
        composerText = text,
        pendingAttachments = attachments,
        isProcessingAttachment = procAtt,
        isGenerating = generating,
        streamingContent = streaming,
        activeAgentStatus = agentStatus,
        pendingConfirmation = pendingConf,
        activePersonality = personality,
        loadedModel = loaded,
        availableModels = models,
        runtimeStats = stats,
        settings = settings,
        connectivityStatus = connStatus,
        voiceInputState = voiceInState,
        voiceTranscriptionPreview = voicePreview,
        voiceOutputStatus = voiceOutStatus,
        voiceSessionState = voiceSession,
        snackbarMessage = snack,
      )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ChatUiState())

  init {
    viewModelScope.launch {
      val convs = container.chatRepository.observeActiveConversations().first()
      if (convs.isNotEmpty() && activeConversationId.value == null) {
        activeConversationId.value = convs.first().id
      }
      // Auto-load default model if configured and exists
      val settings = container.settingsDataStore.settingsFlow.first()
      val models = container.modelRepository.getModels()
      val target =
        models.firstOrNull { it.id == settings.defaultModelId } ?: models.firstOrNull()
      if (target != null && container.llmEngine.runtimeStats.value.loadedModelId == null) {
        container.llmEngine.loadModel(target, settings.inferenceParams)
      }
    }

    // Continuous Voice Input event observer (active only during Voice Conversation sessions)
    viewModelScope.launch {
      container.voiceInputManager.events.collect { event ->
        val current = voiceSessionBase.value
        if (!current.isActive || current.phase != VoiceSessionPhase.LISTENING) return@collect
        when (event) {
          is VoiceInputEvent.FinalResult -> submitVoiceConversationTurn(event.text)
          is VoiceInputEvent.Error -> {
            when (event.kind) {
              VoiceErrorKind.NO_SPEECH_TIMEOUT -> {
                val next = VoiceSessionTransitions.onSilenceTimeout(current)
                voiceSessionBase.value = next
                if (next.phase == VoiceSessionPhase.LISTENING) {
                  scheduleVoiceReListen(250L)
                } else {
                  container.voiceInputManager.cancelListening()
                }
              }
              VoiceErrorKind.BUSY_OR_TRANSIENT -> scheduleVoiceReListen(350L)
              VoiceErrorKind.PERMISSION,
              VoiceErrorKind.ENGINE_UNAVAILABLE,
              VoiceErrorKind.NETWORK_BLOCKED,
              VoiceErrorKind.AUDIO_ERROR -> {
                voiceSessionBase.value = VoiceSessionTransitions.onError(current, event.message)
              }
            }
          }
        }
      }
    }

    // Continuous TTS completion observer -> auto-listen after assistant finishes speaking
    viewModelScope.launch {
      container.voiceOutputManager.completionEvents.collect {
        val current = voiceSessionBase.value
        if (!current.isActive || current.phase != VoiceSessionPhase.SPEAKING) return@collect
        val next = VoiceSessionTransitions.onSpeechFinished(current)
        voiceSessionBase.value = next
        if (next.phase == VoiceSessionPhase.LISTENING) {
          scheduleVoiceReListen(350L)
        }
      }
    }
  }

  fun updateSearchQuery(query: String) {
    searchQuery.value = query
  }

  fun updateComposerText(text: String) {
    composerText.value = text
  }

  fun consumeSnackbar() {
    snackbarMessage.value = null
  }

  fun showMessage(msg: String) {
    snackbarMessage.value = msg
  }

  fun startNewConversation() {
    stopGeneration()
    viewModelScope.launch {
      val settings = container.settingsDataStore.settingsFlow.first()
      val loaded = uiState.value.loadedModel
      val conv =
        container.chatRepository.createConversation(
          title = "New chat",
          modelId = loaded?.id ?: settings.defaultModelId,
          modelName = loaded?.displayName.orEmpty(),
          personalityId = settings.defaultPersonalityId,
        )
      activeConversationId.value = conv.id
      composerText.value = ""
      pendingAttachments.value = emptyList()
    }
  }

  fun selectConversation(conversationId: String) {
    stopGeneration()
    activeConversationId.value = conversationId
  }

  fun renameConversation(id: String, title: String) {
    viewModelScope.launch { container.chatRepository.renameConversation(id, title) }
  }

  fun archiveConversation(id: String, archived: Boolean) {
    viewModelScope.launch {
      container.chatRepository.setArchived(id, archived)
      if (archived && activeConversationId.value == id) {
        activeConversationId.value = null
      }
      snackbarMessage.value = if (archived) "Conversation archived." else "Conversation restored."
    }
  }

  fun deleteConversation(id: String) {
    viewModelScope.launch {
      container.chatRepository.deleteConversation(id)
      if (activeConversationId.value == id) {
        activeConversationId.value = null
      }
      snackbarMessage.value = "Conversation deleted."
    }
  }

  fun toggleConversationSaved(id: String, saved: Boolean) {
    viewModelScope.launch { container.chatRepository.setConversationSaved(id, saved) }
  }

  fun toggleMessageSaved(id: String, saved: Boolean) {
    viewModelScope.launch {
      container.chatRepository.setMessageSaved(id, saved)
      snackbarMessage.value = if (saved) "Saved item bookmarked." else "Removed from Saved."
    }
  }

  fun switchPersonality(personalityId: String) {
    viewModelScope.launch {
      val conv = uiState.value.activeConversation
      if (conv != null) {
        container.chatRepository.setPersonality(conv.id, personalityId)
      } else {
        container.settingsDataStore.setDefaultPersonalityId(personalityId)
      }
    }
  }

  fun attachFile(uri: Uri) {
    viewModelScope.launch {
      isProcessingAttachment.value = true
      container.documentProcessor.processUri(uri).fold(
        onSuccess = { att ->
          pendingAttachments.update { it + att }
          if (att.isImage && uiState.value.loadedModel?.supportsVision != true) {
            snackbarMessage.value =
              "Image attached. Note: current GGUF model is text-only and cannot inspect image pixels."
          }
        },
        onFailure = { err ->
          snackbarMessage.value = err.message ?: "Unable to process attached file."
        },
      )
      isProcessingAttachment.value = false
    }
  }

  fun removePendingAttachment(attachmentId: String) {
    pendingAttachments.update { list -> list.filterNot { it.id == attachmentId } }
  }

  fun sendMessage() {
    val rawPrompt = composerText.value.trim()
    val attachments = pendingAttachments.value
    if ((rawPrompt.isEmpty() && attachments.isEmpty()) || isGenerating.value) return

    val effectivePrompt =
      rawPrompt.ifEmpty { "Please summarize and analyze the attached file(s)." }

    viewModelScope.launch {
      val settings = container.settingsDataStore.settingsFlow.first()
      val loadedModel = uiState.value.loadedModel
      if (loadedModel == null) {
        snackbarMessage.value =
          "No local Gemma model is loaded. Import and load a .gguf model first."
        return@launch
      }

      val conv =
        uiState.value.activeConversation
          ?: container.chatRepository.createConversation(
            title = "New chat",
            modelId = loadedModel.id,
            modelName = loadedModel.displayName,
            personalityId = settings.defaultPersonalityId,
          ).also { activeConversationId.value = it.id }

      val userMessage =
        ChatMessage(
          id = UUID.randomUUID().toString(),
          conversationId = conv.id,
          role = MessageRole.USER,
          content = effectivePrompt,
          timestamp = System.currentTimeMillis(),
          attachments = attachments,
        )
      container.chatRepository.addMessage(userMessage)
      composerText.value = ""
      pendingAttachments.value = emptyList()

      runAssistantTurn(conv, userMessage, loadedModel, settings)
    }
  }

  fun editAndResendMessage(originalMessage: ChatMessage, updatedText: String) {
    val trimmed = updatedText.trim()
    if (trimmed.isEmpty() || isGenerating.value) return
    viewModelScope.launch {
      val conv = uiState.value.activeConversation ?: return@launch
      val loadedModel = uiState.value.loadedModel
      if (loadedModel == null) {
        snackbarMessage.value = "Load a local Gemma model first."
        return@launch
      }
      val settings = container.settingsDataStore.settingsFlow.first()
      container.chatRepository.deleteMessagesFromTimestamp(conv.id, originalMessage.timestamp)
      val resent =
        originalMessage.copy(
          id = UUID.randomUUID().toString(),
          content = trimmed,
          timestamp = System.currentTimeMillis(),
        )
      container.chatRepository.addMessage(resent)
      runAssistantTurn(conv, resent, loadedModel, settings)
    }
  }

  fun regenerateResponse(assistantMessage: ChatMessage) {
    if (isGenerating.value) return
    viewModelScope.launch {
      val conv = uiState.value.activeConversation ?: return@launch
      val loadedModel = uiState.value.loadedModel
      if (loadedModel == null) {
        snackbarMessage.value = "Load a local Gemma model first."
        return@launch
      }
      val allMsgs = container.chatRepository.getMessages(conv.id)
      val idx = allMsgs.indexOfFirst { it.id == assistantMessage.id }
      val precedingUser =
        allMsgs.take(if (idx >= 0) idx else allMsgs.size).lastOrNull { it.role == MessageRole.USER }
          ?: return@launch
      container.chatRepository.deleteMessagesFromTimestamp(conv.id, assistantMessage.timestamp)
      val settings = container.settingsDataStore.settingsFlow.first()
      runAssistantTurn(conv, precedingUser, loadedModel, settings)
    }
  }

  fun retryFailedMessage(errorMessage: ChatMessage) {
    regenerateResponse(errorMessage)
  }

  fun stopGeneration() {
    generationJob?.cancel()
    container.llmEngine.cancelGeneration()
    confirmationDeferred?.complete(false)
    pendingConfirmation.value = null
    activeAgentStatus.value = null
    if (isGenerating.value) {
      val partial = streamingContent.value.trim()
      val convId = activeConversationId.value
      isGenerating.value = false
      streamingContent.value = ""
      if (partial.isNotEmpty() && convId != null) {
        viewModelScope.launch {
          container.chatRepository.addMessage(
            ChatMessage(
              id = UUID.randomUUID().toString(),
              conversationId = convId,
              role = MessageRole.ASSISTANT,
              content = partial,
              timestamp = System.currentTimeMillis(),
              metadata = GenerationMetadata(finishReason = "cancelled"),
            )
          )
        }
      }
    }
  }

  fun resolveToolConfirmation(approved: Boolean) {
    pendingConfirmation.value = null
    confirmationDeferred?.complete(approved)
    confirmationDeferred = null
  }

  private fun runAssistantTurn(
    conv: Conversation,
    userMessage: ChatMessage,
    model: LocalModelInfo,
    settings: AppSettings,
    voiceConversationMode: Boolean = false,
  ) {
    generationJob?.cancel()
    generationJob =
      viewModelScope.launch {
        isGenerating.value = true
        streamingContent.value = ""
        activeAgentStatus.value = null

        try {
          val history = container.chatRepository.getMessages(conv.id).dropLast(1)
          var summary = conv.summaryText
          if (history.size > 16) {
            summary = PromptBuilder.summarizeOlderMessages(history.dropLast(8), summary)
            container.chatRepository.updateConversationSummary(conv.id, summary)
          }

          val personality = container.personalityRepository.getPersonality(conv.personalityId)
          val effectiveParams =
            settings.inferenceParams.copy(temperature = personality.temperature)

          val memories =
            if (personality.useMemory) {
              container.memoryRepository.retrieveRelevantMemories(userMessage.content, limit = 6)
            } else {
              emptyList()
            }

          val (docContext, visionWarn) =
            container.documentProcessor.buildRelevantDocumentContext(
              attachments = userMessage.attachments,
              userQuery = userMessage.content,
              modelSupportsVision = model.supportsVision,
            )
          if (visionWarn != null) {
            snackbarMessage.value = visionWarn
          }

          val toolStates = container.agentRepository.getToolStates()
          val agentActive = settings.agentEnabled && !settings.emergencyDisableAgent
          val currentConnectivity = container.connectivityMonitor.refresh()
          val allowOnlineTools =
            agentActive &&
              settings.onlineToolsEnabled &&
              !settings.strictOfflineMode &&
              currentConnectivity.isOnline
          val toolCatalog =
            if (agentActive) {
              container.toolRegistry.buildSystemPromptToolCatalog(
                enabledStates = toolStates,
                allowOnlineTools = allowOnlineTools,
              )
            } else {
              null
            }

          val stepRecords = mutableListOf<ToolStepRecord>()
          var correctionRetries = 0
          var correctionFeedback = ""
          var finalAssistantText = ""
          var finalTokens = 0
          var finalTps = 0f
          var finalDuration = 0L
          val recentSignatures = mutableSetOf<String>()

          for (step in 0..AgentController.MAX_TOOL_STEPS) {
            val traceText =
              buildString {
                if (stepRecords.isNotEmpty()) {
                  stepRecords.forEachIndexed { idx, rec ->
                    appendLine(
                      "Step ${idx + 1} [${rec.toolName}] success=${rec.success}: ${rec.resultSummary}"
                    )
                  }
                }
                if (correctionFeedback.isNotBlank()) {
                  appendLine("Validation error from previous attempt: $correctionFeedback")
                  appendLine("Provide either a valid <tool_call> JSON or a direct answer without tool tags.")
                }
              }.trim()

            val built =
              PromptBuilder.buildPrompt(
                architecture = model.architecture,
                personality = personality,
                memories = memories,
                history = history,
                conversationSummary = summary,
                documentChunksContext = docContext,
                toolDeclarationsPrompt = toolCatalog,
                currentUserInput = userMessage.content,
                toolExecutionTrace = traceText,
                voiceConversationMode = voiceConversationMode,
              )

            val buffer = StreamingResponseBuffer()
            var streamError: String? = null
            streamingContent.value = ""

            var streamingTtsStarted = false
            val streamTtsId = "voice_stream_${UUID.randomUUID()}"
            if (voiceConversationMode) {
              container.voiceOutputManager.configure(
                voiceName = settings.ttsVoiceName,
                speechRate = settings.ttsSpeechRate,
                pitch = settings.ttsPitch,
              )
            }

            container.llmEngine
              .generateStream(
                systemPrompt = built.systemInstruction,
                contextBlock = built.contextBlock,
                userPrompt = built.userTurnPrompt,
                params = effectiveParams,
              )
              .collect { chunk ->
                when (chunk) {
                  is StreamChunk.Token -> {
                    val acc = buffer.append(chunk.text)
                    val trimmedAcc = acc.trimStart()
                    // Avoid flashing raw <tool_call> tags prematurely while checking
                    if (!trimmedAcc.startsWith("<tool_call>")) {
                      streamingContent.value = acc
                      if (
                        voiceConversationMode &&
                          voiceSessionBase.value.isActive &&
                          voiceSessionBase.value.phase != VoiceSessionPhase.PAUSED &&
                          !trimmedAcc.startsWith("{") &&
                          !trimmedAcc.startsWith("<")
                      ) {
                        val hasSentenceBoundary =
                          Regex("[.!?]\\s+|\\n+").containsMatchIn(acc) && acc.length >= 24
                        if (!streamingTtsStarted && hasSentenceBoundary) {
                          streamingTtsStarted =
                            container.voiceOutputManager.startStreamingSpeech(
                              messageId = streamTtsId,
                              preferOfflineOnly = settings.preferOfflineSpeech,
                            )
                          if (streamingTtsStarted) {
                            voiceSessionBase.value =
                              VoiceSessionTransitions.onAssistantSpeakingStarted(
                                voiceSessionBase.value,
                                acc,
                              )
                          }
                        }
                        if (streamingTtsStarted) {
                          container.voiceOutputManager.appendStreamingText(acc)
                          voiceSessionBase.value =
                            voiceSessionBase.value.copy(lastAssistantText = acc)
                        }
                      }
                    }
                  }
                  is StreamChunk.Completed -> {
                    finalTokens = chunk.tokenCount
                    finalTps = chunk.tokensPerSecond
                    finalDuration = chunk.durationMs
                  }
                  is StreamChunk.Failed -> {
                    streamError = chunk.message
                  }
                }
              }

            if (streamError != null) {
              if (streamingTtsStarted) {
                container.voiceOutputManager.stop()
              }
              container.chatRepository.addMessage(
                ChatMessage(
                  id = UUID.randomUUID().toString(),
                  conversationId = conv.id,
                  role = MessageRole.ASSISTANT,
                  content = "Inference error: $streamError",
                  timestamp = System.currentTimeMillis(),
                  isError = true,
                )
              )
              if (voiceConversationMode && voiceSessionBase.value.isActive) {
                voiceSessionBase.value =
                  VoiceSessionTransitions.onError(
                    voiceSessionBase.value,
                    streamError,
                  )
              }
              return@launch
            }

            val rawOutput = buffer.currentText().trim()
            if (!agentActive) {
              finalAssistantText = rawOutput
              break
            }

            when (val parsed = container.agentController.parseToolCall(rawOutput)) {
              ToolCallParseResult.NoToolCall -> {
                finalAssistantText = rawOutput
                break
              }
              is ToolCallParseResult.Malformed -> {
                if (correctionRetries < AgentController.MAX_CORRECTION_RETRIES) {
                  correctionRetries++
                  correctionFeedback = parsed.errorReason
                  activeAgentStatus.value = "Validating tool arguments..."
                  continue
                } else {
                  finalAssistantText =
                    "I could not run a device tool because the structured arguments were invalid (${parsed.errorReason})."
                  break
                }
              }
              is ToolCallParseResult.Valid -> {
                val signature = "${parsed.call.toolName}:${parsed.call.arguments}"
                if (signature in recentSignatures) {
                  finalAssistantText =
                    stepRecords.lastOrNull()?.resultSummary
                      ?: "Stopped repeated tool loop for '${parsed.call.toolName}'."
                  break
                }
                recentSignatures.add(signature)
                correctionFeedback = ""
                val isOnlineCall =
                  container.toolRegistry.getTool(parsed.call.toolName)?.isOnlineTool == true
                activeAgentStatus.value =
                  if (isOnlineCall) "Running online tool: ${parsed.call.toolName}..."
                  else "Running local tool: ${parsed.call.toolName}..."

                val liveConnectivity = container.connectivityMonitor.refresh()
                val record =
                  container.agentController.executeValidatedTool(
                    call = parsed.call,
                    settings = settings,
                    toolEnabledMap = toolStates,
                    conversationId = conv.id,
                    isNetworkAvailable = liveConnectivity.isOnline,
                    requestConfirmation = { pending ->
                      val deferred = CompletableDeferred<Boolean>()
                      confirmationDeferred = deferred
                      pendingConfirmation.value = pending
                      deferred.await()
                    },
                  )
                stepRecords.add(record)
                activeAgentStatus.value = null

                if (step >= AgentController.MAX_TOOL_STEPS) {
                  finalAssistantText =
                    "Completed ${stepRecords.size} tool steps. Latest result: ${record.resultSummary}"
                  break
                }
              }
            }
          }

          val traceSummary =
            if (stepRecords.isEmpty()) null
            else
              stepRecords.joinToString(" • ") { rec ->
                val scopeTag = if (rec.isOnlineTool) "web" else "local"
                "${rec.toolName} ($scopeTag:${if (rec.success) "ok" else "blocked"})"
              }

          if (finalAssistantText.isNotBlank()) {
            val assistantMessage =
              ChatMessage(
                id = UUID.randomUUID().toString(),
                conversationId = conv.id,
                role = MessageRole.ASSISTANT,
                content = finalAssistantText,
                timestamp = System.currentTimeMillis(),
                metadata =
                  GenerationMetadata(
                    modelName = model.displayName,
                    tokensPerSecond = finalTps,
                    tokenCount = finalTokens,
                    durationMs = finalDuration,
                    finishReason = "stop",
                    toolCallsUsed = stepRecords.size,
                    usedOnlineTools = stepRecords.any { it.isOnlineTool && it.success },
                  ),
                toolTraceSummary = traceSummary,
              )
            container.chatRepository.addMessage(assistantMessage)
            container.modelRepository.markModelUsed(model.id)

            if (voiceConversationMode && voiceSessionBase.value.isActive) {
              if (voiceSessionBase.value.phase != VoiceSessionPhase.PAUSED) {
                voiceSessionBase.value =
                  VoiceSessionTransitions.onAssistantSpeakingStarted(
                    voiceSessionBase.value,
                    finalAssistantText,
                  )
                val ttsStatus = container.voiceOutputManager.status.value
                if (ttsStatus.playbackState == TtsPlaybackState.PLAYING) {
                  container.voiceOutputManager.finishStreamingSpeech(finalAssistantText)
                } else {
                  speakMessage(assistantMessage)
                }
                val afterSpeak = container.voiceOutputManager.status.value
                if (afterSpeak.playbackState != TtsPlaybackState.PLAYING) {
                  voiceSessionBase.value =
                    VoiceSessionTransitions.onError(
                      voiceSessionBase.value,
                      afterSpeak.error ?: "Offline text-to-speech is unavailable on this device.",
                    )
                }
              }
            } else if (settings.autoSpeakResponses) {
              speakMessage(assistantMessage)
            }

            // Only create memory automatically if user explicitly opted into autoMemoryEnabled
            if (settings.autoMemoryEnabled &&
              userMessage.content.length > 25 &&
              Regex("\\b(remember|my name is|i prefer|i work|my favorite)\\b", RegexOption.IGNORE_CASE)
                .containsMatchIn(userMessage.content)
            ) {
              container.memoryRepository.saveMemory(
                category = MemoryCategory.PREFERENCES,
                content = userMessage.content.take(240),
                sourceConversationId = conv.id,
                sourceTitle = conv.title,
                isImportant = false,
              )
            }
          }
        } finally {
          isGenerating.value = false
          streamingContent.value = ""
          activeAgentStatus.value = null
          pendingConfirmation.value = null
        }
      }
  }

  // Voice Input & Output
  fun startVoiceInput() {
    val preferOffline = uiState.value.settings.preferOfflineSpeech
    container.voiceInputManager.startListening(preferOfflineOnly = preferOffline)
  }

  fun stopVoiceInput() {
    container.voiceInputManager.stopListening()
  }

  fun updateVoiceTranscription(text: String) {
    container.voiceInputManager.updateTranscription(text)
  }

  fun applyVoiceTranscriptionToComposer(sendImmediately: Boolean) {
    val spoken = container.voiceInputManager.transcription.value.trim()
    container.voiceInputManager.clearTranscription()
    if (spoken.isNotEmpty()) {
      composerText.value =
        if (composerText.value.isBlank()) spoken else "${composerText.value.trim()} $spoken"
      if (sendImmediately) sendMessage()
    }
  }

  fun dismissVoiceTranscription() {
    container.voiceInputManager.clearTranscription()
  }

  fun speakMessage(message: ChatMessage) {
    val settings = uiState.value.settings
    container.voiceOutputManager.configure(
      voiceName = settings.ttsVoiceName,
      speechRate = settings.ttsSpeechRate,
      pitch = settings.ttsPitch,
    )
    container.voiceOutputManager.speak(
      messageId = message.id,
      text = message.content,
      preferOfflineOnly = settings.preferOfflineSpeech,
    )
  }

  fun pauseSpeech() = container.voiceOutputManager.pause()
  fun resumeSpeech() = container.voiceOutputManager.resume()
  fun stopSpeech() = container.voiceOutputManager.stop()

  // Hands-free Offline Voice Conversation Mode
  fun startVoiceConversation() {
    voiceReListenJob?.cancel()
    container.voiceOutputManager.stop()
    val loaded = uiState.value.loadedModel
    val started =
      VoiceSessionTransitions.onStartSession(
        hasLoadedModel = loaded != null,
        modelName = loaded?.displayName.orEmpty(),
      )
    voiceSessionBase.value = started
    if (started.phase == VoiceSessionPhase.LISTENING) {
      startContinuousListeningInternal()
    }
  }

  fun pauseVoiceConversation() {
    voiceReListenJob?.cancel()
    val current = voiceSessionBase.value
    if (!current.isActive) return
    when (current.phase) {
      VoiceSessionPhase.LISTENING -> container.voiceInputManager.cancelListening()
      VoiceSessionPhase.THINKING -> {
        stopGeneration()
        container.voiceOutputManager.pause()
      }
      VoiceSessionPhase.SPEAKING -> container.voiceOutputManager.pause()
      else -> {}
    }
    voiceSessionBase.value = VoiceSessionTransitions.onPause(current)
  }

  fun resumeVoiceConversation() {
    voiceReListenJob?.cancel()
    val current = voiceSessionBase.value
    if (!current.isActive) return
    val hasPausedTts =
      container.voiceOutputManager.status.value.playbackState == TtsPlaybackState.PAUSED
    val next = VoiceSessionTransitions.onResume(current, hasPausedTts = hasPausedTts)
    voiceSessionBase.value = next
    when (next.phase) {
      VoiceSessionPhase.SPEAKING -> container.voiceOutputManager.resume()
      VoiceSessionPhase.LISTENING -> startContinuousListeningInternal()
      else -> {}
    }
  }

  fun stopVoiceConversationTurn() {
    voiceReListenJob?.cancel()
    container.voiceInputManager.cancelListening()
    stopGeneration()
    container.voiceOutputManager.stop()
    voiceSessionBase.value = VoiceSessionTransitions.onStopTurn(voiceSessionBase.value)
  }

  fun interruptAndSpeakInVoice() {
    voiceReListenJob?.cancel()
    stopGeneration()
    container.voiceOutputManager.stop()
    val current = voiceSessionBase.value
    if (!current.isActive) return
    val loaded = uiState.value.loadedModel
    if (loaded == null) {
      voiceSessionBase.value =
        VoiceSessionTransitions.onError(current, "Load a local Gemma GGUF model first.")
      return
    }
    voiceSessionBase.value =
      current.copy(
        phase = VoiceSessionPhase.LISTENING,
        pausedFromPhase = null,
        livePartialTranscript = "",
        consecutiveSilenceCount = 0,
        errorMessage = null,
        statusHint = "Listening on-device...",
      )
    startContinuousListeningInternal()
  }

  fun sendCurrentVoiceUtteranceNow() {
    val current = voiceSessionBase.value
    if (!current.isActive || current.phase != VoiceSessionPhase.LISTENING) return
    val partial = container.voiceInputManager.transcription.value.trim()
    if (partial.isNotEmpty()) {
      container.voiceInputManager.cancelListening()
      submitVoiceConversationTurn(partial)
    } else {
      container.voiceInputManager.stopListening()
    }
  }

  fun toggleVoiceAutoListen() {
    val current = voiceSessionBase.value
    voiceSessionBase.value = current.copy(autoListenEnabled = !current.autoListenEnabled)
  }

  fun retryVoiceConversation() {
    val loaded = uiState.value.loadedModel
    if (loaded == null) {
      voiceSessionBase.value =
        VoiceSessionTransitions.onError(
          voiceSessionBase.value,
          "Load a local Gemma GGUF model to continue.",
        )
      return
    }
    interruptAndSpeakInVoice()
  }

  fun endVoiceConversation() {
    voiceReListenJob?.cancel()
    container.voiceInputManager.cancelListening()
    stopGeneration()
    container.voiceOutputManager.stop()
    voiceSessionBase.value = VoiceSessionTransitions.onEndSession()
  }

  private fun startContinuousListeningInternal() {
    val settings = uiState.value.settings
    container.voiceInputManager.startListening(
      preferOfflineOnly = settings.preferOfflineSpeech,
      continuousMode = true,
    )
  }

  private fun scheduleVoiceReListen(delayMs: Long) {
    voiceReListenJob?.cancel()
    voiceReListenJob =
      viewModelScope.launch {
        delay(delayMs)
        val current = voiceSessionBase.value
        if (current.isActive && current.phase == VoiceSessionPhase.LISTENING) {
          startContinuousListeningInternal()
        }
      }
  }

  private fun submitVoiceConversationTurn(spokenText: String) {
    val current = voiceSessionBase.value
    val next = VoiceSessionTransitions.onUserSpeechFinalized(current, spokenText)
    voiceSessionBase.value = next
    if (next.phase != VoiceSessionPhase.THINKING) {
      if (next.phase == VoiceSessionPhase.LISTENING) {
        scheduleVoiceReListen(250L)
      }
      return
    }

    viewModelScope.launch {
      val settings = container.settingsDataStore.settingsFlow.first()
      val loadedModel = uiState.value.loadedModel
      if (loadedModel == null) {
        voiceSessionBase.value =
          VoiceSessionTransitions.onError(
            voiceSessionBase.value,
            "No local Gemma model is loaded. Open Model Manager to load a GGUF model.",
          )
        return@launch
      }

      val conv =
        uiState.value.activeConversation
          ?: container.chatRepository.createConversation(
            title = "Voice chat",
            modelId = loadedModel.id,
            modelName = loadedModel.displayName,
            personalityId = settings.defaultPersonalityId,
          ).also { activeConversationId.value = it.id }

      val userMessage =
        ChatMessage(
          id = UUID.randomUUID().toString(),
          conversationId = conv.id,
          role = MessageRole.USER,
          content = next.lastUserTranscript,
          timestamp = System.currentTimeMillis(),
        )
      container.chatRepository.addMessage(userMessage)
      runAssistantTurn(
        conv = conv,
        userMessage = userMessage,
        model = loadedModel,
        settings = settings,
        voiceConversationMode = true,
      )
    }
  }

  fun shareText(text: String) {
    viewModelScope.launch { _shareTextEvent.emit(text) }
  }

  fun exportCurrentConversation(asMarkdown: Boolean) {
    val conv = uiState.value.activeConversation ?: return
    viewModelScope.launch {
      val content =
        if (asMarkdown) container.chatRepository.exportConversationMarkdown(conv.id)
        else container.chatRepository.exportConversationJson(conv.id, "1.0.0")
      if (content != null) {
        val ext = if (asMarkdown) "md" else "json"
        val file =
          container.safeFileOperationsProvider.exportToAppExports(
            "${conv.title.take(30)}.$ext",
            content,
          )
        snackbarMessage.value = "Exported to ${file.name}"
        _shareTextEvent.emit(content)
      }
    }
  }

  fun importConversationJson(rawJson: String) {
    viewModelScope.launch {
      container.chatRepository.importConversationJson(rawJson).fold(
        onSuccess = { imported ->
          activeConversationId.value = imported.id
          snackbarMessage.value = "Imported conversation '${imported.title}'."
        },
        onFailure = { err ->
          snackbarMessage.value = "Import failed: ${err.message ?: "invalid JSON"}"
        },
      )
    }
  }

  override fun onCleared() {
    voiceReListenJob?.cancel()
    container.voiceInputManager.cancelListening()
    container.voiceOutputManager.stop()
    super.onCleared()
  }

  class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = ChatViewModel(container) as T
  }
}
