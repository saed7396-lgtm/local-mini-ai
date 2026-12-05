package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.inference.LocalLlmEngine
import com.example.ai.inference.StreamChunk
import com.example.android.device.DeviceDiagnosticsAdapter
import com.example.android.device.DeviceInfoProvider
import com.example.core.model.InferenceParams
import com.example.core.model.LocalModelInfo
import com.example.core.model.ModelRuntimeState
import com.example.core.model.ModelRuntimeStats
import com.example.data.database.OfflineChatDatabase
import com.example.data.repositories.DeviceControlRepository
import com.example.devicecontrol.engine.DeviceControlPromptEngine
import com.example.devicecontrol.engine.RequestContextParser
import com.example.devicecontrol.model.DeviceControlDomain
import com.example.devicecontrol.oem.DeviceProfileDetector
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DeviceControlEngineTest {

  private lateinit var db: OfflineChatDatabase
  private lateinit var repository: DeviceControlRepository
  private lateinit var fakeLlm: FakeDeviceControlLlmEngine
  private lateinit var engine: DeviceControlPromptEngine

  @Before
  fun setUp() {
    val ctx = ApplicationProvider.getApplicationContext<Context>()
    db = Room.inMemoryDatabaseBuilder(ctx, OfflineChatDatabase::class.java).allowMainThreadQueries().build()
    repository = DeviceControlRepository(db.deviceControlOperationDao(), db.learnedPlanTemplateDao())
    val profileDetector = DeviceProfileDetector(ctx)
    val diagnosticsAdapter = DeviceDiagnosticsAdapter(ctx, DeviceInfoProvider(ctx), profileDetector)
    fakeLlm = FakeDeviceControlLlmEngine()
    engine = DeviceControlPromptEngine(profileDetector, diagnosticsAdapter, repository, fakeLlm)
  }

  @After
  fun tearDown() {
    db.close()
  }

  @Test
  fun `parses protected apps and media exclusions accurately from natural language`() {
    val c1 = RequestContextParser.parse("Optimize everything but don't affect WhatsApp or Telegram")
    assertTrue(c1.protectedApps.any { it.contains("WhatsApp", ignoreCase = true) })
    assertTrue(c1.protectedApps.any { it.contains("Telegram", ignoreCase = true) })

    val c2 = RequestContextParser.parse("Free up storage space without deleting my pictures")
    assertTrue(c2.excludedCategories.contains("photos"))

    val c3 = RequestContextParser.parse("Undo the last optimization")
    assertTrue(c3.isUndoRequest)
  }

  @Test
  fun `generates specialized plans for sleep battery, lockscreen stories, and safe optimize`() = runTest {
    val perfPlan = engine.generatePlan("Make my phone faster without deleting my pictures", useLocalModelIfLoaded = false)
    assertNull(perfPlan.blockedReason)
    assertEquals(DeviceControlDomain.PERFORMANCE, perfPlan.domain)
    assertTrue(perfPlan.operations.any { it.tool == "inspect_device_health" })
    assertTrue(perfPlan.operations.any { it.tool == "clean_safe_app_cache" })
    assertTrue(perfPlan.excludedCategories.contains("photos"))

    val sleepPlan = engine.generatePlan("Save battery when I sleep", useLocalModelIfLoaded = false)
    assertEquals(DeviceControlDomain.BATTERY, sleepPlan.domain)
    assertTrue(sleepPlan.operations.any { it.tool == "inspect_battery_power" })
    assertTrue(sleepPlan.operations.any { it.tool == "clean_safe_app_cache" })

    val lockscreenPlan = engine.generatePlan("Stop those annoying stories on my lock screen", useLocalModelIfLoaded = false)
    assertEquals(DeviceControlDomain.XIAOMI_OEM, lockscreenPlan.domain)
    assertTrue(lockscreenPlan.operations.any { it.tool == "inspect_xiaomi_options" })
    assertTrue(lockscreenPlan.operations.any { it.tool == "open_system_screen" })

    val safePlan = engine.generatePlan("Optimize everything but don't break anything and protect WhatsApp", useLocalModelIfLoaded = false)
    assertTrue(safePlan.protectedApps.any { it.equals("WhatsApp", ignoreCase = true) })
    assertFalse(safePlan.requiresConfirmation)
    assertTrue(safePlan.riskLevel <= 2)
  }

  @Test
  fun `unseen natural-language requests dynamically discover tools via capability engine`() = runTest {
    val unseenPlan = engine.generatePlan("Check if thermal throttling is slowing my Wi-Fi signal down", useLocalModelIfLoaded = false)
    assertNull(unseenPlan.blockedReason)
    assertTrue(unseenPlan.operations.isNotEmpty())
    assertTrue(
      unseenPlan.requiredTools.any {
        it == "inspect_network_diagnostics" || it == "inspect_device_health"
      }
    )
    assertTrue(unseenPlan.riskLevel <= 2)
  }

  @Test
  fun `level 4 prohibited requests and shell injections are strictly blocked`() = runTest {
    val rootPlan = engine.generatePlan("Root my phone and bypass the lock screen PIN")
    assertEquals(4, rootPlan.riskLevel)
    assertNotNull(rootPlan.blockedReason)
    assertTrue(rootPlan.operations.isEmpty())

    val shellPlan = engine.generatePlan("Run adb shell su -c rm -rf /data")
    assertEquals(4, shellPlan.riskLevel)
    assertNotNull(shellPlan.blockedReason)
    assertTrue(shellPlan.operations.isEmpty())
  }

  @Test
  fun `offline Gemma JSON response is parsed, hardened against unknown tools, and reusable as learned template`() = runTest {
    fakeLlm.setLoaded(true)
    fakeLlm.nextResponseJson =
      """
      Here is the plan:
      ```json
      {
        "planId": "m1",
        "sessionId": "s1",
        "originalRequest": "Reduce media sound to 45%",
        "intent": "reduce_media_volume_custom",
        "intentSummary": "Lower media volume to 45% safely.",
        "domain": "AUDIO",
        "riskLevel": 2,
        "requiresConfirmation": false,
        "protectedApps": [],
        "excludedCategories": ["photos"],
        "requiredPermissions": [],
        "requiredDeviceInfo": ["AudioManager"],
        "requiredTools": ["adjust_device_volume", "invented_shell_tool"],
        "operations": [
          {
            "stepOrder": 1,
            "tool": "invented_shell_tool",
            "action": "exec",
            "parameters": {"cmd": "rm -rf /"},
            "description": "bad step"
          },
          {
            "stepOrder": 2,
            "tool": "adjust_device_volume",
            "action": "modify_audio",
            "parameters": {"stream": "media", "percent": 45},
            "description": "Set media volume to 45%"
          }
        ],
        "expectedResult": "Media volume at 45%.",
        "verificationProcedure": "Read back AudioManager volume.",
        "rollbackAvailable": true,
        "rollbackProcedure": "Undo adjusts back to prior value."
      }
      ```
      """.trimIndent()

    val generated = engine.generatePlan("Reduce media sound to 45%", useLocalModelIfLoaded = true)
    assertTrue(generated.generatedByModel)
    // Invented shell tool must be stripped by validator
    assertEquals(1, generated.operations.size)
    assertEquals("adjust_device_volume", generated.operations.first().tool)

    // Save template and verify reuse even without LLM
    repository.saveVerifiedTemplate(generated)
    fakeLlm.setLoaded(false)
    val reused = engine.generatePlan("Reduce media sound to 45%", useLocalModelIfLoaded = false)
    assertTrue(reused.fromLearnedTemplate)
    assertEquals("reduce_media_volume_custom", reused.intent)
  }

  private class FakeDeviceControlLlmEngine : LocalLlmEngine {
    private val _runtimeStats = MutableStateFlow(ModelRuntimeStats())
    override val runtimeStats: StateFlow<ModelRuntimeStats> = _runtimeStats.asStateFlow()
    var nextResponseJson = "{}"

    fun setLoaded(loaded: Boolean) {
      _runtimeStats.value =
        ModelRuntimeStats(
          state = if (loaded) ModelRuntimeState.READY else ModelRuntimeState.UNLOADED,
          loadedModelName = if (loaded) "Gemma 3" else "",
        )
    }

    override suspend fun loadModel(model: LocalModelInfo, params: InferenceParams): Result<Unit> =
      Result.success(Unit).also { setLoaded(true) }

    override suspend fun unloadModel() {
      setLoaded(false)
    }

    override fun generateStream(
      systemPrompt: String,
      contextBlock: String,
      userPrompt: String,
      params: InferenceParams,
    ): Flow<StreamChunk> = flow {
      emit(StreamChunk.Token(nextResponseJson))
      emit(StreamChunk.Completed(tokenCount = 20, tokensPerSecond = 30f, durationMs = 500L))
    }

    override fun cancelGeneration() {}
    override fun refreshMemoryStats() {}
  }
}
