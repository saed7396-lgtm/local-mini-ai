package com.example

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import com.example.agent.controller.AgentController
import com.example.agent.permissions.PermissionSafetyManager
import com.example.agent.tools.DeviceControlToolRegistrar
import com.example.agent.tools.ToolRegistry
import com.example.ai.inference.LlamatikLlmEngine
import com.example.ai.inference.LocalLlmEngine
import com.example.android.applications.AppOperationsProvider
import com.example.android.device.AppSecurityAuditAdapter
import com.example.android.device.ClipboardHelper
import com.example.android.device.DeviceDiagnosticsAdapter
import com.example.android.device.DeviceInfoProvider
import com.example.android.device.DeviceSettingsControlAdapter
import com.example.android.device.SystemSettingsLauncher
import com.example.android.files.SafeFileOperationsProvider
import com.example.core.model.SearchProviderOption
import com.example.data.database.OfflineChatDatabase
import com.example.data.preferences.SecureKeyStore
import com.example.data.preferences.SettingsDataStore
import com.example.data.repositories.AgentRepository
import com.example.data.repositories.ChatRepository
import com.example.data.repositories.DeviceControlRepository
import com.example.data.repositories.MemoryRepository
import com.example.data.repositories.ModelRepository
import com.example.data.repositories.NotesRepository
import com.example.data.repositories.PersonalityRepository
import com.example.devicecontrol.engine.DeviceControlExecutor
import com.example.devicecontrol.engine.DeviceControlPromptEngine
import com.example.devicecontrol.oem.DeviceProfileDetector
import com.example.documents.LocalDocumentProcessor
import com.example.network.ConnectivityMonitor
import com.example.network.WebSearchService
import com.example.voice.VoiceInputManager
import com.example.voice.VoiceOutputManager
import com.example.work.ModelMaintenanceWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class AppContainer(context: Context) {
  val database: OfflineChatDatabase = OfflineChatDatabase.getInstance(context)
  val settingsDataStore = SettingsDataStore(context)
  val secureKeyStore = SecureKeyStore(context)

  val chatRepository = ChatRepository(database.conversationDao(), database.messageDao())
  val memoryRepository = MemoryRepository(database.memoryDao())
  val notesRepository = NotesRepository(database.noteDao())
  val personalityRepository = PersonalityRepository(database.personalityDao())
  val modelRepository = ModelRepository(context, database.localModelDao())
  val agentRepository =
    AgentRepository(
      database.toolConfigDao(),
      database.agentLogDao(),
      database.authorizedFolderDao(),
    )
  val deviceControlRepository =
    DeviceControlRepository(
      database.deviceControlOperationDao(),
      database.learnedPlanTemplateDao(),
    )

  val llmEngine: LocalLlmEngine = LlamatikLlmEngine(context)

  val deviceInfoProvider = DeviceInfoProvider(context)
  val appOperationsProvider = AppOperationsProvider(context)
  val safeFileOperationsProvider = SafeFileOperationsProvider(context, agentRepository)
  val systemSettingsLauncher = SystemSettingsLauncher(context)
  val clipboardHelper = ClipboardHelper(context)
  val connectivityMonitor = ConnectivityMonitor(context)
  val webSearchService = WebSearchService(context, secureKeyStore, agentRepository)

  val deviceProfileDetector = DeviceProfileDetector(context)
  val deviceDiagnosticsAdapter =
    DeviceDiagnosticsAdapter(context, deviceInfoProvider, deviceProfileDetector)
  val appSecurityAuditAdapter =
    AppSecurityAuditAdapter(
      context = context,
      appOperationsProvider = appOperationsProvider,
      diagnosticsAdapter = deviceDiagnosticsAdapter,
      profileDetector = deviceProfileDetector,
    )
  val deviceSettingsControlAdapter = DeviceSettingsControlAdapter(context, settingsDataStore)

  val deviceControlPromptEngine =
    DeviceControlPromptEngine(
      profileDetector = deviceProfileDetector,
      diagnosticsAdapter = deviceDiagnosticsAdapter,
      repository = deviceControlRepository,
      llmEngine = llmEngine,
    )

  val deviceControlExecutor =
    DeviceControlExecutor(
      diagnosticsAdapter = deviceDiagnosticsAdapter,
      securityAuditAdapter = appSecurityAuditAdapter,
      settingsControlAdapter = deviceSettingsControlAdapter,
      systemSettingsLauncher = systemSettingsLauncher,
      profileDetector = deviceProfileDetector,
      settingsDataStore = settingsDataStore,
      repository = deviceControlRepository,
      agentRepository = agentRepository,
    )

  val deviceControlToolRegistrar =
    DeviceControlToolRegistrar(
      diagnosticsAdapter = deviceDiagnosticsAdapter,
      securityAuditAdapter = appSecurityAuditAdapter,
      settingsControlAdapter = deviceSettingsControlAdapter,
      systemSettingsLauncher = systemSettingsLauncher,
      profileDetector = deviceProfileDetector,
      settingsDataStore = settingsDataStore,
      promptEngineProvider = { deviceControlPromptEngine },
      executorProvider = { deviceControlExecutor },
    )

  @Volatile var activeSearchProvider: SearchProviderOption = SearchProviderOption.AUTO

  val toolRegistry =
    ToolRegistry(
      deviceInfoProvider = deviceInfoProvider,
      appOperationsProvider = appOperationsProvider,
      fileOperationsProvider = safeFileOperationsProvider,
      systemSettingsLauncher = systemSettingsLauncher,
      clipboardHelper = clipboardHelper,
      notesRepository = notesRepository,
      webSearchService = webSearchService,
      searchProviderLookup = { activeSearchProvider },
      deviceControlRegistrar = deviceControlToolRegistrar,
    )
  val permissionSafetyManager = PermissionSafetyManager(agentRepository)
  val agentController = AgentController(toolRegistry, permissionSafetyManager)

  val documentProcessor = LocalDocumentProcessor(context)
  val voiceInputManager = VoiceInputManager(context)
  val voiceOutputManager = VoiceOutputManager(context)
}

class OfflineChatApp : Application() {
  lateinit var container: AppContainer
    private set

  private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private var startedActivities = 0

  override fun onCreate() {
    super.onCreate()
    container = AppContainer(this)
    appScope.launch {
      container.personalityRepository.ensureDefaultPersonalities()
      container.modelRepository.discoverLocalModels()
    }
    appScope.launch {
      container.settingsDataStore.settingsFlow.collect { settings ->
        container.activeSearchProvider = settings.searchProvider
      }
    }
    ModelMaintenanceWorker.schedule(this)

    registerActivityLifecycleCallbacks(
      object : ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
        override fun onActivityStarted(activity: Activity) { startedActivities++ }
        override fun onActivityResumed(activity: Activity) {}
        override fun onActivityPaused(activity: Activity) {}
        override fun onActivityStopped(activity: Activity) {
          startedActivities = (startedActivities - 1).coerceAtLeast(0)
          if (startedActivities == 0) {
            appScope.launch {
              val settings = container.settingsDataStore.settingsFlow.first()
              if (settings.autoUnloadOnBackground) {
                container.llmEngine.cancelGeneration()
              }
            }
          }
        }
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
        override fun onActivityDestroyed(activity: Activity) {}
      }
    )
  }
}
