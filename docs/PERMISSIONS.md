# Permissions Audit

Offline Chat follows least-privilege Android permissions and Google Play Developer Program policies.

## Manifest Permissions

1. `android.permission.INTERNET` — **Install-time normal permission**, strictly gated at application runtime: used **only** when the user disables **Strict Offline Mode** and enables **Online Web Tools** inside Settings, exclusively by `WebSearchService` for user-initiated or tool-confirmed HTTPS requests. Local Gemma inference and offline chat never send network traffic.
2. `android.permission.ACCESS_NETWORK_STATE` — **Normal install-time permission**. Used read-only by `ConnectivityMonitor` and `DeviceInfoProvider` to track Wi-Fi/Cellular/VPN/Metered/Offline status.
3. `android.permission.RECORD_AUDIO` — **Runtime dangerous permission**. Requested only when tapping the voice microphone icon.
4. `<queries>` (Launcher, Browser HTTP/HTTPS, TTS, RecognitionService) — Scoped package visibility instead of `QUERY_ALL_PACKAGES`.

## Zero-Permission System Pickers

- **Documents & GGUF Models**: Storage Access Framework (`OpenDocument`, `OpenMultipleDocuments`, `OpenDocumentTree`) instead of `READ_EXTERNAL_STORAGE`.
- **Images**: Android Photo Picker (`PickVisualMedia`) instead of `READ_MEDIA_IMAGES`.

## Optional Services (Disabled by Default)

- `AssistantNotificationListenerService` (`BIND_NOTIFICATION_LISTENER_SERVICE`): Disabled until enabled in Android Notification Access settings. Never passively logs notifications.
- `AssistantAccessibilityService` (`BIND_ACCESSIBILITY_SERVICE`): Disabled until enabled in Android Accessibility settings (`canRetrieveWindowContent="false"`).
