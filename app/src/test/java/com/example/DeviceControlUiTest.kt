package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.example.devicecontrol.model.DeviceControlDomain
import com.example.devicecontrol.model.DeviceControlPlan
import com.example.devicecontrol.model.PlannedDeviceOperation
import com.example.ui.devicecontrol.DeviceControlScreen
import com.example.ui.devicecontrol.DeviceControlUiState
import com.example.ui.theme.OfflineChatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DeviceControlUiTest {

  @get:Rule val composeRule = createComposeRule()

  @Test
  fun `device control screen renders prompt builder, structured plan preview, and JSON toggle`() {
    var generatedPrompt = ""
    var executed = false
    val samplePlan =
      DeviceControlPlan(
        planId = "p1",
        sessionId = "s1",
        originalRequest = "Make my phone faster",
        intent = "optimize_device_performance",
        intentSummary = "Inspect hardware & clean safe cache.",
        domain = DeviceControlDomain.PERFORMANCE,
        riskLevel = 2,
        requiresConfirmation = false,
        protectedApps = listOf("WhatsApp"),
        excludedCategories = listOf("photos"),
        operations = listOf(
          PlannedDeviceOperation(
            stepOrder = 1,
            tool = "inspect_device_health",
            action = "read",
            description = "Inspect RAM and thermal bottlenecks",
          )
        ),
      )

    var inputText = "Make my phone faster"
    composeRule.setContent {
      OfflineChatTheme {
        DeviceControlScreen(
          uiState = DeviceControlUiState(requestInput = inputText, currentPlan = samplePlan),
          onBack = {},
          onRefreshDiagnostics = {},
          onRequestChange = { inputText = it },
          onGeneratePlan = { generatedPrompt = it },
          onExecutePlan = { executed = true },
          onScheduleBackground = {},
          onCancelBackground = {},
          onDismissConfirmDialog = {},
          onUndoLast = {},
          onUndoSession = {},
          onRestoreBattery = {},
          onRestoreNotifications = {},
          onUndoOperationById = {},
          onOpenPermissionScreen = {},
          onClearHistory = {},
          onClearStatus = {},
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithText("Device Control Agent").assertIsDisplayed()
    composeRule.onNodeWithTag("device_control_prompt_input").assertIsDisplayed()
    composeRule.onNodeWithTag("generate_plan_button").performClick()
    assertEquals("Make my phone faster", generatedPrompt)

    composeRule.onNodeWithTag("device_control_list").performScrollToNode(hasText("optimize_device_performance"))
    composeRule.onNodeWithText("optimize_device_performance").assertIsDisplayed()
    composeRule.onNodeWithText("Protected: WhatsApp").assertIsDisplayed()

    composeRule.onNodeWithTag("toggle_json_preview").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("raw_json_preview").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithText("Hide Structured JSON Plan").assertExists()

    composeRule.onNodeWithTag("execute_plan_button").performScrollTo().performClick()
    assertTrue(executed)
  }

  @Test
  fun `device control confirmation dialog renders for Level 3 plan`() {
    var confirmed = false
    val level3Plan =
      DeviceControlPlan(
        planId = "p3",
        sessionId = "s3",
        originalRequest = "Uninstall unused app",
        intent = "request_app_uninstall",
        intentSummary = "Launch Android uninstall prompt.",
        riskLevel = 3,
        requiresConfirmation = true,
      )

    composeRule.setContent {
      OfflineChatTheme {
        DeviceControlScreen(
          uiState = DeviceControlUiState(pendingConfirmPlan = level3Plan),
          onBack = {},
          onRefreshDiagnostics = {},
          onRequestChange = {},
          onGeneratePlan = {},
          onExecutePlan = { confirmed = it },
          onScheduleBackground = {},
          onCancelBackground = {},
          onDismissConfirmDialog = {},
          onUndoLast = {},
          onUndoSession = {},
          onRestoreBattery = {},
          onRestoreNotifications = {},
          onUndoOperationById = {},
          onOpenPermissionScreen = {},
          onClearHistory = {},
          onClearStatus = {},
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithText("Confirm Level 3 Operation").assertIsDisplayed()
    composeRule.onNodeWithText("Confirm & Execute").performClick()
    assertTrue(confirmed)
  }

  @Test
  fun `main activity drawer navigates cleanly to Device Control Agent screen`() {
    val scenario = androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java)
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("top_menu_button").assertIsDisplayed().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("nav_device_control").performScrollTo().assertIsDisplayed().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Device Control Agent").assertIsDisplayed()
    scenario.close()
  }
}
