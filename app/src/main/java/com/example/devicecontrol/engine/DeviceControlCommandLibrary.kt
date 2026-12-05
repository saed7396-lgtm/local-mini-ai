package com.example.devicecontrol.engine

import com.example.android.device.PermissionReadiness
import com.example.devicecontrol.model.DeviceControlDomain
import com.example.devicecontrol.model.DeviceControlPlan
import com.example.devicecontrol.model.PlannedDeviceOperation
import com.example.devicecontrol.oem.DeviceOemProfile
import java.util.UUID
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class ParsedRequestConstraints(
  val protectedApps: List<String> = emptyList(),
  val excludedCategories: List<String> = emptyList(),
  val isUndoRequest: Boolean = false,
  val undoScope: String = "last",
  val targetAppQuery: String? = null,
  val numericPercent: Int? = null,
  val numericTimeoutSeconds: Int? = null,
  val isSleepNightProfile: Boolean = false,
  val preferSafeDiagnosticsFirst: Boolean = false,
  val isXiaomiLockscreenStories: Boolean = false,
)

data class ToolCapabilityDescriptor(
  val toolName: String,
  val domain: DeviceControlDomain,
  val summary: String,
  val keywords: List<String>,
  val riskLevel: Int,
  val requiredPermissions: List<String> = emptyList(),
  val requiredDeviceInfo: List<String> = emptyList(),
  val actionType: String = "read",
  val verificationMethod: String = "output_non_empty",
  val rollbackTool: String = "",
)

data class CommandLibraryEntry(
  val id: String,
  val domain: DeviceControlDomain,
  val title: String,
  val sampleRequests: List<String>,
  val intentName: String,
  val riskLevel: Int,
  val requiresConfirmation: Boolean,
  val description: String,
)

object RequestContextParser {

  private val protectedAppRegex =
    Regex(
      """(?:don't\s+affect|do\s+not\s+affect|except|exclude|keep\s+running|don't\s+touch|do\s+not\s+touch|preserve|protect)\s+([a-zA-Z0-9._\- ]{2,40})""",
      RegexOption.IGNORE_CASE,
    )

  private val appInTargetRegex =
    Regex(
      """(?:open|uninstall|remove|details\s+for|settings\s+for|notifications\s+for|inspect)\s+(?:app\s+)?([a-zA-Z0-9._\-]{2,40})""",
      RegexOption.IGNORE_CASE,
    )

  private val percentRegex = Regex("""(\d{1,3})\s*%""")
  private val timeoutRegex = Regex("""(\d{1,3})\s*(?:s|sec|secs|second|seconds|min|mins|minute|minutes)""", RegexOption.IGNORE_CASE)

  private val commonKnownApps =
    listOf("whatsapp", "telegram", "signal", "spotify", "gmail", "youtube", "maps", "instagram", "chrome", "slack")

  fun parse(rawRequest: String): ParsedRequestConstraints {
    val normalized = rawRequest.trim()
    val lower = normalized.lowercase()

    val protectedApps = mutableListOf<String>()
    protectedAppRegex.findAll(normalized).forEach { match ->
      val candidate =
        match.groupValues[1]
          .split(",", " and ", " or ", ".", ";")
          .map { it.trim() }
          .filter {
            it.length in 2..32 &&
              !MEDIA_WORDS.any { m -> it.lowercase().contains(m) }
          }
      protectedApps.addAll(candidate)
    }
    commonKnownApps.forEach { app ->
      if (lower.contains(app) &&
        (lower.contains("don't") || lower.contains("do not") || lower.contains("except") || lower.contains("keep") || lower.contains("protect") || lower.contains("without"))
      ) {
        protectedApps.add(app.replaceFirstChar { it.uppercase() })
      }
    }

    val excludedCategories = mutableListOf<String>()
    val mentionsExclusion =
      lower.contains("without deleting") ||
        lower.contains("don't delete") ||
        lower.contains("do not delete") ||
        lower.contains("keep my") ||
        lower.contains("don't touch") ||
        lower.contains("preserve")
    if (mentionsExclusion || lower.contains("picture") || lower.contains("photo")) {
      if (lower.contains("picture") || lower.contains("photo") || lower.contains("image") || lower.contains("gallery")) {
        excludedCategories.add("photos")
      }
      if (lower.contains("video")) excludedCategories.add("videos")
      if (lower.contains("document") || lower.contains("pdf") || lower.contains("file")) {
        excludedCategories.add("documents")
      }
      if (lower.contains("music") || lower.contains("audio")) excludedCategories.add("audio")
    }
    if (excludedCategories.isEmpty()) {
      excludedCategories.addAll(listOf("photos", "videos", "documents"))
    }

    val isUndo =
      lower.contains("undo") ||
        lower.contains("rollback") ||
        lower.contains("revert") ||
        (lower.contains("restore") && (lower.contains("setting") || lower.contains("battery") || lower.contains("notification") || lower.contains("last") || lower.contains("previous") || lower.contains("volume")))

    val undoScope =
      when {
        lower.contains("battery") -> "battery"
        lower.contains("notification") || lower.contains("dnd") || lower.contains("do not disturb") -> "notification"
        lower.contains("optimization") || lower.contains("session") || lower.contains("all") -> "session"
        else -> "last"
      }

    val percentMatch = percentRegex.find(normalized)?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 100)
    val timeoutMatch =
      timeoutRegex.find(normalized)?.let { m ->
        val value = m.groupValues[1].toIntOrNull() ?: return@let null
        if (m.value.lowercase().contains("min")) (value * 60).coerceIn(15, 600) else value.coerceIn(15, 600)
      }

    val targetApp =
      appInTargetRegex.find(normalized)?.groupValues?.getOrNull(1)?.trim()
        ?.takeUnless { it.lowercase() in setOf("phone", "device", "battery", "wifi", "bluetooth", "settings", "app", "apps") }

    val isSleep =
      lower.contains("sleep") || lower.contains("bedtime") || lower.contains("night") || lower.contains("overnight")

    val safeFirst =
      lower.contains("don't break") ||
        lower.contains("do not break") ||
        lower.contains("safely") ||
        lower.contains("careful") ||
        lower.contains("diagnose first") ||
        lower.contains("check first")

    val xiaomiLockscreen =
      (lower.contains("lock screen") || lower.contains("lockscreen")) &&
        (lower.contains("story") || lower.contains("stories") || lower.contains("glance") || lower.contains("carousel") || lower.contains("annoying") || lower.contains("news") || lower.contains("wallpaper")) ||
        lower.contains("glance") ||
        lower.contains("wallpaper carousel")

    return ParsedRequestConstraints(
      protectedApps = protectedApps.distinctBy { it.lowercase() },
      excludedCategories = excludedCategories.distinct(),
      isUndoRequest = isUndo,
      undoScope = undoScope,
      targetAppQuery = targetApp,
      numericPercent = percentMatch,
      numericTimeoutSeconds = timeoutMatch,
      isSleepNightProfile = isSleep,
      preferSafeDiagnosticsFirst = safeFirst,
      isXiaomiLockscreenStories = xiaomiLockscreen,
    )
  }

  private val MEDIA_WORDS =
    setOf("picture", "pictures", "photo", "photos", "video", "videos", "image", "images", "document", "documents", "files")
}

object DeviceControlCommandLibrary {

  val toolCapabilities: List<ToolCapabilityDescriptor> =
    listOf(
      ToolCapabilityDescriptor(
        toolName = "inspect_device_health",
        domain = DeviceControlDomain.SYSTEM_DIAGNOSTICS,
        summary = "Reads full CPU, RAM, storage, thermal status, battery temperature, display refresh rate, and permission readiness.",
        keywords = listOf("health", "diagnostic", "diagnose", "slow", "lag", "faster", "ram", "memory", "cpu", "thermal", "bottleneck", "hardware", "security patch", "info", "status", "check"),
        riskLevel = 0,
        requiredDeviceInfo = listOf("RAM", "Storage", "Thermal", "CPU", "Permissions"),
        actionType = "read",
      ),
      ToolCapabilityDescriptor(
        toolName = "inspect_battery_power",
        domain = DeviceControlDomain.BATTERY,
        summary = "Reads battery percentage, health, voltage, temperature, Doze, power saver status, and unrestricted apps.",
        keywords = listOf("battery", "drain", "power", "charge", "charging", "overheat", "heat", "temperature", "doze", "sleep", "night"),
        riskLevel = 0,
        requiredDeviceInfo = listOf("BatteryManager", "PowerManager"),
        actionType = "read",
      ),
      ToolCapabilityDescriptor(
        toolName = "inspect_storage_breakdown",
        domain = DeviceControlDomain.STORAGE,
        summary = "Inspects device internal storage capacity, free space, and cleanable application cache sizes.",
        keywords = listOf("storage", "space", "full", "cache", "temp", "temporary", "junk", "clean", "large", "download", "disk"),
        riskLevel = 0,
        requiredDeviceInfo = listOf("StatFs", "CacheDir"),
        actionType = "read",
      ),
      ToolCapabilityDescriptor(
        toolName = "audit_app_permissions",
        domain = DeviceControlDomain.PRIVACY_SECURITY,
        summary = "Audits installed launchable apps for camera/mic/location/SMS permissions, sideloaded sources, battery restrictions, and active admins.",
        keywords = listOf("audit", "privacy", "security", "permission", "camera", "microphone", "location", "sms", "sideload", "admin", "bloatware", "unused", "autostart", "background", "xiaomi", "ads"),
        riskLevel = 0,
        requiredPermissions = listOf("PACKAGE_USAGE_STATS (optional for 7-day usage)"),
        requiredDeviceInfo = listOf("PackageManager", "DevicePolicyManager", "PowerManager"),
        actionType = "audit",
      ),
      ToolCapabilityDescriptor(
        toolName = "inspect_usage_stats",
        domain = DeviceControlDomain.APPS,
        summary = "Inspects recent foreground usage time and unused apps using Android UsageStatsManager.",
        keywords = listOf("usage", "unused", "screen time", "active", "heavy", "rarely", "opened", "running"),
        riskLevel = 0,
        requiredPermissions = listOf("android.permission.PACKAGE_USAGE_STATS"),
        requiredDeviceInfo = listOf("UsageStatsManager"),
        actionType = "read",
      ),
      ToolCapabilityDescriptor(
        toolName = "inspect_network_diagnostics",
        domain = DeviceControlDomain.NETWORK,
        summary = "Inspects Wi-Fi signal strength, link speed, metered state, DNS servers, and Data Saver status.",
        keywords = listOf("wifi", "wi-fi", "network", "internet", "dns", "slow", "signal", "data saver", "vpn", "cellular", "connection"),
        riskLevel = 0,
        requiredPermissions = listOf("ACCESS_NETWORK_STATE", "ACCESS_WIFI_STATE"),
        requiredDeviceInfo = listOf("ConnectivityManager", "WifiManager"),
        actionType = "read",
      ),
      ToolCapabilityDescriptor(
        toolName = "inspect_xiaomi_options",
        domain = DeviceControlDomain.XIAOMI_OEM,
        summary = "Detects Xiaomi/MIUI/HyperOS version, lock-screen story packages (Glance/Carousel), promotional packages, and resolvable MIUI modules.",
        keywords = listOf("xiaomi", "miui", "hyperos", "redmi", "poco", "glance", "carousel", "stories", "lock screen", "lockscreen", "security center", "autostart", "msa"),
        riskLevel = 0,
        requiredDeviceInfo = listOf("OEM Profile", "PackageManager"),
        actionType = "read",
      ),
      ToolCapabilityDescriptor(
        toolName = "clean_safe_app_cache",
        domain = DeviceControlDomain.STORAGE,
        summary = "Safely cleans temporary files and cache within app cache directories without touching user photos, videos, downloads, or documents.",
        keywords = listOf("clean", "cache", "clear", "temp", "temporary", "free up", "reclaim", "faster", "optimize", "lag"),
        riskLevel = 2,
        actionType = "cleanup",
        verificationMethod = "cache_reclaimed_verified",
      ),
      ToolCapabilityDescriptor(
        toolName = "adjust_device_volume",
        domain = DeviceControlDomain.AUDIO,
        summary = "Adjusts media, ring, notification, or alarm volume and ringer mode (normal/vibrate/silent) with exact rollback snapshot.",
        keywords = listOf("volume", "sound", "mute", "unmute", "silent", "vibrate", "ringer", "alarm", "loud", "quiet", "sleep", "night"),
        riskLevel = 2,
        requiredPermissions = listOf("ACCESS_NOTIFICATION_POLICY (required only for Silent mode)"),
        actionType = "modify_audio",
        verificationMethod = "audio_state_matches",
        rollbackTool = "adjust_device_volume",
      ),
      ToolCapabilityDescriptor(
        toolName = "set_display_preference",
        domain = DeviceControlDomain.DISPLAY,
        summary = "Modifies screen brightness, auto-brightness, screen timeout, auto-rotate, or app dark mode with rollback snapshot.",
        keywords = listOf("brightness", "dim", "dark", "display", "screen", "timeout", "sleep", "rotate", "auto-rotate", "night", "eye", "battery"),
        riskLevel = 2,
        requiredPermissions = listOf("android.permission.WRITE_SETTINGS"),
        actionType = "modify_display",
        verificationMethod = "display_state_matches",
        rollbackTool = "set_display_preference",
      ),
      ToolCapabilityDescriptor(
        toolName = "set_do_not_disturb",
        domain = DeviceControlDomain.NOTIFICATIONS,
        summary = "Enables or disables Do Not Disturb / bedtime interruption filtering with exact previous filter saved for rollback.",
        keywords = listOf("dnd", "do not disturb", "mute notifications", "sleep", "bedtime", "night", "focus", "quiet", "interrupt"),
        riskLevel = 2,
        requiredPermissions = listOf("android.permission.ACCESS_NOTIFICATION_POLICY"),
        actionType = "modify_dnd",
        verificationMethod = "dnd_state_matches",
        rollbackTool = "set_do_not_disturb",
      ),
      ToolCapabilityDescriptor(
        toolName = "open_system_screen",
        domain = DeviceControlDomain.GENERAL,
        summary = "Opens an Android settings screen, quick panel (Wi-Fi/Volume/Internet), battery optimization, usage access, or Xiaomi MIUI/Glance settings page.",
        keywords = listOf("open", "settings", "panel", "hotspot", "vpn", "bluetooth", "airplane", "dnd", "battery", "autostart", "glance", "carousel", "developer", "privacy", "storage", "notifications"),
        riskLevel = 1,
        actionType = "launch_settings",
        verificationMethod = "intent_resolved",
      ),
      ToolCapabilityDescriptor(
        toolName = "request_app_uninstall",
        domain = DeviceControlDomain.APPS,
        summary = "Opens Android's standard system uninstall confirmation prompt for a specific package (never silent).",
        keywords = listOf("uninstall", "remove app", "delete app", "bloatware"),
        riskLevel = 3,
        requiredPermissions = listOf("android.permission.REQUEST_DELETE_PACKAGES"),
        actionType = "uninstall_prompt",
        verificationMethod = "intent_resolved",
      ),
      ToolCapabilityDescriptor(
        toolName = "undo_device_operation",
        domain = DeviceControlDomain.ROLLBACK,
        summary = "Reverts the last reversible modification, battery/notification setting, or entire optimization session and verifies live state.",
        keywords = listOf("undo", "rollback", "revert", "restore", "cancel change", "previous"),
        riskLevel = 2,
        actionType = "rollback",
        verificationMethod = "rollback_verified",
      ),
      ToolCapabilityDescriptor(
        toolName = "get_device_info",
        domain = DeviceControlDomain.SYSTEM_DIAGNOSTICS,
        summary = "Reads standard device summary (model, RAM, storage, battery, Wi-Fi, Bluetooth, brightness).",
        keywords = listOf("device", "model", "version", "summary"),
        riskLevel = 0,
        actionType = "read",
      ),
      ToolCapabilityDescriptor(
        toolName = "list_authorized_folder_files",
        domain = DeviceControlDomain.STORAGE,
        summary = "Lists files inside folders the user explicitly authorized via Storage Access Framework.",
        keywords = listOf("downloads", "folder", "files", "documents", "saf"),
        riskLevel = 0,
        requiredPermissions = listOf("Storage Access Framework Folder Grant"),
        actionType = "read",
      ),
    )

  val commandLibrary: List<CommandLibraryEntry> =
    listOf(
      CommandLibraryEntry("perf_faster", DeviceControlDomain.PERFORMANCE, "Speed Up & Reduce Lag", listOf("Make my phone faster", "Optimize my phone", "Reduce system lag", "Identify performance bottlenecks"), "optimize_performance", 2, false, "Inspects RAM/thermal/storage/background usage, clears safe temp cache, and surfaces heavy apps excluding user-protected apps."),
      CommandLibraryEntry("perf_ram", DeviceControlDomain.PERFORMANCE, "High RAM & Process Audit", listOf("Find apps consuming too much RAM", "Stop unnecessary background processes"), "audit_ram_and_background", 1, false, "Audits background/usage stats and guides to Battery/Autostart settings for non-protected heavy apps."),
      CommandLibraryEntry("battery_sleep", DeviceControlDomain.BATTERY, "Nighttime Battery Saver Profile", listOf("Save battery when I sleep", "Enable battery saving mode at night"), "enable_night_battery_profile", 2, false, "Checks battery status, enables Do Not Disturb (alarms allowed), lowers brightness, cleans temp cache, and opens Battery Saver if needed."),
      CommandLibraryEntry("battery_drain", DeviceControlDomain.BATTERY, "Battery Drain & Unrestricted Apps", listOf("Why is my battery draining fast?", "Find apps draining my battery", "Inspect unrestricted battery apps"), "diagnose_battery_drain", 0, false, "Checks battery temperature, Doze, thermal throttling, and lists apps ignoring battery optimization."),
      CommandLibraryEntry("storage_clean", DeviceControlDomain.STORAGE, "Safe Storage Cleanup", listOf("Free up storage space without deleting my pictures", "Clean temporary files safely", "What is taking up my storage?"), "clean_storage_safely", 2, false, "Inspects storage breakdown, clears temporary app cache while strictly excluding photos, videos, and documents."),
      CommandLibraryEntry("apps_audit", DeviceControlDomain.APPS, "Unused & Heavy Apps Review", listOf("Find apps I never use", "Show installed apps", "Inspect WhatsApp settings"), "inspect_apps_and_usage", 0, false, "Lists launchable apps, 7-day usage metrics, and highlights unused non-protected apps."),
      CommandLibraryEntry("apps_uninstall", DeviceControlDomain.APPS, "Guided App Uninstall", listOf("Uninstall unused app"), "request_app_removal", 3, true, "Prompts explicit confirmation and launches Android's system uninstall dialog."),
      CommandLibraryEntry("notif_dnd", DeviceControlDomain.NOTIFICATIONS, "Focus & Notification Control", listOf("Mute all notifications for 2 hours", "Turn on Do Not Disturb", "Stop annoying notifications"), "manage_notifications_dnd", 2, false, "Captures current DND filter, switches interruption mode or opens app notification settings."),
      CommandLibraryEntry("network_diag", DeviceControlDomain.NETWORK, "Wi-Fi, DNS & Data Saver Diagnostics", listOf("Fix my slow Wi-Fi", "Check Wi-Fi signal strength", "Check DNS settings", "Turn on Data Saver"), "diagnose_network", 1, false, "Reads active Wi-Fi RSSI/link speed/DNS/metered status and opens the Android Wi-Fi panel or Data Saver settings."),
      CommandLibraryEntry("display_adjust", DeviceControlDomain.DISPLAY, "Brightness, Dark Mode & Timeout", listOf("Reduce screen brightness to 30%", "Enable Dark Mode", "Turn off auto-rotate", "Make text easier to read"), "adjust_display_settings", 2, false, "Captures display snapshot, adjusts brightness/timeout/auto-rotate or app dark theme, and verifies change."),
      CommandLibraryEntry("audio_control", DeviceControlDomain.AUDIO, "Volume & Ringer Control", listOf("Set media volume to 40%", "Mute phone", "Switch phone to vibrate mode"), "adjust_audio_controls", 2, false, "Adjusts media/ring/alarm volume or ringer mode with exact state verification and rollback."),
      CommandLibraryEntry("privacy_audit", DeviceControlDomain.PRIVACY_SECURITY, "Permissions & Sideload Security Audit", listOf("Which apps have access to my camera and microphone?", "Check my phone for suspicious apps", "Audit app permissions"), "run_privacy_security_audit", 0, false, "Audits sensitive granted permissions, non-store sideloaded apps, lock-screen status, and active device admins."),
      CommandLibraryEntry("sys_diag", DeviceControlDomain.SYSTEM_DIAGNOSTICS, "Full Device Health Report", listOf("Check overall device health", "Show thermal status and CPU info", "Check Android security patch level"), "full_system_health_check", 0, false, "Generates comprehensive diagnostics covering OEM profile, CPU, RAM, storage, battery thermal, display, and permissions."),
      CommandLibraryEntry("bg_ops", DeviceControlDomain.BACKGROUND_OPS, "Background & Autostart Diagnostics", listOf("Optimize everything but don't break anything", "Diagnose background performance"), "safe_diagnostic_first_optimize", 2, false, "Runs full diagnostic & permission audit first, executes only reversible safe cleanups honoring protected apps, and reports every step."),
      CommandLibraryEntry("xiaomi_lockscreen", DeviceControlDomain.XIAOMI_OEM, "Xiaomi Lock-Screen Stories & MIUI Cleanup", listOf("Stop those annoying stories on my lock screen", "Disable Wallpaper Carousel", "Optimize my Xiaomi phone", "Open MIUI Autostart settings"), "manage_xiaomi_oem_controls", 1, false, "Detects MIUI/HyperOS and Glance/Wallpaper Carousel packages, opens the exact Xiaomi lock-screen or Security Center settings screen."),
      CommandLibraryEntry("rollback_undo", DeviceControlDomain.ROLLBACK, "Undo & Restore Previous Settings", listOf("Undo the last optimization", "Restore my battery settings", "Restore notification settings"), "rollback_device_changes", 2, false, "Reverses recorded modifications in reverse chronological order and verifies live Android state."),
    )

  fun buildMatchPlan(
    rawRequest: String,
    oemProfile: DeviceOemProfile,
    permissions: PermissionReadiness,
    constraints: ParsedRequestConstraints,
  ): DeviceControlPlan {
    val lower = rawRequest.trim().lowercase()
    val planId = "plan_${UUID.randomUUID().toString().take(8)}"
    val sessionId = "sess_${UUID.randomUUID().toString().take(8)}"

    // 1. Undo / Rollback intent
    if (constraints.isUndoRequest) {
      return DeviceControlPlan(
        planId = planId,
        sessionId = sessionId,
        originalRequest = rawRequest,
        intent = "rollback_${constraints.undoScope}",
        intentSummary = "Revert ${constraints.undoScope} device modifications and verify restored settings.",
        domain = DeviceControlDomain.ROLLBACK,
        riskLevel = 2,
        requiresConfirmation = false,
        protectedApps = constraints.protectedApps,
        excludedCategories = constraints.excludedCategories,
        requiredPermissions = emptyList(),
        requiredDeviceInfo = listOf("Operation History Ledger"),
        requiredTools = listOf("undo_device_operation"),
        operations = listOf(
          PlannedDeviceOperation(
            stepOrder = 1,
            tool = "undo_device_operation",
            action = "rollback",
            parameters = buildJsonObject { put("scope", constraints.undoScope) },
            description = "Restore previous '${constraints.undoScope}' configuration and re-verify live device state.",
            verification = "rollback_verified",
          )
        ),
        expectedResult = "Previously modified settings are restored to their recorded snapshots and verified.",
        verificationProcedure = "Re-read modified Audio/Display/DND/Settings state and confirm equality with pre-change snapshot.",
        rollbackAvailable = false,
        rollbackProcedure = "This operation performs a rollback itself.",
      )
    }

    // 2. Xiaomi lock-screen stories / Glance / Carousel
    if (constraints.isXiaomiLockscreenStories || (lower.contains("xiaomi") || lower.contains("miui") || lower.contains("hyperos") || lower.contains("redmi") || lower.contains("poco"))) {
      val ops = mutableListOf(
        PlannedDeviceOperation(
          stepOrder = 1,
          tool = "inspect_xiaomi_options",
          action = "read",
          description = "Inspect MIUI/HyperOS flavour, installed Glance/Wallpaper Carousel packages, and promo components.",
          verification = "output_non_empty",
        ),
      )
      val screenTarget =
        when {
          constraints.isXiaomiLockscreenStories -> "xiaomi_wallpaper_carousel"
          lower.contains("autostart") -> "xiaomi_autostart"
          lower.contains("battery") -> "xiaomi_battery"
          else -> "xiaomi_security_center"
        }
      ops.add(
        PlannedDeviceOperation(
          stepOrder = 2,
          tool = "open_system_screen",
          action = "launch_settings",
          parameters = buildJsonObject { put("screen", screenTarget) },
          description = if (constraints.isXiaomiLockscreenStories) {
            "Open Xiaomi Wallpaper Carousel / Glance settings so lock-screen stories can be turned off cleanly."
          } else {
            "Open Xiaomi system management module ($screenTarget)."
          },
          verification = "intent_resolved",
        ),
      )
      return DeviceControlPlan(
        planId = planId,
        sessionId = sessionId,
        originalRequest = rawRequest,
        intent = if (constraints.isXiaomiLockscreenStories) "disable_xiaomi_lockscreen_stories" else "xiaomi_oem_optimize",
        intentSummary = if (constraints.isXiaomiLockscreenStories) {
          "Detect lock-screen story/carousel packages (Glance/Mi Wallpaper Carousel) and open the exact toggle screen."
        } else {
          "Inspect Xiaomi/Redmi/POCO modules and open the appropriate MIUI/HyperOS settings controller."
        },
        domain = DeviceControlDomain.XIAOMI_OEM,
        riskLevel = 1,
        requiresConfirmation = false,
        protectedApps = constraints.protectedApps,
        excludedCategories = constraints.excludedCategories,
        requiredDeviceInfo = listOf("OEM Profile (${oemProfile.osFlavour})", "Installed Lockscreen Packages"),
        requiredTools = ops.map { it.tool }.distinct(),
        operations = ops,
        expectedResult = "Lock-screen story provider identified and its toggle settings screen launched cleanly.",
        verificationProcedure = "Verify Xiaomi module inspection output and Settings Intent resolution.",
        rollbackAvailable = false,
        rollbackProcedure = "Re-enable in the same Wallpaper Carousel settings screen if desired later.",
      )
    }

    // 3. Nighttime / Sleep battery saving profile
    if (constraints.isSleepNightProfile) {
      val ops = mutableListOf<PlannedDeviceOperation>()
      var step = 1
      ops.add(
        PlannedDeviceOperation(
          stepOrder = step++,
          tool = "inspect_battery_power",
          action = "read",
          description = "Check current battery percentage, thermal status, and power-save mode.",
        )
      )
      if (permissions.hasDndPolicyAccess) {
        ops.add(
          PlannedDeviceOperation(
            stepOrder = step++,
            tool = "set_do_not_disturb",
            action = "modify_dnd",
            parameters = buildJsonObject {
              put("enabled", true)
              put("alarms_only", true)
            },
            description = "Enable bedtime Do Not Disturb (keeping alarms active).",
            verification = "dnd_state_matches",
            rollbackTool = "set_do_not_disturb",
            rollbackParameters = buildJsonObject { put("enabled", false) },
          )
        )
      } else {
        ops.add(
          PlannedDeviceOperation(
            stepOrder = step++,
            tool = "open_system_screen",
            action = "launch_settings",
            parameters = buildJsonObject { put("screen", "dnd_access") },
            description = "Open Do Not Disturb access settings (needed so bedtime focus can silence non-alarm notifications).",
            verification = "intent_resolved",
            isOptional = true,
          )
        )
      }
      if (permissions.canWriteSystemSettings) {
        ops.add(
          PlannedDeviceOperation(
            stepOrder = step++,
            tool = "set_display_preference",
            action = "modify_display",
            parameters = buildJsonObject {
              put("brightness_percent", 15)
              put("screen_timeout_seconds", 30)
            },
            description = "Reduce screen brightness to 15% and screen timeout to 30s for overnight battery savings.",
            verification = "display_state_matches",
            rollbackTool = "set_display_preference",
          )
        )
      }
      ops.add(
        PlannedDeviceOperation(
          stepOrder = step++,
          tool = "clean_safe_app_cache",
          action = "cleanup",
          parameters = buildJsonObject {
            put("exclude", JsonArray(constraints.excludedCategories.map { JsonPrimitive(it) }))
          },
          description = "Clear safe temporary cache without touching photos, videos, or documents.",
          verification = "cache_reclaimed_verified",
        )
      )
      return DeviceControlPlan(
        planId = planId,
        sessionId = sessionId,
        originalRequest = rawRequest,
        intent = "night_sleep_battery_profile",
        intentSummary = "Apply a reversible overnight battery-saving profile (DND alarms-only, low brightness/short timeout, safe cache cleanup).",
        domain = DeviceControlDomain.BATTERY,
        riskLevel = 2,
        requiresConfirmation = false,
        protectedApps = constraints.protectedApps,
        excludedCategories = constraints.excludedCategories,
        requiredPermissions =
          listOfNotNull(
            if (!permissions.hasDndPolicyAccess) "ACCESS_NOTIFICATION_POLICY" else null,
            if (!permissions.canWriteSystemSettings) "WRITE_SETTINGS" else null,
          ),
        requiredDeviceInfo = listOf("Battery", "Display", "DND Filter"),
        requiredTools = ops.map { it.tool }.distinct(),
        operations = ops,
        expectedResult = "Overnight battery profile active with alarms preserved and rollback snapshots saved.",
        verificationProcedure = "Verify DND filter, brightness level, and screen timeout reflect bedtime settings.",
        rollbackAvailable = true,
        rollbackProcedure = "Run 'undo the last optimization' or 'restore battery settings' to revert display and DND changes.",
      )
    }

    // 4. Safe "Optimize everything but don't break anything" OR Performance "Make my phone faster"
    if (constraints.preferSafeDiagnosticsFirst ||
      lower.contains("faster") ||
      lower.contains("optimize") ||
      lower.contains("speed up") ||
      lower.contains("lag") ||
      lower.contains("slow") && !lower.contains("wi-fi") && !lower.contains("wifi")
    ) {
      val protectedArr = JsonArray(constraints.protectedApps.map { JsonPrimitive(it) })
      val excludedArr = JsonArray(constraints.excludedCategories.map { JsonPrimitive(it) })
      val ops = mutableListOf(
        PlannedDeviceOperation(
          stepOrder = 1,
          tool = "inspect_device_health",
          action = "read",
          description = "Inspect RAM, CPU cores, storage pressure, thermal throttling, and battery status before making any change.",
          verification = "output_non_empty",
        ),
        PlannedDeviceOperation(
          stepOrder = 2,
          tool = "audit_app_permissions",
          action = "audit",
          parameters = buildJsonObject {
            put("protected_apps", protectedArr)
            put("limit", 40)
          },
          description = "Audit unrestricted battery & unused apps while strictly excluding user-protected apps (${constraints.protectedApps.joinToString().ifBlank { "none" }}).",
          verification = "output_non_empty",
        ),
      )
      if (!constraints.preferSafeDiagnosticsFirst || lower.contains("optimize") || lower.contains("faster")) {
        ops.add(
          PlannedDeviceOperation(
            stepOrder = 3,
            tool = "clean_safe_app_cache",
            action = "cleanup",
            parameters = buildJsonObject { put("exclude", excludedArr) },
            description = "Safely purge temporary app cache while preserving personal photos, videos, and documents.",
            verification = "cache_reclaimed_verified",
          )
        )
      }
      if (oemProfile.isXiaomiFamily) {
        ops.add(
          PlannedDeviceOperation(
            stepOrder = ops.size + 1,
            tool = "inspect_xiaomi_options",
            action = "read",
            description = "Inspect Xiaomi MIUI/HyperOS modules for optional Autostart and battery management tuning.",
            verification = "output_non_empty",
          )
        )
      }
      return DeviceControlPlan(
        planId = planId,
        sessionId = sessionId,
        originalRequest = rawRequest,
        intent = if (constraints.preferSafeDiagnosticsFirst) "safe_diagnostic_first_optimization" else "optimize_device_performance",
        intentSummary = "Diagnose RAM/storage/thermals, audit background/unrestricted apps (honoring protected apps), and clean safe temporary cache.",
        domain = DeviceControlDomain.PERFORMANCE,
        riskLevel = 2,
        requiresConfirmation = false,
        protectedApps = constraints.protectedApps,
        excludedCategories = constraints.excludedCategories,
        requiredDeviceInfo = listOf("RAM", "Thermal", "Storage", "UsageStats/Battery Exemptions"),
        requiredTools = ops.map { it.tool }.distinct(),
        operations = ops,
        expectedResult = "Full bottleneck report generated, safe temporary cache reclaimed, and protected apps/media untouched.",
        verificationProcedure = "Verify diagnostics completed, cache cleanup succeeded, and zero protected apps were altered.",
        rollbackAvailable = false,
        rollbackProcedure = "Diagnostic inspection and temporary cache clear require no destructive rollback; user data untouched.",
      )
    }

    // 5. Privacy & Security Audit
    if (lower.contains("camera") ||
      lower.contains("microphone") ||
      lower.contains("mic") ||
      lower.contains("suspicious") ||
      lower.contains("permission") ||
      lower.contains("privacy") ||
      lower.contains("sideload")
    ) {
      return DeviceControlPlan(
        planId = planId,
        sessionId = sessionId,
        originalRequest = rawRequest,
        intent = "privacy_and_permission_audit",
        intentSummary = "Audit installed apps for sensitive Camera/Mic/Location/SMS permissions, sideloaded sources, and active device admins.",
        domain = DeviceControlDomain.PRIVACY_SECURITY,
        riskLevel = 0,
        requiresConfirmation = false,
        protectedApps = constraints.protectedApps,
        excludedCategories = constraints.excludedCategories,
        requiredDeviceInfo = listOf("PackageManager Permissions", "Installer Source", "Device Admins"),
        requiredTools = listOf("audit_app_permissions", "inspect_device_health"),
        operations = listOf(
          PlannedDeviceOperation(
            stepOrder = 1,
            tool = "audit_app_permissions",
            action = "audit",
            parameters = buildJsonObject {
              put("protected_apps", JsonArray(constraints.protectedApps.map { JsonPrimitive(it) }))
              put("limit", 80)
            },
            description = "Scan launchable apps for Camera, Microphone, Location, Contacts, SMS permissions, and sideloaded origins.",
          ),
          PlannedDeviceOperation(
            stepOrder = 2,
            tool = "inspect_device_health",
            action = "read",
            description = "Verify device screen lock status, Android security patch level, and permission readiness.",
          ),
        ),
        expectedResult = "Clear security & permission report highlighting sensitive access and sideloaded packages.",
        verificationProcedure = "Verify audit returned valid app counts and device security metadata.",
        rollbackAvailable = false,
        rollbackProcedure = "Read-only audit modifies nothing.",
      )
    }

    // 6. Storage Cleanup
    if (lower.contains("storage") || lower.contains("space") || lower.contains("cache") || lower.contains("clean") || lower.contains("disk")) {
      return DeviceControlPlan(
        planId = planId,
        sessionId = sessionId,
        originalRequest = rawRequest,
        intent = "safe_storage_cleanup",
        intentSummary = "Analyze storage capacity and safely remove temporary app cache while protecting personal pictures, videos, and documents.",
        domain = DeviceControlDomain.STORAGE,
        riskLevel = 2,
        requiresConfirmation = false,
        protectedApps = constraints.protectedApps,
        excludedCategories = constraints.excludedCategories,
        requiredDeviceInfo = listOf("StatFs", "App Cache Directories"),
        requiredTools = listOf("inspect_storage_breakdown", "clean_safe_app_cache"),
        operations = listOf(
          PlannedDeviceOperation(
            stepOrder = 1,
            tool = "inspect_storage_breakdown",
            action = "read",
            description = "Check free/used device storage and cleanable app cache footprint.",
          ),
          PlannedDeviceOperation(
            stepOrder = 2,
            tool = "clean_safe_app_cache",
            action = "cleanup",
            parameters = buildJsonObject {
              put("exclude", JsonArray(constraints.excludedCategories.map { JsonPrimitive(it) }))
            },
            description = "Clean temporary cache files while excluding ${constraints.excludedCategories.joinToString()}.",
            verification = "cache_reclaimed_verified",
          ),
          PlannedDeviceOperation(
            stepOrder = 3,
            tool = "inspect_storage_breakdown",
            action = "read",
            description = "Re-measure storage breakdown after cleanup to verify space reclaimed.",
          ),
        ),
        expectedResult = "Temporary cache cleaned with zero personal media or documents modified.",
        verificationProcedure = "Compare storage metrics before and after cleanup.",
        rollbackAvailable = false,
        rollbackProcedure = "Temporary cache files regenerate automatically when apps need them.",
      )
    }

    // 7. Volume / Mute / Vibrate
    if (lower.contains("volume") || lower.contains("mute") || lower.contains("vibrate") || lower.contains("silent") || lower.contains("ring")) {
      val ringerMode =
        when {
          lower.contains("vibrate") -> "vibrate"
          lower.contains("silent") || lower.contains("mute") -> "silent"
          lower.contains("unmute") || lower.contains("normal") -> "normal"
          else -> null
        }
      val stream =
        when {
          lower.contains("alarm") -> "alarm"
          lower.contains("notification") -> "notification"
          lower.contains("ring") -> "ring"
          lower.contains("all") -> "all"
          else -> "media"
        }
      val pct =
        constraints.numericPercent ?: when {
          lower.contains("mute") -> 0
          lower.contains("max") || lower.contains("full") -> 100
          lower.contains("half") -> 50
          else -> null
        }
      val params =
        buildJsonObject {
          put("stream", stream)
          pct?.let { put("percent", it) }
          ringerMode?.let { put("ringer_mode", it) }
        }
      return DeviceControlPlan(
        planId = planId,
        sessionId = sessionId,
        originalRequest = rawRequest,
        intent = "adjust_audio_controls",
        intentSummary = "Adjust device audio ($stream) or ringer mode (${ringerMode ?: "keep"}) while saving snapshot for rollback.",
        domain = DeviceControlDomain.AUDIO,
        riskLevel = 2,
        requiresConfirmation = false,
        requiredPermissions =
          if (ringerMode == "silent") listOf("ACCESS_NOTIFICATION_POLICY (for Silent ringer)") else emptyList(),
        requiredDeviceInfo = listOf("AudioManager"),
        requiredTools = listOf("adjust_device_volume"),
        operations = listOf(
          PlannedDeviceOperation(
            stepOrder = 1,
            tool = "adjust_device_volume",
            action = "modify_audio",
            parameters = params,
            description = "Update audio stream/ringer mode and verify live AudioManager levels.",
            verification = "audio_state_matches",
            rollbackTool = "adjust_device_volume",
          )
        ),
        expectedResult = "Requested volume or ringer mode applied and verified.",
        verificationProcedure = "Read back AudioManager stream volumes and ringerMode after update.",
        rollbackAvailable = true,
        rollbackProcedure = "Use 'undo' to restore prior volume percentages and ringer mode.",
      )
    }

    // 8. Display / Brightness / Timeout / Dark Mode / Auto-Rotate
    if (lower.contains("brightness") || lower.contains("dim") || lower.contains("dark mode") || lower.contains("auto-rotate") || lower.contains("auto rotate") || lower.contains("screen timeout")) {
      val brightnessPct =
        constraints.numericPercent ?: when {
          lower.contains("dim") || lower.contains("lower brightness") -> 25
          lower.contains("max brightness") || lower.contains("bright") -> 85
          else -> null
        }
      val autoBrightness =
        when {
          lower.contains("auto brightness") || lower.contains("adaptive brightness") ->
            !lower.contains("off") && !lower.contains("disable")
          else -> null
        }
      val autoRotate =
        when {
          lower.contains("auto-rotate") || lower.contains("auto rotate") ->
            !lower.contains("off") && !lower.contains("disable")
          else -> null
        }
      val darkMode =
        when {
          lower.contains("dark mode") -> if (lower.contains("off") || lower.contains("disable")) "LIGHT" else "DARK"
          else -> null
        }
      val params =
        buildJsonObject {
          brightnessPct?.let { put("brightness_percent", it) }
          autoBrightness?.let { put("auto_brightness", it) }
          constraints.numericTimeoutSeconds?.let { put("screen_timeout_seconds", it) }
          autoRotate?.let { put("auto_rotate", it) }
          darkMode?.let { put("app_theme_mode", it) }
        }
      return DeviceControlPlan(
        planId = planId,
        sessionId = sessionId,
        originalRequest = rawRequest,
        intent = "adjust_display_settings",
        intentSummary = "Adjust display brightness, timeout, auto-rotate, or app dark mode with rollback snapshot.",
        domain = DeviceControlDomain.DISPLAY,
        riskLevel = 2,
        requiresConfirmation = false,
        requiredPermissions = if (darkMode == null && !permissions.canWriteSystemSettings) listOf("WRITE_SETTINGS") else emptyList(),
        requiredDeviceInfo = listOf("Display / Settings.System"),
        requiredTools = listOf("set_display_preference"),
        operations = listOf(
          PlannedDeviceOperation(
            stepOrder = 1,
            tool = "set_display_preference",
            action = "modify_display",
            parameters = params,
            description = "Apply requested display preference cleanly and record rollback snapshot.",
            verification = "display_state_matches",
            rollbackTool = "set_display_preference",
          )
        ),
        expectedResult = "Display setting applied or settings screen opened if WRITE_SETTINGS permission is pending.",
        verificationProcedure = "Read back Settings.System brightness/timeout/rotation or app theme preference.",
        rollbackAvailable = true,
        rollbackProcedure = "Use 'undo' to restore original display settings snapshot.",
      )
    }

    // 9. Network / Wi-Fi / DNS / Data Saver / Hotspot / Bluetooth / VPN
    if (lower.contains("wi-fi") || lower.contains("wifi") || lower.contains("dns") || lower.contains("network") || lower.contains("internet") || lower.contains("data saver") || lower.contains("hotspot") || lower.contains("bluetooth") || lower.contains("vpn")) {
      val screen =
        when {
          lower.contains("bluetooth") -> "bluetooth"
          lower.contains("hotspot") -> "hotspot"
          lower.contains("vpn") -> "vpn"
          lower.contains("data saver") -> "data_saver"
          else -> "wifi_panel"
        }
      return DeviceControlPlan(
        planId = planId,
        sessionId = sessionId,
        originalRequest = rawRequest,
        intent = "diagnose_and_manage_network",
        intentSummary = "Inspect active Wi-Fi/cellular/DNS diagnostics and open the Android quick network panel if needed.",
        domain = DeviceControlDomain.NETWORK,
        riskLevel = 1,
        requiresConfirmation = false,
        requiredPermissions = listOf("ACCESS_NETWORK_STATE", "ACCESS_WIFI_STATE"),
        requiredDeviceInfo = listOf("ConnectivityManager", "LinkProperties", "WifiManager"),
        requiredTools = listOf("inspect_network_diagnostics", "open_system_screen"),
        operations = listOf(
          PlannedDeviceOperation(
            stepOrder = 1,
            tool = "inspect_network_diagnostics",
            action = "read",
            description = "Inspect Wi-Fi RSSI, link speed, metered state, DNS servers, and Data Saver status.",
          ),
          PlannedDeviceOperation(
            stepOrder = 2,
            tool = "open_system_screen",
            action = "launch_settings",
            parameters = buildJsonObject { put("screen", screen) },
            description = "Open Android '$screen' panel so network toggle or DNS/VPN adjustments can be made directly.",
            isOptional = lower.contains("check") || lower.contains("status"),
          ),
        ),
        expectedResult = "Network diagnostic details reported and network panel opened when adjustment is requested.",
        verificationProcedure = "Verify network diagnostic snapshot and intent launch.",
        rollbackAvailable = false,
        rollbackProcedure = "Read-only diagnostics and Settings Panel launch.",
      )
    }

    // 10. Uninstall app (Level 3 - confirmation required)
    if (lower.contains("uninstall") || lower.contains("delete app") || lower.contains("remove app")) {
      val pkg = constraints.targetAppQuery ?: ""
      return DeviceControlPlan(
        planId = planId,
        sessionId = sessionId,
        originalRequest = rawRequest,
        intent = "request_app_uninstall",
        intentSummary = if (pkg.isNotBlank()) "Request user confirmation before opening Android uninstall prompt for '$pkg'." else "Audit unused apps first to identify a candidate package for uninstall.",
        domain = DeviceControlDomain.APPS,
        riskLevel = if (pkg.isNotBlank()) 3 else 0,
        requiresConfirmation = pkg.isNotBlank(),
        protectedApps = constraints.protectedApps,
        requiredDeviceInfo = listOf("PackageManager", "UsageStatsManager"),
        requiredTools = if (pkg.isNotBlank()) listOf("request_app_uninstall") else listOf("audit_app_permissions", "inspect_usage_stats"),
        operations =
          if (pkg.isNotBlank()) {
            listOf(
              PlannedDeviceOperation(
                stepOrder = 1,
                tool = "request_app_uninstall",
                action = "uninstall_prompt",
                parameters = buildJsonObject { put("app_or_package", pkg) },
                description = "Launch Android system uninstall confirmation dialog for '$pkg'.",
              )
            )
          } else {
            listOf(
              PlannedDeviceOperation(
                stepOrder = 1,
                tool = "inspect_usage_stats",
                action = "read",
                description = "Identify unused apps (honoring protected apps) so the user can choose safely.",
              )
            )
          },
        expectedResult = "System uninstall prompt shown only after explicit confirmation, or unused apps listed safely.",
        verificationProcedure = "Verify confirmation flag before launching system package installer.",
        rollbackAvailable = false,
        rollbackProcedure = "Uninstalling removes app data; Android confirmation dialog acts as final safeguard.",
      )
    }

    // 11. Unseen / Novel Request -> Automatic Tool Discovery Synthesis
    return synthesizeDynamicDiscoveryPlan(rawRequest, oemProfile, constraints)
  }

  /**
   * Automatic Tool Discovery Engine for unseen natural-language requests:
   * Searches tool capability catalog, scores keyword overlap, checks OEM profile,
   * and builds a Read -> Act -> Verify plan without requiring predefined exact strings.
   */
  fun synthesizeDynamicDiscoveryPlan(
    rawRequest: String,
    oemProfile: DeviceOemProfile,
    constraints: ParsedRequestConstraints,
  ): DeviceControlPlan {
    val tokens =
      rawRequest.lowercase()
        .split(Regex("""[^a-z0-9]+"""))
        .filter { it.length >= 3 }
        .toSet()

    val scored =
      toolCapabilities
        .map { cap ->
          val keywordHits =
            cap.keywords.count { kw ->
              rawRequest.lowercase().contains(kw) || tokens.any { tok -> kw.contains(tok) }
            }
          val summaryHits =
            tokens.count { tok -> cap.summary.lowercase().contains(tok) }
          val totalScore = keywordHits * 3 + summaryHits
          cap to totalScore
        }
        .filter { it.second > 0 }
        .sortedByDescending { it.second }

    val chosen =
      if (scored.isEmpty()) {
        listOf(
          toolCapabilities.first { it.toolName == "inspect_device_health" },
          toolCapabilities.first { it.toolName == "audit_app_permissions" },
        )
      } else {
        val topDomain = scored.first().first.domain
        val selected = mutableListOf<ToolCapabilityDescriptor>()
        // Always begin with diagnostic/read step when possible
        val domainRead =
          toolCapabilities.firstOrNull { it.domain == topDomain && it.riskLevel == 0 }
            ?: toolCapabilities.first { it.toolName == "inspect_device_health" }
        selected.add(domainRead)
        scored.take(3).forEach { (cap, _) ->
          if (selected.none { it.toolName == cap.toolName }) {
            selected.add(cap)
          }
        }
        if (oemProfile.isXiaomiFamily && tokens.any { it in setOf("xiaomi", "miui", "hyperos", "lock", "ads", "story", "stories") }) {
          val xiaomiCap = toolCapabilities.first { it.toolName == "inspect_xiaomi_options" }
          if (selected.none { it.toolName == xiaomiCap.toolName }) selected.add(xiaomiCap)
        }
        selected.take(4)
      }

    val operations =
      chosen.mapIndexed { idx, cap ->
        val params =
          when (cap.toolName) {
            "audit_app_permissions" ->
              buildJsonObject {
                put("protected_apps", JsonArray(constraints.protectedApps.map { JsonPrimitive(it) }))
                put("limit", 40)
              }
            "clean_safe_app_cache" ->
              buildJsonObject {
                put("exclude", JsonArray(constraints.excludedCategories.map { JsonPrimitive(it) }))
              }
            "open_system_screen" -> {
              val inferredScreen = inferScreenFromTokens(rawRequest)
              buildJsonObject { put("screen", inferredScreen) }
            }
            "set_do_not_disturb" ->
              buildJsonObject {
                put("enabled", !rawRequest.lowercase().contains("off") && !rawRequest.lowercase().contains("disable"))
                put("alarms_only", true)
              }
            "adjust_device_volume" ->
              buildJsonObject {
                put("stream", "media")
                put("percent", constraints.numericPercent ?: 50)
              }
            "set_display_preference" ->
              buildJsonObject {
                constraints.numericPercent?.let { put("brightness_percent", it) }
                constraints.numericTimeoutSeconds?.let { put("screen_timeout_seconds", it) }
                if (rawRequest.lowercase().contains("dark")) put("app_theme_mode", "DARK")
              }
            else -> JsonObject(emptyMap())
          }
        PlannedDeviceOperation(
          stepOrder = idx + 1,
          tool = cap.toolName,
          action = cap.actionType,
          parameters = params,
          description = cap.summary,
          verification = cap.verificationMethod,
          rollbackTool = cap.rollbackTool,
        )
      }

    val maxRisk = chosen.maxOfOrNull { it.riskLevel } ?: 0
    val primaryDomain = chosen.firstOrNull { it.riskLevel > 0 }?.domain ?: chosen.first().domain

    return DeviceControlPlan(
      planId = "dyn_${UUID.randomUUID().toString().take(8)}",
      sessionId = "sess_${UUID.randomUUID().toString().take(8)}",
      originalRequest = rawRequest,
      intent = "dynamic_${primaryDomain.name.lowercase()}_plan",
      intentSummary = "Dynamically discovered ${operations.size} validated Android tool step(s) for unseen request.",
      domain = primaryDomain,
      riskLevel = maxRisk,
      requiresConfirmation = maxRisk >= 3,
      protectedApps = constraints.protectedApps,
      excludedCategories = constraints.excludedCategories,
      requiredPermissions = chosen.flatMap { it.requiredPermissions }.distinct(),
      requiredDeviceInfo = chosen.flatMap { it.requiredDeviceInfo }.distinct(),
      requiredTools = chosen.map { it.toolName }.distinct(),
      operations = operations,
      expectedResult = "Inspect device state, apply permitted safe steps if applicable, and verify output.",
      verificationProcedure = "Each step validates tool execution success and post-change state before completion.",
      rollbackAvailable = chosen.any { it.rollbackTool.isNotBlank() },
      rollbackProcedure =
        if (chosen.any { it.rollbackTool.isNotBlank() }) {
          "Reversible changes record pre-change snapshots for immediate undo."
        } else {
          "Read-only / non-destructive plan requires no rollback."
        },
    )
  }

  private fun inferScreenFromTokens(rawRequest: String): String {
    val l = rawRequest.lowercase()
    return when {
      l.contains("wifi") || l.contains("wi-fi") -> "wifi_panel"
      l.contains("bluetooth") -> "bluetooth"
      l.contains("battery") -> "battery_saver"
      l.contains("storage") -> "storage"
      l.contains("privacy") || l.contains("permission") -> "privacy_dashboard"
      l.contains("security") -> "security"
      l.contains("notification") -> "all_notifications"
      l.contains("sound") || l.contains("volume") -> "volume_panel"
      l.contains("display") || l.contains("brightness") -> "display"
      l.contains("developer") -> "developer_options"
      l.contains("hotspot") -> "hotspot"
      l.contains("vpn") -> "vpn"
      else -> "settings"
    }
  }
}
