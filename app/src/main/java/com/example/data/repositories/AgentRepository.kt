package com.example.data.repositories

import com.example.core.model.AgentActionLog
import com.example.core.model.ToolRiskLevel
import com.example.data.database.AgentActionLogEntity
import com.example.data.database.AgentLogDao
import com.example.data.database.AuthorizedFolderDao
import com.example.data.database.AuthorizedFolderEntity
import com.example.data.database.ToolConfigDao
import com.example.data.database.ToolConfigEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

class AgentRepository(
  private val toolConfigDao: ToolConfigDao,
  private val agentLogDao: AgentLogDao,
  private val authorizedFolderDao: AuthorizedFolderDao,
) {

  fun observeToolStates(): Flow<Map<String, Boolean>> =
    toolConfigDao.observeAll().map { list -> list.associate { it.toolName to it.enabled } }

  suspend fun getToolStates(): Map<String, Boolean> =
    toolConfigDao.getAll().associate { it.toolName to it.enabled }

  suspend fun setToolEnabled(toolName: String, enabled: Boolean) {
    toolConfigDao.upsert(ToolConfigEntity(toolName = toolName, enabled = enabled))
  }

  fun observeActionLogs(): Flow<List<AgentActionLog>> =
    agentLogDao.observeRecent().map { list -> list.map { it.toDomain() } }

  suspend fun logAction(
    toolName: String,
    argumentsJson: String,
    riskLevel: ToolRiskLevel,
    decision: String,
    success: Boolean,
    resultSummary: String,
    conversationId: String? = null,
  ) {
    agentLogDao.insert(
      AgentActionLogEntity(
        id = UUID.randomUUID().toString(),
        timestamp = System.currentTimeMillis(),
        toolName = toolName,
        argumentsJson = argumentsJson.take(1000),
        riskLevel = riskLevel,
        decision = decision,
        success = success,
        resultSummary = resultSummary.take(1000),
        conversationId = conversationId,
      )
    )
  }

  suspend fun clearActionLogs() {
    agentLogDao.clearAll()
  }

  fun observeAuthorizedFolders(): Flow<List<AuthorizedFolderEntity>> =
    authorizedFolderDao.observeAll()

  suspend fun getAuthorizedFolders(): List<AuthorizedFolderEntity> =
    authorizedFolderDao.getAll()

  suspend fun addAuthorizedFolder(treeUri: String, displayName: String) {
    authorizedFolderDao.upsert(
      AuthorizedFolderEntity(
        treeUri = treeUri,
        displayName = displayName,
        addedAt = System.currentTimeMillis(),
      )
    )
  }

  suspend fun removeAuthorizedFolder(treeUri: String) {
    authorizedFolderDao.delete(treeUri)
  }

  private fun AgentActionLogEntity.toDomain(): AgentActionLog =
    AgentActionLog(
      id = id,
      timestamp = timestamp,
      toolName = toolName,
      argumentsJson = argumentsJson,
      riskLevel = riskLevel,
      decision = decision,
      success = success,
      resultSummary = resultSummary,
      conversationId = conversationId,
    )
}
