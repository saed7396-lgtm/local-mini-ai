# Testing Guide

Offline Chat includes automated JVM unit tests, Room v2 database tests, mocked OkHttp network/search tests, and Robolectric Jetpack Compose UI tests.

## Running All Tests & Lint

```bash
gradle :app:testDebugUnitTest
gradle :app:lintDebug
```

## Covered Test Suites

- `MathEvaluatorTest`: Arithmetic precedence, parentheses, unary ops, exponents, scientific functions, constants, and division-by-zero rejection.
- `InputSanitizerAndWebExtractorTest`: HTTPS enforcement, SSRF private/loopback IP blocking, prompt-injection token stripping, HTML script/style stripping, safe link resolution, and in-page search.
- `WebToolsAndNetworkTest`: Mocked `OkHttpClient` tests for DuckDuckGo + Wikipedia search parsing, Brave API key lookup via `SecureKeyStore`, link following, multi-source `researchTopic()` conflict detection, and HTTP error handling.
- `NotesAndSettingsTest`: Room v2 `NotesRepository` CRUD + search, `SettingsDataStore` hybrid/voice persistence, `SecureKeyStore` lifecycle, and CSV table extraction.
- `AgentControllerTest`: Structured `<tool_call>` parsing, SSRF/path-traversal rejection, `calculate_math`, `create_note`/`read_note`, catalog filtering (`allowOnlineTools`), offline network blocking, and high-risk denial.
- `PermissionSafetyManagerTest`: Master switch, emergency kill switch, strict offline lock, offline network denial, and Low/Medium/High risk policy enforcement.
- `PromptBuilderTest`: Gemma template formatting, untrusted web/document fencing, and history summarization.
- `GgufInspectorTest`: Binary GGUF header parsing (`gemma2`, `gemma4`) and invalid header rejection.
- `DocumentChunkerTest`: Chunk retrieval and DOCX XML extraction.
- `MemoryAndConversationDbTest`: Room persistence for conversations, messages, search, archive/restore, memory retrieval, and JSON export/import.
- `OfflineChatUiTest`: Robolectric Compose tests for `connectivity_mode_pill`, failed-message `retry_failed_button`, `Online HTTPS` confirmation dialog badge, and drawer navigation (`nav_notes`, `nav_settings`).
