# Offline Chat

A complete, private, ChatGPT-style Android assistant powered by local **Gemma** (`Gemma`, `Gemma 2`, `Gemma 3`, `Gemma 4`, and compatible GGUF models) via **llama.cpp**, built natively in Kotlin and Jetpack Compose with a **Hybrid Offline / Online Tool Architecture**.

## Highlights

- **Local Gemma Brain Always**: All reasoning, conversation turns, memory retrieval, tool selection, and summarization execute locally on-device via `llama.cpp` (`Llamatik`). The app never swaps local inference for a cloud LLM.
- **Hybrid Offline / Online Modes**:
  - **Strict Offline Mode (Default)**: Core chat, documents, local notes, voice input/output, and device tools run with zero network calls and zero API keys.
  - **Hybrid Online Mode (Opt-In)**: When explicitly enabled and connected, the local Gemma agent can invoke TLS HTTPS web search (DuckDuckGo HTML + Wikipedia out of the box, or optional Brave / Tavily / Serper keys encrypted with Android Keystore), webpage extraction, in-page search, link following, multi-source topic research, public API JSON fetches, and SAF downloads.
- **ChatGPT-Style Interface**: Conversation screen, live Offline/Hybrid/No-Net status pill, searchable drawer, streaming Markdown (headings, lists, tables, inline code, syntax-highlighted copyable code blocks), edit & resend, regenerate, failed-turn retry, bookmarking, and theme/accent/text-size customization.
- **Complete Local & Web Agent Tools**: Permission-gated structured `<tool_call>` loop with math evaluation, local Notes CRUD + Notes UI, expanded device & sensor diagnostics, sandboxed internal workspace files + SAF folders, browser/sharesheet handoff, Low/Medium/High risk policies, mandatory confirmation for High-risk tools, emergency kill switch, and full audit log.
- **Persistent Room Memory, Notes & Personalities**: Categorized, searchable, editable local memory and local notes in Room (`v2` schema with `MIGRATION_1_2`) plus JSON import/export and custom assistant profiles.
- **Local Documents & Voice**: On-device extraction for TXT, MD, PDF (`PdfBox`), DOCX, HTML, XML, CSV/Markdown tables, JSON, source code, and images; local `SpeechRecognizer` input with editable preview and `TextToSpeech` playback with voice, speed, pitch, and auto-speak controls.

## Documentation

- [Architecture](docs/ARCHITECTURE.md)
- [Build Guide](docs/BUILD.md)
- [Installation Guide](docs/INSTALLATION.md)
- [Model Setup (Gemma GGUF)](docs/MODEL_SETUP.md)
- [Agent Tools Reference](docs/AGENT_TOOLS.md)
- [Permissions Audit](docs/PERMISSIONS.md)
- [Privacy & Security Architecture](docs/PRIVACY.md)
- [Testing Guide](docs/TESTING.md)
- [Troubleshooting](docs/TROUBLESHOOTING.md)
- [Contributing](CONTRIBUTING.md)
