# Installation Guide

## Installing the APK

1. Download or build `app-debug.apk` (or signed `app-release.apk`).
2. Transfer the APK to an Android 8.0+ (`arm64-v8a` recommended) device.
3. Allow installation from your file manager or run:
   ```bash
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```
4. Launch **Offline Chat** from your home screen.
5. Follow [MODEL_SETUP.md](MODEL_SETUP.md) to import your first local Gemma `.gguf` model.
