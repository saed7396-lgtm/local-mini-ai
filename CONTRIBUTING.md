# Contributing to Offline Chat

Thank you for helping improve Offline Chat!

## Core Principles

1. **Offline-First**: Never introduce cloud APIs, telemetry, analytics, or `INTERNET` permission requirements.
2. **Safety-First Agent Design**: All Android operations executed by the agent must go through `ToolRegistry`, `InputSanitizer`, `PermissionSafetyManager`, and `AgentController` with explicit risk classifications.
3. **Zero Mock Implementations**: Features must use real Android APIs, Room persistence, and `llama.cpp` inference.

## Development Workflow

1. Run unit and Robolectric tests locally:
   ```bash
   gradle :app:testDebugUnitTest
   ```
2. Build the debug APK:
   ```bash
   gradle :app:assembleDebug
   ```
3. Verify the merged manifest contains zero `INTERNET` permissions before opening a pull request.
