package com.example.data.repositories

import com.example.core.model.NoteItem
import com.example.data.database.NoteDao
import com.example.data.database.NoteEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

class NotesRepository(private val noteDao: NoteDao) {

  fun observeNotes(): Flow<List<NoteItem>> =
    noteDao.observeAll().map { list -> list.map { it.toDomain() } }

  suspend fun getAllNotes(): List<NoteItem> = noteDao.getAll().map { it.toDomain() }

  suspend fun searchNotes(query: String): List<NoteItem> {
    val q = query.trim()
    if (q.isEmpty()) return getAllNotes()
    return noteDao.search(q).map { it.toDomain() }
  }

  suspend fun readNote(idOrTitle: String): NoteItem? {
    val key = idOrTitle.trim()
    if (key.isEmpty()) return null
    noteDao.getById(key)?.let { return it.toDomain() }
    val all = noteDao.getAll()
    return all.firstOrNull { it.title.equals(key, ignoreCase = true) }?.toDomain()
      ?: all.firstOrNull { it.title.contains(key, ignoreCase = true) }?.toDomain()
  }

  suspend fun createNote(title: String, content: String, tags: String = ""): NoteItem {
    val now = System.currentTimeMillis()
    val item =
      NoteItem(
        id = UUID.randomUUID().toString(),
        title = title.trim().ifBlank { "Untitled Note" }.take(120),
        content = content.trim(),
        tags = tags.trim().take(120),
        createdAt = now,
        updatedAt = now,
      )
    noteDao.upsert(item.toEntity())
    return item
  }

  suspend fun updateNote(
    id: String,
    title: String? = null,
    content: String? = null,
    tags: String? = null,
  ): Result<NoteItem> {
    val existing = noteDao.getById(id)
      ?: return Result.failure(IllegalArgumentException("Note '$id' not found."))
    val updated =
      existing.copy(
        title = title?.trim()?.take(120)?.ifBlank { existing.title } ?: existing.title,
        content = content?.trim() ?: existing.content,
        tags = tags?.trim()?.take(120) ?: existing.tags,
        updatedAt = System.currentTimeMillis(),
      )
    noteDao.upsert(updated)
    return Result.success(updated.toDomain())
  }

  suspend fun deleteNote(id: String): Boolean {
    val existing = noteDao.getById(id) ?: return false
    noteDao.deleteById(existing.id)
    return true
  }

  suspend fun deleteAllNotes() {
    noteDao.deleteAll()
  }

  private fun NoteEntity.toDomain() =
    NoteItem(
      id = id,
      title = title,
      content = content,
      tags = tags,
      createdAt = createdAt,
      updatedAt = updatedAt,
    )

  private fun NoteItem.toEntity() =
    NoteEntity(
      id = id,
      title = title,
      content = content,
      tags = tags,
      createdAt = createdAt,
      updatedAt = updatedAt,
    )
}
