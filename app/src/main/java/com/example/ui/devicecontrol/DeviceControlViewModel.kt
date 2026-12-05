package com.example.ui.devicecontrol

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.example.AppContainer
import com.example.android.device.DeviceHealthDiagnostics
import com.example.devicecontrol.engine.DeviceControlCommandLibrary
import com.example.devicecontrol.model.DeviceControlExecutionReport
import com.example.devicecontrol.model.DeviceControlPlan
import com.example.devicecontrol.model.DeviceOperationHistoryItem
import com.example.devicecontrol.model.LearnedPlanTemplate
import com.example.work.DeviceControlWorker
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DeviceControlUiState(
  val diagnostics: DeviceHealthDiagnostics? = null,
  val requestInput: String = "",
  val currentPlan: DeviceControlPlan? = null,
  val lastReport: DeviceControlExecutionReport? = null,
  val pendingConfirmPlan: DeviceControlPlan? = null,
  val isPlanning: Boolean = false,
  val isExecuting: Boolean = false,
  val backgroundStatus: String? = null,
  val activeWorkId: String? = null,
  val history: List<DeviceOperationHistoryItem> = emptyList(),
  val learnedTemplates: List<LearnedPlanTemplate> = emptyList(),
  val commandLibraryCount: Int = DeviceControlCommandLibrary.commandLibrary.size,
  val statusMessage: String? = null,
)

private data class WorkingUiState(
  val diagnostics: DeviceHealthDiagnostics? = null,
  val requestInput: String = "",
  val currentPlan: DeviceControlPlan? = null,
  val lastReport: DeviceControlExecutionReport? = null,
  val pendingConfirmPlan: DeviceControlPlan? = null,
  val isPlanning: Boolean = false,
  val isExecuting: Boolean = false,
  val backgroundStatus: String? = null,
  val activeWorkId: String? = null,
  val statusMessage: String? = null,
)

class DeviceControlViewModel(
  private val appContext: Context,
  private val container: AppContainer,
) : ViewModel() {

  private val workingState = MutableStateFlow(WorkingUiState())
  private var workObserverJob: Job? = null

  val uiState: StateFlow<DeviceControlUiState> =
    combine(
      workingState,
      container.deviceControlRepository.observeHistory(),
      container.deviceControlRepository.observeLearnedTemplates(),
    ) { work, history, templates ->
      DeviceControlUiState(
        diagnostics = work.diagnostics,
        requestInput = work.requestInput,
        currentPlan = work.currentPlan,
        lastReport = work.lastReport,
        pendingConfirmPlan = work.pendingConfirmPlan,
        isPlanning = work.isPlanning,
        isExecuting = work.isExecuting,
        backgroundStatus = work.backgroundStatus,
        activeWorkId = work.activeWorkId,
        history = history,
        learnedTemplates = templates,
        statusMessage = work.statusMessage,
      )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DeviceControlUiState())

  init {
    refreshDiagnostics()
  }

  fun refreshDiagnostics() {
    viewModelScope.launch {
      val diag = withContext(Dispatchers.Default) { container.deviceDiagnosticsAdapter.collectDiagnostics() }
      workingState.value = workingState.value.copy(diagnostics = diag)
    }
  }

  fun updateRequestInput(text: String) {
    workingState.value = workingState.value.copy(requestInput = text)
  }

  fun generatePlan(rawPrompt: String = workingState.value.requestInput) {
    val clean = rawPrompt.trim()
    if (clean.isBlank()) {
      workingState.value = workingState.value.copy(statusMessage = "Enter a natural-language device request first.")
      return
    }
    viewModelScope.launch {
      workingState.value = workingState.value.copy(
        requestInput = clean,
        isPlanning = true,
        lastReport = null,
      )
      val plan =
        withContext(Dispatchers.Default) {
          container.deviceControlPromptEngine.generatePlan(clean, useLocalModelIfLoaded = true)
        }
      workingState.value = workingState.value.copy(
        isPlanning = false,
        currentPlan = plan,
        statusMessage =
          if (plan.blockedReason != null) "Safety Block: ${plan.blockedReason}"
          else "Generated ${plan.riskClassification.label} plan (${plan.operations.size} steps).",
      )
    }
  }

  fun executeCurrentPlan(confirmedSensitive: Boolean = false) {
    val plan = workingState.value.currentPlan ?: return
    if (plan.blockedReason != null || plan.riskLevel >= 4) {
      workingState.value = workingState.value.copy(statusMessage = plan.blockedReason ?: "Level 4 Blocked.")
      return
    }
    if ((plan.requiresConfirmation || plan.riskLevel >= 3) && !confirmedSensitive) {
      workingState.value = workingState.value.copy(pendingConfirmPlan = plan)
      return
    }
    viewModelScope.launch {
      workingState.value = workingState.value.copy(
        pendingConfirmPlan = null,
        isExecuting = true,
      )
      val report =
        withContext(Dispatchers.IO) {
          container.deviceControlExecutor.executePlan(
            plan = plan,
            userConfirmedSensitiveActions = confirmedSensitive,
          )
        }
      val diag = withContext(Dispatchers.Default) { container.deviceDiagnosticsAdapter.collectDiagnostics() }
      workingState.value = workingState.value.copy(
        isExecuting = false,
        lastReport = report,
        diagnostics = diag,
        statusMessage = report.summary,
      )
    }
  }

  fun scheduleBackgroundExecution(confirmedSensitive: Boolean = false) {
    val plan = workingState.value.currentPlan ?: return
    if (plan.blockedReason != null || plan.riskLevel >= 4) {
      workingState.value = workingState.value.copy(statusMessage = plan.blockedReason ?: "Level 4 Blocked.")
      return
    }
    if ((plan.requiresConfirmation || plan.riskLevel >= 3) && !confirmedSensitive) {
      workingState.value = workingState.value.copy(pendingConfirmPlan = plan)
      return
    }
    val workId = DeviceControlWorker.enqueuePlan(appContext, plan, userConfirmedLevel3 = confirmedSensitive)
    workingState.value = workingState.value.copy(
      pendingConfirmPlan = null,
      activeWorkId = workId.toString(),
      backgroundStatus = "Queued background task (${plan.intent})...",
    )
    observeBackgroundWork(workId)
  }

  private fun observeBackgroundWork(workId: UUID) {
    workObserverJob?.cancel()
    workObserverJob =
      viewModelScope.launch {
        WorkManager.getInstance(appContext).getWorkInfoByIdFlow(workId).collect { info ->
          if (info == null) return@collect
          when (info.state) {
            WorkInfo.State.ENQUEUED -> {
              workingState.value = workingState.value.copy(backgroundStatus = "Queued in WorkManager...")
            }
            WorkInfo.State.RUNNING -> {
              val step = info.progress.getInt(DeviceControlWorker.KEY_PROGRESS_STEP, 0)
              val total = info.progress.getInt(DeviceControlWorker.KEY_PROGRESS_TOTAL, 0)
              val label = info.progress.getString(DeviceControlWorker.KEY_PROGRESS_LABEL).orEmpty()
              workingState.value = workingState.value.copy(
                backgroundStatus =
                  if (total > 0) "Running step $step/$total: $label"
                  else "Executing background plan...",
              )
            }
            WorkInfo.State.SUCCEEDED -> {
              val summary = info.outputData.getString(DeviceControlWorker.KEY_RESULT_SUMMARY) ?: "Background plan completed."
              val diag = withContext(Dispatchers.Default) { container.deviceDiagnosticsAdapter.collectDiagnostics() }
              workingState.value = workingState.value.copy(
                activeWorkId = null,
                backgroundStatus = summary,
                diagnostics = diag,
                statusMessage = summary,
              )
            }
            WorkInfo.State.FAILED, WorkInfo.State.CANCELLED -> {
              val summary = info.outputData.getString(DeviceControlWorker.KEY_RESULT_SUMMARY)
                ?: "Background job ${info.state.name.lowercase()}."
              workingState.value = workingState.value.copy(
                activeWorkId = null,
                backgroundStatus = summary,
                statusMessage = summary,
              )
            }
            WorkInfo.State.BLOCKED -> {
              workingState.value = workingState.value.copy(backgroundStatus = "Waiting for device constraints...")
            }
          }
        }
      }
  }

  fun cancelBackgroundWork() {
    val rawId = workingState.value.activeWorkId ?: return
    runCatching {
      DeviceControlWorker.cancelWork(appContext, UUID.fromString(rawId))
    }
    workingState.value = workingState.value.copy(
      activeWorkId = null,
      backgroundStatus = "Cancelled background task.",
      statusMessage = "Background task cancelled.",
    )
  }

  fun dismissConfirmDialog() {
    workingState.value = workingState.value.copy(pendingConfirmPlan = null)
  }

  fun undoLast() {
    viewModelScope.launch {
      val res = withContext(Dispatchers.IO) { container.deviceControlExecutor.undoLastOperation() }
      refreshDiagnostics()
      workingState.value = workingState.value.copy(statusMessage = res.summary)
    }
  }

  fun undoLastSession() {
    viewModelScope.launch {
      val res = withContext(Dispatchers.IO) { container.deviceControlExecutor.undoLastOptimizationSession() }
      refreshDiagnostics()
      workingState.value = workingState.value.copy(statusMessage = res.summary)
    }
  }

  fun restoreBattery() {
    viewModelScope.launch {
      val res = withContext(Dispatchers.IO) { container.deviceControlExecutor.restoreBatterySettings() }
      refreshDiagnostics()
      workingState.value = workingState.value.copy(statusMessage = res.summary)
    }
  }

  fun restoreNotifications() {
    viewModelScope.launch {
      val res = withContext(Dispatchers.IO) { container.deviceControlExecutor.restoreNotificationSettings() }
      refreshDiagnostics()
      workingState.value = workingState.value.copy(statusMessage = res.summary)
    }
  }

  fun undoOperationById(operationId: String) {
    viewModelScope.launch {
      val res = withContext(Dispatchers.IO) { container.deviceControlExecutor.restoreOperationById(operationId) }
      refreshDiagnostics()
      workingState.value = workingState.value.copy(statusMessage = res.summary)
    }
  }

  fun openPermissionScreen(screen: String) {
    val res = container.systemSettingsLauncher.openSystemScreen(screen)
    workingState.value = workingState.value.copy(
      statusMessage = res.getOrElse { it.message ?: "Could not open screen '$screen'." }
    )
  }

  fun clearHistory() {
    viewModelScope.launch {
      container.deviceControlRepository.clearHistory()
      workingState.value = workingState.value.copy(statusMessage = "Cleared device control operation history.")
    }
  }

  fun clearStatus() {
    workingState.value = workingState.value.copy(statusMessage = null)
  }

  class Factory(
    private val appContext: Context,
    private val container: AppContainer,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
      DeviceControlViewModel(appContext.applicationContext, container) as T
  }
}
