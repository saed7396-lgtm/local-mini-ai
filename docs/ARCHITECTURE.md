# Architecture

Offline Chat follows **MVVM with clean modular boundaries** in Kotlin and Jetpack Compose, keeping **local Gemma GGUF inference (`llama.cpp`)** as the sole reasoning brain across both Offline and Hybrid modes.

## Package Structure

- `com.example.core.model`: Domain models (`Conversation`, `ChatMessage`, `MemoryItem`, `NoteItem`, `Personality`, `LocalModelInfo`, `InferenceParams`, `AppSettings`, `SearchProviderOption`, `AgentActionLog`).
- `com.example.data.database`: Room database (`OfflineChatDatabase` v2 with explicit `MIGRATION_1_2`), entities (`conversations`, `messages`, `memories`, `notes`, `personalities`, `local_models`, `tool_configs`, `agent_action_logs`, `authorized_folders`), and `@Upsert`-safe DAOs.
- `com.example.data.preferences`: DataStore Preferences (`SettingsDataStore`) + Android Keystore AES-256-GCM encrypted API key storage (`SecureKeyStore`).
- `com.example.data.repositories`: `ChatRepository`, `MemoryRepository`, `NotesRepository`, `PersonalityRepository`, `ModelRepository`, `AgentRepository`.
- `com.example.ai`:
  - `inference/GgufInspector.kt`: Binary GGUF v1-v4 header & metadata parser supporting `gemma`, `gemma2`, `gemma3`, `gemma4`, and compatible architectures.
  - `inference/LocalLlmEngine.kt`: `LlamatikLlmEngine` wrapping `LlamaBridge` (`llama.cpp` native JNI) with streaming token Flow, cancellation, and RAM stats.
  - `prompts/PromptBuilder.kt`: Gemma/ChatML prompt builder with untrusted content fencing (`[UNTRUSTED_WEB_CONTENT]`, `[UNTRUSTED_DOCUMENT_DATA]`), citation guidance, memory retrieval injection, and history summarization.
- `com.example.network`:
  - `ConnectivityMonitor.kt`: Reactive `ConnectivityManager.NetworkCallback` `StateFlow<ConnectivityStatus>`.
  - `HtmlContentExtractor.kt`: HTML sanitization, entity decoding, safe HTTPS link resolution, and in-page search.
  - `WebSearchService.kt`: Modern TLS OkHttp client with SSRF network interceptor, DuckDuckGo + Wikipedia free search, optional Brave/Tavily/Serper search, webpage fetch, link following, multi-source research, and SAF file downloads.
- `com.example.agent`:
  - `controller/AgentController.kt`: Multi-step `<tool_call>` parser, validator, per-tool timeout guard, loop breaker, and confirmation bridge (`MAX_TOOL_STEPS = 8`).
  - `tools/ToolRegistry.kt` & `tools/MathEvaluator.kt`: Offline/online tool schemas, `allowOnlineTools` catalog filtering, and safe recursive-descent math evaluator.
  - `permissions/PermissionSafetyManager.kt`: Enforces master switch, emergency kill switch, strict offline lock, live connectivity checks, and Low/Medium/High risk policies.
  - `safety/InputSanitizer.kt`: Path traversal, filename, URI scheme, HTTPS/SSRF, and prompt-injection delimiter sanitization.
- `com.example.android`: `DeviceInfoProvider`, `AppOperationsProvider`, `SafeFileOperationsProvider` (SAF + sandboxed workspace), `SystemAndClipboard`, `AssistantNotificationListenerService`, `AssistantAccessibilityService`.
- `com.example.documents`: `LocalDocumentProcessor` (TXT, MD, PDF, DOCX, HTML, XML, CSV/Markdown tables, JSON, code, images) and `DocumentChunkRetriever`.
- `com.example.voice`: `VoiceInputManager` and `VoiceOutputManager` (rate + pitch + auto-speak).
- `com.example.ui`: Material 3 Jetpack Compose screens (`ChatScreen`, `NotesScreen`, `ModelsScreen`, `MemoryScreen`, `PersonalitiesScreen`, `AgentToolsScreen`, `SettingsScreen`) and type-safe Navigation Compose graph.
