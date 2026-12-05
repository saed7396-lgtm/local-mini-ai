package com.example.ui.memory

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.core.model.MemoryCategory
import com.example.core.model.MemoryItem
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class MemoryUiState(
  val memories: List<MemoryItem> = emptyList(),
  val searchQuery: String = "",
  val selectedCategory: MemoryCategory? = null,
  val autoMemoryEnabled: Boolean = false,
  val statusMessage: String? = null,
)

class MemoryViewModel(private val container: AppContainer) : ViewModel() {

  private val searchQuery = MutableStateFlow("")
  private val selectedCategory = MutableStateFlow<MemoryCategory?>(null)
  private val statusMessage = MutableStateFlow<String?>(null)

  @OptIn(ExperimentalCoroutinesApi::class)
  private val memoriesFlow =
    searchQuery.flatMapLatest { q -> container.memoryRepository.observeMemories(q) }

  val uiState: StateFlow<MemoryUiState> =
    combine(
      memoriesFlow,
      searchQuery,
      selectedCategory,
      container.settingsDataStore.settingsFlow,
      statusMessage,
    ) { items, q, cat, settings, msg ->
      val filtered = if (cat == null) items else items.filter { it.category == cat }
      MemoryUiState(
        memories = filtered,
        searchQuery = q,
        selectedCategory = cat,
        autoMemoryEnabled = settings.autoMemoryEnabled,
        statusMessage = msg,
      )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), MemoryUiState())

  fun updateSearch(query: String) {
    searchQuery.value = query
  }

  fun selectCategory(category: MemoryCategory?) {
    selectedCategory.value = category
  }

  fun saveMemory(category: MemoryCategory, content: String, isImportant: Boolean) {
    if (content.isBlank()) return
    viewModelScope.launch {
      container.memoryRepository.saveMemory(
        category = category,
        content = content,
        sourceTitle = "Manual entry",
        isImportant = isImportant,
      )
      statusMessage.value = "Memory saved locally."
    }
  }

  fun updateMemory(item: MemoryItem) {
    viewModelScope.launch {
      container.memoryRepository.updateMemory(item)
      statusMessage.value = "Memory updated."
    }
  }

  fun deleteMemory(id: String) {
    viewModelScope.launch {
      container.memoryRepository.deleteMemory(id)
      statusMessage.value = "Memory deleted."
    }
  }

  fun setAutoMemoryEnabled(enabled: Boolean) {
    viewModelScope.launch { container.settingsDataStore.setAutoMemoryEnabled(enabled) }
  }

  suspend fun exportMemoriesJson(): String =
    container.memoryRepository.exportMemoriesJson("1.0.0")

  fun importMemoriesJson(rawJson: String) {
    viewModelScope.launch {
      container.memoryRepository.importMemoriesJson(rawJson).fold(
        onSuccess = { count -> statusMessage.value = "Imported $count memories." },
        onFailure = { err -> statusMessage.value = "Import failed: ${err.message}" },
      )
    }
  }

  fun clearStatus() {
    statusMessage.value = null
  }

  class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = MemoryViewModel(container) as T
  }
}
