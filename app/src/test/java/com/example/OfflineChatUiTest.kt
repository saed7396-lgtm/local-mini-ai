package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.example.agent.controller.PendingToolConfirmation
import com.example.core.model.ChatMessage
import com.example.core.model.GenerationMetadata
import com.example.core.model.MessageRole
import com.example.core.model.ToolRiskLevel
import com.example.ui.chat.AgentConfirmationDialog
import com.example.ui.chat.MessageBubble
import com.example.ui.theme.OfflineChatTheme
import com.example.voice.VoiceOutputStatus
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OfflineChatUiTest {

  @get:Rule val composeRule = createComposeRule()

  @Test
  fun `confirmation dialog displays risk level, online badge, and invokes approve callback`() {
    var approved = false
    composeRule.setContent {
      OfflineChatTheme {
        AgentConfirmationDialog(
          pending =
            PendingToolConfirmation(
              toolName = "download_file",
              description = "Download a file to an authorized folder.",
              argumentsJson = """{"url":"https://example.org/file.pdf"}""",
              riskLevel = ToolRiskLevel.HIGH,
              reason = "High-risk action requires confirmation.",
              isOnlineTool = true,
            ),
          onApprove = { approved = true },
          onDeny = {},
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithText("Confirm Online Web Action").assertIsDisplayed()
    composeRule.onNodeWithText("Online HTTPS").assertIsDisplayed()
    composeRule.onNodeWithTag("confirm_tool_allow_button").performClick()
    assertTrue(approved)
  }

  @Test
  fun `failed message bubble displays retry button and triggers callback`() {
    var retried = false
    composeRule.setContent {
      OfflineChatTheme {
        MessageBubble(
          message =
            ChatMessage(
              id = "m-err",
              conversationId = "c1",
              role = MessageRole.ASSISTANT,
              content = "Inference error: OOM",
              timestamp = 1L,
              isError = true,
              metadata = GenerationMetadata(modelName = "Gemma 3 1B"),
            ),
          voiceOutputStatus = VoiceOutputStatus(),
          onCopy = {},
          onRegenerate = {},
          onRetryFailed = { retried = true },
          onEditUserMessage = {},
          onShare = {},
          onReadAloud = {},
          onPauseSpeech = {},
          onResumeSpeech = {},
          onStopSpeech = {},
          onToggleSave = {},
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("retry_failed_button").assertIsDisplayed().performClick()
    assertTrue(retried)
  }

  @Test
  fun `main activity launches, displays connectivity pill, and navigates drawer routes`() {
    val activityScenario = androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java)
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("connectivity_mode_pill").assertIsDisplayed()
    composeRule.onNodeWithTag("top_menu_button").assertIsDisplayed().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("nav_notes").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("nav_models").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("nav_memory").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("nav_agent_tools").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("nav_settings").performScrollTo().assertIsDisplayed().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Settings").assertIsDisplayed()
    composeRule.onNodeWithTag("settings_list").performScrollToNode(hasText("Hybrid Connectivity & Web Search"))
    composeRule.onNodeWithText("Hybrid Connectivity & Web Search").assertIsDisplayed()
    activityScenario.close()
  }
}
