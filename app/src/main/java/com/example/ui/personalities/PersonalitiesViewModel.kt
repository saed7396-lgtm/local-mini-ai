package com.example.ui.personalities

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.core.model.Conversation
import com.example.core.model.Personality
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PersonalitiesUiState(
  val personalities: List<Personality> = emptyList(),
  val defaultPersonalityId: String = Conversation.DEFAULT_PERSONALITY_ID,
)

class PersonalitiesViewModel(private val container: AppContainer) : ViewModel() {

  val uiState: StateFlow<PersonalitiesUiState> =
    combine(
      container.personalityRepository.observePersonalities(),
      container.settingsDataStore.settingsFlow,
    ) { list, settings ->
      PersonalitiesUiState(
        personalities = list,
        defaultPersonalityId = settings.defaultPersonalityId,
      )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PersonalitiesUiState())

  fun savePersonality(personality: Personality) {
    viewModelScope.launch { container.personalityRepository.savePersonality(personality) }
  }

  fun deletePersonality(id: String) {
    viewModelScope.launch {
      container.personalityRepository.deletePersonality(id)
      if (uiState.value.defaultPersonalityId == id) {
        container.settingsDataStore.setDefaultPersonalityId(Conversation.DEFAULT_PERSONALITY_ID)
      }
    }
  }

  fun setDefaultPersonality(id: String) {
    viewModelScope.launch { container.settingsDataStore.setDefaultPersonalityId(id) }
  }

  class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
      PersonalitiesViewModel(container) as T
  }
}
