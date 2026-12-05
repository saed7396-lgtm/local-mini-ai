package com.example.voice

enum class VoiceSessionPhase(val label: String) {
  IDLE("Idle"),
  LISTENING("Listening"),
  THINKING("Thinking"),
  SPEAKING("Speaking"),
  PAUSED("Paused"),
  ERROR("Attention needed"),
}

data class VoiceSessionState(
  val isActive: Boolean = false,
  val phase: VoiceSessionPhase = VoiceSessionPhase.IDLE,
  val pausedFromPhase: VoiceSessionPhase? = null,
  val autoListenEnabled: Boolean = true,
  val livePartialTranscript: String = "",
  val lastUserTranscript: String = "",
  val streamingAssistantText: String = "",
  val lastAssistantText: String = "",
  val audioLevel: Float = 0f,
  val consecutiveSilenceCount: Int = 0,
  val turnCount: Int = 0,
  val errorMessage: String? = null,
  val statusHint: String = "",
)

/**
 * Pure state-transition helpers for hands-free local voice conversations.
 * Kept side-effect free so transitions are deterministic and unit-testable.
 */
object VoiceSessionTransitions {
  const val MAX_CONSECUTIVE_SILENCE = 4

  fun onStartSession(hasLoadedModel: Boolean, modelName: String): VoiceSessionState =
    if (!hasLoadedModel) {
      VoiceSessionState(
        isActive = true,
        phase = VoiceSessionPhase.ERROR,
        errorMessage = "Load a local Gemma GGUF model to start a voice conversation.",
        statusHint = "No local model loaded",
      )
    } else {
      VoiceSessionState(
        isActive = true,
        phase = VoiceSessionPhase.LISTENING,
        autoListenEnabled = true,
        statusHint = "Listening on-device • $modelName",
      )
    }

  fun onUserSpeechFinalized(state: VoiceSessionState, spokenText: String): VoiceSessionState {
    if (!state.isActive) return state
    val trimmed = spokenText.trim()
    if (trimmed.isEmpty()) {
      return onSilenceTimeout(state)
    }
    return state.copy(
      phase = VoiceSessionPhase.THINKING,
      pausedFromPhase = null,
      livePartialTranscript = "",
      lastUserTranscript = trimmed,
      streamingAssistantText = "",
      audioLevel = 0.25f,
      consecutiveSilenceCount = 0,
      turnCount = state.turnCount + 1,
      errorMessage = null,
      statusHint = "Gemma is thinking locally...",
    )
  }

  fun onSilenceTimeout(state: VoiceSessionState): VoiceSessionState {
    if (!state.isActive || state.phase != VoiceSessionPhase.LISTENING) return state
    val nextCount = state.consecutiveSilenceCount + 1
    return if (nextCount >= MAX_CONSECUTIVE_SILENCE) {
      state.copy(
        phase = VoiceSessionPhase.PAUSED,
        pausedFromPhase = VoiceSessionPhase.LISTENING,
        audioLevel = 0f,
        consecutiveSilenceCount = nextCount,
        statusHint = "Paused after silence — tap Resume when ready",
      )
    } else {
      state.copy(
        consecutiveSilenceCount = nextCount,
        audioLevel = 0f,
        statusHint = "Still listening — speak anytime",
      )
    }
  }

  fun onAssistantSpeakingStarted(
    state: VoiceSessionState,
    fullOrPartialText: String,
  ): VoiceSessionState {
    if (!state.isActive) return state
    return state.copy(
      phase = VoiceSessionPhase.SPEAKING,
      pausedFromPhase = null,
      lastAssistantText = fullOrPartialText,
      errorMessage = null,
      statusHint = "Speaking offline...",
    )
  }

  fun onSpeechFinished(state: VoiceSessionState): VoiceSessionState {
    if (!state.isActive || state.phase != VoiceSessionPhase.SPEAKING) return state
    return if (state.autoListenEnabled) {
      state.copy(
        phase = VoiceSessionPhase.LISTENING,
        pausedFromPhase = null,
        livePartialTranscript = "",
        audioLevel = 0f,
        consecutiveSilenceCount = 0,
        statusHint = "Listening for your reply...",
      )
    } else {
      state.copy(
        phase = VoiceSessionPhase.PAUSED,
        pausedFromPhase = null,
        audioLevel = 0f,
        statusHint = "Reply finished — tap Resume to speak",
      )
    }
  }

  fun onPause(state: VoiceSessionState): VoiceSessionState {
    if (!state.isActive || state.phase == VoiceSessionPhase.PAUSED) return state
    return state.copy(
      phase = VoiceSessionPhase.PAUSED,
      pausedFromPhase = state.phase,
      audioLevel = 0f,
      statusHint = "Voice session paused",
    )
  }

  fun onResume(state: VoiceSessionState, hasPausedTts: Boolean): VoiceSessionState {
    if (!state.isActive) return state
    return if (state.pausedFromPhase == VoiceSessionPhase.SPEAKING && hasPausedTts) {
      state.copy(
        phase = VoiceSessionPhase.SPEAKING,
        pausedFromPhase = null,
        errorMessage = null,
        statusHint = "Resuming offline speech...",
      )
    } else {
      state.copy(
        phase = VoiceSessionPhase.LISTENING,
        pausedFromPhase = null,
        livePartialTranscript = "",
        consecutiveSilenceCount = 0,
        errorMessage = null,
        statusHint = "Listening on-device...",
      )
    }
  }

  fun onStopTurn(state: VoiceSessionState): VoiceSessionState {
    if (!state.isActive) return state
    return state.copy(
      phase = VoiceSessionPhase.PAUSED,
      pausedFromPhase = null,
      livePartialTranscript = "",
      audioLevel = 0f,
      statusHint = "Stopped — tap Resume to speak",
    )
  }

  fun onError(state: VoiceSessionState, message: String): VoiceSessionState {
    if (!state.isActive) return state
    return state.copy(
      phase = VoiceSessionPhase.ERROR,
      pausedFromPhase = null,
      audioLevel = 0f,
      errorMessage = message,
      statusHint = "Voice issue",
    )
  }

  fun onEndSession(): VoiceSessionState = VoiceSessionState()
}
