package com.example.android.applications

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import kotlinx.serialization.Serializable

@Serializable
data class InstalledAppInfo(
  val appName: String,
  val packageName: String,
  val versionName: String,
  val isLaunchable: Boolean,
)

class AppOperationsProvider(private val context: Context) {

  private val pm: PackageManager = context.packageManager

  fun listLaunchableApps(limit: Int = 50): List<InstalledAppInfo> {
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val resolveInfos =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
      } else {
        @Suppress("DEPRECATION")
        pm.queryIntentActivities(intent, 0)
      }

    return resolveInfos
      .mapNotNull { info ->
        val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
        val label = info.loadLabel(pm).toString().ifBlank { pkg }
        val version =
          runCatching { getPackageVersion(pkg) }.getOrDefault("unknown")
        InstalledAppInfo(
          appName = label,
          packageName = pkg,
          versionName = version,
          isLaunchable = true,
        )
      }
      .distinctBy { it.packageName }
      .sortedBy { it.appName.lowercase() }
      .take(limit)
  }

  fun searchApps(query: String): List<InstalledAppInfo> {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return emptyList()
    return listLaunchableApps(limit = 200).filter {
      it.appName.lowercase().contains(q) || it.packageName.lowercase().contains(q)
    }
  }

  fun getAppInfo(packageOrName: String): InstalledAppInfo? {
    val apps = listLaunchableApps(limit = 300)
    val exactPkg = apps.firstOrNull { it.packageName.equals(packageOrName, ignoreCase = true) }
    if (exactPkg != null) return exactPkg
    val exactName = apps.firstOrNull { it.appName.equals(packageOrName, ignoreCase = true) }
    if (exactName != null) return exactName

    // Also check direct package query if declared/visible
    return runCatching {
      val appInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
          pm.getApplicationInfo(packageOrName, PackageManager.ApplicationInfoFlags.of(0))
        } else {
          @Suppress("DEPRECATION")
          pm.getApplicationInfo(packageOrName, 0)
        }
      val label = pm.getApplicationLabel(appInfo).toString()
      val launchable = pm.getLaunchIntentForPackage(packageOrName) != null
      InstalledAppInfo(
        appName = label,
        packageName = packageOrName,
        versionName = getPackageVersion(packageOrName),
        isLaunchable = launchable,
      )
    }.getOrNull()
  }

  fun openApp(packageOrName: String): Result<String> = runCatching {
    val target =
      getAppInfo(packageOrName)
        ?: searchApps(packageOrName).firstOrNull()
        ?: error("Application '$packageOrName' was not found among launchable apps.")
    val launchIntent =
      pm.getLaunchIntentForPackage(target.packageName)
        ?: error("Application '${target.appName}' does not expose a launcher activity.")
    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(launchIntent)
    "Launched ${target.appName} (${target.packageName})."
  }

  fun openAppSettings(packageName: String): Result<String> = runCatching {
    val intent =
      Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", packageName, null)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    context.startActivity(intent)
    "Opened system app settings for $packageName."
  }

  private fun getPackageVersion(pkg: String): String {
    val pkgInfo =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
      } else {
        @Suppress("DEPRECATION")
        pm.getPackageInfo(pkg, 0)
      }
    return pkgInfo.versionName ?: "unknown"
  }
}
