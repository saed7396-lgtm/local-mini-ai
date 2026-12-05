package com.example.agent.controller

import com.example.agent.permissions.PermissionEvaluation
import com.example.agent.permissions.PermissionSafetyManager
import com.example.agent.tools.ToolExecutionResult
import com.example.agent.tools.ToolRegistry
import com.example.core.model.AppSettings
import com.example.core.model.ToolRiskLevel
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class ParsedToolCall(
  val toolName: String,
  val arguments: JsonObject,
  val rawJson: String,
)

data class PendingToolConfirmation(
  val toolName: String,
  val description: String,
  val argumentsJson: String,
  val riskLevel: ToolRiskLevel,
  val reason: String,
  val isOnlineTool: Boolean = false,
)

data class ToolStepRecord(
  val toolName: String,
  val argumentsJson: String,
  val success: Boolean,
  val resultSummary: String,
  val isOnlineTool: Boolean = false,
)

sealed class ToolCallParseResult {
  data object NoToolCall : ToolCallParseResult()
  data class Valid(val call: ParsedToolCall) : ToolCallParseResult()
  data class Malformed(val errorReason: String) : ToolCallParseResult()
}

class AgentController(
  private val toolRegistry: ToolRegistry,
  private val permissionSafetyManager: PermissionSafetyManager,
) {
  private val json = Json { ignoreUnknownKeys = true }

  companion object {
    const val MAX_TOOL_STEPS = 8
    const val MAX_CORRECTION_RETRIES = 2
    const val LOCAL_TOOL_TIMEOUT_MS = 10_000L
    const val ONLINE_TOOL_TIMEOUT_MS = 28_000L
    private val TOOL_CALL_REGEX =
      Regex("""<tool_call>\s*(\{.*?\})\s*</tool_call>""", setOf(RegexOption.DOT_MATCHES_ALL))
  }

  fun parseToolCall(modelOutput: String): ToolCallParseResult {
    val match = TOOL_CALL_REGEX.find(modelOutput)
    val rawCandidate =
      if (match != null) {
        match.groupValues[1].trim()
      } else {
        val trimmed = modelOutput.trim()
        if (trimmed.startsWith("{") && trimmed.contains("\"tool\"")) trimmed else return ToolCallParseResult.NoToolCall
      }

    val obj =
      runCatching { json.parseToJsonElement(rawCandidate).jsonObject }.getOrElse { err ->
        return ToolCallParseResult.Malformed(
          "Malformed JSON inside <tool_call>: ${err.message ?: "invalid syntax"}."
        )
      }

    val toolName = obj["tool"]?.jsonPrimitive?.content?.trim()
    if (toolName.isNullOrBlank()) {
      return ToolCallParseResult.Malformed("Missing required string field 'tool' in <tool_call>.")
    }

    val argsElement = obj["arguments"]
    val argsObj =
      when {
        argsElement == null -> JsonObject(emptyMap())
        argsElement is JsonObject -> argsElement
        else ->
          return ToolCallParseResult.Malformed(
            "Field 'arguments' must be a JSON object for tool '$toolName'."
          )
      }

    val def = toolRegistry.getTool(toolName)
      ?: return ToolCallParseResult.Malformed(
        "Unknown tool '$toolName'. Choose only from the declared tools."
      )

    val validationError = toolRegistry.validateArguments(def, argsObj)
    if (validationError != null) {
      return ToolCallParseResult.Malformed(validationError)
    }

    return ToolCallParseResult.Valid(
      ParsedToolCall(
        toolName = toolName,
        arguments = argsObj,
        rawJson = rawCandidate,
      )
    )
  }

  suspend fun executeValidatedTool(
    call: ParsedToolCall,
    settings: AppSettings,
    toolEnabledMap: Map<String, Boolean>,
    conversationId: String?,
    isNetworkAvailable: Boolean = true,
    requestConfirmation: suspend (PendingToolConfirmation) -> Boolean,
  ): ToolStepRecord {
    val def = toolRegistry.getTool(call.toolName)
      ?: return ToolStepRecord(
        toolName = call.toolName,
        argumentsJson = call.rawJson,
        success = false,
        resultSummary = "Unknown tool '${call.toolName}'.",
      )

    val argsJson = call.arguments.toString()
    val eval =
      permissionSafetyManager.evaluateExecution(
        toolName = def.name,
        riskLevel = def.riskLevel,
        settings = settings,
        toolEnabledMap = toolEnabledMap,
        defaultEnabled = def.defaultEnabled,
        isOnlineTool = def.isOnlineTool,
        isNetworkAvailable = isNetworkAvailable,
      )

    val decisionLabel: String
    when (eval) {
      is PermissionEvaluation.Deny -> {
        permissionSafetyManager.recordDecision(
          toolName = def.name,
          argumentsJson = argsJson,
          riskLevel = def.riskLevel,
          decision = "BLOCKED",
          success = false,
          resultSummary = eval.reason,
          conversationId = conversationId,
        )
        return ToolStepRecord(def.name, argsJson, false, eval.reason, isOnlineTool = def.isOnlineTool)
      }
      is PermissionEvaluation.RequireConfirmation -> {
        val approved =
          requestConfirmation(
            PendingToolConfirmation(
              toolName = def.name,
              description = def.description,
              argumentsJson = argsJson,
              riskLevel = def.riskLevel,
              reason = eval.reason,
              isOnlineTool = def.isOnlineTool,
            )
          )
        if (!approved) {
          permissionSafetyManager.recordDecision(
            toolName = def.name,
            argumentsJson = argsJson,
            riskLevel = def.riskLevel,
            decision = "DENIED_BY_USER",
            success = false,
            resultSummary = "User declined confirmation for '${def.name}'.",
            conversationId = conversationId,
          )
          return ToolStepRecord(
            def.name,
            argsJson,
            false,
            "Action cancelled: user denied permission to run '${def.name}'.",
            isOnlineTool = def.isOnlineTool,
          )
        }
        decisionLabel = "CONFIRMED"
      }
      PermissionEvaluation.AllowAutomatically -> {
        decisionLabel = "AUTO_ALLOWED"
      }
    }

    val timeoutMs = if (def.isOnlineTool) ONLINE_TOOL_TIMEOUT_MS else LOCAL_TOOL_TIMEOUT_MS
    val outcome =
      runCatching {
        withTimeout(timeoutMs) {
          def.executor(call.arguments)
        }
      }.getOrElse { err ->
        ToolExecutionResult(
          success = false,
          output = "Tool execution failed or timed out: ${err.message ?: "unexpected error"}",
        )
      }

    permissionSafetyManager.recordDecision(
      toolName = def.name,
      argumentsJson = argsJson,
      riskLevel = def.riskLevel,
      decision = decisionLabel,
      success = outcome.success,
      resultSummary = outcome.output.take(500),
      conversationId = conversationId,
    )

    return ToolStepRecord(
      toolName = def.name,
      argumentsJson = argsJson,
      success = outcome.success,
      resultSummary = outcome.output,
      isOnlineTool = def.isOnlineTool,
    )
  }
}
