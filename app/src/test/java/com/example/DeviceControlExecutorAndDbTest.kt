package com.example

import android.content.Context
import android.media.AudioManager
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import java.util.UUID
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import org.robolectric.Shadows
import com.example.android.applications.AppOperationsProvider
import com.example.android.device.AppSecurityAuditAdapter
import com.example.android.device.DeviceDiagnosticsAdapter
import com.example.android.device.DeviceInfoProvider
import com.example.android.device.DeviceSettingsControlAdapter
import com.example.android.device.SystemSettingsLauncher
import com.example.data.database.OfflineChatDatabase
import com.example.data.preferences.SettingsDataStore
import com.example.data.repositories.AgentRepository
import com.example.data.repositories.DeviceControlRepository
import com.example.devicecontrol.engine.DeviceControlExecutor
import com.example.devicecontrol.model.DeviceControlDomain
import com.example.devicecontrol.model.DeviceControlPlan
import com.example.devicecontrol.model.PlannedDeviceOperation
import com.example.devicecontrol.oem.DeviceProfileDetector
import com.example.work.DeviceControlWorker
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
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
class DeviceControlExecutorAndDbTest {

  private lateinit var context: Context
  private lateinit var db: OfflineChatDatabase
  private lateinit var repository: DeviceControlRepository
  private lateinit var settingsAdapter: DeviceSettingsControlAdapter
  private lateinit var executor: DeviceControlExecutor

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    db = Room.inMemoryDatabaseBuilder(context, OfflineChatDatabase::class.java).allowMainThreadQueries().build()
    repository = DeviceControlRepository(db.deviceControlOperationDao(), db.learnedPlanTemplateDao())
    val agentRepo = AgentRepository(db.toolConfigDao(), db.agentLogDao(), db.authorizedFolderDao())
    val settingsStore = SettingsDataStore(context)
    val detector = DeviceProfileDetector(context)
    val diagnostics = DeviceDiagnosticsAdapter(context, DeviceInfoProvider(context), detector)
    val securityAudit = AppSecurityAuditAdapter(context, AppOperationsProvider(context), diagnostics, detector)
    settingsAdapter = DeviceSettingsControlAdapter(context, settingsStore)
    val settingsLauncher = SystemSettingsLauncher(context)

    executor =
      DeviceControlExecutor(
        diagnosticsAdapter = diagnostics,
        securityAuditAdapter = securityAudit,
        settingsControlAdapter = settingsAdapter,
        systemSettingsLauncher = settingsLauncher,
        profileDetector = detector,
        settingsDataStore = settingsStore,
        repository = repository,
        agentRepository = agentRepo,
      )
  }

  @After
  fun tearDown() {
    db.close()
  }

  @Test
  fun `executes audio modification, verifies live state, persists Room ledger, and rolls back cleanly`() = runTest {
    val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val maxMedia = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(10)
    val initialIndex = (maxMedia * 0.8f).toInt().coerceIn(1, maxMedia)
    am.setStreamVolume(AudioManager.STREAM_MUSIC, initialIndex, 0)
    val beforeSnapshot = settingsAdapter.captureAudioState()

    val plan =
      DeviceControlPlan(
        planId = "plan-audio-1",
        sessionId = "sess-audio-1",
        originalRequest = "Set media volume to 20%",
        intent = "adjust_audio_controls",
        intentSummary = "Lower media volume to 20%.",
        domain = DeviceControlDomain.AUDIO,
        riskLevel = 2,
        requiresConfirmation = false,
        operations = listOf(
          PlannedDeviceOperation(
            stepOrder = 1,
            tool = "adjust_device_volume",
            action = "modify_audio",
            parameters = buildJsonObject {
              put("stream", "media")
              put("percent", 20)
            },
            description = "Set media volume to 20%",
            rollbackTool = "adjust_device_volume",
          )
        ),
        rollbackAvailable = true,
      )

    val report = executor.executePlan(plan)
    assertTrue(report.overallSuccess)
    assertEquals(1, report.verifiedCount)
    assertEquals(1, report.reversibleOperationsCount)

    val updatedAudio = settingsAdapter.captureAudioState()
    assertTrue(updatedAudio.mediaVolume < beforeSnapshot.mediaVolume)

    val history = repository.observeHistory().first()
    assertEquals(1, history.size)
    assertTrue(history.first().verified)
    assertTrue(history.first().rollbackAvailable)
    assertFalse(history.first().rolledBack)

    // Roll back and confirm original volume is restored and verified
    val rollback = executor.undoLastOperation()
    assertTrue(rollback.success)
    assertEquals(1, rollback.revertedCount)
    assertEquals(beforeSnapshot.mediaVolume, settingsAdapter.captureAudioState().mediaVolume)

    val historyAfterUndo = repository.observeHistory().first()
    assertTrue(historyAfterUndo.first().rolledBack)
  }

  private fun ensureSyncWorkManager() {
    if (!WorkManager.isInitialized()) {
      val bgExecutor = Executors.newSingleThreadExecutor()
      val syncExecutor = Executor { runnable -> runnable.run() }
      WorkManager.initialize(
        context,
        Configuration.Builder()
          .setExecutor(bgExecutor)
          .setTaskExecutor(syncExecutor)
          .build(),
      )
    }
  }

  private fun awaitWorkTerminal(wm: WorkManager, workId: UUID): WorkInfo? {
    var info = wm.getWorkInfoById(workId).get()
    val deadline = System.currentTimeMillis() + 5000L
    while (info != null && !info.state.isFinished && System.currentTimeMillis() < deadline) {
      Shadows.shadowOf(Looper.getMainLooper()).idle()
      Thread.sleep(20)
      info = wm.getWorkInfoById(workId).get()
    }
    return info
  }

  @Test
  fun `level 3 plan without confirmation is paused safely in executor and refused in background worker`() = runTest {
    ensureSyncWorkManager()
    val wm = WorkManager.getInstance(context)

    val highRiskPlan =
      DeviceControlPlan(
        planId = "plan-l3",
        sessionId = "sess-l3",
        originalRequest = "Uninstall com.example.unused",
        intent = "request_app_uninstall",
        intentSummary = "Prompt uninstall",
        domain = DeviceControlDomain.APPS,
        riskLevel = 3,
        requiresConfirmation = true,
        operations = listOf(
          PlannedDeviceOperation(
            stepOrder = 1,
            tool = "request_app_uninstall",
            action = "uninstall_prompt",
            parameters = buildJsonObject { put("app_or_package", "com.example.unused") },
          )
        ),
      )

    val executorReport = executor.executePlan(highRiskPlan, userConfirmedSensitiveActions = false)
    assertFalse(executorReport.overallSuccess)
    assertTrue(executorReport.summary.contains("Confirmation required"))

    // Verify WorkManager refuses unconfirmed Level 3 tasks silently
    val workId = DeviceControlWorker.enqueuePlan(context, highRiskPlan, userConfirmedLevel3 = false)
    val info = awaitWorkTerminal(wm, workId)
    assertEquals(WorkInfo.State.FAILED, info?.state)
    assertTrue(
      info?.outputData?.getString(DeviceControlWorker.KEY_RESULT_SUMMARY)?.contains("Level 3") == true
    )
  }

  @Test
  fun `background worker executes safe level 0 diagnostic plan end to end`() {
    ensureSyncWorkManager()
    val wm = WorkManager.getInstance(context)

    val diagPlan =
      DeviceControlPlan(
        planId = "plan-bg-diag",
        sessionId = "sess-bg-diag",
        originalRequest = "Check overall device health",
        intent = "full_system_health_check",
        intentSummary = "Collect hardware diagnostics",
        domain = DeviceControlDomain.SYSTEM_DIAGNOSTICS,
        riskLevel = 0,
        requiresConfirmation = false,
        operations = listOf(
          PlannedDeviceOperation(
            stepOrder = 1,
            tool = "inspect_device_health",
            action = "read",
            description = "Inspect device health",
          )
        ),
      )

    val workId = DeviceControlWorker.enqueuePlan(context, diagPlan, userConfirmedLevel3 = false)
    val info = awaitWorkTerminal(wm, workId)
    assertEquals(WorkInfo.State.SUCCEEDED, info?.state)
    assertTrue(info?.outputData?.getBoolean(DeviceControlWorker.KEY_OVERALL_SUCCESS, false) == true)
  }
}
