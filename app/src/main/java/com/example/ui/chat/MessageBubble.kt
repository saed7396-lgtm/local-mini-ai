package com.example.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.example.core.model.ChatMessage
import com.example.core.model.MessageRole
import com.example.voice.TtsPlaybackState
import com.example.voice.VoiceOutputStatus

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MessageBubble(
  message: ChatMessage,
  voiceOutputStatus: VoiceOutputStatus,
  onCopy: () -> Unit,
  onRegenerate: () -> Unit,
  onRetryFailed: () -> Unit = onRegenerate,
  onEditUserMessage: () -> Unit,
  onShare: () -> Unit,
  onReadAloud: () -> Unit,
  onPauseSpeech: () -> Unit,
  onResumeSpeech: () -> Unit,
  onStopSpeech: () -> Unit,
  onToggleSave: () -> Unit,
) {
  val clipboard = LocalClipboardManager.current
  val isUser = message.role == MessageRole.USER

  if (isUser) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
      horizontalAlignment = Alignment.End,
    ) {
      if (message.attachments.isNotEmpty()) {
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          modifier = Modifier.padding(bottom = 4.dp),
        ) {
          message.attachments.forEach { att ->
            AssistChip(
              onClick = {},
              label = { Text(att.displayName, style = MaterialTheme.typography.labelMedium) },
              leadingIcon = {
                Icon(
                  Icons.Outlined.AttachFile,
                  contentDescription = null,
                  modifier = Modifier.size(16.dp),
                )
              },
            )
          }
        }
      }
      Surface(
        shape = RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.widthIn(max = 540.dp),
      ) {
        Text(
          text = message.content,
          style = MaterialTheme.typography.bodyLarge,
          color = MaterialTheme.colorScheme.onBackground,
          modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
      }
      Row(
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        IconButton(
          onClick = {
            clipboard.setText(AnnotatedString(message.content))
            onCopy()
          },
          modifier = Modifier.size(36.dp),
        ) {
          Icon(
            Icons.Outlined.ContentCopy,
            contentDescription = "Copy message",
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        IconButton(
          onClick = onEditUserMessage,
          modifier = Modifier.size(36.dp).testTag("edit_user_message_button"),
        ) {
          Icon(
            Icons.Outlined.Edit,
            contentDescription = "Edit and resend",
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  } else {
    // Assistant message (clean editorial ChatGPT layout)
    Column(
      modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      FlowRow(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Box(
            modifier =
              Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer)
                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), CircleShape),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = Icons.Outlined.AutoAwesome,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(15.dp),
            )
          }
          Text(
            text = message.metadata?.modelName?.ifBlank { "Offline Assistant" } ?: "Offline Assistant",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        if (!message.toolTraceSummary.isNullOrBlank()) {
          val usedOnline = message.metadata?.usedOnlineTools == true
          Surface(
            shape = RoundedCornerShape(8.dp),
            color =
              if (usedOnline) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
              else MaterialTheme.colorScheme.surfaceContainer,
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(
                imageVector = if (usedOnline) Icons.Outlined.Public else Icons.Outlined.Build,
                contentDescription = if (usedOnline) "Online web tool used" else "Local tool used",
                modifier = Modifier.size(12.dp),
                tint = MaterialTheme.colorScheme.primary,
              )
              Spacer(Modifier.width(4.dp))
              Text(
                text = message.toolTraceSummary,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }

      if (message.isError) {
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = MaterialTheme.colorScheme.errorContainer,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text(
              text = message.content,
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onErrorContainer,
            )
            OutlinedButton(
              onClick = onRetryFailed,
              modifier = Modifier.testTag("retry_failed_button"),
            ) {
              Icon(
                Icons.Outlined.Refresh,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
              )
              Spacer(Modifier.width(6.dp))
              Text("Retry")
            }
          }
        }
      } else {
        MarkdownRenderer(
          markdown = message.content,
          modifier = Modifier.fillMaxWidth(),
          onCodeCopied = onCopy,
        )
      }

      val isSpeakingThis = voiceOutputStatus.activeMessageId == message.id
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
      ) {
        IconButton(
          onClick = {
            clipboard.setText(AnnotatedString(message.content))
            onCopy()
          },
          modifier = Modifier.size(38.dp),
        ) {
          Icon(
            Icons.Outlined.ContentCopy,
            contentDescription = "Copy response",
            modifier = Modifier.size(17.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        IconButton(
          onClick = onRegenerate,
          modifier = Modifier.size(38.dp).testTag("regenerate_button"),
        ) {
          Icon(
            Icons.Outlined.Refresh,
            contentDescription = "Regenerate response",
            modifier = Modifier.size(17.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        IconButton(
          onClick = onShare,
          modifier = Modifier.size(38.dp),
        ) {
          Icon(
            Icons.Outlined.Share,
            contentDescription = "Share response",
            modifier = Modifier.size(17.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }

        if (!isSpeakingThis || voiceOutputStatus.playbackState == TtsPlaybackState.IDLE) {
          IconButton(
            onClick = onReadAloud,
            modifier = Modifier.size(38.dp),
          ) {
            Icon(
              Icons.AutoMirrored.Outlined.VolumeUp,
              contentDescription = "Read response aloud",
              modifier = Modifier.size(17.dp),
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        } else {
          IconButton(
            onClick = {
              if (voiceOutputStatus.playbackState == TtsPlaybackState.PLAYING) onPauseSpeech()
              else onResumeSpeech()
            },
            modifier = Modifier.size(38.dp),
          ) {
            Icon(
              imageVector =
                if (voiceOutputStatus.playbackState == TtsPlaybackState.PLAYING)
                  Icons.Outlined.Pause
                else Icons.Outlined.PlayArrow,
              contentDescription =
                if (voiceOutputStatus.playbackState == TtsPlaybackState.PLAYING) "Pause speech"
                else "Resume speech",
              modifier = Modifier.size(18.dp),
              tint = MaterialTheme.colorScheme.primary,
            )
          }
          IconButton(onClick = onStopSpeech, modifier = Modifier.size(38.dp)) {
            Icon(
              Icons.Outlined.Stop,
              contentDescription = "Stop speech",
              modifier = Modifier.size(18.dp),
              tint = MaterialTheme.colorScheme.error,
            )
          }
        }

        IconButton(
          onClick = onToggleSave,
          modifier = Modifier.size(38.dp),
        ) {
          Icon(
            imageVector =
              if (message.isSaved) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder,
            contentDescription = if (message.isSaved) "Remove bookmark" else "Save response",
            modifier = Modifier.size(17.dp),
            tint =
              if (message.isSaved) MaterialTheme.colorScheme.primary
              else MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }

        val meta = message.metadata
        if (meta != null && meta.tokensPerSecond > 0f) {
          Spacer(Modifier.weight(1f))
          Text(
            text = "${"%.1f".format(meta.tokensPerSecond)} tok/s",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}
