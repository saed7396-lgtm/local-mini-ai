package com.example.data.repositories

import com.example.data.database.DeviceControlOperationDao
import com.example.data.database.DeviceControlOperationEntity
import com.example.data.database.LearnedPlanTemplateDao
import com.example.data.database.LearnedPlanTemplateEntity
import com.example.devicecontrol.model.DeviceControlDomain
import com.example.devicecontrol.model.DeviceControlPlan
import com.example.devicecontrol.model.DeviceOperationHistoryItem
import com.example.devicecontrol.model.LearnedPlanTemplate
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class DeviceControlRepository(
  private val operationDao: DeviceControlOperationDao,
  private val templateDao: LearnedPlanTemplateDao,
) {
  private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

  fun observeHistory(): Flow<List<DeviceOperationHistoryItem>> =
    operationDao.observeRecent().map { list -> list.map { it.toDomain() } }

  suspend fun getRecentHistory(limit: Int = 50): List<DeviceOperationHistoryItem> =
    operationDao.getRecent(limit).map { it.toDomain() }

  suspend fun getLatestReversible(): DeviceControlOperationEntity? =
    operationDao.getLatestReversible()

  suspend fun getReversibleBySession(sessionId: String): List<DeviceControlOperationEntity> =
    operationDao.getReversibleBySession(sessionId)

  suspend fun getAllActiveReversible(): List<DeviceControlOperationEntity> =
    operationDao.getAllActiveReversible()

  suspend fun recordOperation(entity: DeviceControlOperationEntity) {
    operationDao.upsert(entity)
  }

  suspend fun markRolledBack(id: String, verificationResult: String) {
    operationDao.markRolledBack(
      id = id,
      rolledBackAt = System.currentTimeMillis(),
      verificationResult = verificationResult,
    )
  }

  suspend fun clearHistory() {
    operationDao.clearAll()
  }

  fun observeLearnedTemplates(): Flow<List<LearnedPlanTemplate>> =
    templateDao.observeAll().map { list -> list.map { it.toDomain() } }

  suspend fun saveVerifiedTemplate(plan: DeviceControlPlan) {
    if (plan.operations.isEmpty() || plan.riskLevel >= 4 || plan.blockedReason != null) return
    val normalized = plan.intent.trim().lowercase()
    val existing = templateDao.getByIntent(normalized)
    val now = System.currentTimeMillis()
    if (existing != null) {
      val updatedPhrases =
        (existing.examplePhrases.split("|") + plan.originalRequest.trim())
          .map { it.trim() }
          .filter { it.isNotBlank() }
          .distinct()
          .take(8)
          .joinToString(" | ")
      templateDao.upsert(
        existing.copy(
          examplePhrases = updatedPhrases,
          planJson = json.encodeToString(plan),
          successCount = existing.successCount + 1,
          lastUsedAt = now,
        )
      )
    } else {
      templateDao.upsert(
        LearnedPlanTemplateEntity(
          id = "tpl_${UUID.randomUUID().toString().take(8)}",
          normalizedIntent = normalized,
          examplePhrases = plan.originalRequest.trim(),
          domain = plan.domain.name,
          planJson = json.encodeToString(plan),
          successCount = 1,
          createdAt = now,
          lastUsedAt = now,
        )
      )
    }
  }

  suspend fun findMatchingTemplate(userRequest: String): LearnedPlanTemplate? {
    val cleanLower = userRequest.trim().lowercase()
    if (cleanLower.isBlank()) return null
    val all = templateDao.getAll()
    // Require exact or strong phrase match to avoid hijacking modified user requests
    return all.firstOrNull { tpl ->
      val phrases = tpl.examplePhrases.split("|").map { it.trim().lowercase() }.filter { it.isNotBlank() }
      phrases.any { it == cleanLower }
    }?.toDomain()
  }

  private fun DeviceControlOperationEntity.toDomain(): DeviceOperationHistoryItem =
    DeviceOperationHistoryItem(
      id = id,
      sessionId = sessionId,
      timestamp = timestamp,
      userRequest = userRequest,
      intent = intent,
      toolName = toolName,
      actionType = actionType,
      parametersJson = parametersJson,
      previousValueJson = previousValueJson,
      newValueJson = newValueJson,
      riskLevel = riskLevel,
      executionSuccess = executionSuccess,
      executionSummary = executionSummary,
      verificationResult = verificationResult,
      verified = verified,
      rollbackAvailable = rollbackAvailable,
      rollbackToolName = rollbackToolName,
      rollbackParametersJson = rollbackParametersJson,
      rolledBack = rolledBack,
      rolledBackAt = rolledBackAt,
    )

  private fun LearnedPlanTemplateEntity.toDomain(): LearnedPlanTemplate =
    LearnedPlanTemplate(
      id = id,
      normalizedIntent = normalizedIntent,
      examplePhrases = examplePhrases,
      domain = runCatching { DeviceControlDomain.valueOf(domain) }.getOrDefault(DeviceControlDomain.GENERAL),
      planJson = planJson,
      successCount = successCount,
      createdAt = createdAt,
      lastUsedAt = lastUsedAt,
    )
}
