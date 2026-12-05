# Build Guide

## Prerequisites

- JDK 17+
- Android SDK (`compileSdk 36`, `minSdk 26`, `targetSdk 36`)
- Gradle 9.x (`gradle` or `./gradlew`)

## Debug Build

```bash
gradle :app:assembleDebug
```
Output APK: `app/build/outputs/apk/debug/app-debug.apk`

## Lint & Verification

```bash
gradle :app:lintDebug
gradle :app:testDebugUnitTest
```

## Release Build & Signing

Release builds use `signingConfigs.release` configured via environment variables (`KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`) so signing keys are never committed to Git.

```bash
export KEYSTORE_PATH=/path/to/upload-keystore.jks
export STORE_PASSWORD=your_store_password
export KEY_PASSWORD=your_key_password
gradle :app:assembleRelease
```

Output APK: `app/build/outputs/apk/release/app-release.apk`
