package com.example.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ConnectivityStatus(
  val isOnline: Boolean = false,
  val isValidatedInternet: Boolean = false,
  val isMetered: Boolean = false,
  val transportLabel: String = "Offline",
)

class ConnectivityMonitor(context: Context) {
  private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

  private val _status = MutableStateFlow(readCurrentStatus())
  val status: StateFlow<ConnectivityStatus> = _status.asStateFlow()

  private var callbackRegistered = false

  private val networkCallback =
    object : ConnectivityManager.NetworkCallback() {
      override fun onAvailable(network: Network) { refresh() }
      override fun onLost(network: Network) { refresh() }
      override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
        refresh()
      }
    }

  init {
    runCatching {
      cm?.registerDefaultNetworkCallback(networkCallback)
      callbackRegistered = true
    }
  }

  fun refresh(): ConnectivityStatus {
    val current = readCurrentStatus()
    _status.value = current
    return current
  }

  fun readCurrentStatus(): ConnectivityStatus {
    val manager = cm ?: return ConnectivityStatus(transportLabel = "Network service unavailable")
    val active = manager.activeNetwork ?: return ConnectivityStatus(transportLabel = "Offline")
    val caps = manager.getNetworkCapabilities(active) ?: return ConnectivityStatus(transportLabel = "Offline")

    val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    val isValidated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    val metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)

    val label =
      when {
        !hasInternet -> "No Internet"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
        else -> "Connected"
      }

    return ConnectivityStatus(
      isOnline = hasInternet,
      isValidatedInternet = hasInternet && isValidated,
      isMetered = metered,
      transportLabel = label,
    )
  }

  fun unregister() {
    if (callbackRegistered) {
      runCatching { cm?.unregisterNetworkCallback(networkCallback) }
      callbackRegistered = false
    }
  }
}
