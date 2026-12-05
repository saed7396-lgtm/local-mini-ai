package com.example.data.repositories

import com.example.core.model.ChatMessage
import com.example.core.model.Conversation
import com.example.core.model.ConversationExportBundle
import com.example.core.model.GenerationMetadata
import com.example.core.model.MessageAttachment
import com.example.core.model.MessageRole
import com.example.data.database.ConversationDao
import com.example.data.database.ConversationEntity
import com.example.data.database.MessageDao
import com.example.data.database.MessageEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import java.util.UUID

class ChatRepository(
  private val conversationDao: ConversationDao,
  private val messageDao: MessageDao,
) {
  private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

  fun observeActiveConversations(query: String = ""): Flow<List<Conversation>> =
    (if (query.isBlank()) conversationDao.observeActiveConversations()
    else conversationDao.searchActiveConversations(query.trim()))
      .map { list -> list.map { it.toDomain() } }

  fun observeArchivedConversations(): Flow<List<Conversation>> =
    conversationDao.observeArchivedConversations().map { list -> list.map { it.toDomain() } }

  fun observeSavedConversations(): Flow<List<Conversation>> =
    conversationDao.observeSavedConversations().map { list -> list.map { it.toDomain() } }

  fun observeSavedMessages(): Flow<List<ChatMessage>> =
    messageDao.observeSavedMessages().map { list -> list.map { it.toDomain() } }

  fun observeConversation(id: String): Flow<Conversation?> =
    conversationDao.observeConversation(id).map { it?.toDomain() }

  fun observeMessages(conversationId: String): Flow<List<ChatMessage>> =
    messageDao.observeMessages(conversationId).map { list -> list.map { it.toDomain() } }

  suspend fun getMessages(conversationId: String): List<ChatMessage> =
    messageDao.getMessages(conversationId).map { it.toDomain() }

  suspend fun getConversation(id: String): Conversation? =
    conversationDao.getConversationById(id)?.toDomain()

  suspend fun createConversation(
    title: String = "New chat",
    modelId: String? = null,
    modelName: String = "",
    personalityId: String = Conversation.DEFAULT_PERSONALITY_ID,
  ): Conversation {
    val now = System.currentTimeMillis()
    val conversation =
      Conversation(
        id = UUID.randomUUID().toString(),
        title = title,
        createdAt = now,
        updatedAt = now,
        modelId = modelId,
        modelName = modelName,
        personalityId = personalityId,
      )
    conversationDao.upsert(conversation.toEntity())
    return conversation
  }

  suspend fun upsertConversation(conversation: Conversation) {
    conversationDao.upsert(conversation.toEntity())
  }

  suspend fun addMessage(message: ChatMessage) {
    messageDao.upsert(message.toEntity())
    val existing = conversationDao.getConversationById(message.conversationId)
    if (existing != null) {
      val autoTitle =
        if (existing.title == "New chat" && message.role == MessageRole.USER) {
          generateAutomaticTitle(message.content)
        } else {
          existing.title
        }
      conversationDao.upsert(
        existing.copy(
          title = autoTitle,
          updatedAt = message.timestamp,
          lastMessagePreview = message.content.replace('\n', ' ').take(120),
        )
      )
    }
  }

  suspend fun updateMessage(message: ChatMessage) {
    messageDao.upsert(message.toEntity())
    val existing = conversationDao.getConversationById(message.conversationId)
    if (existing != null) {
      conversationDao.upsert(
        existing.copy(
          updatedAt = System.currentTimeMillis(),
          lastMessagePreview = message.content.replace('\n', ' ').take(120),
        )
      )
    }
  }

  suspend fun deleteMessagesFromTimestamp(conversationId: String, fromTimestamp: Long) {
    messageDao.deleteFromTimestamp(conversationId, fromTimestamp)
  }

  suspend fun deleteMessage(messageId: String) {
    messageDao.deleteById(messageId)
  }

  suspend fun renameConversation(id: String, newTitle: String) {
    val clean = newTitle.trim().take(80).ifBlank { "Untitled chat" }
    conversationDao.rename(id, clean, System.currentTimeMillis())
  }

  suspend fun setArchived(id: String, archived: Boolean) {
    conversationDao.setArchived(id, archived, System.currentTimeMillis())
  }

  suspend fun setConversationSaved(id: String, saved: Boolean) {
    conversationDao.setSaved(id, saved)
  }

  suspend fun setMessageSaved(id: String, saved: Boolean) {
    messageDao.setSaved(id, saved)
  }

  suspend fun setPersonality(conversationId: String, personalityId: String) {
    conversationDao.setPersonality(conversationId, personalityId)
  }

  suspend fun updateConversationSummary(conversationId: String, summary: String) {
    conversationDao.updateSummary(conversationId, summary)
  }

  suspend fun deleteConversation(id: String) {
    conversationDao.deleteById(id)
  }

  suspend fun deleteAllConversations() {
    conversationDao.deleteAll()
  }

  suspend fun exportConversationJson(conversationId: String, appVersion: String): String? {
    val conv = getConversation(conversationId) ?: return null
    val msgs = getMessages(conversationId)
    return json.encodeToString(
      ConversationExportBundle.serializer(),
      ConversationExportBundle(
        exportedAt = System.currentTimeMillis(),
        appVersion = appVersion,
        conversation = conv,
        messages = msgs,
      ),
    )
  }

  suspend fun exportConversationMarkdown(conversationId: String): String? {
    val conv = getConversation(conversationId) ?: return null
    val msgs = getMessages(conversationId)
    return buildString {
      appendLine("# ${conv.title}")
      appendLine()
      if (conv.modelName.isNotBlank()) {
        appendLine("_Model: ${conv.modelName}_")
        appendLine()
      }
      msgs.forEach { msg ->
        appendLine("## ${msg.role.name.lowercase().replaceFirstChar { it.uppercase() }}")
        appendLine()
        appendLine(msg.content)
        appendLine()
      }
    }
  }

  suspend fun importConversationJson(rawJson: String): Result<Conversation> = runCatching {
    val bundle = json.decodeFromString(ConversationExportBundle.serializer(), rawJson)
    val newId = UUID.randomUUID().toString()
    val now = System.currentTimeMillis()
    val importedConv =
      bundle.conversation.copy(
        id = newId,
        createdAt = now,
        updatedAt = now,
        isArchived = false,
      )
    conversationDao.upsert(importedConv.toEntity())
    val importedMsgs =
      bundle.messages.mapIndexed { idx, msg ->
        msg.copy(
          id = UUID.randomUUID().toString(),
          conversationId = newId,
          timestamp = now + idx,
        ).toEntity()
      }
    messageDao.upsertAll(importedMsgs)
    importedConv
  }

  private fun generateAutomaticTitle(prompt: String): String {
    val cleaned = prompt.trim().replace(Regex("\\s+"), " ")
    if (cleaned.isEmpty()) return "New chat"
    val words = cleaned.split(" ").take(7).joinToString(" ")
    return if (words.length > 42) words.take(39) + "..." else words
  }

  private fun ConversationEntity.toDomain(): Conversation =
    Conversation(
      id = id,
      title = title,
      createdAt = createdAt,
      updatedAt = updatedAt,
      modelId = modelId,
      modelName = modelName,
      personalityId = personalityId,
      isArchived = isArchived,
      isSaved = isSaved,
      summaryText = summaryText,
      lastMessagePreview = lastMessagePreview,
    )

  private fun Conversation.toEntity(): ConversationEntity =
    ConversationEntity(
      id = id,
      title = title,
      createdAt = createdAt,
      updatedAt = updatedAt,
      modelId = modelId,
      modelName = modelName,
      personalityId = personalityId,
      isArchived = isArchived,
      isSaved = isSaved,
      summaryText = summaryText,
      lastMessagePreview = lastMessagePreview,
    )

  private fun MessageEntity.toDomain(): ChatMessage {
    val attachments =
      runCatching {
        if (attachmentsJson.isBlank()) emptyList()
        else json.decodeFromString<List<MessageAttachment>>(attachmentsJson)
      }.getOrDefault(emptyList())
    val metadata =
      runCatching {
        metadataJson?.let { json.decodeFromString(GenerationMetadata.serializer(), it) }
      }.getOrNull()
    return ChatMessage(
      id = id,
      conversationId = conversationId,
      role = role,
      content = content,
      timestamp = timestamp,
      attachments = attachments,
      metadata = metadata,
      isSaved = isSaved,
      isError = isError,
      toolTraceSummary = toolTraceSummary,
    )
  }

  private fun ChatMessage.toEntity(): MessageEntity =
    MessageEntity(
      id = id,
      conversationId = conversationId,
      role = role,
      content = content,
      timestamp = timestamp,
      attachmentsJson = json.encodeToString(attachments),
      metadataJson = metadata?.let { json.encodeToString(GenerationMetadata.serializer(), it) },
      isSaved = isSaved,
      isError = isError,
      toolTraceSummary = toolTraceSummary,
    )
}
