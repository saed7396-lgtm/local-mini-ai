package com.example.ui.personalities

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.model.Personality

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonalitiesScreen(
  uiState: PersonalitiesUiState,
  onBack: () -> Unit,
  onSavePersonality: (Personality) -> Unit,
  onDeletePersonality: (String) -> Unit,
  onSetDefault: (String) -> Unit,
) {
  var editing by remember { mutableStateOf<Personality?>(null) }
  var creating by remember { mutableStateOf(false) }

  Scaffold(
    topBar = {
      TopAppBar(
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
          }
        },
        title = { Text("Personalities & System Prompts") },
      )
    },
    floatingActionButton = {
      FloatingActionButton(onClick = { creating = true }) {
        Icon(Icons.Outlined.Add, contentDescription = "Create personality")
      }
    },
  ) { innerPadding ->
    LazyColumn(
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      modifier = Modifier.fillMaxSize().padding(innerPadding),
    ) {
      items(uiState.personalities, key = { it.id }) { p ->
        val isDefaultSelected = p.id == uiState.defaultPersonalityId
        Card(
          shape = RoundedCornerShape(16.dp),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          modifier =
            Modifier
              .widthIn(max = 720.dp)
              .fillMaxWidth()
              .border(
                if (isDefaultSelected) 1.5.dp else 1.dp,
                if (isDefaultSelected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outlineVariant,
                RoundedCornerShape(16.dp),
              ),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = p.name,
                  style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                )
                Text(
                  text = p.description,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Row {
                IconButton(onClick = { editing = p }) {
                  Icon(Icons.Outlined.Edit, contentDescription = "Edit personality")
                }
                if (!p.isDefault) {
                  IconButton(onClick = { onDeletePersonality(p.id) }) {
                    Icon(
                      Icons.Outlined.DeleteOutline,
                      contentDescription = "Delete personality",
                      tint = MaterialTheme.colorScheme.error,
                    )
                  }
                }
              }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              AssistChip(onClick = {}, label = { Text("Temp ${"%.2f".format(p.temperature)}") })
              AssistChip(
                onClick = {},
                label = { Text(if (p.useMemory) "Memory On" else "Memory Off") },
              )
            }

            Text(
              text = p.systemInstructions,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 3,
            )

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
              if (isDefaultSelected) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                  Icon(Icons.Outlined.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
                  Spacer(Modifier.width(6.dp))
                  Text("Default for new chats", style = MaterialTheme.typography.labelLarge)
                }
              } else {
                OutlinedButton(onClick = { onSetDefault(p.id) }) {
                  Text("Set as Default")
                }
              }
            }
          }
        }
      }
    }
  }

  if (creating) {
    PersonalityEditDialog(
      initial = null,
      onDismiss = { creating = false },
      onSave = {
        creating = false
        onSavePersonality(it)
      },
    )
  }

  editing?.let { target ->
    PersonalityEditDialog(
      initial = target,
      onDismiss = { editing = null },
      onSave = {
        editing = null
        onSavePersonality(it)
      },
    )
  }
}

@Composable
private fun PersonalityEditDialog(
  initial: Personality?,
  onDismiss: () -> Unit,
  onSave: (Personality) -> Unit,
) {
  var name by remember { mutableStateOf(initial?.name.orEmpty()) }
  var description by remember { mutableStateOf(initial?.description.orEmpty()) }
  var instructions by remember { mutableStateOf(initial?.systemInstructions.orEmpty()) }
  var greeting by remember { mutableStateOf(initial?.greeting.orEmpty()) }
  var temperature by remember { mutableFloatStateOf(initial?.temperature ?: 0.7f) }
  var useMemory by remember { mutableStateOf(initial?.useMemory ?: true) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (initial == null) "New Personality" else "Edit Personality") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = name,
          onValueChange = { name = it },
          label = { Text("Name") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = description,
          onValueChange = { description = it },
          label = { Text("Description") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = instructions,
          onValueChange = { instructions = it },
          label = { Text("System instructions") },
          maxLines = 5,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = greeting,
          onValueChange = { greeting = it },
          label = { Text("Optional greeting") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Text("Temperature: ${"%.2f".format(temperature)}", style = MaterialTheme.typography.bodySmall)
        Slider(value = temperature, onValueChange = { temperature = it }, valueRange = 0f..1.5f)
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("Use persistent memory", style = MaterialTheme.typography.bodyMedium)
          Switch(checked = useMemory, onCheckedChange = { useMemory = it })
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSave(
            Personality(
              id = initial?.id.orEmpty(),
              name = name.trim(),
              description = description.trim(),
              systemInstructions = instructions.trim(),
              temperature = temperature,
              greeting = greeting.trim(),
              useMemory = useMemory,
              isDefault = initial?.isDefault ?: false,
              createdAt = initial?.createdAt ?: System.currentTimeMillis(),
            )
          )
        },
        enabled = name.isNotBlank() && instructions.isNotBlank(),
      ) {
        Text("Save")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    },
  )
}
