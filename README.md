# ZUMS Offline AI for Android

**ZUMS** is an Android app for chatting with AI models locally on your device. It is built with Kotlin and Jetpack Compose and uses llama.cpp through Llamatik to run compatible GGUF models, including Gemma.

The goal is simple: give people a useful AI chat experience that can work without sending their conversations to a cloud AI service.

- **App:** ZUMS
- **Platform:** Android 8.0 (API 26) and newer
- **AI runtime:** llama.cpp via Llamatik
- **Model format:** Compatible GGUF models
- **License:** Apache License 2.0

## Get ZUMS

Download the latest APK from the [GitHub Releases page](https://github.com/saed7396-lgtm/local-mini-ai/releases).

To install:
1. Download `app-release.apk` from the latest release.
2. Open the downloaded APK on your Android device.
3. Allow installation from that source if Android asks.
4. Open ZUMS and follow the in-app model setup instructions.

**Note:** ZUMS does not bundle a large language model in the APK. You need to obtain and import a compatible GGUF model separately. Model size and device requirements vary.

## What it does

- **On-device AI chat:** Run compatible local GGUF models through llama.cpp.
- **Offline-first use:** Core chat and local features are designed to work without a network connection.
- **Optional online tools:** Network-based tools are opt-in; they are separate from local model inference.
- **Chat interface:** Streaming responses, Markdown rendering, conversation management, themes and text-size customization.
- **Local memory and notes:** Store searchable conversation memory and notes on the device.
- **Documents and voice:** Work with supported local document formats and Android speech input/text-to-speech.
- **Device tools:** Permission-gated Android tools with confirmation for higher-risk actions.

Feature availability depends on the app version, Android version, permissions, model and device hardware.

## Model setup

ZUMS uses GGUF model files. You must download a model that is compatible with the app's llama.cpp runtime and your device. Larger models need more storage and memory and may run slowly or fail to load on devices with insufficient resources.

See the [Model Setup guide](docs/MODEL_SETUP.md).

## Documentation

- [Architecture](docs/ARCHITECTURE.md)
- [Build Guide](docs/BUILD.md)
- [Installation Guide](docs/INSTALLATION.md)
- [Model Setup](docs/MODEL_SETUP.md)
- [Agent Tools Reference](docs/AGENT_TOOLS.md)
- [Permissions Audit](docs/PERMISSIONS.md)
- [Privacy & Security](docs/PRIVACY.md)
- [Testing Guide](docs/TESTING.md)
- [Troubleshooting](docs/TROUBLESHOOTING.md)
- [Contributing](CONTRIBUTING.md)

## Build from source

This repository contains the Android source code. To build locally, use the included Gradle wrapper and follow the [Build Guide](docs/BUILD.md).

## Contributing

Issues, bug reports and improvements are welcome. Please read [CONTRIBUTING.md](CONTRIBUTING.md) before opening a pull request.

## Privacy and network use

Local model inference runs on the device. If you enable optional online tools, those tools require network access and may contact the services described in the app's documentation. Review the [Privacy & Security documentation](docs/PRIVACY.md) before enabling them.

## License

ZUMS is distributed under the [Apache License 2.0](LICENSE).
