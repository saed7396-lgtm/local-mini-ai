package com.example.android.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import java.lang.ref.WeakReference

/**
 * Optional Accessibility Service.
 * Disabled by default. Strictly performs explicit user-authorized global navigation actions.
 * Never captures passwords, window text, or bypasses security dialogs.
 */
class AssistantAccessibilityService : AccessibilityService() {

  override fun onServiceConnected() {
    super.onServiceConnected()
    activeInstance = WeakReference(this)
  }

  override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    // No passive event harvesting
  }

  override fun onInterrupt() {
    // No-op
  }

  override fun onDestroy() {
    activeInstance = null
    super.onDestroy()
  }

  companion object {
    @Volatile private var activeInstance: WeakReference<AssistantAccessibilityService>? = null

    fun isEnabledInSystem(context: Context): Boolean {
      val enabled =
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
          ?: return false
      val expected = ComponentName(context, AssistantAccessibilityService::class.java).flattenToString()
      return enabled.split(":").any { it.equals(expected, ignoreCase = true) }
    }

    fun performSafeGlobalAction(actionName: String): Result<String> = runCatching {
      val service = activeInstance?.get()
        ?: error("Optional Accessibility Service is disabled. Enable it in Android Accessibility settings if needed.")
      val actionId =
        when (actionName.trim().lowercase()) {
          "back" -> GLOBAL_ACTION_BACK
          "home" -> GLOBAL_ACTION_HOME
          "recents" -> GLOBAL_ACTION_RECENTS
          else -> error("Unsupported accessibility navigation action '$actionName'. Allowed: back, home, recents.")
        }
      val ok = service.performGlobalAction(actionId)
      if (!ok) error("Android rejected global action '$actionName'.")
      "Performed navigation action: $actionName."
    }
  }
}
