package com.example.agent.tools

import com.example.android.device.AppSecurityAuditAdapter
import com.example.android.device.DeviceDiagnosticsAdapter
import com.example.android.device.DeviceSettingsControlAdapter
import com.example.android.device.SystemSettingsLauncher
import com.example.core.model.ThemeMode
import com.example.core.model.ToolRiskLevel
import com.example.data.preferences.SettingsDataStore
import com.example.devicecontrol.engine.DeviceControlExecutor
import com.example.devicecontrol.engine.DeviceControlPromptEngine
import com.example.devicecontrol.oem.DeviceProfileDetector
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

class DeviceControlToolRegistrar(
  private val diagnosticsAdapter: DeviceDiagnosticsAdapter,
  private val securityAuditAdapter: AppSecurityAuditAdapter,
  private val settingsControlAdapter: DeviceSettingsControlAdapter,
  private val systemSettingsLauncher: SystemSettingsLauncher,
  private val profileDetector: DeviceProfileDetector,
  private val settingsDataStore: SettingsDataStore,
  private val promptEngineProvider: () -> DeviceControlPromptEngine,
  private val executorProvider: () -> DeviceControlExecutor,
) {
  private val json = Json { prettyPrint = false; encodeDefaults = true }

  fun buildTools(): List<AgentToolDefinition> =
    listOf(
      AgentToolDefinition(
        name = "inspect_device_health",
        category = "Device Control (Diagnostics)",
        description = "Inspect deep hardware health: OEM/MIUI/HyperOS flavour, CPU cores, RAM, storage, battery thermal, display refresh rate, DNS/Wi-Fi, and Android permission readiness.",
        parameters = emptyList(),
        riskLevel = ToolRiskLevel.LOW,
        permissionRequirement = "Read-only Android system services",
        defaultEnabled = true,
        executor = {
          ToolExecutionResult(true, json.encodeToString(diagnosticsAdapter.collectDiagnostics()))
        },
      ),
      AgentToolDefinition(
        name = "inspect_battery_power",
        category = "Device Control (Battery)",
        description = "Inspect battery level, health, temperature, voltage, Doze, power saver status, and unrestricted apps.",
        parameters = emptyList(),
        riskLevel = ToolRiskLevel.LOW,
        permissionRequirement = "BatteryManager & PowerManager (read-only)",
        defaultEnabled = true,
        executor = {
          val diag = diagnosticsAdapter.collectDiagnostics()
          val audit = securityAuditAdapter.runAudit(limit = 30)
          ToolExecutionResult(
            true,
            "Battery ${diag.batteryPercent}% (${diag.batteryHealth}, ${diag.batteryTemperatureCelsius}C, " +
              "charging=${diag.isCharging}, powerSave=${diag.isPowerSaveMode}, thermal=${diag.thermalStatusLabel}). " +
              "Unrestricted apps: ${audit.unrestrictedBatteryApps.joinToString { it.appName }.ifBlank { "None" }}",
          )
        },
      ),
      AgentToolDefinition(
        name = "inspect_storage_breakdown",
        category = "Device Control (Storage)",
        description = "Inspect internal storage totals, available space, and cleanable application cache footprint.",
        parameters = emptyList(),
        riskLevel = ToolRiskLevel.LOW,
        permissionRequirement = "Android StatFs & app cache",
        defaultEnabled = true,
        executor = {
          ToolExecutionResult(true, json.encodeToString(diagnosticsAdapter.readStorageBreakdown()))
        },
      ),
      AgentToolDefinition(
        name = "audit_app_permissions",
        category = "Device Control (Privacy & Security)",
        description = "Audit launchable apps for Camera, Microphone, Location, SMS permissions, sideloaded installers, battery exemptions, and Xiaomi promo packages.",
        parameters = listOf(
          ToolParameterSchema("protected_apps_csv", ToolParamType.STRING, "Comma-separated app names to exclude from restriction suggestions", required = false),
          ToolParameterSchema("limit", ToolParamType.INTEGER, "Max apps to inspect (default 60)", required = false),
        ),
        riskLevel = ToolRiskLevel.LOW,
        permissionRequirement = "PackageManager (optional PACKAGE_USAGE_STATS)",
        defaultEnabled = true,
        executor = { args ->
          val protectedList = mutableListOf<String>()
          args["protected_apps_csv"]?.jsonPrimitive?.contentOrNull
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            ?.let { protectedList.addAll(it) }
          runCatching {
            args["protected_apps"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }?.let {
              protectedList.addAll(it)
            }
          }
          val limit = args["limit"]?.jsonPrimitive?.intOrNull ?: 60
          val report = securityAuditAdapter.runAudit(protectedList.distinct(), limit)
          ToolExecutionResult(true, json.encodeToString(report))
        },
      ),
      AgentToolDefinition(
        name = "inspect_usage_stats",
        category = "Device Control (Apps)",
        description = "Inspect recent foreground app usage minutes and unused apps over the past 7 days.",
        parameters = listOf(
          ToolParameterSchema("limit", ToolParamType.INTEGER, "Max apps to analyze (default 50)", required = false)
        ),
        riskLevel = ToolRiskLevel.LOW,
        permissionRequirement = "Optional Android Usage Access permission",
        defaultEnabled = true,
        executor = { args ->
          val limit = args["limit"]?.jsonPrimitive?.intOrNull ?: 50
          val report = securityAuditAdapter.runAudit(limit = limit)
          if (!report.usageStatsGranted) {
            ToolExecutionResult(
              false,
              "Usage Access permission is not granted yet. Call open_system_screen with screen='usage_access' to allow 7-day app usage inspection.",
            )
          } else {
            ToolExecutionResult(true, json.encodeToString(report))
          }
        },
      ),
      AgentToolDefinition(
        name = "inspect_network_diagnostics",
        category = "Device Control (Network)",
        description = "Inspect active network connectivity, Wi-Fi signal strength (RSSI), link speed, DNS servers, and Data Saver status.",
        parameters = emptyList(),
        riskLevel = ToolRiskLevel.LOW,
        permissionRequirement = "ACCESS_NETWORK_STATE & ACCESS_WIFI_STATE",
        defaultEnabled = true,
        executor = {
          val diag = diagnosticsAdapter.collectDiagnostics()
          ToolExecutionResult(
            true,
            "Network=${diag.networkSummary}; DNS=${diag.dnsServers.joinToString().ifBlank { "N/A" }}; " +
              "WifiRSSI=${diag.wifiRssiDbm ?: "N/A"}dBm; Speed=${diag.wifiLinkSpeedMbps ?: "N/A"}Mbps; DataSaver=${diag.dataSaverStatus}",
          )
        },
      ),
      AgentToolDefinition(
        name = "inspect_xiaomi_options",
        category = "Device Control (Xiaomi / MIUI / HyperOS)",
        description = "Detect Xiaomi/Redmi/POCO MIUI or HyperOS version, lock-screen Glance/Wallpaper Carousel story packages, and resolvable MIUI controllers.",
        parameters = emptyList(),
        riskLevel = ToolRiskLevel.LOW,
        permissionRequirement = "PackageManager (read-only)",
        defaultEnabled = true,
        executor = {
          ToolExecutionResult(true, json.encodeToString(profileDetector.detectProfile()))
        },
      ),
      AgentToolDefinition(
        name = "clean_safe_app_cache",
        category = "Device Control (Storage)",
        description = "Clean temporary app cache directories safely without touching personal photos, videos, downloads, or documents.",
        parameters = listOf(
          ToolParameterSchema("exclude_csv", ToolParamType.STRING, "Protected media categories (default photos,videos,documents)", required = false)
        ),
        riskLevel = ToolRiskLevel.MEDIUM,
        permissionRequirement = "App Cache Directory",
        defaultEnabled = true,
        executor = { args ->
          val excluded =
            args["exclude_csv"]?.jsonPrimitive?.contentOrNull
              ?.split(",")
              ?.map { it.trim() }
              ?.filter { it.isNotBlank() }
              ?: listOf("photos", "videos", "documents")
          val result = settingsControlAdapter.cleanSafeAppCache(excluded)
          ToolExecutionResult(true, json.encodeToString(result))
        },
      ),
      AgentToolDefinition(
        name = "adjust_device_volume",
        category = "Device Control (Audio)",
        description = "Set device media/ring/notification/alarm volume percentage or ringer mode (normal/vibrate/silent) with verification.",
        parameters = listOf(
          ToolParameterSchema(
            "stream",
            ToolParamType.STRING,
            "Target audio stream",
            required = false,
            allowedValues = listOf("media", "music", "ring", "notification", "alarm", "all"),
          ),
          ToolParameterSchema("percent", ToolParamType.INTEGER, "Target volume percentage (0-100)", required = false),
          ToolParameterSchema(
            "ringer_mode",
            ToolParamType.STRING,
            "Target ringer mode",
            required = false,
            allowedValues = listOf("normal", "vibrate", "silent"),
          ),
        ),
        riskLevel = ToolRiskLevel.MEDIUM,
        permissionRequirement = "Android AudioManager",
        defaultEnabled = true,
        executor = { args ->
          val stream = args["stream"]?.jsonPrimitive?.contentOrNull ?: "media"
          val pct = args["percent"]?.jsonPrimitive?.intOrNull
          val mode = args["ringer_mode"]?.jsonPrimitive?.contentOrNull
          settingsControlAdapter.setAudioVolume(stream, pct, mode).fold(
            onSuccess = { (before, after) ->
              ToolExecutionResult(true, "Audio updated. Before=${json.encodeToString(before)} After=${json.encodeToString(after)}")
            },
            onFailure = { ToolExecutionResult(false, it.message ?: "Failed to adjust volume.") },
          )
        },
      ),
      AgentToolDefinition(
        name = "set_display_preference",
        category = "Device Control (Display)",
        description = "Modify screen brightness percent, auto-brightness, screen timeout seconds, auto-rotate, or Offline Chat app dark mode.",
        parameters = listOf(
          ToolParameterSchema("brightness_percent", ToolParamType.INTEGER, "Brightness 5-100%", required = false),
          ToolParameterSchema("auto_brightness", ToolParamType.BOOLEAN, "Enable/disable auto brightness", required = false),
          ToolParameterSchema("screen_timeout_seconds", ToolParamType.INTEGER, "Timeout 15-600 seconds", required = false),
          ToolParameterSchema("auto_rotate", ToolParamType.BOOLEAN, "Enable/disable screen auto-rotation", required = false),
          ToolParameterSchema(
            "app_theme_mode",
            ToolParamType.STRING,
            "Offline Chat theme",
            required = false,
            allowedValues = listOf("light", "dark", "system"),
          ),
        ),
        riskLevel = ToolRiskLevel.MEDIUM,
        permissionRequirement = "WRITE_SETTINGS (for system screen settings) or DataStore (for app theme)",
        defaultEnabled = true,
        executor = { args ->
          val appTheme = args["app_theme_mode"]?.jsonPrimitive?.contentOrNull
          if (!appTheme.isNullOrBlank()) {
            val mode = runCatching { ThemeMode.valueOf(appTheme.uppercase()) }.getOrDefault(ThemeMode.DARK)
            val (before, after) = settingsControlAdapter.applyAppThemeMode(mode)
            ToolExecutionResult(true, "App theme updated from ${before.name} to ${after.name}.")
          } else {
            settingsControlAdapter.applyDisplayPreference(
              brightnessPercent = args["brightness_percent"]?.jsonPrimitive?.intOrNull,
              autoBrightness = args["auto_brightness"]?.jsonPrimitive?.booleanOrNull,
              screenTimeoutSeconds = args["screen_timeout_seconds"]?.jsonPrimitive?.intOrNull,
              autoRotate = args["auto_rotate"]?.jsonPrimitive?.booleanOrNull,
            ).fold(
              onSuccess = { (before, after) ->
                ToolExecutionResult(true, "Display updated. Before=${json.encodeToString(before)} After=${json.encodeToString(after)}")
              },
              onFailure = { ToolExecutionResult(false, it.message ?: "Failed updating display.") },
            )
          }
        },
      ),
      AgentToolDefinition(
        name = "set_do_not_disturb",
        category = "Device Control (Notifications)",
        description = "Turn Do Not Disturb on or off (alarms allowed by default) when Notification Policy access is granted.",
        parameters = listOf(
          ToolParameterSchema("enabled", ToolParamType.BOOLEAN, "Enable or disable Do Not Disturb", required = true),
          ToolParameterSchema("alarms_only", ToolParamType.BOOLEAN, "Allow alarms when enabled", required = false),
        ),
        riskLevel = ToolRiskLevel.MEDIUM,
        permissionRequirement = "ACCESS_NOTIFICATION_POLICY",
        defaultEnabled = true,
        executor = { args ->
          val enabled = args["enabled"]?.jsonPrimitive?.booleanOrNull ?: true
          val alarmsOnly = args["alarms_only"]?.jsonPrimitive?.booleanOrNull ?: true
          settingsControlAdapter.setDoNotDisturb(enabled, alarmsOnly).fold(
            onSuccess = { (before, after) ->
              ToolExecutionResult(true, "DND updated. Before=${before.interruptionFilter}, After=${after.interruptionFilter}")
            },
            onFailure = { ToolExecutionResult(false, it.message ?: "Failed setting Do Not Disturb.") },
          )
        },
      ),
      AgentToolDefinition(
        name = "request_app_uninstall",
        category = "Device Control (Apps)",
        description = "Open Android's standard user-confirmed uninstall dialog for a specific package (requires explicit Level 3 confirmation).",
        parameters = listOf(
          ToolParameterSchema("app_or_package", ToolParamType.STRING, "Android package name to uninstall", required = true)
        ),
        riskLevel = ToolRiskLevel.HIGH,
        permissionRequirement = "REQUEST_DELETE_PACKAGES + User Confirmation",
        defaultEnabled = true,
        executor = { args ->
          val pkg = args["app_or_package"]?.jsonPrimitive?.contentOrNull.orEmpty()
          systemSettingsLauncher.requestAppUninstall(pkg).fold(
            onSuccess = { ToolExecutionResult(true, it) },
            onFailure = { ToolExecutionResult(false, it.message ?: "Uninstall prompt failed.") },
          )
        },
      ),
      AgentToolDefinition(
        name = "plan_and_execute_device_control",
        category = "Device Control (Dynamic Engine)",
        description = "Convert any natural-language Android optimization, diagnostics, settings, or Xiaomi request into a structured verified DeviceControlPlan and execute Level 0-2 operations safely.",
        parameters = listOf(
          ToolParameterSchema("request", ToolParamType.STRING, "Natural-language device request", required = true)
        ),
        riskLevel = ToolRiskLevel.MEDIUM,
        permissionRequirement = "Validated Android tool adapters + Safety Risk Engine",
        defaultEnabled = true,
        executor = { args ->
          val req = args["request"]?.jsonPrimitive?.contentOrNull.orEmpty()
          val plan = promptEngineProvider().generatePlan(req, useLocalModelIfLoaded = false)
          if (plan.blockedReason != null) {
            ToolExecutionResult(false, "BLOCKED (Level 4): ${plan.blockedReason}")
          } else if (plan.requiresConfirmation || plan.riskLevel >= 3) {
            ToolExecutionResult(
              true,
              "Plan requires explicit user confirmation (${plan.riskClassification.label}). Review in Device Control Center: ${json.encodeToString(plan)}",
            )
          } else {
            val report = executorProvider().executePlan(plan, userConfirmedSensitiveActions = false)
            ToolExecutionResult(report.overallSuccess, json.encodeToString(report))
          }
        },
      ),
      AgentToolDefinition(
        name = "undo_device_operation",
        category = "Device Control (Rollback)",
        description = "Undo the last device modification, battery/notification setting change, or optimization session and verify state restoration.",
        parameters = listOf(
          ToolParameterSchema(
            "scope",
            ToolParamType.STRING,
            "Rollback scope",
            required = false,
            allowedValues = listOf("last", "session", "battery", "notification"),
          )
        ),
        riskLevel = ToolRiskLevel.MEDIUM,
        permissionRequirement = "Recorded Room Operation History",
        defaultEnabled = true,
        executor = { args ->
          val scope = args["scope"]?.jsonPrimitive?.contentOrNull ?: "last"
          val executor = executorProvider()
          val res =
            when (scope) {
              "battery" -> executor.restoreBatterySettings()
              "notification" -> executor.restoreNotificationSettings()
              "session" -> executor.undoLastOptimizationSession()
              else -> executor.undoLastOperation()
            }
          ToolExecutionResult(res.success, "${res.summary} ${res.details.joinToString("; ")}".trim())
        },
      ),
    )
}
