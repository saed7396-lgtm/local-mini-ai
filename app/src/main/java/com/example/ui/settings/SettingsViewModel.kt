package com.example.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.core.model.AccentColorOption
import com.example.core.model.AppSettings
import com.example.core.model.ModelRuntimeStats
import com.example.core.model.SearchProviderOption
import com.example.core.model.TextSizeOption
import com.example.core.model.ThemeMode
import com.example.data.preferences.SecureKeyStore
import com.example.network.ConnectivityStatus
import com.example.voice.VoiceEngineStatus
import com.example.voice.VoiceOutputStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
  val settings: AppSettings = AppSettings(),
  val runtimeStats: ModelRuntimeStats = ModelRuntimeStats(),
  val voiceEngineStatus: VoiceEngineStatus = VoiceEngineStatus(false, false, ""),
  val voiceOutputStatus: VoiceOutputStatus = VoiceOutputStatus(),
  val connectivityStatus: ConnectivityStatus = ConnectivityStatus(),
  val configuredKeys: SecureKeyStore.ConfiguredKeysSummary = SecureKeyStore.ConfiguredKeysSummary(),
  val statusMessage: String? = null,
)

class SettingsViewModel(private val container: AppContainer) : ViewModel() {

  private val statusMessage = MutableStateFlow<String?>(null)

  val uiState: StateFlow<SettingsUiState> =
    combine(
      container.settingsDataStore.settingsFlow,
      container.llmEngine.runtimeStats,
      container.voiceOutputManager.status,
      container.connectivityMonitor.status,
      container.secureKeyStore.configuredKeysFlow,
      statusMessage,
    ) { values ->
      val settings = values[0] as AppSettings
      val stats = values[1] as ModelRuntimeStats
      val ttsStatus = values[2] as VoiceOutputStatus
      val connStatus = values[3] as ConnectivityStatus
      val keys = values[4] as SecureKeyStore.ConfiguredKeysSummary
      val msg = values[5] as String?
      SettingsUiState(
        settings = settings,
        runtimeStats = stats,
        voiceEngineStatus = container.voiceInputManager.checkEngineStatus(),
        voiceOutputStatus = ttsStatus,
        connectivityStatus = connStatus,
        configuredKeys = keys,
        statusMessage = msg,
      )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SettingsUiState())

  fun setThemeMode(mode: ThemeMode) {
    viewModelScope.launch { container.settingsDataStore.setThemeMode(mode) }
  }

  fun setAccentColor(option: AccentColorOption) {
    viewModelScope.launch { container.settingsDataStore.setAccentColor(option) }
  }

  fun setTextSize(option: TextSizeOption) {
    viewModelScope.launch { container.settingsDataStore.setTextSize(option) }
  }

  fun setLanguageLabel(label: String) {
    viewModelScope.launch { container.settingsDataStore.setLanguageLabel(label) }
  }

  fun setAutoUnload(enabled: Boolean) {
    viewModelScope.launch { container.settingsDataStore.setAutoUnloadOnBackground(enabled) }
  }

  fun setVoiceSettings(
    preferOffline: Boolean? = null,
    voiceName: String? = null,
    rate: Float? = null,
    pitch: Float? = null,
    autoSpeak: Boolean? = null,
  ) {
    viewModelScope.launch {
      container.settingsDataStore.setVoiceSettings(
        preferOffline = preferOffline,
        voiceName = voiceName,
        speechRate = rate,
        pitch = pitch,
        autoSpeak = autoSpeak,
      )
      val latest = uiState.value.settings
      container.voiceOutputManager.configure(
        voiceName = voiceName ?: latest.ttsVoiceName,
        speechRate = rate ?: latest.ttsSpeechRate,
        pitch = pitch ?: latest.ttsPitch,
      )
    }
  }

  fun setStrictOfflineMode(enabled: Boolean) {
    viewModelScope.launch {
      container.settingsDataStore.setStrictOfflineMode(enabled)
      statusMessage.value =
        if (enabled) "Strict offline mode enabled. All online tools disabled."
        else "Strict offline mode relaxed. You may enable online tools when needed."
    }
  }

  fun setOnlineToolsEnabled(enabled: Boolean) {
    viewModelScope.launch {
      container.settingsDataStore.setOnlineToolsEnabled(enabled)
      statusMessage.value =
        if (enabled) "Hybrid online tools enabled when internet is available."
        else "Online tools disabled (strict offline)."
    }
  }

  fun setSearchProvider(provider: SearchProviderOption) {
    viewModelScope.launch {
      container.settingsDataStore.setSearchProvider(provider)
      statusMessage.value = "Search provider set to ${provider.label}."
    }
  }

  fun saveApiKey(slotName: String, rawValue: String) {
    viewModelScope.launch {
      container.secureKeyStore.saveKey(slotName, rawValue)
      statusMessage.value =
        if (rawValue.isBlank()) "API key removed from encrypted storage."
        else "API key encrypted via Android Keystore and saved."
    }
  }

  fun clearAllConversations() {
    viewModelScope.launch {
      container.chatRepository.deleteAllConversations()
      statusMessage.value = "All local conversations deleted."
    }
  }

  fun clearAllMemories() {
    viewModelScope.launch {
      container.memoryRepository.deleteAllMemories()
      statusMessage.value = "All local memories deleted."
    }
  }

  fun clearAllNotes() {
    viewModelScope.launch {
      container.notesRepository.deleteAllNotes()
      statusMessage.value = "All local notes deleted."
    }
  }

  fun clearStatus() {
    statusMessage.value = null
  }

  class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = SettingsViewModel(container) as T
  }
}

