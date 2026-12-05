package com.example.data.database

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.core.model.MemoryCategory
import com.example.core.model.MessageRole
import com.example.core.model.ModelCompatibilityStatus
import com.example.core.model.ToolRiskLevel

@Entity(tableName = "conversations")
data class ConversationEntity(
  @PrimaryKey val id: String,
  val title: String,
  val createdAt: Long,
  val updatedAt: Long,
  val modelId: String?,
  val modelName: String,
  val personalityId: String,
  val isArchived: Boolean,
  val isSaved: Boolean,
  val summaryText: String,
  val lastMessagePreview: String,
)

@Entity(
  tableName = "messages",
  foreignKeys = [
    ForeignKey(
      entity = ConversationEntity::class,
      parentColumns = ["id"],
      childColumns = ["conversationId"],
      onDelete = ForeignKey.CASCADE,
    )
  ],
  indices = [Index(value = ["conversationId", "timestamp"])],
)
data class MessageEntity(
  @PrimaryKey val id: String,
  val conversationId: String,
  val role: MessageRole,
  val content: String,
  val timestamp: Long,
  val attachmentsJson: String,
  val metadataJson: String?,
  val isSaved: Boolean,
  val isError: Boolean,
  val toolTraceSummary: String?,
)

@Entity(tableName = "memories")
data class MemoryEntity(
  @PrimaryKey val id: String,
  val category: MemoryCategory,
  val content: String,
  val sourceConversationId: String?,
  val sourceTitle: String,
  val isImportant: Boolean,
  val createdAt: Long,
  val updatedAt: Long,
)

@Entity(tableName = "personalities")
data class PersonalityEntity(
  @PrimaryKey val id: String,
  val name: String,
  val description: String,
  val systemInstructions: String,
  val temperature: Float,
  val greeting: String,
  val useMemory: Boolean,
  val isDefault: Boolean,
  val createdAt: Long,
)

@Entity(tableName = "local_models")
data class LocalModelEntity(
  @PrimaryKey val id: String,
  val displayName: String,
  val fileName: String,
  val localPath: String,
  val sourceUri: String,
  val sizeBytes: Long,
  val architecture: String,
  val quantization: String,
  val parameterCountLabel: String,
  val contextLengthMax: Int,
  val supportsVision: Boolean,
  val compatibilityStatus: ModelCompatibilityStatus,
  val compatibilityReason: String,
  val importedAt: Long,
  val lastUsedAt: Long,
)

@Entity(tableName = "tool_configs")
data class ToolConfigEntity(
  @PrimaryKey val toolName: String,
  val enabled: Boolean,
)

@Entity(tableName = "agent_action_logs")
data class AgentActionLogEntity(
  @PrimaryKey val id: String,
  val timestamp: Long,
  val toolName: String,
  val argumentsJson: String,
  val riskLevel: ToolRiskLevel,
  val decision: String,
  val success: Boolean,
  val resultSummary: String,
  val conversationId: String?,
)

@Entity(tableName = "authorized_folders")
data class AuthorizedFolderEntity(
  @PrimaryKey val treeUri: String,
  val displayName: String,
  val addedAt: Long,
)

@Entity(tableName = "notes")
data class NoteEntity(
  @PrimaryKey val id: String,
  val title: String,
  val content: String,
  val tags: String,
  val createdAt: Long,
  val updatedAt: Long,
)

@Entity(
  tableName = "device_control_operations",
  indices = [
    Index(value = ["sessionId"]),
    Index(value = ["timestamp"]),
  ],
)
data class DeviceControlOperationEntity(
  @PrimaryKey val id: String,
  val sessionId: String,
  val timestamp: Long,
  val userRequest: String,
  val intent: String,
  val toolName: String,
  val actionType: String,
  val parametersJson: String,
  val previousValueJson: String,
  val newValueJson: String,
  val riskLevel: Int,
  val executionSuccess: Boolean,
  val executionSummary: String,
  val verificationResult: String,
  val verified: Boolean,
  val rollbackAvailable: Boolean,
  val rollbackToolName: String,
  val rollbackParametersJson: String,
  val rolledBack: Boolean,
  val rolledBackAt: Long?,
)

@Entity(tableName = "learned_plan_templates")
data class LearnedPlanTemplateEntity(
  @PrimaryKey val id: String,
  val normalizedIntent: String,
  val examplePhrases: String,
  val domain: String,
  val planJson: String,
  val successCount: Int,
  val createdAt: Long,
  val lastUsedAt: Long,
)
