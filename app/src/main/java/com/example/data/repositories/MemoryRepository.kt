package com.example.data.repositories

import com.example.core.model.MemoryCategory
import com.example.core.model.MemoryExportBundle
import com.example.core.model.MemoryItem
import com.example.data.database.MemoryDao
import com.example.data.database.MemoryEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import java.util.UUID

class MemoryRepository(private val memoryDao: MemoryDao) {
  private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

  fun observeMemories(query: String = ""): Flow<List<MemoryItem>> =
    (if (query.isBlank()) memoryDao.observeAll() else memoryDao.search(query.trim()))
      .map { list -> list.map { it.toDomain() } }

  suspend fun saveMemory(
    category: MemoryCategory,
    content: String,
    sourceConversationId: String? = null,
    sourceTitle: String = "",
    isImportant: Boolean = false,
  ): MemoryItem {
    val now = System.currentTimeMillis()
    val item =
      MemoryItem(
        id = UUID.randomUUID().toString(),
        category = category,
        content = content.trim(),
        sourceConversationId = sourceConversationId,
        sourceTitle = sourceTitle,
        isImportant = isImportant,
        createdAt = now,
        updatedAt = now,
      )
    memoryDao.upsert(item.toEntity())
    return item
  }

  suspend fun updateMemory(item: MemoryItem) {
    memoryDao.upsert(item.copy(updatedAt = System.currentTimeMillis()).toEntity())
  }

  suspend fun deleteMemory(id: String) {
    memoryDao.deleteById(id)
  }

  suspend fun deleteAllMemories() {
    memoryDao.deleteAll()
  }

  /**
   * Retrieval-based memory selection: ranks stored memories by lexical overlap with the user query,
   * importance flag, and recency, returning at most [limit] entries so prompts stay compact.
   */
  suspend fun retrieveRelevantMemories(query: String, limit: Int = 6): List<MemoryItem> {
    val all = memoryDao.getAll().map { it.toDomain() }
    return scoreAndSelectMemories(all, query, limit)
  }

  suspend fun exportMemoriesJson(appVersion: String): String {
    val memories = memoryDao.getAll().map { it.toDomain() }
    return json.encodeToString(
      MemoryExportBundle.serializer(),
      MemoryExportBundle(
        exportedAt = System.currentTimeMillis(),
        appVersion = appVersion,
        memories = memories,
      ),
    )
  }

  suspend fun importMemoriesJson(rawJson: String): Result<Int> = runCatching {
    val bundle = json.decodeFromString(MemoryExportBundle.serializer(), rawJson)
    val now = System.currentTimeMillis()
    val entities =
      bundle.memories.map {
        it.copy(
          id = it.id.ifBlank { UUID.randomUUID().toString() },
          updatedAt = now,
        ).toEntity()
      }
    memoryDao.upsertAll(entities)
    entities.size
  }

  companion object {
    private val STOP_WORDS =
      setOf(
        "the", "and", "for", "that", "this", "with", "you", "your", "from", "have",
        "are", "was", "were", "what", "when", "where", "which", "who", "how", "can",
        "could", "would", "should", "about", "into", "not", "but", "please",
      )

    fun scoreAndSelectMemories(
      memories: List<MemoryItem>,
      query: String,
      limit: Int = 6,
    ): List<MemoryItem> {
      if (memories.isEmpty() || limit <= 0) return emptyList()
      val queryTokens =
        query
          .lowercase()
          .split(Regex("[^a-z0-9]+"))
          .filter { it.length > 2 && it !in STOP_WORDS }
          .toSet()

      val ranked =
        memories.map { item ->
          val itemTokens =
            (item.content + " " + item.category.label)
              .lowercase()
              .split(Regex("[^a-z0-9]+"))
              .filter { it.length > 2 }
              .toSet()
          val overlap =
            if (queryTokens.isEmpty()) 0
            else queryTokens.count { q -> itemTokens.any { it.contains(q) || q.contains(it) } }
          val importanceBonus = if (item.isImportant) 2.5 else 0.0
          val score = overlap * 3.0 + importanceBonus
          item to (score to overlap)
        }

      // Include important memories plus top overlapping matches
      return ranked
        .filter { (item, metrics) -> item.isImportant || metrics.second > 0 }
        .sortedWith(
          compareByDescending<Pair<MemoryItem, Pair<Double, Int>>> { it.second.first }
            .thenByDescending { it.first.updatedAt }
        )
        .take(limit)
        .map { it.first }
    }
  }

  private fun MemoryEntity.toDomain(): MemoryItem =
    MemoryItem(
      id = id,
      category = category,
      content = content,
      sourceConversationId = sourceConversationId,
      sourceTitle = sourceTitle,
      isImportant = isImportant,
      createdAt = createdAt,
      updatedAt = updatedAt,
    )

  private fun MemoryItem.toEntity(): MemoryEntity =
    MemoryEntity(
      id = id,
      category = category,
      content = content,
      sourceConversationId = sourceConversationId,
      sourceTitle = sourceTitle,
      isImportant = isImportant,
      createdAt = createdAt,
      updatedAt = updatedAt,
    )
}
