# Agent Tools Reference

When **Agent Tools** are enabled, local Gemma communicates with Android and optional HTTPS web tools via a structured `<tool_call>` JSON protocol mediated by `AgentController` and `PermissionSafetyManager`. Online tools are excluded from Gemma's prompt catalog and blocked at runtime whenever **Strict Offline Mode** is active or network connectivity is unavailable.

## Offline Local Tools

### Device & Utilities
- `get_device_info` (`LOW`): Manufacturer, model, Android version, battery %, battery health, local date/time/timezone, Wi-Fi/Bluetooth transport summary, RAM, storage, and network state.
- `get_device_sensors` (`LOW`): Lists hardware sensors reported by Android's `SensorManager`.
- `calculate_math` (`LOW`): Evaluates arithmetic/scientific expressions (`+ - * / % ^ sqrt abs round sin cos tan ln log pi e`).

### Notes (`NotesRepository` / Room)
- `create_note` (`MEDIUM`): Creates a persistent local note with title, content, and tags.
- `search_notes` (`LOW`): Searches local notes by keyword.
- `read_note` (`LOW`): Reads full contents of a local note by ID or title.
- `edit_note` (`MEDIUM`): Updates title, content, or tags of an existing local note.
- `delete_note` (`HIGH`): Deletes a local note. **Always requires explicit confirmation.**

### Applications & System
- `list_launchable_apps`, `search_apps`, `get_app_info`, `open_app`, `open_app_settings` (`LOW`).
- `open_system_screen` (`LOW`): Opens Settings, Wi-Fi, Bluetooth, Display, Battery, Notifications, Camera, or Gallery.
- `open_url_in_browser` (`MEDIUM`): Opens an HTTP/HTTPS URL in the user's browser via explicit Android `ACTION_VIEW`.
- `share_text` (`MEDIUM`): Triggers Android sharesheet (`ACTION_SEND`).
- `copy_to_clipboard` (`LOW`), `read_clipboard` (`MEDIUM`).

### Files & Tables (SAF + App Workspace)
- SAF Folders: `list_authorized_folders` (`LOW`), `browse_folder` (`LOW`), `search_files` (`LOW`), `read_text_file` (`LOW`), `create_text_file` (`MEDIUM`), `rename_file` (`MEDIUM`), `copy_file` (`MEDIUM`), `move_file` (`MEDIUM`), `delete_file` (`HIGH`, **Always confirms**).
- Internal App Workspace: `list_app_files` (`LOW`), `save_app_file` (`MEDIUM`), `read_app_file` (`LOW`).
- `extract_document_tables` (`LOW`): Parses CSV or Markdown tables from provided text locally.

## Online Hybrid Tools (`isOnlineTool = true`)

*Requires Hybrid Mode (`Online Tools Enabled`, `Strict Offline Mode = off`, and active network connectivity).*

- `web_search` (`LOW`): Searches the web using DuckDuckGo HTML + Wikipedia (no key needed) or configured Brave/Tavily/Serper keys.
- `fetch_webpage` (`LOW`): Fetches an HTTPS webpage and extracts sanitized readable text and safe links.
- `search_in_webpage` (`LOW`): Searches within an extracted HTTPS webpage and returns contextual snippets.
- `follow_webpage_link` (`LOW`): Resolves a matching HTTPS link on a webpage and fetches the target page.
- `research_topic` (`LOW`): Executes web search, extracts top sources, and highlights year/metric discrepancies for local Gemma synthesis.
- `fetch_public_api` (`LOW`): Fetches read-only public HTTPS JSON/REST endpoints.
- `download_file` (`HIGH`): Downloads a remote HTTPS file (max 15 MB) into a user-authorized SAF folder. **Always requires explicit confirmation.**
