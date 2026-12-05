package com.example.ui.notes

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.model.NoteItem
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotesScreen(
  uiState: NotesUiState,
  onBack: () -> Unit,
  onSearchChange: (String) -> Unit,
  onCreateNote: (String, String, String) -> Unit,
  onUpdateNote: (String, String, String, String) -> Unit,
  onDeleteNote: (String) -> Unit,
  onClearStatus: () -> Unit,
) {
  val snackbarHostState = remember { SnackbarHostState() }
  var showCreateDialog by remember { mutableStateOf(false) }
  var editingNote by remember { mutableStateOf<NoteItem?>(null) }

  LaunchedEffect(uiState.statusMessage) {
    uiState.statusMessage?.let {
      snackbarHostState.showSnackbar(it)
      onClearStatus()
    }
  }

  Scaffold(
    snackbarHost = { SnackbarHost(snackbarHostState) },
    topBar = {
      TopAppBar(
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
          }
        },
        title = { Text("Local Notes") },
      )
    },
    floatingActionButton = {
      FloatingActionButton(
        onClick = { showCreateDialog = true },
        modifier = Modifier.testTag("add_note_fab"),
      ) {
        Icon(Icons.Outlined.Add, contentDescription = "New note")
      }
    },
  ) { innerPadding ->
    Column(
      modifier = Modifier.fillMaxSize().padding(innerPadding),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      OutlinedTextField(
        value = uiState.searchQuery,
        onValueChange = onSearchChange,
        placeholder = { Text("Search local notes...") },
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        singleLine = true,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 16.dp),
      )

      LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxSize(),
      ) {
        if (uiState.notes.isEmpty()) {
          item {
            Text(
              text = "No notes stored yet. Tap + to create a note or let the local agent save notes via create_note.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.widthIn(max = 720.dp).padding(16.dp),
            )
          }
        } else {
          items(uiState.notes, key = { it.id }) { note ->
            Card(
              shape = RoundedCornerShape(14.dp),
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
              modifier =
                Modifier
                  .widthIn(max = 720.dp)
                  .fillMaxWidth()
                  .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
            ) {
              Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(
                    text = note.title,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                  )
                  Row {
                    IconButton(onClick = { editingNote = note }) {
                      Icon(Icons.Outlined.Edit, contentDescription = "Edit note")
                    }
                    IconButton(onClick = { onDeleteNote(note.id) }) {
                      Icon(
                        Icons.Outlined.DeleteOutline,
                        contentDescription = "Delete note",
                        tint = MaterialTheme.colorScheme.error,
                      )
                    }
                  }
                }
                Text(text = note.content, style = MaterialTheme.typography.bodyMedium)
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  if (note.tags.isNotBlank()) {
                    AssistChip(onClick = {}, label = { Text(note.tags) })
                  }
                  Spacer(Modifier.weight(1f))
                  Text(
                    text = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                      .format(Date(note.updatedAt)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }
          }
        }
      }
    }
  }

  if (showCreateDialog) {
    NoteEditorDialog(
      initial = null,
      onDismiss = { showCreateDialog = false },
      onSave = { title, content, tags ->
        showCreateDialog = false
        onCreateNote(title, content, tags)
      },
    )
  }

  editingNote?.let { target ->
    NoteEditorDialog(
      initial = target,
      onDismiss = { editingNote = null },
      onSave = { title, content, tags ->
        editingNote = null
        onUpdateNote(target.id, title, content, tags)
      },
    )
  }
}

@Composable
private fun NoteEditorDialog(
  initial: NoteItem?,
  onDismiss: () -> Unit,
  onSave: (String, String, String) -> Unit,
) {
  var title by remember { mutableStateOf(initial?.title.orEmpty()) }
  var content by remember { mutableStateOf(initial?.content.orEmpty()) }
  var tags by remember { mutableStateOf(initial?.tags.orEmpty()) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (initial == null) "New Local Note" else "Edit Local Note") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = title,
          onValueChange = { title = it },
          label = { Text("Title") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("note_title_input"),
        )
        OutlinedTextField(
          value = content,
          onValueChange = { content = it },
          label = { Text("Content") },
          minLines = 3,
          maxLines = 6,
          modifier = Modifier.fillMaxWidth().testTag("note_content_input"),
        )
        OutlinedTextField(
          value = tags,
          onValueChange = { tags = it },
          label = { Text("Tags (optional, comma-separated)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onSave(title, content, tags) },
        enabled = title.isNotBlank() || content.isNotBlank(),
        modifier = Modifier.testTag("save_note_button"),
      ) {
        Text("Save")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    },
  )
}
