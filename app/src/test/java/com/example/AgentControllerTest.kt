package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.agent.controller.AgentController
import com.example.agent.controller.ToolCallParseResult
import com.example.agent.permissions.PermissionSafetyManager
import com.example.agent.tools.ToolRegistry
import com.example.android.applications.AppOperationsProvider
import com.example.android.device.ClipboardHelper
import com.example.android.device.DeviceInfoProvider
import com.example.android.device.SystemSettingsLauncher
import com.example.android.files.SafeFileOperationsProvider
import com.example.core.model.AppSettings
import com.example.core.model.RiskPolicy
import com.example.data.database.OfflineChatDatabase
import com.example.data.preferences.SecureKeyStore
import com.example.data.repositories.AgentRepository
import com.example.data.repositories.NotesRepository
import com.example.network.WebSearchService
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AgentControllerTest {

  private lateinit var db: OfflineChatDatabase
  private lateinit var agentController: AgentController
  private lateinit var agentRepo: AgentRepository
  private lateinit var notesRepo: NotesRepository
  private lateinit var registry: ToolRegistry

  @Before
  fun setUp() {
    val ctx = ApplicationProvider.getApplicationContext<Context>()
    db = Room.inMemoryDatabaseBuilder(ctx, OfflineChatDatabase::class.java).allowMainThreadQueries().build()
    agentRepo = AgentRepository(db.toolConfigDao(), db.agentLogDao(), db.authorizedFolderDao())
    notesRepo = NotesRepository(db.noteDao())
    val mockClient =
      OkHttpClient.Builder()
        .addInterceptor(
          Interceptor { chain ->
            val req = chain.request()
            val body =
              """["android",["Android OS"],["Mobile OS"],["https://en.wikipedia.org/wiki/Android"]]"""
            Response.Builder()
              .request(req)
              .protocol(Protocol.HTTP_1_1)
              .code(200)
              .message("OK")
              .body(body.toResponseBody("application/json".toMediaType()))
              .build()
          }
        )
        .build()
    val webService = WebSearchService(ctx, SecureKeyStore(ctx), agentRepo, client = mockClient)
    registry =
      ToolRegistry(
        deviceInfoProvider = DeviceInfoProvider(ctx),
        appOperationsProvider = AppOperationsProvider(ctx),
        fileOperationsProvider = SafeFileOperationsProvider(ctx, agentRepo),
        systemSettingsLauncher = SystemSettingsLauncher(ctx),
        clipboardHelper = ClipboardHelper(ctx),
        notesRepository = notesRepo,
        webSearchService = webService,
      )
    agentController = AgentController(registry, PermissionSafetyManager(agentRepo))
  }

  @After
  fun tearDown() {
    db.close()
  }

  @Test
  fun `parse valid tool call succeeds`() {
    val output = """<tool_call>{"tool":"get_device_info","arguments":{}}</tool_call>"""
    val result = agentController.parseToolCall(output)
    assertTrue(result is ToolCallParseResult.Valid)
    assertEquals("get_device_info", (result as ToolCallParseResult.Valid).call.toolName)
  }

  @Test
  fun `parse rejects unknown tool`() {
    val output = """<tool_call>{"tool":"run_shell_command","arguments":{"cmd":"rm -rf"}}</tool_call>"""
    val result = agentController.parseToolCall(output)
    assertTrue(result is ToolCallParseResult.Malformed)
  }

  @Test
  fun `parse rejects malformed json`() {
    val output = """<tool_call>{"tool":"get_device_info", arguments: broken}</tool_call>"""
    val result = agentController.parseToolCall(output)
    assertTrue(result is ToolCallParseResult.Malformed)
  }

  @Test
  fun `parse rejects path traversal filename`() {
    val output =
      """<tool_call>{"tool":"create_text_file","arguments":{"folder_uri":"content://com.android.externalstorage.documents/tree/primary","file_name":"../secret.txt","content":"hi"}}</tool_call>"""
    val result = agentController.parseToolCall(output)
    assertTrue(result is ToolCallParseResult.Malformed)
  }

  @Test
  fun `parse rejects ssrf local url on fetch_webpage`() {
    val output =
      """<tool_call>{"tool":"fetch_webpage","arguments":{"url":"https://127.0.0.1/admin"}}</tool_call>"""
    val result = agentController.parseToolCall(output)
    assertTrue(result is ToolCallParseResult.Malformed)
  }

  @Test
  fun `parse detects plain response without tool tags`() {
    val result = agentController.parseToolCall("Here is a helpful offline answer.")
    assertTrue(result is ToolCallParseResult.NoToolCall)
  }

  @Test
  fun `high risk tool requires confirmation and blocks when user denies`() = runBlocking {
    val parsed =
      agentController.parseToolCall(
        """<tool_call>{"tool":"delete_file","arguments":{"file_uri":"content://com.android.externalstorage.documents/document/test"}}</tool_call>"""
      ) as ToolCallParseResult.Valid

    var confirmationShown = false
    val record =
      agentController.executeValidatedTool(
        call = parsed.call,
        settings = AppSettings(agentEnabled = true, highRiskPolicy = RiskPolicy.ALWAYS_CONFIRM),
        toolEnabledMap = mapOf("delete_file" to true),
        conversationId = "conv-1",
        requestConfirmation = {
          confirmationShown = true
          false
        },
      )

    assertTrue(confirmationShown)
    assertFalse(record.success)
    assertTrue(record.resultSummary.contains("denied", ignoreCase = true))
  }

  @Test
  fun `low risk device info and math tools execute when agent enabled`() = runBlocking {
    val parsedInfo =
      agentController.parseToolCall(
        """<tool_call>{"tool":"get_device_info","arguments":{}}</tool_call>"""
      ) as ToolCallParseResult.Valid

    val infoRecord =
      agentController.executeValidatedTool(
        call = parsedInfo.call,
        settings = AppSettings(agentEnabled = true, lowRiskPolicy = RiskPolicy.AUTO_IF_ENABLED),
        toolEnabledMap = mapOf("get_device_info" to true),
        conversationId = "conv-1",
        requestConfirmation = { true },
      )
    assertTrue(infoRecord.success)
    assertTrue(infoRecord.resultSummary.contains("manufacturer"))

    val parsedMath =
      agentController.parseToolCall(
        """<tool_call>{"tool":"calculate_math","arguments":{"expression":"(12 + 8) * 3"}}</tool_call>"""
      ) as ToolCallParseResult.Valid
    val mathRecord =
      agentController.executeValidatedTool(
        call = parsedMath.call,
        settings = AppSettings(agentEnabled = true, lowRiskPolicy = RiskPolicy.AUTO_IF_ENABLED),
        toolEnabledMap = mapOf("calculate_math" to true),
        conversationId = "conv-1",
        requestConfirmation = { true },
      )
    assertTrue(mathRecord.success)
    assertTrue(mathRecord.resultSummary.contains("60"))
  }

  @Test
  fun `notes tools create and read note inside agent controller`() = runBlocking {
    val createCall =
      agentController.parseToolCall(
        """<tool_call>{"tool":"create_note","arguments":{"title":"Release Plan","content":"Ship v1.1 after tests"}}</tool_call>"""
      ) as ToolCallParseResult.Valid

    val created =
      agentController.executeValidatedTool(
        call = createCall.call,
        settings = AppSettings(agentEnabled = true, mediumRiskPolicy = RiskPolicy.AUTO_IF_ENABLED),
        toolEnabledMap = mapOf("create_note" to true),
        conversationId = "conv-1",
        requestConfirmation = { true },
      )
    assertTrue("create_note failed: ${created.resultSummary}", created.success)

    val readCall =
      agentController.parseToolCall(
        """<tool_call>{"tool":"read_note","arguments":{"id_or_title":"Release Plan"}}</tool_call>"""
      ) as ToolCallParseResult.Valid
    val read =
      agentController.executeValidatedTool(
        call = readCall.call,
        settings = AppSettings(agentEnabled = true, lowRiskPolicy = RiskPolicy.AUTO_IF_ENABLED),
        toolEnabledMap = mapOf("read_note" to true),
        conversationId = "conv-1",
        requestConfirmation = { true },
      )
    assertTrue(read.success)
    assertTrue(read.resultSummary.contains("Ship v1.1"))
  }

  @Test
  fun `online tool is blocked when offline or strictOfflineMode and executes when hybrid online`() = runBlocking {
    val offlineCatalog = registry.buildSystemPromptToolCatalog(emptyMap(), allowOnlineTools = false)
    val hybridCatalog = registry.buildSystemPromptToolCatalog(emptyMap(), allowOnlineTools = true)
    assertFalse(offlineCatalog.contains("web_search"))
    assertTrue(hybridCatalog.contains("web_search"))

    val parsed =
      agentController.parseToolCall(
        """<tool_call>{"tool":"web_search","arguments":{"query":"Android"}}</tool_call>"""
      ) as ToolCallParseResult.Valid

    val blockedOffline =
      agentController.executeValidatedTool(
        call = parsed.call,
        settings = AppSettings(agentEnabled = true, onlineToolsEnabled = true, strictOfflineMode = false),
        toolEnabledMap = mapOf("web_search" to true),
        conversationId = "conv-1",
        isNetworkAvailable = false,
        requestConfirmation = { true },
      )
    assertFalse(blockedOffline.success)
    assertTrue(blockedOffline.resultSummary.contains("internet", ignoreCase = true))

    val allowedOnline =
      agentController.executeValidatedTool(
        call = parsed.call,
        settings = AppSettings(
          agentEnabled = true,
          onlineToolsEnabled = true,
          strictOfflineMode = false,
          lowRiskPolicy = RiskPolicy.AUTO_IF_ENABLED,
        ),
        toolEnabledMap = mapOf("web_search" to true),
        conversationId = "conv-1",
        isNetworkAvailable = true,
        requestConfirmation = { true },
      )
    assertTrue("web_search failed: ${allowedOnline.resultSummary}", allowedOnline.success)
    assertTrue(allowedOnline.isOnlineTool)
    assertTrue("unexpected output: ${allowedOnline.resultSummary}", allowedOnline.resultSummary.contains("Android"))
  }
}
