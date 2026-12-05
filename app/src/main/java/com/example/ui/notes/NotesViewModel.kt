package com.example.ui.notes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.core.model.NoteItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class NotesUiState(
  val notes: List<NoteItem> = emptyList(),
  val searchQuery: String = "",
  val statusMessage: String? = null,
)

class NotesViewModel(private val container: AppContainer) : ViewModel() {

  private val searchQuery = MutableStateFlow("")
  private val statusMessage = MutableStateFlow<String?>(null)

  val uiState: StateFlow<NotesUiState> =
    combine(
      container.notesRepository.observeNotes(),
      searchQuery,
      statusMessage,
    ) { allNotes, query, msg ->
      val q = query.trim().lowercase()
      val filtered =
        if (q.isEmpty()) allNotes
        else {
          allNotes.filter {
            it.title.lowercase().contains(q) ||
              it.content.lowercase().contains(q) ||
              it.tags.lowercase().contains(q)
          }
        }
      NotesUiState(
        notes = filtered,
        searchQuery = query,
        statusMessage = msg,
      )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), NotesUiState())

  fun updateSearch(query: String) {
    searchQuery.value = query
  }

  fun createNote(title: String, content: String, tags: String) {
    viewModelScope.launch {
      container.notesRepository.createNote(title, content, tags)
      statusMessage.value = "Note saved locally."
    }
  }

  fun updateNote(id: String, title: String, content: String, tags: String) {
    viewModelScope.launch {
      container.notesRepository.updateNote(id, title, content, tags).fold(
        onSuccess = { statusMessage.value = "Note updated." },
        onFailure = { err -> statusMessage.value = err.message ?: "Unable to update note." },
      )
    }
  }

  fun deleteNote(id: String) {
    viewModelScope.launch {
      container.notesRepository.deleteNote(id)
      statusMessage.value = "Note deleted."
    }
  }

  fun clearStatus() {
    statusMessage.value = null
  }

  class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = NotesViewModel(container) as T
  }
}
