package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.model.AccentColorOption
import com.example.core.model.AppSettings
import com.example.core.model.Conversation
import com.example.core.model.InferenceParams
import com.example.core.model.RiskPolicy
import com.example.core.model.SearchProviderOption
import com.example.core.model.TextSizeOption
import com.example.core.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by
  preferencesDataStore(name = "offline_chat_settings")

class SettingsDataStore(private val context: Context) {

  private object Keys {
    val THEME_MODE = stringPreferencesKey("theme_mode")
    val ACCENT_COLOR = stringPreferencesKey("accent_color")
    val TEXT_SIZE = stringPreferencesKey("text_size")
    val LANGUAGE_LABEL = stringPreferencesKey("language_label")
    val DEFAULT_MODEL_ID = stringPreferencesKey("default_model_id")
    val DEFAULT_PERSONALITY_ID = stringPreferencesKey("default_personality_id")
    val AUTO_UNLOAD_BACKGROUND = booleanPreferencesKey("auto_unload_background")
    val CONTEXT_LENGTH = intPreferencesKey("context_length")
    val TEMPERATURE = floatPreferencesKey("temperature")
    val TOP_P = floatPreferencesKey("top_p")
    val TOP_K = intPreferencesKey("top_k")
    val MAX_TOKENS = intPreferencesKey("max_tokens")
    val REPEAT_PENALTY = floatPreferencesKey("repeat_penalty")
    val THREADS = intPreferencesKey("threads")
    val USE_MMAP = booleanPreferencesKey("use_mmap")
    val AUTO_MEMORY = booleanPreferencesKey("auto_memory")
    val AGENT_ENABLED = booleanPreferencesKey("agent_enabled")
    val EMERGENCY_DISABLE_AGENT = booleanPreferencesKey("emergency_disable_agent")
    val ONLINE_TOOLS_ENABLED = booleanPreferencesKey("online_tools_enabled")
    val SEARCH_PROVIDER = stringPreferencesKey("search_provider")
    val LOW_RISK_POLICY = stringPreferencesKey("low_risk_policy")
    val MEDIUM_RISK_POLICY = stringPreferencesKey("medium_risk_policy")
    val HIGH_RISK_POLICY = stringPreferencesKey("high_risk_policy")
    val PREFER_OFFLINE_SPEECH = booleanPreferencesKey("prefer_offline_speech")
    val TTS_VOICE_NAME = stringPreferencesKey("tts_voice_name")
    val TTS_SPEECH_RATE = floatPreferencesKey("tts_speech_rate")
    val TTS_PITCH = floatPreferencesKey("tts_pitch")
    val AUTO_SPEAK_RESPONSES = booleanPreferencesKey("auto_speak_responses")
    val STRICT_OFFLINE_MODE = booleanPreferencesKey("strict_offline_mode")
  }

  val settingsFlow: Flow<AppSettings> =
    context.settingsDataStore.data.map { prefs ->
      val strictOffline = prefs[Keys.STRICT_OFFLINE_MODE] ?: true
      val onlineTools = prefs[Keys.ONLINE_TOOLS_ENABLED] ?: !strictOffline
      AppSettings(
        themeMode =
          prefs[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
            ?: ThemeMode.SYSTEM,
        accentColor =
          prefs[Keys.ACCENT_COLOR]?.let {
            runCatching { AccentColorOption.valueOf(it) }.getOrNull()
          } ?: AccentColorOption.EMERALD,
        textSize =
          prefs[Keys.TEXT_SIZE]?.let { runCatching { TextSizeOption.valueOf(it) }.getOrNull() }
            ?: TextSizeOption.STANDARD,
        appLanguageLabel = prefs[Keys.LANGUAGE_LABEL] ?: "System Default",
        defaultModelId = prefs[Keys.DEFAULT_MODEL_ID]?.ifBlank { null },
        defaultPersonalityId =
          prefs[Keys.DEFAULT_PERSONALITY_ID] ?: Conversation.DEFAULT_PERSONALITY_ID,
        autoUnloadOnBackground = prefs[Keys.AUTO_UNLOAD_BACKGROUND] ?: true,
        inferenceParams =
          InferenceParams(
            contextLength = (prefs[Keys.CONTEXT_LENGTH] ?: 4096).coerceIn(512, 32768),
            temperature = (prefs[Keys.TEMPERATURE] ?: 0.7f).coerceIn(0f, 2f),
            topP = (prefs[Keys.TOP_P] ?: 0.9f).coerceIn(0.05f, 1f),
            topK = (prefs[Keys.TOP_K] ?: 40).coerceIn(1, 200),
            maxTokens = (prefs[Keys.MAX_TOKENS] ?: 1024).coerceIn(64, 8192),
            repeatPenalty = (prefs[Keys.REPEAT_PENALTY] ?: 1.1f).coerceIn(0.8f, 2f),
            threads = (prefs[Keys.THREADS] ?: recommendedThreads()).coerceIn(1, 16),
            useMmap = prefs[Keys.USE_MMAP] ?: true,
          ),
        autoMemoryEnabled = prefs[Keys.AUTO_MEMORY] ?: false,
        agentEnabled = prefs[Keys.AGENT_ENABLED] ?: false,
        emergencyDisableAgent = prefs[Keys.EMERGENCY_DISABLE_AGENT] ?: false,
        onlineToolsEnabled = onlineTools && !strictOffline,
        searchProvider =
          prefs[Keys.SEARCH_PROVIDER]?.let {
            runCatching { SearchProviderOption.valueOf(it) }.getOrNull()
          } ?: SearchProviderOption.AUTO,
        lowRiskPolicy =
          prefs[Keys.LOW_RISK_POLICY]?.let { runCatching { RiskPolicy.valueOf(it) }.getOrNull() }
            ?: RiskPolicy.AUTO_IF_ENABLED,
        mediumRiskPolicy =
          prefs[Keys.MEDIUM_RISK_POLICY]?.let {
            runCatching { RiskPolicy.valueOf(it) }.getOrNull()
          } ?: RiskPolicy.CONFIRM_FIRST,
        highRiskPolicy =
          prefs[Keys.HIGH_RISK_POLICY]?.let { runCatching { RiskPolicy.valueOf(it) }.getOrNull() }
            ?: RiskPolicy.ALWAYS_CONFIRM,
        preferOfflineSpeech = prefs[Keys.PREFER_OFFLINE_SPEECH] ?: true,
        ttsVoiceName = prefs[Keys.TTS_VOICE_NAME] ?: "",
        ttsSpeechRate = (prefs[Keys.TTS_SPEECH_RATE] ?: 1.0f).coerceIn(0.5f, 2.0f),
        ttsPitch = (prefs[Keys.TTS_PITCH] ?: 1.0f).coerceIn(0.5f, 2.0f),
        autoSpeakResponses = prefs[Keys.AUTO_SPEAK_RESPONSES] ?: false,
        strictOfflineMode = strictOffline,
      )
    }

  suspend fun setThemeMode(mode: ThemeMode) {
    context.settingsDataStore.edit { it[Keys.THEME_MODE] = mode.name }
  }

  suspend fun setAccentColor(option: AccentColorOption) {
    context.settingsDataStore.edit { it[Keys.ACCENT_COLOR] = option.name }
  }

  suspend fun setTextSize(option: TextSizeOption) {
    context.settingsDataStore.edit { it[Keys.TEXT_SIZE] = option.name }
  }

  suspend fun setLanguageLabel(label: String) {
    context.settingsDataStore.edit { it[Keys.LANGUAGE_LABEL] = label }
  }

  suspend fun setDefaultModelId(modelId: String?) {
    context.settingsDataStore.edit { it[Keys.DEFAULT_MODEL_ID] = modelId ?: "" }
  }

  suspend fun setDefaultPersonalityId(personalityId: String) {
    context.settingsDataStore.edit { it[Keys.DEFAULT_PERSONALITY_ID] = personalityId }
  }

  suspend fun setAutoUnloadOnBackground(enabled: Boolean) {
    context.settingsDataStore.edit { it[Keys.AUTO_UNLOAD_BACKGROUND] = enabled }
  }

  suspend fun updateInferenceParams(params: InferenceParams) {
    context.settingsDataStore.edit {
      it[Keys.CONTEXT_LENGTH] = params.contextLength
      it[Keys.TEMPERATURE] = params.temperature
      it[Keys.TOP_P] = params.topP
      it[Keys.TOP_K] = params.topK
      it[Keys.MAX_TOKENS] = params.maxTokens
      it[Keys.REPEAT_PENALTY] = params.repeatPenalty
      it[Keys.THREADS] = params.threads
      it[Keys.USE_MMAP] = params.useMmap
    }
  }

  suspend fun setAutoMemoryEnabled(enabled: Boolean) {
    context.settingsDataStore.edit { it[Keys.AUTO_MEMORY] = enabled }
  }

  suspend fun setAgentEnabled(enabled: Boolean) {
    context.settingsDataStore.edit {
      it[Keys.AGENT_ENABLED] = enabled
      if (enabled) it[Keys.EMERGENCY_DISABLE_AGENT] = false
    }
  }

  suspend fun triggerEmergencyDisable() {
    context.settingsDataStore.edit {
      it[Keys.EMERGENCY_DISABLE_AGENT] = true
      it[Keys.AGENT_ENABLED] = false
    }
  }

  suspend fun setOnlineToolsEnabled(enabled: Boolean) {
    context.settingsDataStore.edit {
      it[Keys.ONLINE_TOOLS_ENABLED] = enabled
      it[Keys.STRICT_OFFLINE_MODE] = !enabled
    }
  }

  suspend fun setSearchProvider(provider: SearchProviderOption) {
    context.settingsDataStore.edit { it[Keys.SEARCH_PROVIDER] = provider.name }
  }

  suspend fun setRiskPolicy(
    low: RiskPolicy? = null,
    medium: RiskPolicy? = null,
    high: RiskPolicy? = null,
  ) {
    context.settingsDataStore.edit { prefs ->
      low?.let { prefs[Keys.LOW_RISK_POLICY] = it.name }
      medium?.let { prefs[Keys.MEDIUM_RISK_POLICY] = it.name }
      // High risk is never allowed to bypass confirmation
      high?.let {
        prefs[Keys.HIGH_RISK_POLICY] =
          if (it == RiskPolicy.AUTO_IF_ENABLED) RiskPolicy.ALWAYS_CONFIRM.name else it.name
      }
    }
  }

  suspend fun setVoiceSettings(
    preferOffline: Boolean? = null,
    voiceName: String? = null,
    speechRate: Float? = null,
    pitch: Float? = null,
    autoSpeak: Boolean? = null,
  ) {
    context.settingsDataStore.edit { prefs ->
      preferOffline?.let { prefs[Keys.PREFER_OFFLINE_SPEECH] = it }
      voiceName?.let { prefs[Keys.TTS_VOICE_NAME] = it }
      speechRate?.let { prefs[Keys.TTS_SPEECH_RATE] = it.coerceIn(0.5f, 2.0f) }
      pitch?.let { prefs[Keys.TTS_PITCH] = it.coerceIn(0.5f, 2.0f) }
      autoSpeak?.let { prefs[Keys.AUTO_SPEAK_RESPONSES] = it }
    }
  }

  suspend fun setStrictOfflineMode(enabled: Boolean) {
    context.settingsDataStore.edit {
      it[Keys.STRICT_OFFLINE_MODE] = enabled
      if (enabled) it[Keys.ONLINE_TOOLS_ENABLED] = false
    }
  }

  private fun recommendedThreads(): Int {
    val cores = Runtime.getRuntime().availableProcessors()
    return (cores / 2).coerceIn(2, 6)
  }
}
