package com.example.core.model

import kotlinx.serialization.Serializable

enum class ThemeMode(val label: String) {
  SYSTEM("System"),
  LIGHT("Light"),
  DARK("Dark"),
}

enum class AccentColorOption(val label: String) {
  EMERALD("Emerald"),
  OCEAN("Ocean Blue"),
  AMBER("Amber Gold"),
  VIOLET("Violet Dusk"),
  CORAL("Coral Rose"),
}

enum class TextSizeOption(val label: String, val scale: Float) {
  COMPACT("Compact", 0.90f),
  STANDARD("Standard", 1.00f),
  LARGE("Large", 1.15f),
  EXTRA_LARGE("Extra Large", 1.30f),
}

enum class ToolRiskLevel(val label: String) {
  LOW("Low Risk"),
  MEDIUM("Medium Risk"),
  HIGH("High Risk"),
}

enum class RiskPolicy(val label: String, val description: String) {
  AUTO_IF_ENABLED(
    "Automatic (if enabled)",
    "Runs automatically when the tool switch is enabled.",
  ),
  CONFIRM_FIRST(
    "Ask confirmation",
    "Prompts before executing the operation.",
  ),
  ALWAYS_CONFIRM(
    "Always require confirmation",
    "Strictly prompts immediately before every execution.",
  ),
}

enum class MessageRole {
  SYSTEM,
  USER,
  ASSISTANT,
  TOOL,
}

enum class AttachmentType {
  TEXT,
  MARKDOWN,
  PDF,
  DOCX,
  CSV,
  JSON,
  XML,
  HTML,
  CODE,
  IMAGE,
  UNSUPPORTED,
}

enum class SearchProviderOption(val label: String, val requiresApiKey: Boolean) {
  AUTO("Auto (Free Public + Configured Key)", false),
  DUCKDUCKGO_WIKI("DuckDuckGo + Wikipedia (No Key)", false),
  BRAVE("Brave Search API", true),
  TAVILY("Tavily Search API", true),
  SERPER("Serper Google Search API", true),
}

@Serializable
data class MessageAttachment(
  val id: String,
  val displayName: String,
  val uriString: String,
  val mimeType: String,
  val type: AttachmentType,
  val sizeBytes: Long,
  val extractedText: String = "",
  val chunkCount: Int = 0,
  val isImage: Boolean = false,
)

@Serializable
data class GenerationMetadata(
  val modelName: String = "",
  val tokensPerSecond: Float = 0f,
  val tokenCount: Int = 0,
  val durationMs: Long = 0L,
  val finishReason: String = "stop",
  val toolCallsUsed: Int = 0,
  val usedOnlineTools: Boolean = false,
)

@Serializable
data class Conversation(
  val id: String,
  val title: String,
  val createdAt: Long,
  val updatedAt: Long,
  val modelId: String? = null,
  val modelName: String = "",
  val personalityId: String = DEFAULT_PERSONALITY_ID,
  val isArchived: Boolean = false,
  val isSaved: Boolean = false,
  val summaryText: String = "",
  val lastMessagePreview: String = "",
) {
  companion object {
    const val DEFAULT_PERSONALITY_ID = "default_general_assistant"
  }
}

@Serializable
data class ChatMessage(
  val id: String,
  val conversationId: String,
  val role: MessageRole,
  val content: String,
  val timestamp: Long,
  val attachments: List<MessageAttachment> = emptyList(),
  val metadata: GenerationMetadata? = null,
  val isSaved: Boolean = false,
  val isError: Boolean = false,
  val toolTraceSummary: String? = null,
)

enum class MemoryCategory(val label: String) {
  PREFERENCES("Personal Preferences"),
  FACTS("User Facts"),
  PEOPLE("People & Relationships"),
  WORK("Work Context"),
  PROJECTS("Projects"),
  DEVICE("Device Information"),
  ASSISTANT("Assistant Preferences"),
  NOTES("Custom Notes"),
}

@Serializable
data class MemoryItem(
  val id: String,
  val category: MemoryCategory,
  val content: String,
  val sourceConversationId: String? = null,
  val sourceTitle: String = "",
  val isImportant: Boolean = false,
  val createdAt: Long,
  val updatedAt: Long,
)

@Serializable
data class NoteItem(
  val id: String,
  val title: String,
  val content: String,
  val tags: String = "",
  val createdAt: Long,
  val updatedAt: Long,
)

@Serializable
data class Personality(
  val id: String,
  val name: String,
  val description: String,
  val systemInstructions: String,
  val temperature: Float = 0.7f,
  val greeting: String = "",
  val useMemory: Boolean = true,
  val isDefault: Boolean = false,
  val createdAt: Long = System.currentTimeMillis(),
)

enum class ModelCompatibilityStatus(val label: String) {
  COMPATIBLE("Compatible"),
  WARNING_HIGH_RAM("High RAM Usage"),
  INCOMPATIBLE_FORMAT("Incompatible"),
  MISSING_FILE("File Missing"),
}

@Serializable
data class LocalModelInfo(
  val id: String,
  val displayName: String,
  val fileName: String,
  val localPath: String,
  val sourceUri: String = "",
  val sizeBytes: Long,
  val architecture: String,
  val quantization: String,
  val parameterCountLabel: String = "",
  val contextLengthMax: Int = 8192,
  val supportsVision: Boolean = false,
  val compatibilityStatus: ModelCompatibilityStatus = ModelCompatibilityStatus.COMPATIBLE,
  val compatibilityReason: String = "",
  val importedAt: Long,
  val lastUsedAt: Long = 0L,
)

@Serializable
data class InferenceParams(
  val contextLength: Int = 4096,
  val temperature: Float = 0.7f,
  val topP: Float = 0.9f,
  val topK: Int = 40,
  val maxTokens: Int = 1024,
  val repeatPenalty: Float = 1.1f,
  val threads: Int = 4,
  val useMmap: Boolean = true,
)

enum class ModelRuntimeState {
  UNLOADED,
  LOADING,
  READY,
  GENERATING,
  ERROR,
}

data class ModelRuntimeStats(
  val state: ModelRuntimeState = ModelRuntimeState.UNLOADED,
  val loadedModelId: String? = null,
  val loadedModelName: String = "",
  val loadingProgress: Float = 0f,
  val loadTimeMs: Long = 0L,
  val tokensPerSecond: Float = 0f,
  val estimatedRamMb: Long = 0L,
  val availableRamMb: Long = 0L,
  val totalRamMb: Long = 0L,
  val lastError: String? = null,
  val supportsVision: Boolean = false,
)

@Serializable
data class AgentActionLog(
  val id: String,
  val timestamp: Long,
  val toolName: String,
  val argumentsJson: String,
  val riskLevel: ToolRiskLevel,
  val decision: String,
  val success: Boolean,
  val resultSummary: String,
  val conversationId: String? = null,
)

data class AppSettings(
  val themeMode: ThemeMode = ThemeMode.SYSTEM,
  val accentColor: AccentColorOption = AccentColorOption.EMERALD,
  val textSize: TextSizeOption = TextSizeOption.STANDARD,
  val appLanguageLabel: String = "System Default",
  val defaultModelId: String? = null,
  val defaultPersonalityId: String = Conversation.DEFAULT_PERSONALITY_ID,
  val autoUnloadOnBackground: Boolean = true,
  val inferenceParams: InferenceParams = InferenceParams(),
  val autoMemoryEnabled: Boolean = false,
  val agentEnabled: Boolean = false,
  val emergencyDisableAgent: Boolean = false,
  val onlineToolsEnabled: Boolean = false,
  val searchProvider: SearchProviderOption = SearchProviderOption.AUTO,
  val lowRiskPolicy: RiskPolicy = RiskPolicy.AUTO_IF_ENABLED,
  val mediumRiskPolicy: RiskPolicy = RiskPolicy.CONFIRM_FIRST,
  val highRiskPolicy: RiskPolicy = RiskPolicy.ALWAYS_CONFIRM,
  val preferOfflineSpeech: Boolean = true,
  val ttsVoiceName: String = "",
  val ttsSpeechRate: Float = 1.0f,
  val ttsPitch: Float = 1.0f,
  val autoSpeakResponses: Boolean = false,
  val strictOfflineMode: Boolean = true,
)

@Serializable
data class ConversationExportBundle(
  val exportedAt: Long,
  val appVersion: String,
  val conversation: Conversation,
  val messages: List<ChatMessage>,
)

@Serializable
data class MemoryExportBundle(
  val exportedAt: Long,
  val appVersion: String,
  val memories: List<MemoryItem>,
)
