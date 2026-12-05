package com.example.ui.memory

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.model.MemoryCategory
import com.example.core.model.MemoryItem
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemoryScreen(
  uiState: MemoryUiState,
  onBack: () -> Unit,
  onSearchChange: (String) -> Unit,
  onSelectCategory: (MemoryCategory?) -> Unit,
  onAddMemory: (MemoryCategory, String, Boolean) -> Unit,
  onUpdateMemory: (MemoryItem) -> Unit,
  onDeleteMemory: (String) -> Unit,
  onToggleAutoMemory: (Boolean) -> Unit,
  onExportJson: suspend () -> String,
  onImportJson: (String) -> Unit,
  onShareExport: (String) -> Unit,
  onClearStatus: () -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val snackbarHostState = remember { SnackbarHostState() }

  var editingItem by remember { mutableStateOf<MemoryItem?>(null) }
  var showCreateDialog by remember { mutableStateOf(false) }

  val importLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      uri ?: return@rememberLauncherForActivityResult
      runCatching {
        context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
      }.getOrNull()?.let { onImportJson(it) }
    }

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
        title = { Text("Persistent Memory") },
        actions = {
          IconButton(onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) }) {
            Icon(Icons.Outlined.Upload, contentDescription = "Import memories JSON")
          }
          IconButton(
            onClick = {
              scope.launch { onShareExport(onExportJson()) }
            }
          ) {
            Icon(Icons.Outlined.Download, contentDescription = "Export memories JSON")
          }
        },
      )
    },
    floatingActionButton = {
      FloatingActionButton(
        onClick = { showCreateDialog = true },
        modifier = Modifier.testTag("add_memory_fab"),
      ) {
        Icon(Icons.Outlined.Add, contentDescription = "Add memory")
      }
    },
  ) { innerPadding ->
    Column(
      modifier = Modifier.fillMaxSize().padding(innerPadding),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Column(
        modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Card(
          shape = RoundedCornerShape(14.dp),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("Automatic memory capture", style = MaterialTheme.typography.titleSmall)
              Text(
                "Disabled by default. Only saves explicit preference statements when enabled.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(checked = uiState.autoMemoryEnabled, onCheckedChange = onToggleAutoMemory)
          }
        }

        OutlinedTextField(
          value = uiState.searchQuery,
          onValueChange = onSearchChange,
          placeholder = { Text("Search memories...") },
          leadingIcon = { Icon(Icons.Outlined.Search, null) },
          singleLine = true,
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier.fillMaxWidth(),
        )

        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          FilterChip(
            selected = uiState.selectedCategory == null,
            onClick = { onSelectCategory(null) },
            label = { Text("All") },
          )
          MemoryCategory.entries.forEach { cat ->
            FilterChip(
              selected = uiState.selectedCategory == cat,
              onClick = { onSelectCategory(cat) },
              label = { Text(cat.label) },
            )
          }
        }
      }

      LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxSize(),
      ) {
        if (uiState.memories.isEmpty()) {
          item {
            Text(
              text = "No memories stored yet. Tap + to add facts or preferences you want Gemma to recall.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.widthIn(max = 720.dp).padding(16.dp),
            )
          }
        } else {
          items(uiState.memories, key = { it.id }) { mem ->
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
                  AssistChip(onClick = {}, label = { Text(mem.category.label) })
                  Row {
                    IconButton(onClick = { onUpdateMemory(mem.copy(isImportant = !mem.isImportant)) }) {
                      Icon(
                        if (mem.isImportant) Icons.Outlined.Star else Icons.Outlined.StarOutline,
                        contentDescription = "Mark important",
                        tint =
                          if (mem.isImportant) MaterialTheme.colorScheme.primary
                          else MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                    }
                    IconButton(onClick = { editingItem = mem }) {
                      Icon(Icons.Outlined.Edit, contentDescription = "Edit memory")
                    }
                    IconButton(onClick = { onDeleteMemory(mem.id) }) {
                      Icon(
                        Icons.Outlined.DeleteOutline,
                        contentDescription = "Delete memory",
                        tint = MaterialTheme.colorScheme.error,
                      )
                    }
                  }
                }
                Text(text = mem.content, style = MaterialTheme.typography.bodyLarge)
                if (mem.sourceTitle.isNotBlank()) {
                  Text(
                    text = "Source: ${mem.sourceTitle}",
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
    MemoryEditDialog(
      initial = null,
      onDismiss = { showCreateDialog = false },
      onSave = { cat, content, important ->
        showCreateDialog = false
        onAddMemory(cat, content, important)
      },
    )
  }

  editingItem?.let { target ->
    MemoryEditDialog(
      initial = target,
      onDismiss = { editingItem = null },
      onSave = { cat, content, important ->
        editingItem = null
        onUpdateMemory(target.copy(category = cat, content = content, isImportant = important))
      },
    )
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MemoryEditDialog(
  initial: MemoryItem?,
  onDismiss: () -> Unit,
  onSave: (MemoryCategory, String, Boolean) -> Unit,
) {
  var category by remember { mutableStateOf(initial?.category ?: MemoryCategory.FACTS) }
  var content by remember { mutableStateOf(initial?.content.orEmpty()) }
  var isImportant by remember { mutableStateOf(initial?.isImportant ?: false) }
  var expanded by remember { mutableStateOf(false) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (initial == null) "Add Memory" else "Edit Memory") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = !expanded }) {
          OutlinedTextField(
            value = category.label,
            onValueChange = {},
            readOnly = true,
            label = { Text("Category") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
          )
          ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            MemoryCategory.entries.forEach { entry ->
              DropdownMenuItem(
                text = { Text(entry.label) },
                onClick = {
                  category = entry
                  expanded = false
                },
              )
            }
          }
        }

        OutlinedTextField(
          value = content,
          onValueChange = { content = it },
          label = { Text("Memory fact or preference") },
          maxLines = 4,
          modifier = Modifier.fillMaxWidth().testTag("memory_content_input"),
        )

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("Mark as important", style = MaterialTheme.typography.bodyMedium)
          Switch(checked = isImportant, onCheckedChange = { isImportant = it })
        }
      }
    },
    confirmButton = {
      Button(
        onClick = { onSave(category, content.trim(), isImportant) },
        enabled = content.isNotBlank(),
        modifier = Modifier.testTag("save_memory_button"),
      ) {
        Text("Save")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    },
  )
}
