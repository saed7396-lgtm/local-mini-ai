package com.example.android.device

import android.Manifest
import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.admin.DevicePolicyManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.Process
import android.os.StatFs
import android.provider.Settings
import android.view.Display
import com.example.android.accessibility.AssistantAccessibilityService
import com.example.android.applications.AppOperationsProvider
import com.example.android.notifications.AssistantNotificationListenerService
import com.example.core.model.ThemeMode
import com.example.data.preferences.SettingsDataStore
import com.example.devicecontrol.oem.DeviceOemProfile
import com.example.devicecontrol.oem.DeviceProfileDetector
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class PermissionReadiness(
  val canWriteSystemSettings: Boolean,
  val hasUsageStatsAccess: Boolean,
  val hasDndPolicyAccess: Boolean,
  val isNotificationListenerEnabled: Boolean,
  val isAccessibilityServiceEnabled: Boolean,
  val isIgnoringBatteryOptimizationsSelf: Boolean,
)

@Serializable
data class DeviceHealthDiagnostics(
  val oemProfile: DeviceOemProfile,
  val cpuCores: Int,
  val availableRamMb: Long,
  val totalRamMb: Long,
  val ramUsedPercent: Int,
  val lowMemoryState: Boolean,
  val storageTotalGb: Double,
  val storageAvailableGb: Double,
  val storageUsedPercent: Int,
  val batteryPercent: Int,
  val batteryHealth: String,
  val batteryTemperatureCelsius: Double,
  val batteryVoltageMv: Int,
  val isCharging: Boolean,
  val chargingSource: String,
  val isPowerSaveMode: Boolean,
  val isDeviceIdleDoze: Boolean,
  val thermalStatusLabel: String,
  val displayResolution: String,
  val displayRefreshRateHz: Float,
  val networkSummary: String,
  val dnsServers: List<String>,
  val wifiRssiDbm: Int?,
  val wifiLinkSpeedMbps: Int?,
  val dataSaverStatus: String,
  val isDeviceSecureLockEnabled: Boolean,
  val permissions: PermissionReadiness,
)

@Serializable
data class AppSecurityAuditItem(
  val appName: String,
  val packageName: String,
  val installerPackage: String,
  val isSideloaded: Boolean,
  val highRiskPermissions: List<String>,
  val ignoringBatteryOptimizations: Boolean,
  val foregroundMinutesLast7Days: Long,
  val isProtectedByUser: Boolean,
)

@Serializable
data class SecurityAndUsageAuditReport(
  val usageStatsGranted: Boolean,
  val auditedLaunchableCount: Int,
  val highPermissionApps: List<AppSecurityAuditItem>,
  val sideloadedApps: List<AppSecurityAuditItem>,
  val unrestrictedBatteryApps: List<AppSecurityAuditItem>,
  val unusedAppsLast7Days: List<AppSecurityAuditItem>,
  val activeDeviceAdmins: List<String>,
  val xiaomiPromoFindings: List<String>,
  val protectedAppsHonored: List<String>,
)

@Serializable
data class AudioStateSnapshot(
  val mediaVolume: Int,
  val mediaMax: Int,
  val ringVolume: Int,
  val ringMax: Int,
  val notificationVolume: Int,
  val notificationMax: Int,
  val alarmVolume: Int,
  val alarmMax: Int,
  val ringerMode: Int,
)

@Serializable
data class DisplayStateSnapshot(
  val brightnessLevel: Int,
  val brightnessMode: Int,
  val screenTimeoutMs: Int,
  val autoRotateEnabled: Int,
)

@Serializable
data class DndStateSnapshot(
  val interruptionFilter: Int,
)

@Serializable
data class CacheCleanupResult(
  val cleanedFilesCount: Int,
  val reclaimedBytes: Long,
  val excludedCategories: List<String>,
  val note: String,
)

class DeviceDiagnosticsAdapter(
  private val context: Context,
  private val deviceInfoProvider: DeviceInfoProvider,
  private val profileDetector: DeviceProfileDetector,
) {
  fun collectDiagnostics(): DeviceHealthDiagnostics {
    val snapshot = deviceInfoProvider.getDeviceSnapshot()
    val oem = profileDetector.detectProfile()
    val batteryExtras = readExtendedBattery()
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
    val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager

    val ramUsedPct =
      if (snapshot.totalRamMb > 0) {
        (((snapshot.totalRamMb - snapshot.availableRamMb) * 100L) / snapshot.totalRamMb)
          .toInt()
          .coerceIn(0, 100)
      } else {
        0
      }

    val storageUsedPct =
      if (snapshot.storageTotalGb > 0.0) {
        (((snapshot.storageTotalGb - snapshot.storageAvailableGb) * 100.0) / snapshot.storageTotalGb)
          .toInt()
          .coerceIn(0, 100)
      } else {
        0
      }

    val thermalLabel =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && pm != null) {
        when (pm.currentThermalStatus) {
          PowerManager.THERMAL_STATUS_NONE -> "Normal"
          PowerManager.THERMAL_STATUS_LIGHT -> "Light Warmth"
          PowerManager.THERMAL_STATUS_MODERATE -> "Moderate"
          PowerManager.THERMAL_STATUS_SEVERE -> "Severe Throttling Risk"
          PowerManager.THERMAL_STATUS_CRITICAL -> "Critical Overheat"
          PowerManager.THERMAL_STATUS_EMERGENCY,
          PowerManager.THERMAL_STATUS_SHUTDOWN -> "Emergency Thermal"
          else -> "Unknown"
        }
      } else {
        "API < 29"
      }

    val activeNetwork = cm?.activeNetwork
    val linkProps = if (activeNetwork != null) cm.getLinkProperties(activeNetwork) else null
    val dnsServers = linkProps?.dnsServers?.mapNotNull { it.hostAddress }.orEmpty()

    val dataSaverLabel =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && cm != null) {
        when (cm.restrictBackgroundStatus) {
          ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED -> "Enabled"
          ConnectivityManager.RESTRICT_BACKGROUND_STATUS_WHITELISTED -> "Unrestricted (Whitelisted)"
          ConnectivityManager.RESTRICT_BACKGROUND_STATUS_DISABLED -> "Disabled"
          else -> "Unknown"
        }
      } else {
        "Unavailable"
      }

    @Suppress("DEPRECATION")
    val wifiInfo = runCatching { wm?.connectionInfo }.getOrNull()
    val wifiRssi = wifiInfo?.rssi?.takeIf { it > -120 && it < 0 }
    val wifiSpeed = wifiInfo?.linkSpeed?.takeIf { it > 0 }

    val primaryDisplay: Display? = dm?.getDisplay(Display.DEFAULT_DISPLAY)
    val refreshRate = primaryDisplay?.refreshRate ?: 60f
    val mode = primaryDisplay?.mode
    val resolution =
      if (mode != null) "${mode.physicalWidth}x${mode.physicalHeight}"
      else {
        val metrics = context.resources.displayMetrics
        "${metrics.widthPixels}x${metrics.heightPixels}"
      }

    return DeviceHealthDiagnostics(
      oemProfile = oem,
      cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1),
      availableRamMb = snapshot.availableRamMb,
      totalRamMb = snapshot.totalRamMb,
      ramUsedPercent = ramUsedPct,
      lowMemoryState = snapshot.lowMemory,
      storageTotalGb = snapshot.storageTotalGb,
      storageAvailableGb = snapshot.storageAvailableGb,
      storageUsedPercent = storageUsedPct,
      batteryPercent = snapshot.batteryPercent,
      batteryHealth = snapshot.batteryHealth,
      batteryTemperatureCelsius = batteryExtras.first,
      batteryVoltageMv = batteryExtras.second,
      isCharging = snapshot.isCharging,
      chargingSource = snapshot.chargingSource,
      isPowerSaveMode = pm?.isPowerSaveMode ?: false,
      isDeviceIdleDoze = pm?.isDeviceIdleMode ?: false,
      thermalStatusLabel = thermalLabel,
      displayResolution = resolution,
      displayRefreshRateHz = refreshRate,
      networkSummary = buildNetworkDetailSummary(cm, snapshot.networkStatus),
      dnsServers = dnsServers,
      wifiRssiDbm = wifiRssi,
      wifiLinkSpeedMbps = wifiSpeed,
      dataSaverStatus = dataSaverLabel,
      isDeviceSecureLockEnabled = km?.isDeviceSecure ?: false,
      permissions = collectPermissionReadiness(),
    )
  }

  fun collectPermissionReadiness(): PermissionReadiness {
    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    return PermissionReadiness(
      canWriteSystemSettings = Settings.System.canWrite(context),
      hasUsageStatsAccess = hasUsageStatsPermission(),
      hasDndPolicyAccess = nm?.isNotificationPolicyAccessGranted ?: false,
      isNotificationListenerEnabled = AssistantNotificationListenerService.isEnabledInSystem(context),
      isAccessibilityServiceEnabled = AssistantAccessibilityService.isEnabledInSystem(context),
      isIgnoringBatteryOptimizationsSelf =
        pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false,
    )
  }

  fun hasUsageStatsPermission(): Boolean {
    val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
    val mode =
      @Suppress("DEPRECATION")
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        appOps.unsafeCheckOpNoThrow(
          AppOpsManager.OPSTR_GET_USAGE_STATS,
          Process.myUid(),
          context.packageName,
        )
      } else {
        appOps.checkOpNoThrow(
          AppOpsManager.OPSTR_GET_USAGE_STATS,
          Process.myUid(),
          context.packageName,
        )
      }
    return mode == AppOpsManager.MODE_ALLOWED
  }

  fun readStorageBreakdown(): Map<String, Double> {
    val dataStat = runCatching { StatFs(Environment.getDataDirectory().path) }.getOrNull()
    val totalGb = dataStat?.let { it.totalBytes.toDouble() / (1024.0 * 1024.0 * 1024.0) } ?: 0.0
    val availGb = dataStat?.let { it.availableBytes.toDouble() / (1024.0 * 1024.0 * 1024.0) } ?: 0.0
    val appCacheMb =
      (directorySizeBytes(context.cacheDir) + directorySizeBytes(context.externalCacheDir)) /
        (1024.0 * 1024.0)
    val filesDirMb = directorySizeBytes(context.filesDir) / (1024.0 * 1024.0)
    return mapOf(
      "total_gb" to round2(totalGb),
      "available_gb" to round2(availGb),
      "used_gb" to round2((totalGb - availGb).coerceAtLeast(0.0)),
      "app_cache_mb" to round2(appCacheMb),
      "app_internal_files_mb" to round2(filesDirMb),
    )
  }

  private fun directorySizeBytes(dir: File?): Long {
    if (dir == null || !dir.exists()) return 0L
    if (dir.isFile) return dir.length()
    var total = 0L
    dir.listFiles()?.forEach { child ->
      total += if (child.isDirectory) directorySizeBytes(child) else child.length()
    }
    return total
  }

  private fun readExtendedBattery(): Pair<Double, Int> {
    val intent =
      context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        ?: return 0.0 to 0
    val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
    val voltageMv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
    return (tempTenths / 10.0) to voltageMv
  }

  private fun buildNetworkDetailSummary(cm: ConnectivityManager?, base: String): String {
    if (cm == null) return base
    val net = cm.activeNetwork ?: return base
    val caps = cm.getNetworkCapabilities(net) ?: return base
    val metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    val downMbps = caps.linkDownstreamBandwidthKbps / 1000
    return "$base (validated=$validated, metered=$metered, estDown=${downMbps}Mbps)"
  }

  private fun round2(value: Double): Double = Math.round(value * 100.0) / 100.0
}

class AppSecurityAuditAdapter(
  private val context: Context,
  private val appOperationsProvider: AppOperationsProvider,
  private val diagnosticsAdapter: DeviceDiagnosticsAdapter,
  private val profileDetector: DeviceProfileDetector,
) {
  private val pm: PackageManager = context.packageManager

  fun runAudit(protectedApps: List<String> = emptyList(), limit: Int = 60): SecurityAndUsageAuditReport {
    val protectedLower = protectedApps.map { it.trim().lowercase() }.filter { it.isNotBlank() }
    val launchables = appOperationsProvider.listLaunchableApps(limit = limit.coerceIn(10, 150))
    val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    val usageGranted = diagnosticsAdapter.hasUsageStatsPermission()
    val usageByPkg = if (usageGranted) read7DayUsageMinutes() else emptyMap()

    val audited =
      launchables.map { app ->
        val isProtected =
          protectedLower.any { p ->
            app.appName.lowercase().contains(p) || app.packageName.lowercase().contains(p)
          }
        val perms = readSensitivePermissions(app.packageName)
        val installer = readInstallerPackage(app.packageName)
        val sideloaded =
          installer !in KNOWN_SAFE_INSTALLERS && !isSystemApp(app.packageName)
        val unrestrictedBattery =
          powerManager?.isIgnoringBatteryOptimizations(app.packageName) ?: false
        val minutes = usageByPkg[app.packageName] ?: -1L
        AppSecurityAuditItem(
          appName = app.appName,
          packageName = app.packageName,
          installerPackage = installer,
          isSideloaded = sideloaded,
          highRiskPermissions = perms,
          ignoringBatteryOptimizations = unrestrictedBattery,
          foregroundMinutesLast7Days = minutes,
          isProtectedByUser = isProtected,
        )
      }

    val highPerm = audited.filter { it.highRiskPermissions.size >= 2 }.take(15)
    val sideloaded = audited.filter { it.isSideloaded }.take(15)
    val unrestricted =
      audited.filter { it.ignoringBatteryOptimizations && !it.isProtectedByUser }.take(15)
    val unused =
      if (usageGranted) {
        audited.filter { it.foregroundMinutesLast7Days == 0L && !it.isProtectedByUser }.take(15)
      } else {
        emptyList()
      }

    val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
    val admins = dpm?.activeAdmins?.map { it.flattenToShortString() }.orEmpty()

    val xiaomiFindings =
      DeviceProfileDetector.XIAOMI_PROMO_AND_SYSTEM_PACKAGES.mapNotNull { (pkg, desc) ->
        if (isPackageInstalled(pkg)) "$desc ($pkg)" else null
      }

    val honored = audited.filter { it.isProtectedByUser }.map { "${it.appName} (${it.packageName})" }

    return SecurityAndUsageAuditReport(
      usageStatsGranted = usageGranted,
      auditedLaunchableCount = audited.size,
      highPermissionApps = highPerm,
      sideloadedApps = sideloaded,
      unrestrictedBatteryApps = unrestricted,
      unusedAppsLast7Days = unused,
      activeDeviceAdmins = admins,
      xiaomiPromoFindings = xiaomiFindings,
      protectedAppsHonored = honored,
    )
  }

  private fun readSensitivePermissions(pkg: String): List<String> {
    val pkgInfo =
      runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
          pm.getPackageInfo(
            pkg,
            PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()),
          )
        } else {
          @Suppress("DEPRECATION")
          pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS)
        }
      }.getOrNull() ?: return emptyList()

    val requested = pkgInfo.requestedPermissions ?: return emptyList()
    val flags = pkgInfo.requestedPermissionsFlags
    val grantedSensitive = mutableListOf<String>()
    requested.forEachIndexed { index, perm ->
      val isGranted =
        flags == null || (flags.getOrNull(index) ?: 0) and android.content.pm.PackageInfo.REQUESTED_PERMISSION_GRANTED != 0
      if (isGranted && perm in SENSITIVE_PERMISSIONS) {
        grantedSensitive.add(SENSITIVE_PERMISSIONS[perm] ?: perm.substringAfterLast('.'))
      }
    }
    return grantedSensitive.distinct()
  }

  private fun readInstallerPackage(pkg: String): String =
    runCatching {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        pm.getInstallSourceInfo(pkg).installingPackageName ?: "unknown"
      } else {
        @Suppress("DEPRECATION")
        pm.getInstallerPackageName(pkg) ?: "unknown"
      }
    }.getOrDefault("unknown")

  private fun isSystemApp(pkg: String): Boolean =
    runCatching {
      val info =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
          pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
        } else {
          @Suppress("DEPRECATION")
          pm.getApplicationInfo(pkg, 0)
        }
      (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
    }.getOrDefault(false)

  private fun isPackageInstalled(pkg: String): Boolean =
    runCatching {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
      } else {
        @Suppress("DEPRECATION")
        pm.getPackageInfo(pkg, 0)
      }
      true
    }.getOrDefault(false)

  private fun read7DayUsageMinutes(): Map<String, Long> {
    val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
      ?: return emptyMap()
    val now = System.currentTimeMillis()
    val weekAgo = now - 7L * 24L * 60L * 60L * 1000L
    val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, weekAgo, now).orEmpty()
    val totals = mutableMapOf<String, Long>()
    for (item in stats) {
      totals[item.packageName] = (totals[item.packageName] ?: 0L) + (item.totalTimeInForeground / 60_000L)
    }
    return totals
  }

  companion object {
    private val KNOWN_SAFE_INSTALLERS =
      setOf(
        "com.android.vending",
        "com.google.android.feedback",
        "com.xiaomi.market",
        "com.xiaomi.mipicks",
        "com.sec.android.app.samsungapps",
        "com.android.packageinstaller",
      )

    private val SENSITIVE_PERMISSIONS =
      mapOf(
        Manifest.permission.CAMERA to "Camera",
        Manifest.permission.RECORD_AUDIO to "Microphone",
        Manifest.permission.ACCESS_FINE_LOCATION to "Precise Location",
        Manifest.permission.ACCESS_COARSE_LOCATION to "Approx Location",
        Manifest.permission.ACCESS_BACKGROUND_LOCATION to "Background Location",
        Manifest.permission.READ_CONTACTS to "Contacts",
        Manifest.permission.READ_SMS to "SMS",
        Manifest.permission.READ_CALL_LOG to "Call Log",
      )
  }
}

class DeviceSettingsControlAdapter(
  private val context: Context,
  private val settingsDataStore: SettingsDataStore,
) {
  private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

  fun captureAudioState(): AudioStateSnapshot {
    val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
      ?: return AudioStateSnapshot(0, 15, 0, 15, 0, 15, 0, 15, AudioManager.RINGER_MODE_NORMAL)
    return AudioStateSnapshot(
      mediaVolume = am.getStreamVolume(AudioManager.STREAM_MUSIC),
      mediaMax = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1),
      ringVolume = am.getStreamVolume(AudioManager.STREAM_RING),
      ringMax = am.getStreamMaxVolume(AudioManager.STREAM_RING).coerceAtLeast(1),
      notificationVolume = am.getStreamVolume(AudioManager.STREAM_NOTIFICATION),
      notificationMax = am.getStreamMaxVolume(AudioManager.STREAM_NOTIFICATION).coerceAtLeast(1),
      alarmVolume = am.getStreamVolume(AudioManager.STREAM_ALARM),
      alarmMax = am.getStreamMaxVolume(AudioManager.STREAM_ALARM).coerceAtLeast(1),
      ringerMode = am.ringerMode,
    )
  }

  fun captureAudioStateJson(): String = json.encodeToString(captureAudioState())

  fun setAudioVolume(stream: String, percent: Int? = null, ringerMode: String? = null): Result<Pair<AudioStateSnapshot, AudioStateSnapshot>> =
    runCatching {
      val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        ?: error("AudioManager unavailable.")
      val before = captureAudioState()
      if (!ringerMode.isNullOrBlank()) {
        val targetMode =
          when (ringerMode.trim().lowercase()) {
            "silent" -> AudioManager.RINGER_MODE_SILENT
            "vibrate" -> AudioManager.RINGER_MODE_VIBRATE
            "normal" -> AudioManager.RINGER_MODE_NORMAL
            else -> error("Invalid ringer_mode '$ringerMode'.")
          }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        if (targetMode == AudioManager.RINGER_MODE_SILENT &&
          nm?.isNotificationPolicyAccessGranted == false
        ) {
          error("Notification Policy (DND) access is required to switch into Silent mode cleanly.")
        }
        am.ringerMode = targetMode
      }
      if (percent != null) {
        val clampedPct = percent.coerceIn(0, 100)
        val targets =
          when (stream.trim().lowercase()) {
            "media", "music" -> listOf(AudioManager.STREAM_MUSIC)
            "ring" -> listOf(AudioManager.STREAM_RING)
            "notification", "notifications" -> listOf(AudioManager.STREAM_NOTIFICATION)
            "alarm" -> listOf(AudioManager.STREAM_ALARM)
            "all" ->
              listOf(
                AudioManager.STREAM_MUSIC,
                AudioManager.STREAM_RING,
                AudioManager.STREAM_NOTIFICATION,
                AudioManager.STREAM_ALARM,
              )
            else -> error("Unsupported audio stream '$stream'.")
          }
        for (streamType in targets) {
          val max = am.getStreamMaxVolume(streamType).coerceAtLeast(1)
          val targetIdx = Math.round((clampedPct / 100f) * max).coerceIn(0, max)
          am.setStreamVolume(streamType, targetIdx, 0)
        }
      }
      val after = captureAudioState()
      before to after
    }

  fun restoreAudioState(snapshotJson: String): Result<AudioStateSnapshot> = runCatching {
    val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
      ?: error("AudioManager unavailable.")
    val prev = json.decodeFromString<AudioStateSnapshot>(snapshotJson)
    runCatching { am.ringerMode = prev.ringerMode }
    am.setStreamVolume(AudioManager.STREAM_MUSIC, prev.mediaVolume.coerceIn(0, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)), 0)
    am.setStreamVolume(AudioManager.STREAM_RING, prev.ringVolume.coerceIn(0, am.getStreamMaxVolume(AudioManager.STREAM_RING)), 0)
    am.setStreamVolume(AudioManager.STREAM_NOTIFICATION, prev.notificationVolume.coerceIn(0, am.getStreamMaxVolume(AudioManager.STREAM_NOTIFICATION)), 0)
    am.setStreamVolume(AudioManager.STREAM_ALARM, prev.alarmVolume.coerceIn(0, am.getStreamMaxVolume(AudioManager.STREAM_ALARM)), 0)
    captureAudioState()
  }

  fun captureDisplayState(): DisplayStateSnapshot {
    val resolver = context.contentResolver
    return DisplayStateSnapshot(
      brightnessLevel = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 128),
      brightnessMode =
        Settings.System.getInt(
          resolver,
          Settings.System.SCREEN_BRIGHTNESS_MODE,
          Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
        ),
      screenTimeoutMs = Settings.System.getInt(resolver, Settings.System.SCREEN_OFF_TIMEOUT, 60_000),
      autoRotateEnabled = Settings.System.getInt(resolver, Settings.System.ACCELEROMETER_ROTATION, 1),
    )
  }

  fun captureDisplayStateJson(): String = json.encodeToString(captureDisplayState())

  fun applyDisplayPreference(
    brightnessPercent: Int? = null,
    autoBrightness: Boolean? = null,
    screenTimeoutSeconds: Int? = null,
    autoRotate: Boolean? = null,
  ): Result<Pair<DisplayStateSnapshot, DisplayStateSnapshot>> = runCatching {
    if (!Settings.System.canWrite(context)) {
      error("MODIFY_SYSTEM_SETTINGS permission (WRITE_SETTINGS) is not granted yet.")
    }
    val before = captureDisplayState()
    val resolver = context.contentResolver
    autoBrightness?.let { auto ->
      Settings.System.putInt(
        resolver,
        Settings.System.SCREEN_BRIGHTNESS_MODE,
        if (auto) Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
        else Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
      )
    }
    brightnessPercent?.let { pct ->
      if (autoBrightness == null) {
        Settings.System.putInt(
          resolver,
          Settings.System.SCREEN_BRIGHTNESS_MODE,
          Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
        )
      }
      val level = Math.round((pct.coerceIn(5, 100) / 100f) * 255f).coerceIn(10, 255)
      Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, level)
    }
    screenTimeoutSeconds?.let { sec ->
      val clampedMs = (sec.coerceIn(15, 600)) * 1000
      Settings.System.putInt(resolver, Settings.System.SCREEN_OFF_TIMEOUT, clampedMs)
    }
    autoRotate?.let { rotate ->
      Settings.System.putInt(
        resolver,
        Settings.System.ACCELEROMETER_ROTATION,
        if (rotate) 1 else 0,
      )
    }
    val after = captureDisplayState()
    before to after
  }

  fun restoreDisplayState(snapshotJson: String): Result<DisplayStateSnapshot> = runCatching {
    if (!Settings.System.canWrite(context)) {
      error("MODIFY_SYSTEM_SETTINGS permission is required to restore system display settings.")
    }
    val prev = json.decodeFromString<DisplayStateSnapshot>(snapshotJson)
    val resolver = context.contentResolver
    Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, prev.brightnessMode)
    Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, prev.brightnessLevel)
    Settings.System.putInt(resolver, Settings.System.SCREEN_OFF_TIMEOUT, prev.screenTimeoutMs)
    Settings.System.putInt(resolver, Settings.System.ACCELEROMETER_ROTATION, prev.autoRotateEnabled)
    captureDisplayState()
  }

  fun captureDndState(): DndStateSnapshot {
    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
    return DndStateSnapshot(
      interruptionFilter = nm?.currentInterruptionFilter ?: NotificationManager.INTERRUPTION_FILTER_ALL,
    )
  }

  fun captureDndStateJson(): String = json.encodeToString(captureDndState())

  fun setDoNotDisturb(enabled: Boolean, alarmsOnly: Boolean = true): Result<Pair<DndStateSnapshot, DndStateSnapshot>> =
    runCatching {
      val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        ?: error("NotificationManager unavailable.")
      if (!nm.isNotificationPolicyAccessGranted) {
        error("Do Not Disturb access (ACCESS_NOTIFICATION_POLICY) is not granted yet.")
      }
      val before = captureDndState()
      val filter =
        when {
          !enabled -> NotificationManager.INTERRUPTION_FILTER_ALL
          alarmsOnly -> NotificationManager.INTERRUPTION_FILTER_ALARMS
          else -> NotificationManager.INTERRUPTION_FILTER_PRIORITY
        }
      nm.setInterruptionFilter(filter)
      val after = captureDndState()
      before to after
    }

  fun restoreDndState(snapshotJson: String): Result<DndStateSnapshot> = runCatching {
    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
      ?: error("NotificationManager unavailable.")
    if (!nm.isNotificationPolicyAccessGranted) {
      error("Do Not Disturb access is required to restore notification interruption filter.")
    }
    val prev = json.decodeFromString<DndStateSnapshot>(snapshotJson)
    nm.setInterruptionFilter(prev.interruptionFilter)
    captureDndState()
  }

  suspend fun applyAppThemeMode(mode: ThemeMode): Pair<ThemeMode, ThemeMode> {
    val before = settingsDataStore.settingsFlow.first().themeMode
    settingsDataStore.setThemeMode(mode)
    val after = settingsDataStore.settingsFlow.first().themeMode
    return before to after
  }

  fun cleanSafeAppCache(excludedCategories: List<String> = listOf("photos", "videos", "documents", "audio")): CacheCleanupResult {
    var count = 0
    var bytes = 0L
    val cacheDirs = listOfNotNull(context.cacheDir, context.externalCacheDir)
    val protectedPrefixes = setOf("models", "gguf", "databases", "datastore")
    cacheDirs.forEach { root ->
      root.listFiles()?.forEach { child ->
        val nameLower = child.name.lowercase()
        if (protectedPrefixes.any { nameLower.contains(it) }) return@forEach
        val stats = deleteRecursivelyWithStats(child)
        count += stats.first
        bytes += stats.second
      }
    }
    return CacheCleanupResult(
      cleanedFilesCount = count,
      reclaimedBytes = bytes,
      excludedCategories = excludedCategories.ifEmpty { listOf("photos", "videos", "documents") },
      note = "Cleared application cache and temporary files only; personal photos, videos, downloads, and documents were untouched.",
    )
  }

  private fun deleteRecursivelyWithStats(file: File): Pair<Int, Long> {
    var filesCount = 0
    var totalBytes = 0L
    if (file.isDirectory) {
      file.listFiles()?.forEach { child ->
        val (c, b) = deleteRecursivelyWithStats(child)
        filesCount += c
        totalBytes += b
      }
      file.delete()
    } else {
      val len = file.length()
      if (file.delete()) {
        filesCount += 1
        totalBytes += len
      }
    }
    return filesCount to totalBytes
  }
}
