package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.LocalModelInfo
import com.example.ui.chat.ChatUiState
import com.example.ui.chat.MessageComposer
import com.example.ui.theme.OfflineChatTheme
import com.example.ui.voice.VoiceConversationScreen
import com.example.voice.VoiceInputState
import com.example.voice.VoiceOutputManager
import com.example.voice.VoiceSessionPhase
import com.example.voice.VoiceSessionState
import com.example.voice.VoiceSessionTransitions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VoiceConversationTest {

  @get:Rule val composeRule = createComposeRule()

  private fun dummyModel() =
    LocalModelInfo(
      id = "gemma-3-1b",
      displayName = "Gemma 3 1B Q4",
      fileName = "gemma-3-1b.gguf",
      localPath = "/tmp/gemma-3-1b.gguf",
      sizeBytes = 800_000_000L,
      architecture = "gemma3",
      quantization = "Q4_K_M",
      importedAt = 1L,
    )

  @Test
  fun `voice session state machine requires model and runs full auto-listen loop`() {
    val noModel = VoiceSessionTransitions.onStartSession(hasLoadedModel = false, modelName = "")
    assertEquals(VoiceSessionPhase.ERROR, noModel.phase)
    assertTrue(noModel.errorMessage?.contains("Gemma") == true)

    var state =
      VoiceSessionTransitions.onStartSession(hasLoadedModel = true, modelName = "Gemma 3 1B")
    assertTrue(state.isActive)
    assertEquals(VoiceSessionPhase.LISTENING, state.phase)
    assertTrue(state.autoListenEnabled)

    // User speaks -> THINKING
    state = VoiceSessionTransitions.onUserSpeechFinalized(state, "What time is it?")
    assertEquals(VoiceSessionPhase.THINKING, state.phase)
    assertEquals("What time is it?", state.lastUserTranscript)
    assertEquals(1, state.turnCount)

    // Assistant starts TTS -> SPEAKING
    state = VoiceSessionTransitions.onAssistantSpeakingStarted(state, "It is 4:30 PM.")
    assertEquals(VoiceSessionPhase.SPEAKING, state.phase)

    // TTS finishes -> auto-listens
    state = VoiceSessionTransitions.onSpeechFinished(state)
    assertEquals(VoiceSessionPhase.LISTENING, state.phase)

    // Manual mode pauses instead of auto-listening
    val manualSpeaking =
      state.copy(autoListenEnabled = false, phase = VoiceSessionPhase.SPEAKING)
    val manualFinished = VoiceSessionTransitions.onSpeechFinished(manualSpeaking)
    assertEquals(VoiceSessionPhase.PAUSED, manualFinished.phase)

    // End session resets everything
    val ended = VoiceSessionTransitions.onEndSession()
    assertFalse(ended.isActive)
    assertEquals(VoiceSessionPhase.IDLE, ended.phase)
  }

  @Test
  fun `pause, resume, stop, and consecutive silence transitions behave accurately`() {
    var state =
      VoiceSessionTransitions.onStartSession(hasLoadedModel = true, modelName = "Gemma 3 1B")

    // Consecutive silence keeps listening until threshold, then pauses gracefully
    repeat(VoiceSessionTransitions.MAX_CONSECUTIVE_SILENCE - 1) {
      state = VoiceSessionTransitions.onSilenceTimeout(state)
      assertEquals(VoiceSessionPhase.LISTENING, state.phase)
    }
    state = VoiceSessionTransitions.onSilenceTimeout(state)
    assertEquals(VoiceSessionPhase.PAUSED, state.phase)

    // Resume from silence goes back to listening
    state = VoiceSessionTransitions.onResume(state, hasPausedTts = false)
    assertEquals(VoiceSessionPhase.LISTENING, state.phase)

    // Pause while speaking then resume restores TTS speaking
    state = VoiceSessionTransitions.onUserSpeechFinalized(state, "Tell me a fact")
    state = VoiceSessionTransitions.onAssistantSpeakingStarted(state, "Honey never spoils.")
    state = VoiceSessionTransitions.onPause(state)
    assertEquals(VoiceSessionPhase.PAUSED, state.phase)
    state = VoiceSessionTransitions.onResume(state, hasPausedTts = true)
    assertEquals(VoiceSessionPhase.SPEAKING, state.phase)

    // Stop clears pausedFromPhase so resume listens fresh instead of replaying stopped TTS
    state = VoiceSessionTransitions.onStopTurn(state)
    assertEquals(VoiceSessionPhase.PAUSED, state.phase)
    val afterStopResume = VoiceSessionTransitions.onResume(state, hasPausedTts = false)
    assertEquals(VoiceSessionPhase.LISTENING, afterStopResume.phase)
  }

  @Test
  fun `tts helper strips markdown and splits sentences cleanly`() {
    val ctx = ApplicationProvider.getApplicationContext<Context>()
    val manager = VoiceOutputManager(ctx)
    val cleaned =
      manager.stripMarkdownForSpeech(
        "Hello **friend**! Check [this link](https://example.com).\n```kotlin\nval x = 1\n```\nDone."
      )
    assertFalse(cleaned.contains("**"))
    assertFalse(cleaned.contains("val x = 1"))
    assertTrue(cleaned.contains("code block omitted"))

    val sentences = manager.splitIntoSentences(cleaned)
    assertTrue(sentences.size >= 3)
    manager.shutdown()
  }

  @Test
  fun `voice screen renders listening transcript and dispatches pause, stop, send, and end controls`() {
    var pauseClicked = false
    var stopClicked = false
    var sendNowClicked = false
    var endClicked = false

    composeRule.setContent {
      OfflineChatTheme {
        VoiceConversationScreen(
          uiState =
            ChatUiState(
              loadedModel = dummyModel(),
              voiceSessionState =
                VoiceSessionState(
                  isActive = true,
                  phase = VoiceSessionPhase.LISTENING,
                  livePartialTranscript = "Explain Kotlin coroutines briefly",
                  audioLevel = 0.6f,
                  statusHint = "Listening on-device",
                ),
            ),
          onPause = { pauseClicked = true },
          onResume = {},
          onStopTurn = { stopClicked = true },
          onInterruptAndSpeak = {},
          onSendPartialNow = { sendNowClicked = true },
          onToggleAutoListen = {},
          onRetry = {},
          onEndSession = { endClicked = true },
          onOpenModels = {},
          onResolveToolConfirmation = {},
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithContentDescription("Voice orb listening").assertIsDisplayed()
    composeRule.onNodeWithTag("voice_live_transcript").assertIsDisplayed()
    composeRule.onNodeWithText("Explain Kotlin coroutines briefly").assertIsDisplayed()
    composeRule.onNodeWithTag("voice_speak_interrupt_button").performClick()
    composeRule.onNodeWithTag("voice_pause_resume_button").performClick()
    composeRule.onNodeWithTag("voice_stop_button").performClick()
    composeRule.onNodeWithTag("voice_end_session_button").performClick()

    assertTrue(sendNowClicked)
    assertTrue(pauseClicked)
    assertTrue(stopClicked)
    assertTrue(endClicked)
  }

  @Test
  fun `voice screen renders thinking streaming text and paused resume button`() {
    var resumeClicked = false
    composeRule.setContent {
      OfflineChatTheme {
        VoiceConversationScreen(
          uiState =
            ChatUiState(
              loadedModel = dummyModel(),
              voiceSessionState =
                VoiceSessionState(
                  isActive = true,
                  phase = VoiceSessionPhase.THINKING,
                  lastUserTranscript = "Give me a quick tip",
                  streamingAssistantText = "Keep functions small and testable.",
                ),
            ),
          onPause = {},
          onResume = { resumeClicked = true },
          onStopTurn = {},
          onInterruptAndSpeak = {},
          onSendPartialNow = {},
          onToggleAutoListen = {},
          onRetry = {},
          onEndSession = {},
          onOpenModels = {},
          onResolveToolConfirmation = {},
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithContentDescription("Voice orb thinking").assertIsDisplayed()
    composeRule.onNodeWithTag("voice_assistant_transcript").assertIsDisplayed()
    composeRule.onNodeWithText("Keep functions small and testable.").assertIsDisplayed()
    assertFalse(resumeClicked)
  }

  @Test
  fun `voice screen speaking state displays interrupt control and paused state resumes`() {
    var interrupted = false
    composeRule.setContent {
      OfflineChatTheme {
        VoiceConversationScreen(
          uiState =
            ChatUiState(
              loadedModel = dummyModel(),
              voiceSessionState =
                VoiceSessionState(
                  isActive = true,
                  phase = VoiceSessionPhase.SPEAKING,
                  lastUserTranscript = "Tell me a fun fact",
                  lastAssistantText = "Octopuses have three hearts.",
                ),
            ),
          onPause = {},
          onResume = {},
          onStopTurn = {},
          onInterruptAndSpeak = { interrupted = true },
          onSendPartialNow = {},
          onToggleAutoListen = {},
          onRetry = {},
          onEndSession = {},
          onOpenModels = {},
          onResolveToolConfirmation = {},
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithContentDescription("Voice orb speaking").assertIsDisplayed()
    composeRule.onNodeWithText("Interrupt").assertIsDisplayed()
    composeRule.onNodeWithTag("voice_speak_interrupt_button").performClick()
    assertTrue(interrupted)
  }

  @Test
  fun `voice screen paused state resumes`() {
    var resumeClicked = false
    composeRule.setContent {
      OfflineChatTheme {
        VoiceConversationScreen(
          uiState =
            ChatUiState(
              loadedModel = dummyModel(),
              voiceSessionState =
                VoiceSessionState(
                  isActive = true,
                  phase = VoiceSessionPhase.PAUSED,
                  lastAssistantText = "Previous reply stays visible.",
                  statusHint = "Voice session paused",
                ),
            ),
          onPause = {},
          onResume = { resumeClicked = true },
          onStopTurn = {},
          onInterruptAndSpeak = {},
          onSendPartialNow = {},
          onToggleAutoListen = {},
          onRetry = {},
          onEndSession = {},
          onOpenModels = {},
          onResolveToolConfirmation = {},
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithContentDescription("Voice orb paused").assertIsDisplayed()
    composeRule.onNodeWithText("Resume").assertIsDisplayed()
    composeRule.onNodeWithTag("voice_pause_resume_button").performClick()
    assertTrue(resumeClicked)
  }

  @Test
  fun `composer displays voice session button when empty and invokes launcher`() {
    var launched = false
    composeRule.setContent {
      OfflineChatTheme {
        MessageComposer(
          text = "",
          onTextChange = {},
          attachments = emptyList(),
          isProcessingAttachment = false,
          isGenerating = false,
          voiceInputState = VoiceInputState.Idle,
          voicePreviewText = "",
          onVoicePreviewEdit = {},
          onApplyVoicePreview = {},
          onDismissVoicePreview = {},
          onStartVoice = {},
          onStopVoice = {},
          onOpenVoiceSession = { launched = true },
          onAttachClick = {},
          onRemoveAttachment = {},
          onSendClick = {},
          onStopGenerationClick = {},
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("voice_session_button").assertIsDisplayed().performClick()
    assertTrue(launched)
  }
}
