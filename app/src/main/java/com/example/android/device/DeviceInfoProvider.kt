package com.example.android.device

import android.app.ActivityManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import kotlinx.serialization.Serializable
import java.text.DateFormat
import java.util.Date
import java.util.TimeZone

@Serializable
data class DeviceInfoSnapshot(
  val manufacturer: String,
  val model: String,
  val device: String,
  val androidVersion: String,
  val sdkInt: Int,
  val supportedAbis: List<String>,
  val localDateTime: String,
  val timeZoneId: String,
  val batteryPercent: Int,
  val isCharging: Boolean,
  val chargingSource: String,
  val batteryHealth: String,
  val availableRamMb: Long,
  val totalRamMb: Long,
  val lowMemory: Boolean,
  val storageTotalGb: Double,
  val storageAvailableGb: Double,
  val networkStatus: String,
  val wifiStatus: String,
  val bluetoothStatus: String,
  val volumeSummary: String,
  val screenBrightness: String,
)

@Serializable
data class SensorSummary(
  val name: String,
  val vendor: String,
  val type: Int,
)

class DeviceInfoProvider(private val context: Context) {

  fun getDeviceSnapshot(): DeviceInfoSnapshot {
    val (batteryPct, charging, source, health) = readBattery()
    val (availRam, totalRam, lowMem) = readMemory()
    val (totalStorageGb, availStorageGb) = readStorage()
    return DeviceInfoSnapshot(
      manufacturer = Build.MANUFACTURER,
      model = Build.MODEL,
      device = Build.DEVICE,
      androidVersion = Build.VERSION.RELEASE ?: "Unknown",
      sdkInt = Build.VERSION.SDK_INT,
      supportedAbis = Build.SUPPORTED_ABIS.toList(),
      localDateTime = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM).format(Date()),
      timeZoneId = TimeZone.getDefault().id,
      batteryPercent = batteryPct,
      isCharging = charging,
      chargingSource = source,
      batteryHealth = health,
      availableRamMb = availRam,
      totalRamMb = totalRam,
      lowMemory = lowMem,
      storageTotalGb = totalStorageGb,
      storageAvailableGb = availStorageGb,
      networkStatus = readNetworkStatus(),
      wifiStatus = readWifiStatus(),
      bluetoothStatus = readBluetoothStatus(),
      volumeSummary = readVolumeSummary(),
      screenBrightness = readScreenBrightness(),
    )
  }

  fun getAvailableSensors(limit: Int = 40): List<SensorSummary> {
    val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return emptyList()
    return sm.getSensorList(Sensor.TYPE_ALL).take(limit).map { s ->
      SensorSummary(name = s.name, vendor = s.vendor, type = s.type)
    }
  }

  private data class BatteryTuple(val pct: Int, val charging: Boolean, val source: String, val health: String)

  private fun readBattery(): BatteryTuple {
    val intent =
      context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        ?: return BatteryTuple(-1, false, "Unknown", "Unknown")
    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
    val pct = if (level >= 0) (level * 100) / scale else -1
    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
    val isCharging =
      status == BatteryManager.BATTERY_STATUS_CHARGING ||
        status == BatteryManager.BATTERY_STATUS_FULL
    val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
    val source =
      when (plugged) {
        BatteryManager.BATTERY_PLUGGED_AC -> "AC"
        BatteryManager.BATTERY_PLUGGED_USB -> "USB"
        BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
        else -> if (isCharging) "External" else "Battery"
      }
    val healthCode = intent.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN)
    val health =
      when (healthCode) {
        BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
        BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheat"
        BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
        BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over Voltage"
        BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
        BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "Failure"
        else -> "Unknown"
      }
    return BatteryTuple(pct, isCharging, source, health)
  }

  private fun readMemory(): Triple<Long, Long, Boolean> {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
      ?: return Triple(0L, 0L, false)
    val info = ActivityManager.MemoryInfo()
    am.getMemoryInfo(info)
    return Triple(
      info.availMem / (1024L * 1024L),
      info.totalMem / (1024L * 1024L),
      info.lowMemory,
    )
  }

  private fun readStorage(): Pair<Double, Double> {
    return runCatching {
      val stat = StatFs(Environment.getDataDirectory().path)
      val total = stat.totalBytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
      val avail = stat.availableBytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
      val totalRounded = Math.round(total * 100.0) / 100.0
      val availRounded = Math.round(avail * 100.0) / 100.0
      totalRounded to availRounded
    }.getOrDefault(0.0 to 0.0)
  }

  fun readNetworkStatus(): String {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
      ?: return "Unavailable"
    val network = cm.activeNetwork ?: return "Offline (no active network)"
    val caps = cm.getNetworkCapabilities(network) ?: return "Offline"
    return when {
      caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi connected"
      caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular connected"
      caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet connected"
      caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN active"
      else -> "Connected (other transport)"
    }
  }

  private fun readWifiStatus(): String {
    val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
      ?: return "Unknown"
    return runCatching {
      if (wm.isWifiEnabled) "Enabled" else "Disabled"
    }.getOrDefault("Unknown")
  }

  private fun readBluetoothStatus(): String {
    return runCatching {
      val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
      val adapter: BluetoothAdapter? = bm?.adapter
      when {
        adapter == null -> "No Bluetooth hardware"
        adapter.isEnabled -> "Enabled"
        else -> "Disabled"
      }
    }.getOrDefault("Restricted or unavailable")
  }

  private fun readVolumeSummary(): String {
    val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return "Unavailable"
    return runCatching {
      val media = am.getStreamVolume(AudioManager.STREAM_MUSIC)
      val mediaMax = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
      val ring = am.getStreamVolume(AudioManager.STREAM_RING)
      val ringMax = am.getStreamMaxVolume(AudioManager.STREAM_RING).coerceAtLeast(1)
      val alarm = am.getStreamVolume(AudioManager.STREAM_ALARM)
      val alarmMax = am.getStreamMaxVolume(AudioManager.STREAM_ALARM).coerceAtLeast(1)
      val ringerMode =
        when (am.ringerMode) {
          AudioManager.RINGER_MODE_SILENT -> "Silent"
          AudioManager.RINGER_MODE_VIBRATE -> "Vibrate"
          else -> "Normal"
        }
      "Media ${(media * 100) / mediaMax}%, Ring ${(ring * 100) / ringMax}%, Alarm ${(alarm * 100) / alarmMax}% (Mode: $ringerMode)"
    }.getOrDefault("Unavailable")
  }

  private fun readScreenBrightness(): String {
    return runCatching {
      val level = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, -1)
      val mode = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, -1)
      val modeLabel =
        if (mode == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC) "Auto" else "Manual"
      if (level < 0) "Unknown ($modeLabel)" else "${((level * 100) / 255).coerceIn(0, 100)}% ($level/255, $modeLabel)"
    }.getOrDefault("Unavailable")
  }
}
