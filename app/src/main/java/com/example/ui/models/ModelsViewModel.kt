package com.example.ui.models

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.core.model.InferenceParams
import com.example.core.model.LocalModelInfo
import com.example.core.model.ModelRuntimeStats
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ModelsUiState(
  val models: List<LocalModelInfo> = emptyList(),
  val runtimeStats: ModelRuntimeStats = ModelRuntimeStats(),
  val inferenceParams: InferenceParams = InferenceParams(),
  val defaultModelId: String? = null,
  val isImporting: Boolean = false,
  val importProgress: Float = 0f,
  val statusMessage: String? = null,
)

class ModelsViewModel(private val container: AppContainer) : ViewModel() {

  private val isImporting = MutableStateFlow(false)
  private val importProgress = MutableStateFlow(0f)
  private val statusMessage = MutableStateFlow<String?>(null)

  val uiState: StateFlow<ModelsUiState> =
    combine(
      container.modelRepository.observeModels(),
      container.llmEngine.runtimeStats,
      container.settingsDataStore.settingsFlow,
      isImporting,
      importProgress,
      statusMessage,
    ) { values ->
      @Suppress("UNCHECKED_CAST")
      val models = values[0] as List<LocalModelInfo>
      val stats = values[1] as ModelRuntimeStats
      val settings = values[2] as com.example.core.model.AppSettings
      val importing = values[3] as Boolean
      val progress = values[4] as Float
      val msg = values[5] as String?
      ModelsUiState(
        models = models,
        runtimeStats = stats,
        inferenceParams = settings.inferenceParams,
        defaultModelId = settings.defaultModelId,
        isImporting = importing,
        importProgress = progress,
        statusMessage = msg,
      )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ModelsUiState())

  fun importModel(uri: Uri) {
    viewModelScope.launch {
      isImporting.value = true
      importProgress.value = 0f
      container.modelRepository
        .importModelFromUri(uri) { p -> importProgress.value = p }
        .fold(
          onSuccess = { info ->
            statusMessage.value = "Imported '${info.displayName}' (${info.quantization})."
            if (uiState.value.defaultModelId == null) {
              container.settingsDataStore.setDefaultModelId(info.id)
            }
          },
          onFailure = { err ->
            statusMessage.value = err.message ?: "Failed to import GGUF model."
          },
        )
      isImporting.value = false
    }
  }

  fun loadModel(model: LocalModelInfo) {
    viewModelScope.launch {
      val params = uiState.value.inferenceParams
      container.llmEngine.loadModel(model, params).fold(
        onSuccess = {
          container.modelRepository.markModelUsed(model.id)
          container.settingsDataStore.setDefaultModelId(model.id)
          statusMessage.value = "Loaded '${model.displayName}'."
        },
        onFailure = { err ->
          statusMessage.value = err.message ?: "Failed to load model."
        },
      )
    }
  }

  fun unloadModel() {
    viewModelScope.launch {
      container.llmEngine.unloadModel()
      statusMessage.value = "Model unloaded from RAM."
    }
  }

  fun deleteModel(modelId: String) {
    viewModelScope.launch {
      if (uiState.value.runtimeStats.loadedModelId == modelId) {
        container.llmEngine.unloadModel()
      }
      container.modelRepository.deleteModel(modelId)
      statusMessage.value = "Model removed from local storage."
    }
  }

  fun updateInferenceParams(params: InferenceParams) {
    viewModelScope.launch {
      container.settingsDataStore.updateInferenceParams(params)
      statusMessage.value = "Inference parameters saved."
    }
  }

  fun refreshStats() {
    container.llmEngine.refreshMemoryStats()
  }

  fun clearStatus() {
    statusMessage.value = null
  }

  class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = ModelsViewModel(container) as T
  }
}
