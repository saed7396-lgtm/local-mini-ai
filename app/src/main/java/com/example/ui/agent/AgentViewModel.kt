package com.example.ui.agent

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.agent.tools.AgentToolDefinition
import com.example.core.model.AgentActionLog
import com.example.core.model.AppSettings
import com.example.core.model.RiskPolicy
import com.example.data.database.AuthorizedFolderEntity
import com.example.network.ConnectivityStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AgentUiState(
  val settings: AppSettings = AppSettings(),
  val connectivityStatus: ConnectivityStatus = ConnectivityStatus(),
  val tools: List<AgentToolDefinition> = emptyList(),
  val toolStates: Map<String, Boolean> = emptyMap(),
  val actionLogs: List<AgentActionLog> = emptyList(),
  val authorizedFolders: List<AuthorizedFolderEntity> = emptyList(),
  val statusMessage: String? = null,
)

class AgentViewModel(private val container: AppContainer) : ViewModel() {

  private val statusMessage = MutableStateFlow<String?>(null)

  val uiState: StateFlow<AgentUiState> =
    combine(
      container.settingsDataStore.settingsFlow,
      container.connectivityMonitor.status,
      container.agentRepository.observeToolStates(),
      container.agentRepository.observeActionLogs(),
      container.agentRepository.observeAuthorizedFolders(),
      statusMessage,
    ) { values ->
      val settings = values[0] as AppSettings
      val conn = values[1] as ConnectivityStatus
      @Suppress("UNCHECKED_CAST")
      val toolStates = values[2] as Map<String, Boolean>
      @Suppress("UNCHECKED_CAST")
      val logs = values[3] as List<AgentActionLog>
      @Suppress("UNCHECKED_CAST")
      val folders = values[4] as List<AuthorizedFolderEntity>
      val msg = values[5] as String?
      AgentUiState(
        settings = settings,
        connectivityStatus = conn,
        tools = container.toolRegistry.tools,
        toolStates = toolStates,
        actionLogs = logs,
        authorizedFolders = folders,
        statusMessage = msg,
      )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AgentUiState())

  fun setAgentEnabled(enabled: Boolean) {
    viewModelScope.launch { container.settingsDataStore.setAgentEnabled(enabled) }
  }

  fun triggerEmergencyDisable() {
    viewModelScope.launch {
      container.settingsDataStore.triggerEmergencyDisable()
      statusMessage.value = "Emergency agent disable activated. All tool execution blocked."
    }
  }

  fun setToolEnabled(toolName: String, enabled: Boolean) {
    viewModelScope.launch { container.agentRepository.setToolEnabled(toolName, enabled) }
  }

  fun setRiskPolicy(low: RiskPolicy? = null, medium: RiskPolicy? = null, high: RiskPolicy? = null) {
    viewModelScope.launch { container.settingsDataStore.setRiskPolicy(low, medium, high) }
  }

  fun addAuthorizedFolder(uri: Uri) {
    viewModelScope.launch {
      container.safeFileOperationsProvider.persistTreePermission(uri).fold(
        onSuccess = { name -> statusMessage.value = "Authorized folder '$name'." },
        onFailure = { err -> statusMessage.value = err.message ?: "Failed authorizing folder." },
      )
    }
  }

  fun removeAuthorizedFolder(treeUri: String) {
    viewModelScope.launch {
      container.agentRepository.removeAuthorizedFolder(treeUri)
      statusMessage.value = "Removed folder authorization."
    }
  }

  fun clearLogs() {
    viewModelScope.launch {
      container.agentRepository.clearActionLogs()
      statusMessage.value = "Action history cleared."
    }
  }

  fun openSystemPermissionScreen(target: String) {
    container.systemSettingsLauncher.openSystemScreen(target).onFailure { err ->
      statusMessage.value = err.message ?: "Unable to open Android settings."
    }
  }

  fun clearStatus() {
    statusMessage.value = null
  }

  class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = AgentViewModel(container) as T
  }
}
