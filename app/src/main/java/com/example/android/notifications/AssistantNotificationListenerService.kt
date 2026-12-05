package com.example.android.notifications

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.lang.ref.WeakReference

data class NotificationSummary(
  val packageName: String,
  val title: String,
  val textPreview: String,
  val postTime: Long,
)

/**
 * Optional Notification Listener Service.
 * Disabled by default until explicitly granted by the user in Android Notification Access settings.
 * Does NOT collect or persist notifications automatically.
 */
class AssistantNotificationListenerService : NotificationListenerService() {

  override fun onListenerConnected() {
    super.onListenerConnected()
    activeInstance = WeakReference(this)
  }

  override fun onListenerDisconnected() {
    activeInstance = null
    super.onListenerDisconnected()
  }

  override fun onNotificationPosted(sbn: StatusBarNotification?) {
    // Intentionally do not store or forward notifications passively.
  }

  companion object {
    @Volatile private var activeInstance: WeakReference<AssistantNotificationListenerService>? = null

    fun isEnabledInSystem(context: Context): Boolean {
      val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
        ?: return false
      val expected = ComponentName(context, AssistantNotificationListenerService::class.java).flattenToString()
      return flat.split(":").any { it.equals(expected, ignoreCase = true) }
    }

    fun readActiveSummaries(maxCount: Int = 10): Result<List<NotificationSummary>> = runCatching {
      val service = activeInstance?.get()
        ?: error("Notification Listener is not connected. Enable Notification Access in Agent Tools.")
      val active = service.activeNotifications ?: emptyArray()
      active
        .sortedByDescending { it.postTime }
        .take(maxCount)
        .map { sbn ->
          val extras = sbn.notification?.extras
          val title = extras?.getCharSequence("android.title")?.toString().orEmpty()
          val body = extras?.getCharSequence("android.text")?.toString().orEmpty().take(120)
          NotificationSummary(
            packageName = sbn.packageName,
            title = title,
            textPreview = body,
            postTime = sbn.postTime,
          )
        }
    }
  }
}
