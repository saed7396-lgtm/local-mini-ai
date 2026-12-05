package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.agent.permissions.PermissionEvaluation
import com.example.agent.permissions.PermissionSafetyManager
import com.example.core.model.AppSettings
import com.example.core.model.RiskPolicy
import com.example.core.model.ToolRiskLevel
import com.example.data.database.OfflineChatDatabase
import com.example.data.repositories.AgentRepository
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PermissionSafetyManagerTest {

  private lateinit var db: OfflineChatDatabase
  private lateinit var manager: PermissionSafetyManager

  @Before
  fun setUp() {
    val ctx = ApplicationProvider.getApplicationContext<Context>()
    db = Room.inMemoryDatabaseBuilder(ctx, OfflineChatDatabase::class.java).allowMainThreadQueries().build()
    manager =
      PermissionSafetyManager(
        AgentRepository(db.toolConfigDao(), db.agentLogDao(), db.authorizedFolderDao())
      )
  }

  @After
  fun tearDown() {
    db.close()
  }

  @Test
  fun `emergency disable blocks even low risk tools`() {
    val eval =
      manager.evaluateExecution(
        toolName = "get_device_info",
        riskLevel = ToolRiskLevel.LOW,
        settings = AppSettings(agentEnabled = true, emergencyDisableAgent = true),
        toolEnabledMap = mapOf("get_device_info" to true),
        defaultEnabled = true,
      )
    assertTrue(eval is PermissionEvaluation.Deny)
  }

  @Test
  fun `disabled individual tool is blocked`() {
    val eval =
      manager.evaluateExecution(
        toolName = "open_app",
        riskLevel = ToolRiskLevel.LOW,
        settings = AppSettings(agentEnabled = true),
        toolEnabledMap = mapOf("open_app" to false),
        defaultEnabled = true,
      )
    assertTrue(eval is PermissionEvaluation.Deny)
  }

  @Test
  fun `high risk always requires confirmation regardless of policy`() {
    val eval =
      manager.evaluateExecution(
        toolName = "delete_file",
        riskLevel = ToolRiskLevel.HIGH,
        settings =
          AppSettings(
            agentEnabled = true,
            lowRiskPolicy = RiskPolicy.AUTO_IF_ENABLED,
            mediumRiskPolicy = RiskPolicy.AUTO_IF_ENABLED,
            highRiskPolicy = RiskPolicy.AUTO_IF_ENABLED,
          ),
        toolEnabledMap = mapOf("delete_file" to true),
        defaultEnabled = true,
      )
    assertTrue(eval is PermissionEvaluation.RequireConfirmation)
  }

  @Test
  fun `medium risk asks confirmation under CONFIRM_FIRST`() {
    val eval =
      manager.evaluateExecution(
        toolName = "create_text_file",
        riskLevel = ToolRiskLevel.MEDIUM,
        settings = AppSettings(agentEnabled = true, mediumRiskPolicy = RiskPolicy.CONFIRM_FIRST),
        toolEnabledMap = mapOf("create_text_file" to true),
        defaultEnabled = true,
      )
    assertTrue(eval is PermissionEvaluation.RequireConfirmation)
  }

  @Test
  fun `online tool is blocked under strict offline mode and when network unavailable`() {
    val strictDenied =
      manager.evaluateExecution(
        toolName = "web_search",
        riskLevel = ToolRiskLevel.LOW,
        settings = AppSettings(agentEnabled = true, onlineToolsEnabled = true, strictOfflineMode = true),
        toolEnabledMap = mapOf("web_search" to true),
        defaultEnabled = true,
        isOnlineTool = true,
        isNetworkAvailable = true,
      )
    assertTrue(strictDenied is PermissionEvaluation.Deny)

    val noNetDenied =
      manager.evaluateExecution(
        toolName = "web_search",
        riskLevel = ToolRiskLevel.LOW,
        settings = AppSettings(agentEnabled = true, onlineToolsEnabled = true, strictOfflineMode = false),
        toolEnabledMap = mapOf("web_search" to true),
        defaultEnabled = true,
        isOnlineTool = true,
        isNetworkAvailable = false,
      )
    assertTrue(noNetDenied is PermissionEvaluation.Deny)

    val allowedHybrid =
      manager.evaluateExecution(
        toolName = "web_search",
        riskLevel = ToolRiskLevel.LOW,
        settings = AppSettings(
          agentEnabled = true,
          onlineToolsEnabled = true,
          strictOfflineMode = false,
          lowRiskPolicy = RiskPolicy.AUTO_IF_ENABLED,
        ),
        toolEnabledMap = mapOf("web_search" to true),
        defaultEnabled = true,
        isOnlineTool = true,
        isNetworkAvailable = true,
      )
    assertTrue(allowedHybrid is PermissionEvaluation.AllowAutomatically)
  }
}
