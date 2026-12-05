package com.example.data.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ConversationDao {
  @Query("SELECT * FROM conversations WHERE isArchived = 0 ORDER BY updatedAt DESC")
  fun observeActiveConversations(): Flow<List<ConversationEntity>>

  @Query("SELECT * FROM conversations WHERE isArchived = 1 ORDER BY updatedAt DESC")
  fun observeArchivedConversations(): Flow<List<ConversationEntity>>

  @Query("SELECT * FROM conversations WHERE isSaved = 1 ORDER BY updatedAt DESC")
  fun observeSavedConversations(): Flow<List<ConversationEntity>>

  @Query(
    """
    SELECT DISTINCT c.* FROM conversations c
    LEFT JOIN messages m ON c.id = m.conversationId
    WHERE c.isArchived = 0 AND (
      c.title LIKE '%' || :query || '%' OR
      c.lastMessagePreview LIKE '%' || :query || '%' OR
      m.content LIKE '%' || :query || '%'
    )
    ORDER BY c.updatedAt DESC
    """
  )
  fun searchActiveConversations(query: String): Flow<List<ConversationEntity>>

  @Query("SELECT * FROM conversations WHERE id = :id LIMIT 1")
  suspend fun getConversationById(id: String): ConversationEntity?

  @Query("SELECT * FROM conversations WHERE id = :id LIMIT 1")
  fun observeConversation(id: String): Flow<ConversationEntity?>

  @Upsert
  suspend fun upsert(conversation: ConversationEntity)

  @Query("UPDATE conversations SET title = :title, updatedAt = :updatedAt WHERE id = :id")
  suspend fun rename(id: String, title: String, updatedAt: Long)

  @Query("UPDATE conversations SET isArchived = :archived, updatedAt = :updatedAt WHERE id = :id")
  suspend fun setArchived(id: String, archived: Boolean, updatedAt: Long)

  @Query("UPDATE conversations SET isSaved = :saved WHERE id = :id")
  suspend fun setSaved(id: String, saved: Boolean)

  @Query("UPDATE conversations SET personalityId = :personalityId WHERE id = :id")
  suspend fun setPersonality(id: String, personalityId: String)

  @Query("UPDATE conversations SET summaryText = :summary WHERE id = :id")
  suspend fun updateSummary(id: String, summary: String)

  @Query("DELETE FROM conversations WHERE id = :id")
  suspend fun deleteById(id: String)

  @Query("DELETE FROM conversations")
  suspend fun deleteAll()
}

@Dao
interface MessageDao {
  @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY timestamp ASC")
  fun observeMessages(conversationId: String): Flow<List<MessageEntity>>

  @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY timestamp ASC")
  suspend fun getMessages(conversationId: String): List<MessageEntity>

  @Query("SELECT * FROM messages WHERE isSaved = 1 ORDER BY timestamp DESC")
  fun observeSavedMessages(): Flow<List<MessageEntity>>

  @Upsert
  suspend fun upsert(message: MessageEntity)

  @Upsert
  suspend fun upsertAll(messages: List<MessageEntity>)

  @Query("UPDATE messages SET isSaved = :saved WHERE id = :id")
  suspend fun setSaved(id: String, saved: Boolean)

  @Query("DELETE FROM messages WHERE id = :id")
  suspend fun deleteById(id: String)

  @Query("DELETE FROM messages WHERE conversationId = :conversationId AND timestamp >= :fromTimestamp")
  suspend fun deleteFromTimestamp(conversationId: String, fromTimestamp: Long)
}

@Dao
interface MemoryDao {
  @Query("SELECT * FROM memories ORDER BY isImportant DESC, updatedAt DESC")
  fun observeAll(): Flow<List<MemoryEntity>>

  @Query("SELECT * FROM memories ORDER BY isImportant DESC, updatedAt DESC")
  suspend fun getAll(): List<MemoryEntity>

  @Query(
    """
    SELECT * FROM memories
    WHERE content LIKE '%' || :query || '%' OR sourceTitle LIKE '%' || :query || '%'
    ORDER BY isImportant DESC, updatedAt DESC
    """
  )
  fun search(query: String): Flow<List<MemoryEntity>>

  @Upsert
  suspend fun upsert(memory: MemoryEntity)

  @Upsert
  suspend fun upsertAll(memories: List<MemoryEntity>)

  @Query("DELETE FROM memories WHERE id = :id")
  suspend fun deleteById(id: String)

  @Query("DELETE FROM memories")
  suspend fun deleteAll()
}

@Dao
interface PersonalityDao {
  @Query("SELECT * FROM personalities ORDER BY isDefault DESC, createdAt ASC")
  fun observeAll(): Flow<List<PersonalityEntity>>

  @Query("SELECT * FROM personalities WHERE id = :id LIMIT 1")
  suspend fun getById(id: String): PersonalityEntity?

  @Upsert
  suspend fun upsert(personality: PersonalityEntity)

  @Query("DELETE FROM personalities WHERE id = :id AND isDefault = 0")
  suspend fun deleteCustomById(id: String)
}

@Dao
interface LocalModelDao {
  @Query("SELECT * FROM local_models ORDER BY lastUsedAt DESC, importedAt DESC")
  fun observeAll(): Flow<List<LocalModelEntity>>

  @Query("SELECT * FROM local_models ORDER BY lastUsedAt DESC, importedAt DESC")
  suspend fun getAll(): List<LocalModelEntity>

  @Query("SELECT * FROM local_models WHERE id = :id LIMIT 1")
  suspend fun getById(id: String): LocalModelEntity?

  @Upsert
  suspend fun upsert(model: LocalModelEntity)

  @Query("DELETE FROM local_models WHERE id = :id")
  suspend fun deleteById(id: String)
}

@Dao
interface ToolConfigDao {
  @Query("SELECT * FROM tool_configs")
  fun observeAll(): Flow<List<ToolConfigEntity>>

  @Query("SELECT * FROM tool_configs")
  suspend fun getAll(): List<ToolConfigEntity>

  @Upsert
  suspend fun upsert(config: ToolConfigEntity)
}

@Dao
interface AgentLogDao {
  @Query("SELECT * FROM agent_action_logs ORDER BY timestamp DESC LIMIT 200")
  fun observeRecent(): Flow<List<AgentActionLogEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insert(log: AgentActionLogEntity)

  @Query("DELETE FROM agent_action_logs")
  suspend fun clearAll()
}

@Dao
interface AuthorizedFolderDao {
  @Query("SELECT * FROM authorized_folders ORDER BY addedAt DESC")
  fun observeAll(): Flow<List<AuthorizedFolderEntity>>

  @Query("SELECT * FROM authorized_folders ORDER BY addedAt DESC")
  suspend fun getAll(): List<AuthorizedFolderEntity>

  @Upsert
  suspend fun upsert(folder: AuthorizedFolderEntity)

  @Query("DELETE FROM authorized_folders WHERE treeUri = :treeUri")
  suspend fun delete(treeUri: String)
}

@Dao
interface NoteDao {
  @Query("SELECT * FROM notes ORDER BY updatedAt DESC")
  fun observeAll(): Flow<List<NoteEntity>>

  @Query("SELECT * FROM notes ORDER BY updatedAt DESC")
  suspend fun getAll(): List<NoteEntity>

  @Query(
    """
    SELECT * FROM notes
    WHERE title LIKE '%' || :query || '%' OR content LIKE '%' || :query || '%' OR tags LIKE '%' || :query || '%'
    ORDER BY updatedAt DESC
    """
  )
  suspend fun search(query: String): List<NoteEntity>

  @Query("SELECT * FROM notes WHERE id = :id LIMIT 1")
  suspend fun getById(id: String): NoteEntity?

  @Upsert
  suspend fun upsert(note: NoteEntity)

  @Query("DELETE FROM notes WHERE id = :id")
  suspend fun deleteById(id: String)

  @Query("DELETE FROM notes")
  suspend fun deleteAll()
}

@Dao
interface DeviceControlOperationDao {
  @Query("SELECT * FROM device_control_operations ORDER BY timestamp DESC LIMIT 150")
  fun observeRecent(): Flow<List<DeviceControlOperationEntity>>

  @Query("SELECT * FROM device_control_operations ORDER BY timestamp DESC LIMIT :limit")
  suspend fun getRecent(limit: Int = 50): List<DeviceControlOperationEntity>

  @Query("SELECT * FROM device_control_operations WHERE rollbackAvailable = 1 AND rolledBack = 0 AND executionSuccess = 1 ORDER BY timestamp DESC LIMIT 1")
  suspend fun getLatestReversible(): DeviceControlOperationEntity?

  @Query("SELECT * FROM device_control_operations WHERE sessionId = :sessionId AND rollbackAvailable = 1 AND rolledBack = 0 AND executionSuccess = 1 ORDER BY timestamp DESC")
  suspend fun getReversibleBySession(sessionId: String): List<DeviceControlOperationEntity>

  @Query("SELECT * FROM device_control_operations WHERE rollbackAvailable = 1 AND rolledBack = 0 AND executionSuccess = 1 ORDER BY timestamp DESC LIMIT 30")
  suspend fun getAllActiveReversible(): List<DeviceControlOperationEntity>

  @Upsert
  suspend fun upsert(entity: DeviceControlOperationEntity)

  @Query("UPDATE device_control_operations SET rolledBack = 1, rolledBackAt = :rolledBackAt, verificationResult = :verificationResult WHERE id = :id")
  suspend fun markRolledBack(id: String, rolledBackAt: Long, verificationResult: String)

  @Query("DELETE FROM device_control_operations")
  suspend fun clearAll()
}

@Dao
interface LearnedPlanTemplateDao {
  @Query("SELECT * FROM learned_plan_templates ORDER BY successCount DESC, lastUsedAt DESC")
  fun observeAll(): Flow<List<LearnedPlanTemplateEntity>>

  @Query("SELECT * FROM learned_plan_templates ORDER BY successCount DESC, lastUsedAt DESC")
  suspend fun getAll(): List<LearnedPlanTemplateEntity>

  @Query("SELECT * FROM learned_plan_templates WHERE normalizedIntent = :intent LIMIT 1")
  suspend fun getByIntent(intent: String): LearnedPlanTemplateEntity?

  @Upsert
  suspend fun upsert(template: LearnedPlanTemplateEntity)
}
