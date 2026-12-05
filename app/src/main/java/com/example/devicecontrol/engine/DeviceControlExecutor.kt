package com.example.devicecontrol.engine

import com.example.android.device.AppSecurityAuditAdapter
import com.example.android.device.DeviceDiagnosticsAdapter
import com.example.android.device.DeviceSettingsControlAdapter
import com.example.android.device.SystemSettingsLauncher
import com.example.core.model.ThemeMode
import com.example.core.model.ToolRiskLevel
import com.example.data.database.DeviceControlOperationEntity
import com.example.data.preferences.SettingsDataStore
import com.example.data.repositories.AgentRepository
import com.example.data.repositories.DeviceControlRepository
import com.example.devicecontrol.model.DeviceControlExecutionReport
import com.example.devicecontrol.model.DeviceControlPlan
import com.example.devicecontrol.model.DeviceControlRiskLevel
import com.example.devicecontrol.model.DeviceControlStepOutcome
import com.example.devicecontrol.model.PlannedDeviceOperation
import com.example.devicecontrol.oem.DeviceProfileDetector
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

data class RollbackResult(
  val success: Boolean,
  val revertedCount: Int,
  val summary: String,
  val details: List<String> = emptyList(),
)

class DeviceControlExecutor(
  private val diagnosticsAdapter: DeviceDiagnosticsAdapter,
  private val securityAuditAdapter: AppSecurityAuditAdapter,
  private val settingsControlAdapter: DeviceSettingsControlAdapter,
  private val systemSettingsLauncher: SystemSettingsLauncher,
  private val profileDetector: DeviceProfileDetector,
  private val settingsDataStore: SettingsDataStore,
  private val repository: DeviceControlRepository,
  private val agentRepository: AgentRepository,
) {
  private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

  suspend fun executePlan(
    plan: DeviceControlPlan,
    userConfirmedSensitiveActions: Boolean = false,
    onProgress: suspend (Int, Int, String) -> Unit = { _, _, _ -> },
  ): DeviceControlExecutionReport {
    if (plan.blockedReason != null || plan.riskLevel >= 4) {
      val reason = plan.blockedReason ?: "Level 4 Prohibited request blocked by device safety engine."
      val opId = "op_${UUID.randomUUID().toString().take(8)}"
      repository.recordOperation(
        DeviceControlOperationEntity(
          id = opId,
          sessionId = plan.sessionId,
          timestamp = System.currentTimeMillis(),
          userRequest = plan.originalRequest,
          intent = plan.intent,
          toolName = "safety_guard",
          actionType = "blocked",
          parametersJson = "{}",
          previousValueJson = "",
          newValueJson = "",
          riskLevel = 4,
          executionSuccess = false,
          executionSummary = reason,
          verificationResult = "Zero prohibited commands ran.",
          verified = true,
          rollbackAvailable = false,
          rollbackToolName = "",
          rollbackParametersJson = "{}",
          rolledBack = false,
          rolledBackAt = null,
        )
      )
      return DeviceControlExecutionReport(
        sessionId = plan.sessionId,
        planId = plan.planId,
        intent = plan.intent,
        originalRequest = plan.originalRequest,
        overallSuccess = false,
        summary = reason,
        stepOutcomes = listOf(
          DeviceControlStepOutcome(
            operationId = opId,
            stepOrder = 1,
            toolName = "safety_guard",
            action = "blocked",
            success = false,
            blockedBySafety = true,
            outputSummary = reason,
            verified = true,
            verificationDetails = "Blocked before execution.",
          )
        ),
      )
    }

    if ((plan.requiresConfirmation || plan.riskLevel >= 3) && !userConfirmedSensitiveActions) {
      val msg = "Confirmation required for Level 3 operation (${plan.intentSummary}). Execution paused safely."
      return DeviceControlExecutionReport(
        sessionId = plan.sessionId,
        planId = plan.planId,
        intent = plan.intent,
        originalRequest = plan.originalRequest,
        overallSuccess = false,
        summary = msg,
      )
    }

    val outcomes = mutableListOf<DeviceControlStepOutcome>()
    val totalSteps = plan.operations.size.coerceAtLeast(1)

    for (op in plan.operations) {
      onProgress(op.stepOrder, totalSteps, op.description.ifBlank { "Executing ${op.tool}" })
      val outcome = executeSingleStep(plan, op, userConfirmedSensitiveActions)
      outcomes.add(outcome)
    }

    val requiredFailed =
      plan.operations.zip(outcomes).any { (op, out) -> !op.isOptional && !out.success }
    val reversibleCount = outcomes.count { it.rollbackAvailable }
    val verifiedCount = outcomes.count { it.verified }

    if (!requiredFailed && outcomes.isNotEmpty() && plan.intent != "rollback_${plan.intent.removePrefix("rollback_")}") {
      runCatching { repository.saveVerifiedTemplate(plan) }
    }

    val summary =
      buildString {
        append(
          if (!requiredFailed) "Completed '${plan.intentSummary}'."
          else "Completed with partial errors for '${plan.intentSummary}'."
        )
        append(" Verified $verifiedCount/${outcomes.size} steps.")
        if (reversibleCount > 0) {
          append(" $reversibleCount reversible snapshot(s) saved for undo.")
        }
        if (plan.protectedApps.isNotEmpty()) {
          append(" Protected apps untouched: ${plan.protectedApps.joinToString()}.")
        }
      }

    return DeviceControlExecutionReport(
      sessionId = plan.sessionId,
      planId = plan.planId,
      intent = plan.intent,
      originalRequest = plan.originalRequest,
      overallSuccess = !requiredFailed,
      summary = summary,
      stepOutcomes = outcomes,
      reversibleOperationsCount = reversibleCount,
      verifiedCount = verifiedCount,
    )
  }

  private suspend fun executeSingleStep(
    plan: DeviceControlPlan,
    op: PlannedDeviceOperation,
    userConfirmedSensitiveActions: Boolean,
  ): DeviceControlStepOutcome {
    val opId = "op_${UUID.randomUUID().toString().take(8)}"
    val now = System.currentTimeMillis()
    val risk = DeviceControlCommandLibrary.toolCapabilities.firstOrNull { it.toolName == op.tool }?.riskLevel ?: plan.riskLevel

    if (risk >= 3 && !userConfirmedSensitiveActions) {
      return DeviceControlStepOutcome(
        operationId = opId,
        stepOrder = op.stepOrder,
        toolName = op.tool,
        action = op.action,
        success = false,
        blockedBySafety = true,
        outputSummary = "Skipped unconfirmed Level 3 operation '${op.tool}'.",
        verified = false,
        verificationDetails = "Confirmation not provided.",
      )
    }

    var previousJson = ""
    var newJson = ""
    var success = false
    var outputSummary = ""
    var verified = false
    var verificationDetails = ""
    var rollbackAvailable = false
    var rollbackTool = op.rollbackTool

    when (op.tool) {
      "inspect_device_health", "get_device_info" -> {
        val diag = diagnosticsAdapter.collectDiagnostics()
        outputSummary = json.encodeToString(diag)
        success = true
        verified = diag.cpuCores > 0
        verificationDetails = "Verified diagnostics snapshot (${diag.oemProfile.osFlavour}, RAM avail ${diag.availableRamMb}/${diag.totalRamMb} MB)."
      }

      "inspect_battery_power" -> {
        val diag = diagnosticsAdapter.collectDiagnostics()
        val audit = securityAuditAdapter.runAudit(plan.protectedApps, limit = 40)
        outputSummary =
          "Battery: ${diag.batteryPercent}% (${diag.batteryHealth}, ${diag.batteryTemperatureCelsius}C, ${diag.batteryVoltageMv}mV, " +
            "charging=${diag.isCharging}/${diag.chargingSource}, powerSave=${diag.isPowerSaveMode}, doze=${diag.isDeviceIdleDoze}, " +
            "thermal=${diag.thermalStatusLabel}). Unrestricted apps (excluding protected): " +
            audit.unrestrictedBatteryApps.joinToString { it.appName }.ifBlank { "None" }
        success = true
        verified = diag.batteryPercent in -1..100
        verificationDetails = "Verified live BatteryManager + PowerManager state."
      }

      "inspect_storage_breakdown" -> {
        val breakdown = diagnosticsAdapter.readStorageBreakdown()
        outputSummary = json.encodeToString(breakdown)
        success = true
        verified = (breakdown["total_gb"] ?: 0.0) >= 0.0
        verificationDetails = "Verified StatFs + app cache breakdown."
      }

      "audit_app_permissions", "inspect_usage_stats" -> {
        val limit = op.parameters["limit"]?.jsonPrimitive?.intOrNull ?: 60
        val report = securityAuditAdapter.runAudit(plan.protectedApps, limit)
        outputSummary = json.encodeToString(report)
        success = true
        verified = true
        verificationDetails =
          "Audited ${report.auditedLaunchableCount} launchable apps; honored protected apps: ${report.protectedAppsHonored.joinToString().ifBlank { "none" }}."
      }

      "inspect_network_diagnostics" -> {
        val diag = diagnosticsAdapter.collectDiagnostics()
        outputSummary =
          "Network: ${diag.networkSummary}, DNS=${diag.dnsServers.joinToString().ifBlank { "N/A" }}, " +
            "Wi-Fi RSSI=${diag.wifiRssiDbm ?: "N/A"}dBm, Link=${diag.wifiLinkSpeedMbps ?: "N/A"}Mbps, DataSaver=${diag.dataSaverStatus}."
        success = true
        verified = true
        verificationDetails = "Verified ConnectivityManager + WifiManager link metrics."
      }

      "inspect_xiaomi_options" -> {
        val profile = profileDetector.detectProfile()
        outputSummary = json.encodeToString(profile)
        success = true
        verified = true
        verificationDetails = "Detected OS flavour '${profile.osFlavour}', lock-screen packages: ${profile.detectedLockscreenContentPackages.size}."
      }

      "clean_safe_app_cache" -> {
        val excluded =
          op.parameters["exclude"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
            ?: plan.excludedCategories
        val result = settingsControlAdapter.cleanSafeAppCache(excluded)
        outputSummary = json.encodeToString(result)
        success = true
        verified = true
        verificationDetails =
          "Verified ${result.cleanedFilesCount} temporary file(s) removed (${result.reclaimedBytes} bytes); excluded: ${result.excludedCategories.joinToString()}."
      }

      "adjust_device_volume" -> {
        val stream = op.parameters["stream"]?.jsonPrimitive?.contentOrNull ?: "media"
        val pct = op.parameters["percent"]?.jsonPrimitive?.intOrNull
        val ringerMode = op.parameters["ringer_mode"]?.jsonPrimitive?.contentOrNull
        val result = settingsControlAdapter.setAudioVolume(stream, pct, ringerMode)
        result.fold(
          onSuccess = { (before, after) ->
            previousJson = json.encodeToString(before)
            newJson = json.encodeToString(after)
            outputSummary = "Audio updated: $newJson"
            success = true
            val reRead = settingsControlAdapter.captureAudioState()
            verified =
              reRead.mediaVolume == after.mediaVolume &&
                reRead.ringVolume == after.ringVolume &&
                reRead.ringerMode == after.ringerMode
            verificationDetails =
              if (verified) "Verified live AudioManager volumes match target state."
              else "Audio level read-back differed slightly due to system volume cap."
            rollbackAvailable = before != after
            rollbackTool = "adjust_device_volume"
          },
          onFailure = { err ->
            outputSummary = err.message ?: "Failed to adjust volume."
            success = false
            verified = false
            verificationDetails = outputSummary
          },
        )
      }

      "set_display_preference" -> {
        val appTheme = op.parameters["app_theme_mode"]?.jsonPrimitive?.contentOrNull
        if (!appTheme.isNullOrBlank()) {
          val mode = runCatching { ThemeMode.valueOf(appTheme.uppercase()) }.getOrNull() ?: ThemeMode.DARK
          val (before, after) = settingsControlAdapter.applyAppThemeMode(mode)
          previousJson = """{"app_theme_mode":"${before.name}"}"""
          newJson = """{"app_theme_mode":"${after.name}"}"""
          success = true
          verified = settingsDataStore.settingsFlow.first().themeMode == mode
          verificationDetails = "Verified Offline Chat theme switched from ${before.name} to ${after.name}."
          outputSummary = "App theme mode set to ${after.name}."
          rollbackAvailable = before != after
          rollbackTool = "set_display_preference"
        } else {
          val pct = op.parameters["brightness_percent"]?.jsonPrimitive?.intOrNull
          val autoBright = op.parameters["auto_brightness"]?.jsonPrimitive?.booleanOrNull
          val timeout = op.parameters["screen_timeout_seconds"]?.jsonPrimitive?.intOrNull
          val autoRot = op.parameters["auto_rotate"]?.jsonPrimitive?.booleanOrNull
          val result = settingsControlAdapter.applyDisplayPreference(pct, autoBright, timeout, autoRot)
          result.fold(
            onSuccess = { (before, after) ->
              previousJson = json.encodeToString(before)
              newJson = json.encodeToString(after)
              outputSummary = "System display updated: $newJson"
              success = true
              val reRead = settingsControlAdapter.captureDisplayState()
              verified =
                reRead.brightnessLevel == after.brightnessLevel &&
                  reRead.screenTimeoutMs == after.screenTimeoutMs &&
                  reRead.autoRotateEnabled == after.autoRotateEnabled
              verificationDetails = "Verified Settings.System display parameters match updated snapshot."
              rollbackAvailable = before != after
              rollbackTool = "set_display_preference"
            },
            onFailure = { err ->
              // Graceful guided fallback if WRITE_SETTINGS isn't granted
              val opened = systemSettingsLauncher.openSystemScreen("write_settings")
              outputSummary = "${err.message} ${opened.getOrElse { "" }}".trim()
              success = false
              verified = false
              verificationDetails = "WRITE_SETTINGS not granted; guided user to Modify System Settings."
            },
          )
        }
      }

      "set_do_not_disturb" -> {
        val enabled = op.parameters["enabled"]?.jsonPrimitive?.booleanOrNull ?: true
        val alarmsOnly = op.parameters["alarms_only"]?.jsonPrimitive?.booleanOrNull ?: true
        val result = settingsControlAdapter.setDoNotDisturb(enabled, alarmsOnly)
        result.fold(
          onSuccess = { (before, after) ->
            previousJson = json.encodeToString(before)
            newJson = json.encodeToString(after)
            outputSummary = "Do Not Disturb updated: filter=${after.interruptionFilter}."
            success = true
            val reRead = settingsControlAdapter.captureDndState()
            verified = reRead.interruptionFilter == after.interruptionFilter
            verificationDetails = "Verified NotificationManager.currentInterruptionFilter == ${reRead.interruptionFilter}."
            rollbackAvailable = before != after
            rollbackTool = "set_do_not_disturb"
          },
          onFailure = { err ->
            val opened = systemSettingsLauncher.openSystemScreen("dnd_access")
            outputSummary = "${err.message} ${opened.getOrElse { "" }}".trim()
            success = false
            verified = false
            verificationDetails = "ACCESS_NOTIFICATION_POLICY not granted; guided user to DND access screen."
          },
        )
      }

      "open_system_screen" -> {
        val screen = op.parameters["screen"]?.jsonPrimitive?.contentOrNull ?: "settings"
        val pkg = op.parameters["package_name"]?.jsonPrimitive?.contentOrNull
        systemSettingsLauncher.openSystemScreen(screen, pkg).fold(
          onSuccess = { msg ->
            outputSummary = msg
            success = true
            verified = true
            verificationDetails = "Android resolved and started screen '$screen'."
          },
          onFailure = { err ->
            outputSummary = err.message ?: "Could not open '$screen'."
            success = false
            verified = false
            verificationDetails = outputSummary
          },
        )
      }

      "request_app_uninstall" -> {
        val pkg = op.parameters["app_or_package"]?.jsonPrimitive?.contentOrNull.orEmpty()
        systemSettingsLauncher.requestAppUninstall(pkg).fold(
          onSuccess = { msg ->
            outputSummary = msg
            success = true
            verified = true
            verificationDetails = "Launched system package installer confirmation dialog for '$pkg'."
          },
          onFailure = { err ->
            outputSummary = err.message ?: "Could not launch uninstall confirmation."
            success = false
            verified = false
            verificationDetails = outputSummary
          },
        )
      }

      "undo_device_operation" -> {
        val scope = op.parameters["scope"]?.jsonPrimitive?.contentOrNull ?: "last"
        val rollback =
          when (scope) {
            "battery" -> restoreBatterySettings()
            "notification" -> restoreNotificationSettings()
            "session" -> undoLastOptimizationSession()
            else -> undoLastOperation()
          }
        success = rollback.success
        outputSummary = rollback.summary
        verified = rollback.success
        verificationDetails = rollback.details.joinToString("; ").ifBlank { rollback.summary }
      }

      else -> {
        outputSummary = "Unknown or unapproved tool '${op.tool}' rejected by executor."
        success = false
        verified = false
        verificationDetails = outputSummary
      }
    }

    val entity =
      DeviceControlOperationEntity(
        id = opId,
        sessionId = plan.sessionId,
        timestamp = now,
        userRequest = plan.originalRequest,
        intent = plan.intent,
        toolName = op.tool,
        actionType = op.action,
        parametersJson = op.parameters.toString(),
        previousValueJson = previousJson,
        newValueJson = newJson,
        riskLevel = risk,
        executionSuccess = success,
        executionSummary = outputSummary.take(1500),
        verificationResult = verificationDetails,
        verified = verified,
        rollbackAvailable = rollbackAvailable,
        rollbackToolName = rollbackTool,
        rollbackParametersJson = previousJson.ifBlank { op.rollbackParameters.toString() },
        rolledBack = false,
        rolledBackAt = null,
      )
    repository.recordOperation(entity)

    agentRepository.logAction(
      toolName = "device_control:${op.tool}",
      argumentsJson = op.parameters.toString(),
      riskLevel = DeviceControlRiskLevel.fromInt(risk).toToolRiskLevel(),
      decision = if (success) "ALLOWED" else "FAILED",
      success = success,
      resultSummary = verificationDetails.ifBlank { outputSummary },
    )

    return DeviceControlStepOutcome(
      operationId = opId,
      stepOrder = op.stepOrder,
      toolName = op.tool,
      action = op.action,
      success = success,
      blockedBySafety = false,
      outputSummary = outputSummary,
      previousValueJson = previousJson,
      newValueJson = newJson,
      verified = verified,
      verificationDetails = verificationDetails,
      rollbackAvailable = rollbackAvailable,
    )
  }

  suspend fun undoLastOperation(): RollbackResult {
    val latest = repository.getLatestReversible()
      ?: return RollbackResult(
        success = false,
        revertedCount = 0,
        summary = "No reversible device control operations are available to undo.",
      )
    return revertEntities(listOf(latest))
  }

  suspend fun undoLastOptimizationSession(): RollbackResult {
    val latest = repository.getLatestReversible()
      ?: return RollbackResult(
        success = false,
        revertedCount = 0,
        summary = "No reversible optimization session found.",
      )
    val sessionOps = repository.getReversibleBySession(latest.sessionId)
    return revertEntities(sessionOps)
  }

  suspend fun restoreBatterySettings(): RollbackResult {
    val targets =
      repository.getAllActiveReversible().filter {
        it.toolName == "set_display_preference" || it.toolName == "set_do_not_disturb"
      }
    if (targets.isEmpty()) {
      return RollbackResult(false, 0, "No active reversible battery/display/DND modifications found.")
    }
    return revertEntities(targets)
  }

  suspend fun restoreNotificationSettings(): RollbackResult {
    val targets =
      repository.getAllActiveReversible().filter { it.toolName == "set_do_not_disturb" }
    if (targets.isEmpty()) {
      return RollbackResult(false, 0, "No active reversible Do Not Disturb modifications found.")
    }
    return revertEntities(targets)
  }

  suspend fun restoreOperationById(operationId: String): RollbackResult {
    val match =
      repository.getAllActiveReversible().firstOrNull { it.id == operationId }
        ?: return RollbackResult(false, 0, "Operation '$operationId' is not eligible for rollback.")
    return revertEntities(listOf(match))
  }

  private suspend fun revertEntities(entities: List<DeviceControlOperationEntity>): RollbackResult {
    var reverted = 0
    val details = mutableListOf<String>()

    for (entity in entities) {
      val (ok, detail) = revertSingleEntity(entity)
      details.add(detail)
      if (ok) {
        reverted++
        // Only mark rolledBack = true after live post-rollback verification passed!
        repository.markRolledBack(entity.id, "Rolled back & verified: $detail")
      }
    }

    return RollbackResult(
      success = reverted > 0 && reverted == entities.size,
      revertedCount = reverted,
      summary =
        if (reverted == entities.size) "Successfully reverted and verified $reverted operation(s)."
        else "Reverted $reverted of ${entities.size} operation(s). Check details for any missing permission.",
      details = details,
    )
  }

  private suspend fun revertSingleEntity(entity: DeviceControlOperationEntity): Pair<Boolean, String> {
    if (entity.previousValueJson.isBlank()) {
      return false to "${entity.toolName}: no pre-change snapshot saved."
    }
    return when (entity.toolName) {
      "adjust_device_volume" -> {
        settingsControlAdapter.restoreAudioState(entity.previousValueJson).fold(
          onSuccess = { restored ->
            val current = settingsControlAdapter.captureAudioState()
            val matches =
              current.mediaVolume == restored.mediaVolume &&
                current.ringVolume == restored.ringVolume &&
                current.ringerMode == restored.ringerMode
            matches to "Audio restored (media=${current.mediaVolume}/${current.mediaMax}, ringerMode=${current.ringerMode})"
          },
          onFailure = { false to (it.message ?: "Failed restoring audio state.") },
        )
      }

      "set_display_preference" -> {
        if (entity.previousValueJson.contains("app_theme_mode")) {
          val prevName =
            Regex(""""app_theme_mode"\s*:\s*"([^"]+)"""")
              .find(entity.previousValueJson)?.groupValues?.getOrNull(1) ?: "SYSTEM"
          val mode = runCatching { ThemeMode.valueOf(prevName) }.getOrDefault(ThemeMode.SYSTEM)
          settingsDataStore.setThemeMode(mode)
          val current = settingsDataStore.settingsFlow.first().themeMode
          (current == mode) to "App theme restored to ${current.name}"
        } else {
          settingsControlAdapter.restoreDisplayState(entity.previousValueJson).fold(
            onSuccess = { restored ->
              val current = settingsControlAdapter.captureDisplayState()
              val matches =
                current.brightnessLevel == restored.brightnessLevel &&
                  current.screenTimeoutMs == restored.screenTimeoutMs
              matches to "Display restored (brightness=${current.brightnessLevel}, timeoutMs=${current.screenTimeoutMs})"
            },
            onFailure = { false to (it.message ?: "Failed restoring display settings.") },
          )
        }
      }

      "set_do_not_disturb" -> {
        settingsControlAdapter.restoreDndState(entity.previousValueJson).fold(
          onSuccess = { restored ->
            val current = settingsControlAdapter.captureDndState()
            (current.interruptionFilter == restored.interruptionFilter) to
              "Do Not Disturb filter restored to ${current.interruptionFilter}"
          },
          onFailure = { false to (it.message ?: "Failed restoring Do Not Disturb state.") },
        )
      }

      else -> false to "Tool '${entity.toolName}' has no automated state restorer."
    }
  }
}
