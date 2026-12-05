package com.example.agent.permissions

import com.example.core.model.AppSettings
import com.example.core.model.RiskPolicy
import com.example.core.model.ToolRiskLevel
import com.example.data.repositories.AgentRepository

sealed class PermissionEvaluation {
  data object AllowAutomatically : PermissionEvaluation()
  data class RequireConfirmation(val reason: String) : PermissionEvaluation()
  data class Deny(val reason: String) : PermissionEvaluation()
}

class PermissionSafetyManager(private val agentRepository: AgentRepository) {

  fun evaluateExecution(
    toolName: String,
    riskLevel: ToolRiskLevel,
    settings: AppSettings,
    toolEnabledMap: Map<String, Boolean>,
    defaultEnabled: Boolean,
    isOnlineTool: Boolean = false,
    isNetworkAvailable: Boolean = true,
  ): PermissionEvaluation {
    if (settings.emergencyDisableAgent) {
      return PermissionEvaluation.Deny(
        "Emergency agent disable switch is active. All tool execution is blocked."
      )
    }
    if (!settings.agentEnabled) {
      return PermissionEvaluation.Deny(
        "Agent tools are currently disabled. Enable Agent Tools in the sidebar or Settings."
      )
    }
    if (isOnlineTool) {
      if (settings.strictOfflineMode || !settings.onlineToolsEnabled) {
        return PermissionEvaluation.Deny(
          "Online tool '$toolName' is blocked because Strict Offline Mode is enabled. Enable Online Tools in Settings to use web search or network tools."
        )
      }
      if (!isNetworkAvailable) {
        return PermissionEvaluation.Deny(
          "Online tool '$toolName' cannot run because the device has no active internet connection."
        )
      }
    }
    val isToolEnabled = toolEnabledMap[toolName] ?: defaultEnabled
    if (!isToolEnabled) {
      return PermissionEvaluation.Deny(
        "Tool '$toolName' is turned off in Agent Tool permissions."
      )
    }

    return when (riskLevel) {
      ToolRiskLevel.HIGH ->
        PermissionEvaluation.RequireConfirmation(
          "High-risk action requires your explicit confirmation right before execution."
        )
      ToolRiskLevel.MEDIUM ->
        when (settings.mediumRiskPolicy) {
          RiskPolicy.AUTO_IF_ENABLED -> PermissionEvaluation.AllowAutomatically
          RiskPolicy.CONFIRM_FIRST,
          RiskPolicy.ALWAYS_CONFIRM ->
            PermissionEvaluation.RequireConfirmation(
              "Medium-risk action requires confirmation under your permission policy."
            )
        }
      ToolRiskLevel.LOW ->
        when (settings.lowRiskPolicy) {
          RiskPolicy.AUTO_IF_ENABLED -> PermissionEvaluation.AllowAutomatically
          RiskPolicy.CONFIRM_FIRST,
          RiskPolicy.ALWAYS_CONFIRM ->
            PermissionEvaluation.RequireConfirmation(
              "Confirmation requested by your low-risk tool policy."
            )
        }
    }
  }

  suspend fun recordDecision(
    toolName: String,
    argumentsJson: String,
    riskLevel: ToolRiskLevel,
    decision: String,
    success: Boolean,
    resultSummary: String,
    conversationId: String?,
  ) {
    agentRepository.logAction(
      toolName = toolName,
      argumentsJson = argumentsJson,
      riskLevel = riskLevel,
      decision = decision,
      success = success,
      resultSummary = resultSummary,
      conversationId = conversationId,
    )
  }
}
