package com.example.ui.sidebar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.model.Conversation

@Composable
fun AppDrawerContent(
  conversations: List<Conversation>,
  activeConversationId: String?,
  searchQuery: String,
  onSearchChange: (String) -> Unit,
  onNewChat: () -> Unit,
  onSelectConversation: (String) -> Unit,
  onRenameConversation: (Conversation) -> Unit,
  onArchiveConversation: (String) -> Unit,
  onDeleteConversation: (String) -> Unit,
  onExportConversation: (String) -> Unit,
  onImportConversationClick: () -> Unit,
  onNavigateSaved: () -> Unit,
  onNavigateArchived: () -> Unit,
  onNavigateNotes: () -> Unit = {},
  onNavigateModels: () -> Unit,
  onNavigateMemory: () -> Unit,
  onNavigatePersonalities: () -> Unit,
  onNavigateAgentTools: () -> Unit,
  onNavigateDeviceControl: () -> Unit = {},
  onNavigateSettings: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BoxWithConstraints(
    modifier =
      modifier
        .fillMaxHeight()
        .width(310.dp)
        .background(MaterialTheme.colorScheme.surface)
        .statusBarsPadding()
        .navigationBarsPadding(),
  ) {
    val compactHeight = maxHeight < 560.dp

    Column(
      modifier = Modifier.fillMaxHeight().fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
      // Top Brand + New Chat
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(
            Icons.Outlined.Shield,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
          )
          Spacer(Modifier.width(8.dp))
          Column {
            Text(
              text = "Offline Chat",
              style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            )
            Text(
              text = "Local Gemma Brain",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.primary,
            )
          }
        }
        IconButton(
          onClick = onNewChat,
          modifier = Modifier.testTag("sidebar_new_chat"),
        ) {
          Icon(Icons.Outlined.EditNote, contentDescription = "New chat")
        }
      }

      Spacer(Modifier.height(10.dp))

      OutlinedTextField(
        value = searchQuery,
        onValueChange = onSearchChange,
        placeholder = { Text("Search chats...", style = MaterialTheme.typography.bodyMedium) },
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
        singleLine = true,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().testTag("sidebar_search_input"),
      )

      Spacer(Modifier.height(10.dp))

      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = if (searchQuery.isBlank()) "Recent & History" else "Search Results",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row {
          IconButton(onClick = onImportConversationClick, modifier = Modifier.size(30.dp)) {
            Icon(
              Icons.Outlined.Upload,
              contentDescription = "Import conversation JSON",
              modifier = Modifier.size(16.dp),
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          IconButton(onClick = onNavigateArchived, modifier = Modifier.size(30.dp)) {
            Icon(
              Icons.Outlined.Archive,
              contentDescription = "Archived conversations",
              modifier = Modifier.size(16.dp),
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }

      LazyColumn(
        modifier = Modifier.weight(1f).fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
      ) {
        if (conversations.isEmpty()) {
          item {
            Text(
              text =
                if (searchQuery.isBlank()) "No conversations yet. Start a new chat!"
                else "No matching conversations.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.padding(12.dp),
            )
          }
        } else {
          items(conversations, key = { it.id }) { conv ->
            ConversationDrawerItem(
              conversation = conv,
              isSelected = conv.id == activeConversationId,
              onClick = { onSelectConversation(conv.id) },
              onRename = { onRenameConversation(conv) },
              onArchive = { onArchiveConversation(conv.id) },
              onExport = { onExportConversation(conv.id) },
              onDelete = { onDeleteConversation(conv.id) },
            )
          }
        }

        if (compactHeight) {
          item {
            HorizontalDivider(
              color = MaterialTheme.colorScheme.outlineVariant,
              modifier = Modifier.padding(vertical = 6.dp),
            )
            DrawerNavRow(Icons.Outlined.BookmarkBorder, "Saved items", "nav_saved", onNavigateSaved)
            DrawerNavRow(Icons.AutoMirrored.Outlined.Notes, "Local notes", "nav_notes", onNavigateNotes)
            DrawerNavRow(Icons.Outlined.Memory, "Models", "nav_models", onNavigateModels)
            DrawerNavRow(Icons.Outlined.Psychology, "Memory", "nav_memory", onNavigateMemory)
            DrawerNavRow(Icons.Outlined.Face, "Personalities", "nav_personalities", onNavigatePersonalities)
            DrawerNavRow(Icons.Outlined.Build, "Agent tools", "nav_agent_tools", onNavigateAgentTools)
            DrawerNavRow(Icons.Outlined.Shield, "Device control", "nav_device_control", onNavigateDeviceControl)
            DrawerNavRow(Icons.Outlined.Settings, "Settings", "nav_settings", onNavigateSettings)
          }
        }
      }

      if (!compactHeight) {
        HorizontalDivider(
          color = MaterialTheme.colorScheme.outlineVariant,
          modifier = Modifier.padding(vertical = 6.dp),
        )
        DrawerNavRow(Icons.Outlined.BookmarkBorder, "Saved items", "nav_saved", onNavigateSaved)
        DrawerNavRow(Icons.AutoMirrored.Outlined.Notes, "Local notes", "nav_notes", onNavigateNotes)
        DrawerNavRow(Icons.Outlined.Memory, "Models", "nav_models", onNavigateModels)
        DrawerNavRow(Icons.Outlined.Psychology, "Memory", "nav_memory", onNavigateMemory)
        DrawerNavRow(Icons.Outlined.Face, "Personalities", "nav_personalities", onNavigatePersonalities)
        DrawerNavRow(Icons.Outlined.Build, "Agent tools", "nav_agent_tools", onNavigateAgentTools)
        DrawerNavRow(Icons.Outlined.Shield, "Device control", "nav_device_control", onNavigateDeviceControl)
        DrawerNavRow(Icons.Outlined.Settings, "Settings", "nav_settings", onNavigateSettings)
      }
    }
  }
}

@Composable
private fun ConversationDrawerItem(
  conversation: Conversation,
  isSelected: Boolean,
  onClick: () -> Unit,
  onRename: () -> Unit,
  onArchive: () -> Unit,
  onExport: () -> Unit,
  onDelete: () -> Unit,
) {
  var menuOpen by remember { mutableStateOf(false) }

  Surface(
    shape = RoundedCornerShape(12.dp),
    color =
      if (isSelected) MaterialTheme.colorScheme.surfaceVariant
      else MaterialTheme.colorScheme.surface,
    modifier =
      Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(12.dp))
        .clickable(onClick = onClick),
  ) {
    Row(
      modifier = Modifier.padding(start = 10.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(
        Icons.Outlined.ChatBubbleOutline,
        contentDescription = null,
        modifier = Modifier.size(16.dp),
        tint =
          if (isSelected) MaterialTheme.colorScheme.primary
          else MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Spacer(Modifier.width(10.dp))
      Text(
        text = conversation.title,
        style = MaterialTheme.typography.bodyMedium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
      )
      Box {
        IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(32.dp)) {
          Icon(
            Icons.Outlined.MoreVert,
            contentDescription = "Conversation actions",
            modifier = Modifier.size(16.dp),
          )
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
          DropdownMenuItem(
            text = { Text("Rename") },
            leadingIcon = { Icon(Icons.Outlined.DriveFileRenameOutline, null) },
            onClick = { menuOpen = false; onRename() },
          )
          DropdownMenuItem(
            text = { Text("Export Markdown") },
            leadingIcon = { Icon(Icons.Outlined.Download, null) },
            onClick = { menuOpen = false; onExport() },
          )
          DropdownMenuItem(
            text = { Text("Archive") },
            leadingIcon = { Icon(Icons.Outlined.Archive, null) },
            onClick = { menuOpen = false; onArchive() },
          )
          DropdownMenuItem(
            text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
            leadingIcon = {
              Icon(Icons.Outlined.DeleteOutline, null, tint = MaterialTheme.colorScheme.error)
            },
            onClick = { menuOpen = false; onDelete() },
          )
        }
      }
    }
  }
}

@Composable
private fun DrawerNavRow(
  icon: ImageVector,
  label: String,
  tag: String,
  onClick: () -> Unit,
) {
  Row(
    modifier =
      Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(12.dp))
        .clickable(onClick = onClick)
        .padding(horizontal = 10.dp, vertical = 10.dp)
        .testTag(tag),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(
      imageVector = icon,
      contentDescription = null,
      modifier = Modifier.size(20.dp),
      tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.width(12.dp))
    Text(text = label, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
  }
}
