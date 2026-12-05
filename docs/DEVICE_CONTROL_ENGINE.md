# Offline Chat — Dynamic Android Device Control Prompt Engine

## Overview

The **Dynamic Android Device Control Prompt Engine** turns natural-language requests (for example, *"Make my phone faster without deleting my pictures"*, *"Save battery when I sleep"*, or *"Stop those annoying stories on my lock screen"*) into structured, validated, risk-classified JSON execution plans (`DeviceControlPlan`) powered locally by Gemma / GGUF inference, a multi-domain Android Command Library, and automatic tool discovery.

No arbitrary shell, root, or ADB commands are ever executed. Every step executes exclusively through typed, verified Android SDK adapters.

---

## Architecture

| Layer | Responsibility | Key Components |
| --- | --- | --- |
| **OEM & Profile Detection** | Detects Xiaomi/Redmi/POCO MIUI & HyperOS flavours, security patch level, lock-screen content packages (`Glance`, `Wallpaper Carousel`), and resolvable OEM activities. | `DeviceProfileDetector` |
| **Prompt & Planning Engine** | Parses constraints (`protectedApps`, `excludedCategories`, sleep/night profiles, undo intents), enforces Level 4 security guard, runs local Gemma JSON generation or automatic tool discovery, and validates schemas. | `DeviceControlPromptEngine`, `DeviceControlCommandLibrary`, `RequestContextParser` |
| **Validated Android Adapters** | Executes hardware/system inspections and reversible mutations via public Android APIs (`UsageStatsManager`, `BatteryManager`, `PowerManager`, `AudioManager`, `Settings.System`, `NotificationManager`, `ConnectivityManager`, `WifiManager`, `DevicePolicyManager`). | `DeviceDiagnosticsAdapter`, `AppSecurityAuditAdapter`, `DeviceSettingsControlAdapter`, `SystemSettingsLauncher` |
| **Execution & Rollback Engine** | Captures pre-change JSON snapshots, performs live post-change verification, persists full audit records in Room, saves reusable verified templates, and reverses changes cleanly. | `DeviceControlExecutor`, `DeviceControlRepository` |
| **Background Agent** | Runs approved Level 0–2 background optimization/diagnostic plans asynchronously with progress updates, cancellation, and retries while blocking unconfirmed Level 3 tasks. | `DeviceControlWorker` (WorkManager) |
| **Chat & Dedicated UI** | Accessible both conversationally via `ToolRegistry` (`plan_and_execute_device_control`, `undo_device_operation`, etc.) and visually via the **Device Control Agent** screen. | `DeviceControlToolRegistrar`, `DeviceControlScreen`, `DeviceControlViewModel` |

---

## Structured JSON Execution Plan Schema (`DeviceControlPlan`)

Every generated plan conforms strictly to:
- `planId` & `sessionId`: Correlation identifiers for grouped rollback (`undoLastOptimizationSession`).
- `originalRequest`, `intent`, `intentSummary`, `domain`
- `riskLevel` (`0..4`) & `requiresConfirmation` (`Boolean`)
- `protectedApps`: User-excluded apps (e.g., WhatsApp, Telegram) never targeted by restrictions/removals.
- `excludedCategories`: Personal data categories (photos, videos, documents) preserved during cleanup.
- `requiredPermissions`, `requiredDeviceInfo`, `requiredTools`
- `operations[]`: Ordered `PlannedDeviceOperation` steps specifying `tool`, `action`, `parameters`, `verification`, `rollbackTool`, and `rollbackParameters`.
- `expectedResult`, `verificationProcedure`, `rollbackAvailable`, `rollbackProcedure`.

---

## Risk Classification Levels (0–4)

| Level | Classification | Behavior |
| --- | --- | --- |
| **0** | Read Only | Diagnostics, hardware info, battery/storage/network stats, app permission & usage audits. Executes immediately without prompts. |
| **1** | Safe | Opening Android Settings screens, quick panels (`wifi_panel`, `volume_panel`), or Xiaomi/MIUI controller screens. |
| **2** | Reversible | Audio volume/ringer adjustments, display brightness/timeout/dark mode, Do Not Disturb, and app cache clearing (personal media excluded). Always records pre-change JSON snapshots. |
| **3** | Sensitive / Destructive | App uninstall prompts (`ACTION_DELETE`) or destructive file actions. **Strictly requires explicit user confirmation**; blocked in silent background workers unless explicitly confirmed. |
| **4** | Prohibited | Rooting, bootloader unlocking, lock-screen/FRP bypass, disabling Play Protect, covert surveillance, or arbitrary shell injection. **Always blocked.** |

---

## Rollback & Verification Guarantees

1. **Snapshot Capture**: Before executing `adjust_device_volume`, `set_display_preference`, or `set_do_not_disturb`, `DeviceControlExecutor` captures live pre-change JSON (`previousValueJson`).
2. **Post-Execution Verification**: Immediately after applying a change, live Android system state is re-read to verify the update applied accurately (`verified = true/false`).
3. **Post-Rollback Verification**: `undo_device_operation`, `undoLastOperation()`, `undoLastOptimizationSession()`, `restoreBatterySettings()`, and `restoreNotificationSettings()` reverse steps in reverse chronological order and re-read Android system state before setting `rolledBack = true`.
4. **Database Durability**: Stored in Room (`OfflineChatDatabase` v3, tables `device_control_operations` and `learned_plan_templates` via `MIGRATION_2_3`).

---

## Google Play Policy & Permission Hygiene

- Never requests `QUERY_ALL_PACKAGES` or `MANAGE_EXTERNAL_STORAGE`. Uses launcher query visibility and Storage Access Framework (SAF) for user folders.
- Optional permissions (`WRITE_SETTINGS`, `PACKAGE_USAGE_STATS`, `ACCESS_NOTIFICATION_POLICY`) are checked at runtime cleanly (`PermissionReadiness`); if absent, the engine reports clearly and launches the exact system permission screen rather than crashing.
- Uninstall actions always delegate to Android's user-facing `Intent.ACTION_DELETE` installer confirmation dialog.
