# Privacy & Security Architecture

- **Offline-First Guarantee**: Local Gemma (`llama.cpp`) performs all reasoning on-device. Core chat, documents, local notes, memories, and local device tools never require network access or API keys.
- **Strict Offline Verification Lock**: By default, `strictOfflineMode = true` and `onlineToolsEnabled = false`, hard-blocking all online tools inside `PermissionSafetyManager` and excluding them from Gemma's prompt catalog.
- **SSRF & HTTPS Enforcement**: `InputSanitizer.validatePublicWebUrl` and `WebSearchService`'s OkHttp network interceptor block `http://`, `file://`, `javascript:`, `localhost`, loopback (`127.0.0.1`, `::1`), link-local (`169.254.*`), and RFC1918/private IP ranges (`10.*`, `192.168.*`, `172.16-31.*`) across both initial URLs and HTTP redirects.
- **Encrypted API Keys**: Optional third-party search keys (Brave, Tavily, Serper) are stored locally using **Android Keystore AES-256-GCM** encryption (`SecureKeyStore`) and are never logged.
- **Prompt Injection Defense**: `PromptBuilder` isolates system instructions, strips dangerous model delimiter tokens (`<start_of_turn>`, `<end_of_turn>`, `<|im_start|>`, `<tool_call>`), and fences documents (`[UNTRUSTED_DOCUMENT_DATA]`) and web/tool outputs (`[UNTRUSTED_WEB_CONTENT]` / `[TOOL_OUTPUT_DATA]`).
- **No Cloud Backup**: `android:allowBackup="false"` plus explicit exclusions in `backup_rules.xml` and `data_extraction_rules.xml`.
- **Emergency Kill Switch**: Users can immediately halt all agent tool execution from **Agent & Permissions**.
