package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.SearchProviderOption
import com.example.data.database.OfflineChatDatabase
import com.example.data.preferences.SecureKeyStore
import com.example.data.preferences.SettingsDataStore
import com.example.data.repositories.NotesRepository
import com.example.documents.LocalDocumentProcessor
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NotesAndSettingsTest {

  private lateinit var ctx: Context
  private lateinit var db: OfflineChatDatabase
  private lateinit var notesRepo: NotesRepository

  @Before
  fun setUp() {
    ctx = ApplicationProvider.getApplicationContext()
    db = Room.inMemoryDatabaseBuilder(ctx, OfflineChatDatabase::class.java).allowMainThreadQueries().build()
    notesRepo = NotesRepository(db.noteDao())
  }

  @After
  fun tearDown() {
    db.close()
  }

  @Test
  fun `notes repository supports create, search, read, update, and delete`() = runTest {
    val note = notesRepo.createNote("Groceries", "Coffee beans, oat milk", "shopping,home")
    assertEquals(1, notesRepo.getAllNotes().size)

    val bySearch = notesRepo.searchNotes("oat milk")
    assertEquals(1, bySearch.size)
    assertEquals(note.id, bySearch.first().id)

    val byTitle = notesRepo.readNote("Groceries")
    assertEquals(note.id, byTitle?.id)

    val updated = notesRepo.updateNote(note.id, content = "Espresso beans, oat milk, apples").getOrThrow()
    assertTrue(updated.content.contains("apples"))

    assertTrue(notesRepo.deleteNote(note.id))
    assertNull(notesRepo.readNote(note.id))
  }

  @Test
  fun `settings datastore persists hybrid online mode, search provider, tts pitch, and auto-speak`() = runTest {
    val ds = SettingsDataStore(ctx)
    ds.setOnlineToolsEnabled(true)
    ds.setSearchProvider(SearchProviderOption.DUCKDUCKGO_WIKI)
    ds.setVoiceSettings(pitch = 1.35f, autoSpeak = true)

    val latest = ds.settingsFlow.first()
    assertTrue(latest.onlineToolsEnabled)
    assertFalse(latest.strictOfflineMode)
    assertEquals(SearchProviderOption.DUCKDUCKGO_WIKI, latest.searchProvider)
    assertEquals(1.35f, latest.ttsPitch, 0.01f)
    assertTrue(latest.autoSpeakResponses)

    ds.setStrictOfflineMode(true)
    val locked = ds.settingsFlow.first()
    assertTrue(locked.strictOfflineMode)
    assertFalse(locked.onlineToolsEnabled)
  }

  @Test
  fun `secure key store saves, retrieves, and removes optional keys`() = runTest {
    val ks = SecureKeyStore(ctx)
    ks.saveKey(SecureKeyStore.KEY_TAVILY, "tvly-abc-123")
    assertEquals("tvly-abc-123", ks.getKey(SecureKeyStore.KEY_TAVILY))
    assertTrue(ks.configuredKeysFlow.first().hasTavilyKey)

    ks.saveKey(SecureKeyStore.KEY_TAVILY, "")
    assertNull(ks.getKey(SecureKeyStore.KEY_TAVILY))
    assertFalse(ks.configuredKeysFlow.first().hasTavilyKey)
  }

  @Test
  fun `local document processor extracts structured csv and markdown tables`() {
    val csv = "Model,Size,Quant\nGemma3-1B,0.7GB,Q4_K_M\nGemma4-E2B,1.9GB,Q4_K_M"
    val tables = LocalDocumentProcessor.extractTablesFromText(csv, isCsv = true)
    assertTrue(tables.contains("| Model | Size | Quant |"))
    assertTrue(tables.contains("Gemma4-E2B"))
  }
}
