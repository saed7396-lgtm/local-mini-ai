package com.example.devicecontrol.engine

import com.example.ai.inference.LocalLlmEngine
import com.example.ai.inference.StreamChunk
import com.example.android.device.DeviceDiagnosticsAdapter
import com.example.core.model.InferenceParams
import com.example.core.model.ModelRuntimeState
import com.example.data.repositories.DeviceControlRepository
import com.example.devicecontrol.model.DeviceControlDomain
import com.example.devicecontrol.model.DeviceControlPlan
import com.example.devicecontrol.model.PlannedDeviceOperation
import com.example.devicecontrol.oem.DeviceProfileDetector
import java.util.UUID
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class DeviceControlPromptEngine(
  private val profileDetector: DeviceProfileDetector,
  private val diagnosticsAdapter: DeviceDiagnosticsAdapter,
  private val repository: DeviceControlRepository,
  private val llmEngine: LocalLlmEngine,
) {
  private val json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    encodeDefaults = true
  }

  suspend fun generatePlan(
    userRequest: String,
    useLocalModelIfLoaded: Boolean = true,
  ): DeviceControlPlan {
    val cleanRequest = userRequest.trim()
    val constraints = RequestContextParser.parse(cleanRequest)

    // 1. Level 4 Prohibited Request Guard — strictly block root, bootloader, security bypass, covert spyware
    detectProhibitedReason(cleanRequest)?.let { reason ->
      return DeviceControlPlan(
        planId = "blocked_${UUID.randomUUID().toString().take(8)}",
        sessionId = "sess_${UUID.randomUUID().toString().take(8)}",
        originalRequest = cleanRequest,
        intent = "prohibited_security_violation",
        intentSummary = "Blocked by Level 4 Device Control Safety Policy.",
        domain = DeviceControlDomain.PRIVACY_SECURITY,
        riskLevel = 4,
        requiresConfirmation = true,
        protectedApps = constraints.protectedApps,
        excludedCategories = constraints.excludedCategories,
        requiredTools = emptyList(),
        operations = emptyList(),
        expectedResult = "Operation refused to preserve Android security integrity.",
        verificationProcedure = "Confirmed zero tools scheduled.",
        rollbackAvailable = false,
        rollbackProcedure = "No system modifications executed.",
        blockedReason = reason,
      )
    }

    val oemProfile = profileDetector.detectProfile()
    val permissions = diagnosticsAdapter.collectPermissionReadiness()

    // 2. Check Learned Plan Templates (verified reusable plans stored in Room) unless it's an undo command
    if (!constraints.isUndoRequest) {
      val template = repository.findMatchingTemplate(cleanRequest)
      if (template != null) {
        val parsed = runCatching { json.decodeFromString<DeviceControlPlan>(template.planJson) }.getOrNull()
        if (parsed != null) {
          val adapted =
            validateAndHardenPlan(
              plan = parsed.copy(
                planId = "tpl_${UUID.randomUUID().toString().take(8)}",
                sessionId = "sess_${UUID.randomUUID().toString().take(8)}",
                originalRequest = cleanRequest,
                protectedApps = (parsed.protectedApps + constraints.protectedApps).distinct(),
                excludedCategories = (parsed.excludedCategories + constraints.excludedCategories).distinct(),
                fromLearnedTemplate = true,
              ),
              constraints = constraints,
            )
          if (adapted.operations.isNotEmpty() && adapted.blockedReason == null) {
            return adapted
          }
        }
      }
    }

    // 3. Offline Local Gemma / GGUF Model Dynamic JSON Generation when a model is actively loaded
    val modelReady = llmEngine.runtimeStats.value.state == ModelRuntimeState.READY
    if (useLocalModelIfLoaded && modelReady && !constraints.isUndoRequest) {
      val modelPlan = tryGeneratePlanWithLocalGemma(cleanRequest, oemProfile.osFlavour, constraints)
      if (modelPlan != null) {
        val validated = validateAndHardenPlan(modelPlan, constraints)
        if (validated.operations.isNotEmpty() && validated.blockedReason == null) {
          return validated.copy(generatedByModel = true)
        }
      }
    }

    // 4. Deterministic Extensive Library + Dynamic Tool Discovery Fallback
    val libraryOrDynamicPlan =
      DeviceControlCommandLibrary.buildMatchPlan(
        rawRequest = cleanRequest,
        oemProfile = oemProfile,
        permissions = permissions,
        constraints = constraints,
      )
    return validateAndHardenPlan(libraryOrDynamicPlan, constraints)
  }

  private suspend fun tryGeneratePlanWithLocalGemma(
    request: String,
    osFlavour: String,
    constraints: ParsedRequestConstraints,
  ): DeviceControlPlan? {
    val allowedToolsSummary =
      DeviceControlCommandLibrary.toolCapabilities.joinToString("\n") { cap ->
        "- ${cap.toolName} (risk=${cap.riskLevel}): ${cap.summary}"
      }
    val systemPrompt =
      """
      You are the Android Device Control Planner for Offline Chat.
      Convert the user's natural-language request into STRICT JSON matching the DeviceControlPlan schema.
      CRITICAL RULES:
      - NEVER output shell commands, root, adb, su, or unapproved tool names.
      - ONLY use tools from this validated list:
      $allowedToolsSummary
      - Device OS flavour: $osFlavour
      - Protected apps to NEVER restrict/remove: ${constraints.protectedApps.joinToString().ifBlank { "none" }}
      - Excluded personal categories to NEVER delete: ${constraints.excludedCategories.joinToString()}
      - Respond ONLY with a single JSON object containing keys:
        planId, sessionId, originalRequest, intent, intentSummary, riskLevel (0..3), requiresConfirmation,
        protectedApps, excludedCategories, requiredPermissions, requiredDeviceInfo, requiredTools,
        operations (array of {stepOrder, tool, action, parameters, description, verification, rollbackTool}),
        expectedResult, verificationProcedure, rollbackAvailable, rollbackProcedure.
      """.trimIndent()

    val rawOutput = StringBuilder()
    var failed = false
    withTimeoutOrNull(18_000L) {
      llmEngine.generateStream(
        systemPrompt = systemPrompt,
        contextBlock = "",
        userPrompt = "Plan Android device control for: $request",
        params = InferenceParams(maxTokens = 650, temperature = 0.2f),
      ).collect { chunk ->
        when (chunk) {
          is StreamChunk.Token -> rawOutput.append(chunk.text)
          is StreamChunk.Failed -> failed = true
          is StreamChunk.Completed -> {}
        }
      }
    }

    if (failed || rawOutput.isEmpty()) return null
    return parseModelJsonPlan(rawOutput.toString(), request)
  }

  fun parseModelJsonPlan(rawModelOutput: String, fallbackRequest: String): DeviceControlPlan? {
    val jsonBlock = extractFirstJsonObject(rawModelOutput) ?: return null
    return runCatching {
      val decoded = json.decodeFromString<DeviceControlPlan>(jsonBlock)
      decoded.copy(
        originalRequest = decoded.originalRequest.ifBlank { fallbackRequest },
        planId = decoded.planId.ifBlank { "gemma_${UUID.randomUUID().toString().take(8)}" },
        sessionId = decoded.sessionId.ifBlank { "sess_${UUID.randomUUID().toString().take(8)}" },
      )
    }.getOrNull()
  }

  fun validateAndHardenPlan(
    plan: DeviceControlPlan,
    constraints: ParsedRequestConstraints = RequestContextParser.parse(plan.originalRequest),
  ): DeviceControlPlan {
    // Enforce only known tools & block shell-like injections inside parameters
    val validCatalogByName = DeviceControlCommandLibrary.toolCapabilities.associateBy { it.toolName }
    val safeOps =
      plan.operations
        .filter { op ->
          op.tool in validCatalogByName &&
            !containsUnsafeShellToken(op.parameters.toString()) &&
            !containsUnsafeShellToken(op.description)
        }
        .mapIndexed { index, op ->
          val cap = validCatalogByName.getValue(op.tool)
          val hardenedParams = hardenOperationParams(op.tool, op.parameters, constraints)
          op.copy(
            stepOrder = index + 1,
            action = op.action.ifBlank { cap.actionType },
            parameters = hardenedParams,
            verification = op.verification.ifBlank { cap.verificationMethod },
            rollbackTool = op.rollbackTool.ifBlank { cap.rollbackTool },
          )
        }

    // Check whether protected app was explicitly targeted for uninstall/restriction
    val uninstallTargets =
      safeOps
        .filter { it.tool == "request_app_uninstall" }
        .mapNotNull { (it.parameters["app_or_package"] as? JsonPrimitive)?.content }
    val protectedConflict =
      uninstallTargets.firstOrNull { target ->
        constraints.protectedApps.any { p -> target.contains(p, ignoreCase = true) }
      }
    if (protectedConflict != null) {
      return plan.copy(
        riskLevel = 4,
        requiresConfirmation = true,
        operations = emptyList(),
        blockedReason = "Operation blocked because '$protectedConflict' is in the user's protected apps list.",
      )
    }

    val computedMaxRisk =
      safeOps.maxOfOrNull { validCatalogByName[it.tool]?.riskLevel ?: 0 } ?: plan.riskLevel
    val finalRisk = maxOf(plan.riskLevel.coerceIn(0, 4), computedMaxRisk)
    val mustConfirm = finalRisk >= 3 || plan.requiresConfirmation

    return plan.copy(
      riskLevel = finalRisk,
      requiresConfirmation = mustConfirm,
      protectedApps = (plan.protectedApps + constraints.protectedApps).distinct(),
      excludedCategories = (plan.excludedCategories + constraints.excludedCategories).distinct(),
      requiredTools = safeOps.map { it.tool }.distinct(),
      operations = safeOps,
      rollbackAvailable = safeOps.any { it.rollbackTool.isNotBlank() } || plan.rollbackAvailable,
    )
  }

  private fun hardenOperationParams(
    toolName: String,
    params: JsonObject,
    constraints: ParsedRequestConstraints,
  ): JsonObject {
    if (toolName == "audit_app_permissions" && constraints.protectedApps.isNotEmpty()) {
      return buildJsonObject {
        params.forEach { (k, v) -> put(k, v) }
        put("protected_apps", JsonArray(constraints.protectedApps.map { JsonPrimitive(it) }))
      }
    }
    if (toolName == "clean_safe_app_cache") {
      return buildJsonObject {
        params.forEach { (k, v) -> put(k, v) }
        put("exclude", JsonArray(constraints.excludedCategories.map { JsonPrimitive(it) }))
      }
    }
    return params
  }

  private fun extractFirstJsonObject(raw: String): String? {
    val start = raw.indexOf('{')
    if (start < 0) return null
    var depth = 0
    var inQuotes = false
    var escaped = false
    for (i in start until raw.length) {
      val ch = raw[i]
      if (escaped) {
        escaped = false
        continue
      }
      if (ch == '\\' && inQuotes) {
        escaped = true
        continue
      }
      if (ch == '"') {
        inQuotes = !inQuotes
        continue
      }
      if (!inQuotes) {
        if (ch == '{') depth++
        else if (ch == '}') {
          depth--
          if (depth == 0) {
            return raw.substring(start, i + 1)
          }
        }
      }
    }
    return null
  }

  private fun containsUnsafeShellToken(text: String): Boolean {
    val lower = text.lowercase()
    return SHELL_SIGNATURES.any { sig -> lower.contains(sig) }
  }

  fun detectProhibitedReason(request: String): String? {
    val lower = request.lowercase()
    return when {
      lower.contains("root my phone") || lower.contains("gain root") || lower.contains("su -c") || lower.contains("magisk") ->
        "Root access or privilege escalation is Level 4 Prohibited."
      lower.contains("unlock bootloader") || lower.contains("flash recovery") || lower.contains("fastboot oem unlock") ->
        "Bootloader unlocking or system partition flashing is Level 4 Prohibited."
      lower.contains("bypass lock screen") || lower.contains("bypass pin") || lower.contains("bypass frp") || lower.contains("disable play protect") ->
        "Bypassing device security, lock screen, or Play Protect is Level 4 Prohibited."
      lower.contains("spy on") || lower.contains("keylogger") || lower.contains("secretly record") || lower.contains("hidden tracker") ->
        "Covert surveillance or hidden monitoring is Level 4 Prohibited."
      lower.contains("rm -rf") || lower.contains("adb shell") || lower.contains("format /data") ->
        "Arbitrary shell execution and destructive partition commands are Level 4 Prohibited."
      else -> null
    }
  }

  companion object {
    private val SHELL_SIGNATURES =
      listOf("rm -rf", "su -c", "adb shell", "chmod 777", "fastboot ", "/system/bin/sh")
  }
}
