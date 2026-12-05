package com.example.devicecontrol.oem

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.serialization.Serializable

@Serializable
data class DeviceOemProfile(
  val manufacturer: String,
  val brand: String,
  val model: String,
  val androidRelease: String,
  val sdkInt: Int,
  val securityPatch: String,
  val isXiaomiFamily: Boolean,
  val osFlavour: String,
  val miuiOrHyperOsVersion: String,
  val detectedLockscreenContentPackages: List<String>,
  val availableXiaomiModules: List<String>,
)

class DeviceProfileDetector(private val context: Context) {

  fun detectProfile(): DeviceOemProfile {
    val manufacturer = Build.MANUFACTURER.orEmpty()
    val brand = Build.BRAND.orEmpty()
    val model = Build.MODEL.orEmpty()
    val mLower = manufacturer.lowercase()
    val bLower = brand.lowercase()

    val isXiaomi =
      mLower.contains("xiaomi") ||
        mLower.contains("redmi") ||
        mLower.contains("poco") ||
        bLower.contains("xiaomi") ||
        bLower.contains("redmi") ||
        bLower.contains("poco")

    val miuiName = readSystemProperty("ro.miui.ui.version.name")
    val hyperOsVersion = readSystemProperty("ro.mi.os.version.name")
    val osVersion =
      listOf(hyperOsVersion, miuiName)
        .filter { it.isNotBlank() }
        .distinct()
        .joinToString(" / ")

    val flavour =
      when {
        hyperOsVersion.isNotBlank() || osVersion.contains("OS", ignoreCase = true) -> "Xiaomi HyperOS"
        isXiaomi && miuiName.isNotBlank() -> "Xiaomi MIUI"
        isXiaomi -> "Xiaomi Android"
        mLower.contains("google") -> "Pixel Android"
        mLower.contains("samsung") -> "Samsung One UI"
        mLower.contains("oneplus") -> "OxygenOS"
        else -> "Standard Android"
      }

    val securityPatch = Build.VERSION.SECURITY_PATCH ?: "Unknown"
    val lockscreenPkgs =
      LOCKSCREEN_STORY_PACKAGES.filter { isPackageInstalled(it) }
    val xiaomiModules =
      if (isXiaomi || hasPackage("com.miui.securitycenter")) {
        discoverAvailableXiaomiModules()
      } else {
        emptyList()
      }

    return DeviceOemProfile(
      manufacturer = manufacturer,
      brand = brand,
      model = model,
      androidRelease = Build.VERSION.RELEASE ?: "Unknown",
      sdkInt = Build.VERSION.SDK_INT,
      securityPatch = securityPatch,
      isXiaomiFamily = isXiaomi || xiaomiModules.isNotEmpty(),
      osFlavour = flavour,
      miuiOrHyperOsVersion = osVersion,
      detectedLockscreenContentPackages = lockscreenPkgs,
      availableXiaomiModules = xiaomiModules,
    )
  }

  private fun discoverAvailableXiaomiModules(): List<String> {
    val found = mutableListOf<String>()
    XIAOMI_COMPONENT_CANDIDATES.forEach { (label, pkg, cls) ->
      val intent = Intent().setClassName(pkg, cls)
      if (isIntentResolvable(intent) || hasPackage(pkg)) {
        found.add(label)
      }
    }
    return found.distinct()
  }

  fun isIntentResolvable(intent: Intent): Boolean {
    val pm = context.packageManager
    val resolved =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        pm.resolveActivity(intent, PackageManager.ResolveInfoFlags.of(0))
      } else {
        @Suppress("DEPRECATION")
        pm.resolveActivity(intent, 0)
      }
    return resolved != null
  }

  private fun isPackageInstalled(pkg: String): Boolean = hasPackage(pkg)

  private fun hasPackage(pkg: String): Boolean =
    runCatching {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        context.packageManager.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
      } else {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(pkg, 0)
      }
      true
    }.getOrDefault(false)

  private fun readSystemProperty(key: String): String =
    runCatching {
      val cls = Class.forName("android.os.SystemProperties")
      val getMethod = cls.getMethod("get", String::class.java, String::class.java)
      (getMethod.invoke(null, key, "") as? String).orEmpty().trim()
    }.getOrDefault("")

  companion object {
    val LOCKSCREEN_STORY_PACKAGES =
      listOf(
        "com.miui.android.fashiongallery", // Mi Wallpaper Carousel / Glance
        "com.glance.internet",
        "com.glance.lockscreenM",
        "com.mi.globalminusscreen",
      )

    val XIAOMI_PROMO_AND_SYSTEM_PACKAGES =
      listOf(
        "com.miui.msa.global" to "MIUI System Ads (msa)",
        "com.miui.analytics" to "MIUI Analytics",
        "com.miui.android.fashiongallery" to "Wallpaper Carousel / Lock Screen Stories",
        "com.glance.internet" to "Glance Lock Screen Stories",
        "com.xiaomi.mipicks" to "GetApps Store Notifications",
        "com.miui.daemon" to "MIUI System Daemon",
      )

    val XIAOMI_COMPONENT_CANDIDATES =
      listOf(
        Triple("Security Center", "com.miui.securitycenter", "com.miui.securityscan.MainActivity"),
        Triple("Autostart Management", "com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
        Triple("Battery & Performance", "com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsContainerManagementActivity"),
        Triple("Permission Manager", "com.miui.securitycenter", "com.miui.permcenter.MainAcitivty"),
        Triple("Game Turbo", "com.miui.securitycenter", "com.miui.gamebooster.ui.GameBoosterMainActivity"),
        Triple("Wallpaper Carousel / Lock Screen", "com.miui.android.fashiongallery", "com.miui.android.fashiongallery.setting.SettingActivity"),
        Triple("Memory Extension / Additional Settings", "com.android.settings", "com.android.settings.Settings\$AdditionalSettingsActivity"),
      )
  }
}
