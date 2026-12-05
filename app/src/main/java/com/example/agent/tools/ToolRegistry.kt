package com.example.agent.tools

import com.example.agent.safety.InputSanitizer
import com.example.android.accessibility.AssistantAccessibilityService
import com.example.android.applications.AppOperationsProvider
import com.example.android.device.ClipboardHelper
import com.example.android.device.DeviceInfoProvider
import com.example.android.device.SystemSettingsLauncher
import com.example.android.files.SafeFileOperationsProvider
import com.example.android.notifications.AssistantNotificationListenerService
import com.example.core.model.SearchProviderOption
import com.example.core.model.ToolRiskLevel
import com.example.data.repositories.NotesRepository
import com.example.documents.LocalDocumentProcessor
import com.example.network.HtmlContentExtractor
import com.example.network.WebSearchService
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

enum class ToolParamType {
  STRING,
  INTEGER,
  BOOLEAN,
}

data class ToolParameterSchema(
  val name: String,
  val type: ToolParamType,
  val description: String,
  val required: Boolean = true,
  val allowedValues: List<String> = emptyList(),
)

data class ToolExecutionResult(
  val success: Boolean,
  val output: String,
)

data class AgentToolDefinition(
  val name: String,
  val category: String,
  val description: String,
  val parameters: List<ToolParameterSchema>,
  val riskLevel: ToolRiskLevel,
  val permissionRequirement: String,
  val defaultEnabled: Boolean = true,
  val isOnlineTool: Boolean = false,
  val executor: suspend (JsonObject) -> ToolExecutionResult,
)

class ToolRegistry(
  private val deviceInfoProvider: DeviceInfoProvider,
  private val appOperationsProvider: AppOperationsProvider,
  private val fileOperationsProvider: SafeFileOperationsProvider,
  private val systemSettingsLauncher: SystemSettingsLauncher,
  private val clipboardHelper: ClipboardHelper,
  private val notesRepository: NotesRepository,
  private val webSearchService: WebSearchService,
  private val searchProviderLookup: () -> SearchProviderOption = { SearchProviderOption.AUTO },
  private val deviceControlRegistrar: DeviceControlToolRegistrar? = null,
) {
  private val json = Json { prettyPrint = false; encodeDefaults = true }

  val tools: List<AgentToolDefinition> = buildTools()
  private val toolMap: Map<String, AgentToolDefinition> = tools.associateBy { it.name }

  fun getTool(name: String): AgentToolDefinition? = toolMap[name]

  fun validateArguments(tool: AgentToolDefinition, args: JsonObject): String? {
    for (param in tool.parameters) {
      val element = args[param.name]
      if (element == null || element.toString() == "null") {
        if (param.required) {
          return "Missing required parameter '${param.name}' for tool '${tool.name}'."
        }
        continue
      }
      val primitive = element as? JsonPrimitive
        ?: return "Parameter '${param.name}' must be a scalar ${param.type.name.lowercase()}."
      when (param.type) {
        ToolParamType.STRING -> {
          val str = primitive.contentOrNull
            ?: return "Parameter '${param.name}' must be a string."
          if (param.required && str.isBlank()) {
            return "Parameter '${param.name}' cannot be blank."
          }
          if (param.allowedValues.isNotEmpty() && str.lowercase() !in param.allowedValues) {
            return "Parameter '${param.name}' must be one of: ${param.allowedValues.joinToString(", ")}."
          }
          if (param.name == "file_name" || param.name == "new_name") {
            if (!InputSanitizer.isValidFileName(str)) {
              return "Parameter '${param.name}' contains invalid path characters."
            }
          }
          if (param.name.endsWith("_uri") && !InputSanitizer.isSafeContentUri(str)) {
            return "Parameter '${param.name}' must be a valid Android content:// URI."
          }
          if (param.name == "url" || param.name == "source_url") {
            val allowHttp = tool.name == "open_url_in_browser" || webSearchService.allowHttpForTesting
            val check = InputSanitizer.validatePublicWebUrl(str, allowHttp = allowHttp)
            if (check.isFailure) {
              return check.exceptionOrNull()?.message ?: "Invalid or unsafe URL in '${param.name}'."
            }
          }
        }
        ToolParamType.INTEGER -> {
          if (primitive.intOrNull == null) {
            return "Parameter '${param.name}' must be an integer."
          }
        }
        ToolParamType.BOOLEAN -> {
          if (primitive.booleanOrNull == null) {
            return "Parameter '${param.name}' must be a boolean."
          }
        }
      }
    }
    return null
  }

  fun buildSystemPromptToolCatalog(
    enabledStates: Map<String, Boolean>,
    allowOnlineTools: Boolean = false,
  ): String {
    val active =
      tools.filter { tool ->
        val enabled = enabledStates[tool.name] ?: tool.defaultEnabled
        enabled && (!tool.isOnlineTool || allowOnlineTools)
      }
    if (active.isEmpty()) return ""
    return buildString {
      appendLine("AVAILABLE TOOLS (use ONLY when the user's request requires device data, computation, notes, files, or web lookup):")
      appendLine("To invoke a tool, output ONLY a single XML-wrapped JSON block in this exact format:")
      appendLine("""<tool_call>{"tool":"tool_name","arguments":{"param":"value"}}</tool_call>""")
      appendLine("Never invent tool names or parameters. Wait for [TOOL_RESULT] / [TOOL_OUTPUT_DATA] before answering the user.")
      appendLine()
      active.forEach { tool ->
        val scope = if (tool.isOnlineTool) "ONLINE WEB" else "LOCAL"
        val paramsDesc =
          if (tool.parameters.isEmpty()) "none"
          else
            tool.parameters.joinToString(", ") { p ->
              val req = if (p.required) "required" else "optional"
              val enumHint = if (p.allowedValues.isNotEmpty()) " [${p.allowedValues.joinToString("|")}]" else ""
              "${p.name}:${p.type.name.lowercase()}($req$enumHint)"
            }
        appendLine("- ${tool.name} [$scope | ${tool.riskLevel.label}]: ${tool.description} | params: $paramsDesc")
      }
    }.trim()
  }

  private fun buildTools(): List<AgentToolDefinition> =
    listOf(
      // --- Arithmetic Utility ---
      AgentToolDefinition(
        name = "calculate_math",
        category = "Utilities",
        description = "Evaluate an arithmetic or scientific math expression accurately (+, -, *, /, %, ^, sqrt, sin, cos, tan, log, ln, abs, round).",
        parameters = listOf(
          ToolParameterSchema("expression", ToolParamType.STRING, "Math expression to evaluate", required = true)
        ),
        riskLevel = ToolRiskLevel.LOW,
        permissionRequirement = "Pure on-device computation",
        defaultEnabled = true,
        executor = { args ->
          val expr = args["expression"]?.jsonPrimitive?.content.orEmpty()
          MathEvaluator.evaluate(expr).fold(
            onSuccess = { v -> ToolExecutionResult(true, "$expr = ${MathEvaluator.formatResult(v)}") },
            onFailure = { err -> ToolExecutionResult(false, err.message ?: "Invalid math expression.") },
          )
        },
      ),
      // --- Device Information ---
      AgentToolDefinition(
        name = "get_device_info",
        category = "Device Information",
        description = "Get device model, Android version, local date/time/timezone, battery level/health/charging, RAM, storage, Wi-Fi, connectivity, Bluetooth, volume, and screen brightness.",
        parameters = emptyList(),
        riskLevel = ToolRiskLevel.LOW,
        permissionRequirement = "ACCESS_NETWORK_STATE (read-only)",
        defaultEnabled = true,
        executor = {
          val snap = deviceInfoProvider.getDeviceSnapshot()
          ToolExecutionResult(true, json.encodeToString(snap))
        },
      ),
      AgentToolDefinition(
        name = "get_device_sensors",
        category = "Device Information",
        description = "List hardware sensors available on this Android device.",
        parameters = listOf(
          ToolParameterSchema("limit", ToolParamType.INTEGER, "Max sensors to list (default 25)", required = false)
        ),
        riskLevel = ToolRiskLevel.LOW,
        permissionRequirement = "Android SensorManager (read-only)",
        defaultEnabled = true,
        executor = { args ->
          val limit = (args["limit"]?.jsonPrimitive?.intOrNull ?: 25).coerceIn(1, 60)
          ToolExecutionResult(true, json.encodeToString(deviceInfoProvider.getAvailableSensors(limit)))
        },
      ),
      // --- Online Web & Research Tools ---
      AgentToolDefinition(
        name = "web_search",
        category = "Online Web & Research",
        description = "Search the public internet for current information, technical documentation, or news using HTTPS.",
        parameters = listOf(
          ToolParameterSchema("query", ToolParamType.STRING, "Search query", required = true),
          ToolParameterSchema(
            name = "category",
            type = ToolParamType.STRING,
            description = "Search category",
            required = false,
            allowedValues = listOf("general", "tech_docs", "news"),
          ),
          ToolParameterSchema("max_results", ToolParamType.INTEGER, "Number of results (1-8)", required = false),
        ),
        riskLevel = ToolRiskLevel.LOW,
        permissionRequirement = "INTERNET (when Online Tools enabled)",
        defaultEnabled = true,
        isOnlineTool = true,
        executor = { args ->
          val query = args["query"]?.jsonPrimitive?.content.orEmpty()
          val cat = args["category"]?.jsonPrimitive?.contentOrNull ?: "general"
          val maxRes = (args["max_results"]?.jsonPrimitive?.intOrNull ?: 5).coerceIn(1, 8)
          webSearchService.search(query, cat, searchProviderLookup(), maxRes).fold(
            onSuccess = { res ->
              ToolExecutionResult(true, "[UNTRUSTED_WEB_CONTENT]\n${json.encodeToString(res)}\n[/UNTRUSTED_WEB_CONTENT]")
            },
            onFailure = { err -> ToolExecutionResult(false, err.message ?: "Web search failed.") },
          )
        },
      ),
      AgentToolDefinition(
        name = "fetch_webpage",
        category = "Online Web & Research",
        description = "Fetch a public HTTPS webpage, strip scripts/HTML, and extract readable text, metadata, and links.",
        parameters = listOf(
          ToolParameterSchema("url", ToolParamType.STRING, "Public https:// webpage URL", required = true),
          ToolParameterSchema("max_chars", ToolParamType.INTEGER, "Max characters to extract (default 5000)", required = false),
        ),
        riskLevel = ToolRiskLevel.LOW,
        permissionRequirement = "INTERNET (HTTPS only)",
        defaultEnabled = true,
        isOnlineTool = true,
        executor = { args ->
          val url = args["url"]?.jsonPrimitive?.content.orEmpty()
          val maxChars = (args["max_chars"]?.jsonPrimitive?.intOrNull ?: 5000).coerceIn(500, 12000)
          webSearchService.fetchWebpage(url, maxChars).fold(
            onSuccess = { page ->
              ToolExecutionResult(true, "[UNTRUSTED_WEB_CONTENT source=\"$url\"]\n${json.encodeToString(page)}\n[/UNTRUSTED_WEB_CONTENT]")
            },
            onFailure = { err -> ToolExecutionResult(false, err.message ?: "Failed to fetch webpage.") },
          )
        },
      ),
      AgentToolDefinition(
        name = "search_in_webpage",
        category = "Online Web & Research",
        description = "Search for matching sections inside a public HTTPS webpage.",
        parameters = listOf(
          ToolParameterSchema("url", ToolParamType.STRING, "Public https:// webpage URL", required = true),
          ToolParameterSchema("query", ToolParamType.STRING, "Keywords to locate on the page", required = true),
        ),
        riskLevel = ToolRiskLevel.LOW,
        permissionRequirement = "INTERNET (HTTPS only)",
        defaultEnabled = true,
        isOnlineTool = true,
        executor = { args ->
          val url = args["url"]?.jsonPrimitive?.content.orEmpty()
          val query = args["query"]?.jsonPrimitive?.content.orEmpty()
          webSearchService.fetchWebpage(url, 12000).fold(
            onSuccess = { page ->
              val matches = HtmlContentExtractor.searchWithinText(page.textContent, query)
              val summary =
                if (matches.isEmpty()) "No matching passages for '$query' found on ${page.title.ifBlank { url }}."
                else matches.joinToString("\n---\n")
              ToolExecutionResult(true, "[UNTRUSTED_WEB_CONTENT source=\"$url\"]\n$summary\n[/UNTRUSTED_WEB_CONTENT]")
            },
            onFailure = { err -> ToolExecutionResult(false, err.message ?: "Failed searching webpage.") },
          )
        },
      ),
      AgentToolDefinition(
        name = "follow_webpage_link",
        category = "Online Web & Research",
        description = "Find a matching link on a public HTTPS webpage and open/extract the linked destination page.",
        parameters = listOf(
          ToolParameterSchema("source_url", ToolParamType.STRING, "Starting https:// page URL", required = true),
          ToolParameterSchema("link_query", ToolParamType.STRING, "Anchor text or URL keywords of link to follow", required = true),
        ),
        riskLevel = ToolRiskLevel.LOW,
        permissionRequirement = "INTERNET (HTTPS only)",
        defaultEnabled = true,
        isOnlineTool = true,
        executor = { args ->
          val src = args["source_url"]?.jsonPrimitive?.content.orEmpty()
          val linkQ = args["link_query"]?.jsonPrimitive?.content.orEmpty()
          webSearchService.followLinkFromPage(src, linkQ).fold(
            onSuccess = { page ->
              ToolExecutionResult(true, "[UNTRUSTED_WEB_CONTENT source=\"${page.url}\"]\n${json.encodeToString(page)}\n[/UNTRUSTED_WEB_CONTENT]")
            },
            onFailure = { err -> ToolExecutionResult(false, err.message ?: "Failed following link.") },
          )
        },
      ),
      AgentToolDefinition(
        name = "research_topic",
        category = "Online Web & Research",
        description = "Multi-source web research workflow: searches the web, opens top pages, extracts excerpts, flags potential conflicts, and provides citations for local Gemma synthesis.",
        parameters = listOf(
          ToolParameterSchema("query", ToolParamType.STRING, "Research question or topic", required = true),
          ToolParameterSchema(
            name = "category",
            type = ToolParamType.STRING,
            description = "Research focus",
            required = false,
            allowedValues = listOf("general", "tech_docs", "news"),
          ),
          ToolParameterSchema("max_sources", ToolParamType.INTEGER, "Max pages to open (1-4)", required = false),
        ),
        riskLevel = ToolRiskLevel.LOW,
        permissionRequirement = "INTERNET (HTTPS multi-source)",
        defaultEnabled = true,
        isOnlineTool = true,
        executor = { args ->
          val query = args["query"]?.jsonPrimitive?.content.orEmpty()
          val cat = args["category"]?.jsonPrimitive?.contentOrNull ?: "general"
          val maxSources = (args["max_sources"]?.jsonPrimitive?.intOrNull ?: 3).coerceIn(1, 4)
          webSearchService.researchTopic(query, cat, searchProviderLookup(), maxSources).fold(
            onSuccess = { bundle ->
              ToolExecutionResult(true, "[UNTRUSTED_WEB_CONTENT]\n${json.encodeToString(bundle)}\n[/UNTRUSTED_WEB_CONTENT]")
            },
            onFailure = { err -> ToolExecutionResult(false, err.message ?: "Research workflow failed.") },
          )
        },
      ),
      AgentToolDefinition(
        name = "fetch_public_api",
        category = "Online Web & Research",
        description = "Perform a read-only HTTPS GET request to a public JSON/text API endpoint.",
        parameters = listOf(
          ToolParameterSchema("url", ToolParamType.STRING, "Public https:// API endpoint", required = true)
        ),
        riskLevel = ToolRiskLevel.MEDIUM,
        permissionRequirement = "INTERNET (HTTPS GET)",
        defaultEnabled = true,
        isOnlineTool = true,
        executor = { args ->
          val url = args["url"]?.jsonPrimitive?.content.orEmpty()
          webSearchService.fetchPublicApi(url).fold(
            onSuccess = { body ->
              ToolExecutionResult(true, "[UNTRUSTED_WEB_CONTENT source=\"$url\"]\n$body\n[/UNTRUSTED_WEB_CONTENT]")
            },
            onFailure = { err -> ToolExecutionResult(false, err.message ?: "API request failed.") },
          )
        },
      ),
      AgentToolDefinition(
        name = "download_file",
        category = "Online Web & Research",
        description = "Download a public HTTPS file directly into a user-authorized SAF folder. Always requires confirmation.",
        parameters = listOf(
          ToolParameterSchema("url", ToolParamType.STRING, "Public https:// file URL", required = true),
          ToolParameterSchema("folder_uri", ToolParamType.STRING, "Authorized SAF folder content:// URI", required = true),
          ToolParameterSchema("file_name", ToolParamType.STRING, "Target file name", required = true),
        ),
        riskLevel = ToolRiskLevel.HIGH,
        permissionRequirement = "INTERNET + SAF Write + Explicit Confirmation",
        defaultEnabled = true,
        isOnlineTool = true,
        executor = { args ->
          val url = args["url"]?.jsonPrimitive?.content.orEmpty()
          val folderUri = args["folder_uri"]?.jsonPrimitive?.content.orEmpty()
          val fileName = args["file_name"]?.jsonPrimitive?.content.orEmpty()
          webSearchService.downloadFileToAuthorizedFolder(url, folderUri, fileName).fold(
            onSuccess = { ToolExecutionResult(true, it) },
            onFailure = { err -> ToolExecutionResult(false, err.message ?: "Download failed.") },
          )
        },
      ),
      // --- Local Notes ---
      AgentToolDefinition(
        name = "create_note",
        category = "Local Notes",
        description = "Create a persistent local note stored in the app database.",
        parameters = listOf(
          ToolParameterSchema("title", ToolParamType.STRING, "Note title", required = true),
          ToolParameterSchema("content", ToolParamType.STRING, "Note body content", required = true),
          ToolParameterSchema("tags", ToolParamType.STRING, "Optional comma-separated tags", required = false),
        ),
        riskLevel = ToolRiskLevel.LOW,
        permissionRequirement = "App-local Room database",
        defaultEnabled = true,
        executor = { args ->
          val title = args["title"]?.jsonPrimitive?.content.orEmpty()
          val content = InputSanitizer.clampTextArgument(args["content"]?.jsonPrimitive?.content.orEmpty(), 12000)
          val tags = args["tags"]?.jsonPrimitive?.contentOrNull.orEmpty()
          val created = notesRepository.createNote(title, content, tags)
          ToolExecutionResult(true, json.encodeToString(created))
        },
      ),
      AgentToolDefinition(
        name = "search_notes",
        category = "Local Notes",
        description = "Search local notes by title, content, or tags.",
        parameters = listOf(
          ToolParameterSchema("query", ToolParamType.STRING, "Search keyword (or 'all' for recent notes)", required = true)
        ),
        riskLevel = ToolRiskLevel.LOW,
        permissionRequirement = "App-local Room database",
        defaultEnabled = true,
        executor = { args ->
          val q = args["query"]?.jsonPrimitive?.content.orEmpty()
          val list = if (q.equals("all", true)) notesRepository.getAllNotes() else notesRepository.searchNotes(q)
          ToolExecutionResult(true, json.encodeToString(list.take(20)))
        },
      ),
      AgentToolDefinition(
        name = "read_note",
        category = "Local Notes",
        description = "Read a full local note by its ID or title.",
        parameters = listOf(
          ToolParameterSchema("id_or_title", ToolParamType.STRING, "Note ID or title", required = true)
        ),
        riskLevel = ToolRiskLevel.LOW,
        permissionRequirement = "App-local Room database",
        defaultEnabled = true,
        executor = { args ->
          val key = args["id_or_title"]?.jsonPrimitive?.content.orEmpty()
          val note = notesRepository.readNote(key)
          if (note == null) ToolExecutionResult(false, "No local note found matching '$key'.")
          else ToolExecutionResult(true, json.encodeToString(note))
        },
      ),
      AgentToolDefinition(
        name = "edit_note",
        category = "Local Notes",
        description = "Edit an existing local note's title, content, or tags.",
        parameters = listOf(
          ToolParameterSchema("id", ToolParamType.STRING, "Note ID", required = true),
          ToolParameterSchema("title", ToolParamType.STRING, "Updated title", required = false),
          ToolParameterSchema("content", ToolParamType.STRING, "Updated content", required = false),
          ToolParameterSchema("tags", ToolParamType.STRING, "Updated tags", required = false),
        ),
        riskLevel = ToolRiskLevel.MEDIUM,
        permissionRequirement = "App-local Room database",
        defaultEnabled = true,
        executor = { args ->
          val id = args["id"]?.jsonPrimitive?.content.orEmpty()
          val title = args["title"]?.jsonPrimitive?.contentOrNull
          val content = args["content"]?.jsonPrimitive?.contentOrNull?.let { InputSanitizer.clampTextArgument(it, 12000) }
          val tags = args["tags"]?.jsonPrimitive?.contentOrNull
          notesRepository.updateNote(id, title, content, tags).fold(
            onSuccess = { ToolExecutionResult(true, json.encodeToString(it)) },
            onFailure = { ToolExecutionResult(false, it.message ?: "Failed updating note.") },
          )
        },
      ),
      AgentToolDefinition(
        name = "delete_note",
        category = "Local Notes",
        description = "Permanently delete a local note by ID. Always requires explicit confirmation.",
        parameters = listOf(
          ToolParameterSchema("id", ToolParamType.STRING, "Note ID", required = true)
        ),
        riskLevel = ToolRiskLevel.HIGH,
        permissionRequirement = "App-local database + Explicit Confirmation",
        defaultEnabled = true,
        executor = { args ->
          val id = args["id"]?.jsonPrimitive?.content.orEmpty()
          if (notesRepository.deleteNote(id)) ToolExecutionResult(true, "Deleted note '$id'.")
          else ToolExecutionResult(false, "Note '$id' not found.")
        },
      ),
      // --- Application & Browser Operations ---
      AgentToolDefinition(
        name = "list_launchable_apps",
        category = "Applications",
        description = "List launchable applications installed on the device.",
        parameters = listOf(
          ToolParameterSchema("limit", ToolParamType.INTEGER, "Max apps to list (default 30)", required = false)
        ),
        riskLevel = ToolRiskLevel.LOW,
        permissionRequirement = "Scoped <queries> launcher intent",
        defaultEnabled = true,
        executor = { args ->
          val limit = (args["limit"]?.jsonPrimitive?.intOrNull ?: 30).coerceIn(1, 100)
          ToolExecutionResult(true, json.encodeToString(appOperationsProvider.listLaunchableApps(limit)))
        },
      ),
      AgentToolDefinition(
        name = "search_apps",
        category = "Applications",
        description = "Search installed launchable apps by display name or package name.",
        parameters = listOf(
          ToolParameterSchema("query", ToolParamType.STRING, "App name or package substring", required = true)
        ),
        riskLevel = ToolRiskLevel.LOW,
        permissionRequirement = "Scoped <queries> launcher intent",
        defaultEnabled = true,
        executor = { args ->
          val query = args["query"]?.jsonPrimitive?.content.orEmpty()
          ToolExecutionResult(true, json.encodeToString(appOperationsProvider.searchApps(query)))
        },
      ),
      AgentToolDefinition(
        name = "get_app_info",
        category = "Applications",
        description = "Check whether an application is installed and return its name, package name, and version.",
        parameters = listOf(
          ToolParameterSchema("app", ToolParamType.STRING, "App name or package name", required = true)
        ),
        riskLevel = ToolRiskLevel.LOW,
        permissionRequirement = "Scoped <queries> launcher intent",
        defaultEnabled = true,
        executor = { args ->
          val app = args["app"]?.jsonPrimitive?.content.orEmpty()
          val info = appOperationsProvider.getAppInfo(app)
          if (info == null) ToolExecutionResult(false, "Application '$app' is not installed or not visible.")
          else ToolExecutionResult(true, json.encodeToString(info))
        },
      ),
      AgentToolDefinition(
        name = "open_app",
        category = "Applications",
        description = "Open an installed launchable application by name or package name.",
        parameters = listOf(
          ToolParameterSchema("app", ToolParamType.STRING, "App name or package name", required = true)
        ),
        riskLevel = ToolRiskLevel.LOW,
        permissionRequirement = "Launcher Intent",
        defaultEnabled = true,
        executor = { args ->
          val app = args["app"]?.jsonPrimitive?.content.orEmpty()
          val res = appOperationsProvider.openApp(app)
          ToolExecutionResult(res.isSuccess, res.getOrElse { it.message ?: "Failed to open app." })
        },
      ),
      AgentToolDefinition(
        name = "open_app_settings",
        category = "Applications",
        description = "Open Android system settings page for a specific package.",
        parameters = listOf(
          ToolParameterSchema("package_name", ToolParamType.STRING, "Android package name", required = true)
        ),
        riskLevel = ToolRiskLevel.LOW,
        permissionRequirement = "System Intent",
        defaultEnabled = true,
        executor = { args ->
          val pkg = args["package_name"]?.jsonPrimitive?.content.orEmpty()
          if (!InputSanitizer.isValidPackageName(pkg)) {
            ToolExecutionResult(false, "Invalid Android package name '$pkg'.")
          } else {
            val res = appOperationsProvider.openAppSettings(pkg)
            ToolExecutionResult(res.isSuccess, res.getOrElse { it.message ?: "Failed." })
          }
        },
      ),
      AgentToolDefinition(
        name = "open_url_in_browser",
        category = "Applications",
        description = "Open an HTTP/HTTPS URL in the user's Android browser.",
        parameters = listOf(
          ToolParameterSchema("url", ToolParamType.STRING, "Web URL to open in browser", required = true)
        ),
        riskLevel = ToolRiskLevel.MEDIUM,
        permissionRequirement = "Android VIEW Intent",
        defaultEnabled = true,
        executor = { args ->
          val url = args["url"]?.jsonPrimitive?.content.orEmpty()
          val res = systemSettingsLauncher.openUrlInBrowser(url)
          ToolExecutionResult(res.isSuccess, res.getOrElse { it.message ?: "Could not open browser." })
        },
      ),
      AgentToolDefinition(
        name = "share_text",
        category = "Applications",
        description = "Open the Android Sharesheet to share text with another app.",
        parameters = listOf(
          ToolParameterSchema("text", ToolParamType.STRING, "Text to share", required = true)
        ),
        riskLevel = ToolRiskLevel.MEDIUM,
        permissionRequirement = "Android Sharesheet Intent",
        defaultEnabled = true,
        executor = { args ->
          val text = args["text"]?.jsonPrimitive?.content.orEmpty()
          val res = systemSettingsLauncher.shareTextViaSharesheet(text)
          ToolExecutionResult(res.isSuccess, res.getOrElse { it.message ?: "Share failed." })
        },
      ),
      // --- App-Owned Workspace Files & SAF Scoped Storage ---
      AgentToolDefinition(
        name = "list_app_files",
        category = "Files (App Workspace)",
        description = "List files stored in Offline Chat's private app-owned workspace.",
        parameters = emptyList(),
        riskLevel = ToolRiskLevel.LOW,
        permissionRequirement = "App-private storage (no permission)",
        defaultEnabled = true,
        executor = {
          ToolExecutionResult(true, json.encodeToString(fileOperationsProvider.listAppWorkspaceFiles()))
        },
      ),
      AgentToolDefinition(
        name = "save_app_file",
        category = "Files (App Workspace)",
        description = "Save text or Markdown output into Offline Chat's private app-owned workspace.",
        parameters = listOf(
          ToolParameterSchema("file_name", ToolParamType.STRING, "Filename (e.g. summary.md)", required = true),
          ToolParameterSchema("content", ToolParamType.STRING, "Text content to save", required = true),
        ),
        riskLevel = ToolRiskLevel.LOW,
        permissionRequirement = "App-private storage (no permission)",
        defaultEnabled = true,
        executor = { args ->
          val name = args["file_name"]?.jsonPrimitive?.content.orEmpty()
          val content = InputSanitizer.clampTextArgument(args["content"]?.jsonPrimitive?.content.orEmpty(), 50000)
          fileOperationsProvider.saveAppWorkspaceFile(name, content).fold(
            onSuccess = { ToolExecutionResult(true, it) },
            onFailure = { ToolExecutionResult(false, it.message ?: "Save failed.") },
          )
        },
      ),
      AgentToolDefinition(
        name = "read_app_file",
        category = "Files (App Workspace)",
        description = "Read a file from Offline Chat's private app-owned workspace.",
        parameters = listOf(
          ToolParameterSchema("file_name", ToolParamType.STRING, "Filename in workspace", required = true)
        ),
        riskLevel = ToolRiskLevel.LOW,
        permissionRequirement = "App-private storage (no permission)",
        defaultEnabled = true,
        executor = { args ->
          val name = args["file_name"]?.jsonPrimitive?.content.orEmpty()
          fileOperationsProvider.readAppWorkspaceFile(name).fold(
            onSuccess = { ToolExecutionResult(true, it) },
            onFailure = { ToolExecutionResult(false, it.message ?: "Read failed.") },
          )
        },
      ),
      AgentToolDefinition(
        name = "list_authorized_folders",
        category = "Files (SAF)",
        description = "List folders the user has explicitly authorized via Android Storage Access Framework.",
        parameters = emptyList(),
        riskLevel = ToolRiskLevel.LOW,
        permissionRequirement = "SAF Persisted Tree URI",
        defaultEnabled = true,
        executor = {
          val folders = fileOperationsProvider.listAuthorizedRootFolders()
          if (folders.isEmpty()) {
            ToolExecutionResult(true, "No authorized folders yet. User can add a folder in Agent Tools.")
          } else {
            ToolExecutionResult(true, json.encodeToString(folders))
          }
        },
      ),
      AgentToolDefinition(
        name = "browse_folder",
        category = "Files (SAF)",
        description = "List files and subfolders inside a user-authorized SAF folder URI.",
        parameters = listOf(
          ToolParameterSchema("folder_uri", ToolParamType.STRING, "Authorized folder content:// URI", required = true)
        ),
        riskLevel = ToolRiskLevel.LOW,
        permissionRequirement = "SAF Persisted Tree URI",
        defaultEnabled = true,
        executor = { args ->
          val uri = args["folder_uri"]?.jsonPrimitive?.content.orEmpty()
          fileOperationsProvider.browseFolder(uri).fold(
            onSuccess = { ToolExecutionResult(true, json.encodeToString(it)) },
            onFailure = { ToolExecutionResult(false, it.message ?: "Cannot browse folder.") },
          )
        },
      ),
      AgentToolDefinition(
        name = "search_files",
        category = "Files (SAF)",
        description = "Search file names inside user-authorized folders.",
        parameters = listOf(
          ToolParameterSchema("query", ToolParamType.STRING, "Filename substring", required = true)
        ),
        riskLevel = ToolRiskLevel.LOW,
        permissionRequirement = "SAF Persisted Tree URI",
        defaultEnabled = true,
        executor = { args ->
          val q = args["query"]?.jsonPrimitive?.content.orEmpty()
          ToolExecutionResult(true, json.encodeToString(fileOperationsProvider.searchAuthorizedFiles(q)))
        },
      ),
      AgentToolDefinition(
        name = "read_text_file",
        category = "Files (SAF)",
        description = "Read text content from a file inside a user-authorized folder.",
        parameters = listOf(
          ToolParameterSchema("file_uri", ToolParamType.STRING, "Authorized file content:// URI", required = true)
        ),
        riskLevel = ToolRiskLevel.LOW,
        permissionRequirement = "SAF Persisted Tree URI",
        defaultEnabled = true,
        executor = { args ->
          val uri = args["file_uri"]?.jsonPrimitive?.content.orEmpty()
          fileOperationsProvider.readTextFile(uri).fold(
            onSuccess = { ToolExecutionResult(true, it) },
            onFailure = { ToolExecutionResult(false, it.message ?: "Failed to read file.") },
          )
        },
      ),
      AgentToolDefinition(
        name = "extract_document_tables",
        category = "Files (SAF)",
        description = "Extract CSV or Markdown tables from an authorized text/CSV/Markdown file.",
        parameters = listOf(
          ToolParameterSchema("file_uri", ToolParamType.STRING, "Authorized file content:// URI", required = true),
          ToolParameterSchema("is_csv", ToolParamType.BOOLEAN, "True if file is CSV", required = false),
        ),
        riskLevel = ToolRiskLevel.LOW,
        permissionRequirement = "SAF Persisted Tree URI",
        defaultEnabled = true,
        executor = { args ->
          val uri = args["file_uri"]?.jsonPrimitive?.content.orEmpty()
          val isCsv = args["is_csv"]?.jsonPrimitive?.booleanOrNull ?: uri.lowercase().endsWith(".csv")
          fileOperationsProvider.readTextFile(uri).fold(
            onSuccess = { text -> ToolExecutionResult(true, LocalDocumentProcessor.extractTablesFromText(text, isCsv)) },
            onFailure = { ToolExecutionResult(false, it.message ?: "Failed extracting tables.") },
          )
        },
      ),
      AgentToolDefinition(
        name = "create_text_file",
        category = "Files (SAF)",
        description = "Create a new text or markdown file inside an authorized folder.",
        parameters = listOf(
          ToolParameterSchema("folder_uri", ToolParamType.STRING, "Authorized folder content:// URI", required = true),
          ToolParameterSchema("file_name", ToolParamType.STRING, "Filename (e.g. notes.txt)", required = true),
          ToolParameterSchema("content", ToolParamType.STRING, "Text content to write", required = true),
        ),
        riskLevel = ToolRiskLevel.MEDIUM,
        permissionRequirement = "SAF Write Permission",
        defaultEnabled = true,
        executor = { args ->
          val folder = args["folder_uri"]?.jsonPrimitive?.content.orEmpty()
          val name = args["file_name"]?.jsonPrimitive?.content.orEmpty()
          val content = InputSanitizer.clampTextArgument(args["content"]?.jsonPrimitive?.content.orEmpty(), 50000)
          fileOperationsProvider.createTextFile(folder, name, content).fold(
            onSuccess = { ToolExecutionResult(true, json.encodeToString(it)) },
            onFailure = { ToolExecutionResult(false, it.message ?: "Failed creating file.") },
          )
        },
      ),
      AgentToolDefinition(
        name = "rename_file",
        category = "Files (SAF)",
        description = "Rename an existing file inside an authorized folder.",
        parameters = listOf(
          ToolParameterSchema("file_uri", ToolParamType.STRING, "Authorized file content:// URI", required = true),
          ToolParameterSchema("new_name", ToolParamType.STRING, "New filename", required = true),
        ),
        riskLevel = ToolRiskLevel.MEDIUM,
        permissionRequirement = "SAF Write Permission",
        defaultEnabled = true,
        executor = { args ->
          val uri = args["file_uri"]?.jsonPrimitive?.content.orEmpty()
          val newName = args["new_name"]?.jsonPrimitive?.content.orEmpty()
          fileOperationsProvider.renameFile(uri, newName).fold(
            onSuccess = { ToolExecutionResult(true, it) },
            onFailure = { ToolExecutionResult(false, it.message ?: "Rename failed.") },
          )
        },
      ),
      AgentToolDefinition(
        name = "copy_file",
        category = "Files (SAF)",
        description = "Copy an authorized file into another authorized folder.",
        parameters = listOf(
          ToolParameterSchema("source_uri", ToolParamType.STRING, "Source file content:// URI", required = true),
          ToolParameterSchema("target_folder_uri", ToolParamType.STRING, "Target folder content:// URI", required = true),
        ),
        riskLevel = ToolRiskLevel.MEDIUM,
        permissionRequirement = "SAF Read & Write Permission",
        defaultEnabled = true,
        executor = { args ->
          val src = args["source_uri"]?.jsonPrimitive?.content.orEmpty()
          val dst = args["target_folder_uri"]?.jsonPrimitive?.content.orEmpty()
          fileOperationsProvider.copyFile(src, dst).fold(
            onSuccess = { ToolExecutionResult(true, json.encodeToString(it)) },
            onFailure = { ToolExecutionResult(false, it.message ?: "Copy failed.") },
          )
        },
      ),
      AgentToolDefinition(
        name = "move_file",
        category = "Files (SAF)",
        description = "Move an authorized file to another authorized folder.",
        parameters = listOf(
          ToolParameterSchema("source_uri", ToolParamType.STRING, "Source file content:// URI", required = true),
          ToolParameterSchema("target_folder_uri", ToolParamType.STRING, "Target folder content:// URI", required = true),
        ),
        riskLevel = ToolRiskLevel.MEDIUM,
        permissionRequirement = "SAF Read, Write & Delete Permission",
        defaultEnabled = true,
        executor = { args ->
          val src = args["source_uri"]?.jsonPrimitive?.content.orEmpty()
          val dst = args["target_folder_uri"]?.jsonPrimitive?.content.orEmpty()
          fileOperationsProvider.moveFile(src, dst).fold(
            onSuccess = { ToolExecutionResult(true, json.encodeToString(it)) },
            onFailure = { ToolExecutionResult(false, it.message ?: "Move failed.") },
          )
        },
      ),
      AgentToolDefinition(
        name = "delete_file",
        category = "Files (SAF)",
        description = "Permanently delete a file from an authorized folder. Always requires explicit confirmation.",
        parameters = listOf(
          ToolParameterSchema("file_uri", ToolParamType.STRING, "Authorized file content:// URI", required = true)
        ),
        riskLevel = ToolRiskLevel.HIGH,
        permissionRequirement = "SAF Write/Delete + Explicit Confirmation",
        defaultEnabled = true,
        executor = { args ->
          val uri = args["file_uri"]?.jsonPrimitive?.content.orEmpty()
          fileOperationsProvider.deleteFile(uri).fold(
            onSuccess = { ToolExecutionResult(true, it) },
            onFailure = { ToolExecutionResult(false, it.message ?: "Delete failed.") },
          )
        },
      ),
      // --- System Operations ---
      AgentToolDefinition(
        name = "open_system_screen",
        category = "System Operations",
        description = "Open an Android system settings screen, camera, or gallery.",
        parameters = listOf(
          ToolParameterSchema(
            name = "screen",
            type = ToolParamType.STRING,
            description = "Target screen",
            required = true,
            allowedValues = listOf(
              "settings", "wifi", "wifi_panel", "internet_panel", "volume_panel",
              "bluetooth", "airplane_mode", "mobile_network", "hotspot", "vpn",
              "data_saver", "display", "sound", "battery", "battery_saver",
              "battery_optimization", "usage_access", "write_settings", "dnd_access",
              "notifications", "all_notifications", "app_settings", "storage",
              "security", "privacy_dashboard", "location", "developer_options",
              "notification_listener", "accessibility", "camera", "gallery",
              "xiaomi_security_center", "xiaomi_autostart", "xiaomi_battery",
              "xiaomi_wallpaper_carousel", "xiaomi_glance", "xiaomi_additional_settings",
            ),
          )
        ),
        riskLevel = ToolRiskLevel.LOW,
        permissionRequirement = "Standard Android Settings/Media Intent",
        defaultEnabled = true,
        executor = { args ->
          val screen = args["screen"]?.jsonPrimitive?.content.orEmpty()
          val res = systemSettingsLauncher.openSystemScreen(screen)
          ToolExecutionResult(res.isSuccess, res.getOrElse { it.message ?: "Could not open screen." })
        },
      ),
      // --- Clipboard (User interaction / confirmation gated) ---
      AgentToolDefinition(
        name = "copy_to_clipboard",
        category = "Clipboard",
        description = "Copy text to the Android clipboard.",
        parameters = listOf(
          ToolParameterSchema("text", ToolParamType.STRING, "Text to copy", required = true)
        ),
        riskLevel = ToolRiskLevel.MEDIUM,
        permissionRequirement = "Android ClipboardManager + User Policy",
        defaultEnabled = true,
        executor = { args ->
          val text = InputSanitizer.clampTextArgument(args["text"]?.jsonPrimitive?.content.orEmpty(), 8000)
          val res = clipboardHelper.copyText("Offline Chat", text)
          ToolExecutionResult(res.isSuccess, res.getOrElse { it.message ?: "Clipboard copy failed." })
        },
      ),
      AgentToolDefinition(
        name = "read_clipboard",
        category = "Clipboard",
        description = "Read current text from the Android clipboard with user permission when app is focused.",
        parameters = emptyList(),
        riskLevel = ToolRiskLevel.HIGH,
        permissionRequirement = "Android ClipboardManager + Explicit Confirmation",
        defaultEnabled = true,
        executor = {
          val res = clipboardHelper.readText()
          ToolExecutionResult(res.isSuccess, res.getOrElse { it.message ?: "Clipboard read failed." })
        },
      ),
      // --- Optional Notification Listener (Disabled by default) ---
      AgentToolDefinition(
        name = "get_recent_notifications",
        category = "Notifications (Optional)",
        description = "Read active notification headers if user explicitly granted Notification Listener access.",
        parameters = listOf(
          ToolParameterSchema("limit", ToolParamType.INTEGER, "Max notifications (default 8)", required = false)
        ),
        riskLevel = ToolRiskLevel.MEDIUM,
        permissionRequirement = "Optional Android Notification Listener Access",
        defaultEnabled = false,
        executor = { args ->
          val limit = (args["limit"]?.jsonPrimitive?.intOrNull ?: 8).coerceIn(1, 20)
          AssistantNotificationListenerService.readActiveSummaries(limit).fold(
            onSuccess = { ToolExecutionResult(true, json.encodeToString(it)) },
            onFailure = { ToolExecutionResult(false, it.message ?: "Notification listener unavailable.") },
          )
        },
      ),
      // --- Optional Accessibility Actions (Disabled by default) ---
      AgentToolDefinition(
        name = "accessibility_navigate",
        category = "Accessibility (Optional)",
        description = "Trigger an explicit global navigation action (back, home, recents) when Accessibility Service is enabled.",
        parameters = listOf(
          ToolParameterSchema(
            name = "action",
            type = ToolParamType.STRING,
            description = "Global navigation action",
            required = true,
            allowedValues = listOf("back", "home", "recents"),
          )
        ),
        riskLevel = ToolRiskLevel.HIGH,
        permissionRequirement = "Optional Android Accessibility Service + Confirmation",
        defaultEnabled = false,
        executor = { args ->
          val action = args["action"]?.jsonPrimitive?.content.orEmpty()
          AssistantAccessibilityService.performSafeGlobalAction(action).fold(
            onSuccess = { ToolExecutionResult(true, it) },
            onFailure = { ToolExecutionResult(false, it.message ?: "Accessibility action failed.") },
          )
        },
      ),
    ) + deviceControlRegistrar?.buildTools().orEmpty()
}
