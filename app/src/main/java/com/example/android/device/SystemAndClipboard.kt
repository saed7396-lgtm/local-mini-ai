package com.example.android.device

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings
import com.example.agent.safety.InputSanitizer

class SystemSettingsLauncher(private val context: Context) {

  fun openSystemScreen(target: String, packageName: String? = null): Result<String> = runCatching {
    val normalized = target.trim().lowercase()
    val intent =
      when (normalized) {
        "settings", "main" -> Intent(Settings.ACTION_SETTINGS)
        "wifi", "wi-fi" -> Intent(Settings.ACTION_WIFI_SETTINGS)
        "wifi_panel" ->
          if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            Intent(Settings.Panel.ACTION_WIFI)
          } else {
            Intent(Settings.ACTION_WIFI_SETTINGS)
          }
        "internet_panel" ->
          if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
          } else {
            Intent(Settings.ACTION_WIRELESS_SETTINGS)
          }
        "volume_panel" ->
          if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            Intent(Settings.Panel.ACTION_VOLUME)
          } else {
            Intent(Settings.ACTION_SOUND_SETTINGS)
          }
        "bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
        "airplane_mode" -> Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)
        "mobile_network", "cellular" -> Intent(Settings.ACTION_NETWORK_OPERATOR_SETTINGS)
        "hotspot", "tethering", "wireless" -> Intent(Settings.ACTION_WIRELESS_SETTINGS)
        "vpn" -> Intent(Settings.ACTION_VPN_SETTINGS)
        "data_saver" ->
          if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
            Intent(Settings.ACTION_IGNORE_BACKGROUND_DATA_RESTRICTIONS_SETTINGS).apply {
              data = Uri.fromParts("package", packageName ?: context.packageName, null)
            }
          } else {
            Intent(Settings.ACTION_DATA_ROAMING_SETTINGS)
          }
        "display" -> Intent(Settings.ACTION_DISPLAY_SETTINGS)
        "sound" -> Intent(Settings.ACTION_SOUND_SETTINGS)
        "battery", "battery_saver" -> Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)
        "battery_optimization" -> Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        "usage_access" -> Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
        "write_settings" ->
          Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
          }
        "dnd_access", "do_not_disturb" -> Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
        "notifications" ->
          Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, packageName ?: context.packageName)
          }
        "all_notifications" -> Intent(Settings.ACTION_ALL_APPS_NOTIFICATION_SETTINGS)
        "app_settings", "this_app" ->
          Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName ?: context.packageName, null)
          }
        "storage" -> Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)
        "security" -> Intent(Settings.ACTION_SECURITY_SETTINGS)
        "privacy", "privacy_dashboard" -> Intent(Settings.ACTION_PRIVACY_SETTINGS)
        "location" -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
        "developer_options" -> Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
        "locale_display", "language" -> Intent(Settings.ACTION_LOCALE_SETTINGS)
        "notification_listener" -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        "accessibility" -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        "camera" -> Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
        "gallery", "photos" -> Intent(Intent.ACTION_VIEW).apply { type = "image/*" }
        "xiaomi_security_center" ->
          Intent().setClassName("com.miui.securitycenter", "com.miui.securityscan.MainActivity")
        "xiaomi_autostart" ->
          Intent().setClassName(
            "com.miui.securitycenter",
            "com.miui.permcenter.autostart.AutoStartManagementActivity",
          )
        "xiaomi_battery" ->
          Intent().setClassName(
            "com.miui.powerkeeper",
            "com.miui.powerkeeper.ui.HiddenAppsContainerManagementActivity",
          )
        "xiaomi_wallpaper_carousel", "xiaomi_glance" ->
          Intent().setClassName(
            "com.miui.android.fashiongallery",
            "com.miui.android.fashiongallery.setting.SettingActivity",
          )
        "xiaomi_additional_settings" ->
          Intent().setClassName(
            "com.android.settings",
            "com.android.settings.Settings\$AdditionalSettingsActivity",
          )
        else -> error("Unsupported settings screen '$target'.")
      }
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (intent.resolveActivity(context.packageManager) == null) {
      // Graceful fallback for OEM-specific intents
      if (normalized.startsWith("xiaomi_")) {
        val fallback = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (fallback.resolveActivity(context.packageManager) != null) {
          context.startActivity(fallback)
          return@runCatching "Xiaomi component '$normalized' is unavailable on this ROM; opened general Android Settings instead."
        }
      }
      error("No Android activity available to handle '$target'.")
    }
    context.startActivity(intent)
    "Opened $normalized screen."
  }

  fun requestAppUninstall(packageName: String): Result<String> = runCatching {
    require(packageName.isNotBlank() && packageName != context.packageName) {
      "Refusing invalid or self-referential uninstall package '$packageName'."
    }
    val intent =
      Intent(Intent.ACTION_DELETE).apply {
        data = Uri.fromParts("package", packageName, null)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    if (intent.resolveActivity(context.packageManager) == null) {
      error("No Android package installer available to handle uninstall.")
    }
    context.startActivity(intent)
    "Launched Android uninstall confirmation dialog for $packageName."
  }

  fun openUrlInBrowser(rawUrl: String): Result<String> = runCatching {
    val parsed = InputSanitizer.validatePublicWebUrl(rawUrl, allowHttp = true).getOrThrow()
    val intent =
      Intent(Intent.ACTION_VIEW, Uri.parse(parsed.toString())).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    if (intent.resolveActivity(context.packageManager) == null) {
      error("No browser app available to open URL.")
    }
    context.startActivity(intent)
    "Opened ${parsed.host} in browser."
  }

  fun shareTextViaSharesheet(text: String, title: String = "Share from Offline Chat"): Result<String> = runCatching {
    val clean = InputSanitizer.clampTextArgument(text, 16000)
    require(clean.isNotBlank()) { "Share text cannot be blank." }
    val sendIntent =
      Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, clean)
      }
    val chooser =
      Intent.createChooser(sendIntent, title).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    context.startActivity(chooser)
    "Opened Android Sharesheet."
  }
}

class ClipboardHelper(private val context: Context) {

  fun copyText(label: String, text: String): Result<String> = runCatching {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
      ?: error("Clipboard service unavailable.")
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    "Copied ${text.length} characters to clipboard."
  }

  fun readText(): Result<String> = runCatching {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
      ?: error("Clipboard service unavailable.")
    if (!cm.hasPrimaryClip()) {
      return@runCatching "(Clipboard is empty)"
    }
    val clip = cm.primaryClip
    val item = clip?.getItemAt(0)
    val text = item?.coerceToText(context)?.toString()
    if (text.isNullOrEmpty()) {
      "(Clipboard content unavailable; Android restricts background clipboard reads when the app is not focused.)"
    } else {
      text.take(4000)
    }
  }
}
