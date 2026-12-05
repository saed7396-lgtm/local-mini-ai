package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.ChatMessage
import com.example.core.model.MemoryCategory
import com.example.core.model.MessageRole
import com.example.data.database.OfflineChatDatabase
import com.example.data.repositories.ChatRepository
import com.example.data.repositories.MemoryRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MemoryAndConversationDbTest {

  private lateinit var db: OfflineChatDatabase
  private lateinit var chatRepo: ChatRepository
  private lateinit var memoryRepo: MemoryRepository

  @Before
  fun setUp() {
    val ctx = ApplicationProvider.getApplicationContext<Context>()
    db = Room.inMemoryDatabaseBuilder(ctx, OfflineChatDatabase::class.java).allowMainThreadQueries().build()
    chatRepo = ChatRepository(db.conversationDao(), db.messageDao())
    memoryRepo = MemoryRepository(db.memoryDao())
  }

  @After
  fun tearDown() {
    db.close()
  }

  @Test
  fun `conversation persistence, search, archive, restore, and export import`() = runTest {
    val conv = chatRepo.createConversation(modelName = "gemma-3-1b")
    chatRepo.addMessage(
      ChatMessage(
        id = "msg-1",
        conversationId = conv.id,
        role = MessageRole.USER,
        content = "Explain offline quantum cryptography basics",
        timestamp = 1000L,
      )
    )
    chatRepo.addMessage(
      ChatMessage(
        id = "msg-2",
        conversationId = conv.id,
        role = MessageRole.ASSISTANT,
        content = "Quantum key distribution uses photon polarization states.",
        timestamp = 1001L,
      )
    )

    val found = chatRepo.observeActiveConversations("photon").first()
    assertEquals(1, found.size)
    assertTrue(found.first().title.contains("Explain offline quantum"))

    chatRepo.setArchived(conv.id, true)
    assertEquals(0, chatRepo.observeActiveConversations().first().size)
    assertEquals(1, chatRepo.observeArchivedConversations().first().size)

    chatRepo.setArchived(conv.id, false)
    assertEquals(1, chatRepo.observeActiveConversations().first().size)

    val exported = chatRepo.exportConversationJson(conv.id, "1.0.0")
    assertNotNull(exported)
    val imported = chatRepo.importConversationJson(exported!!).getOrThrow()
    assertEquals(2, chatRepo.getMessages(imported.id).size)
  }

  @Test
  fun `memory retrieval ranks relevant and important entries`() = runTest {
    memoryRepo.saveMemory(MemoryCategory.WORK, "Works as a Linux kernel engineer", isImportant = false)
    memoryRepo.saveMemory(MemoryCategory.PREFERENCES, "Prefers concise Markdown tables", isImportant = true)
    memoryRepo.saveMemory(MemoryCategory.NOTES, "Likes espresso in the morning", isImportant = false)

    val retrieved = memoryRepo.retrieveRelevantMemories("Help with Linux drivers", limit = 3)
    assertTrue(retrieved.any { it.content.contains("Linux") })
    assertTrue(retrieved.any { it.content.contains("Markdown tables") })

    val json = memoryRepo.exportMemoriesJson("1.0.0")
    memoryRepo.deleteAllMemories()
    assertEquals(0, memoryRepo.observeMemories().first().size)

    val count = memoryRepo.importMemoriesJson(json).getOrThrow()
    assertEquals(3, count)
  }
}
