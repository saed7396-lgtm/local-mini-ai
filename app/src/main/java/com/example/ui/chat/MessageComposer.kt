package com.example.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.model.MessageAttachment
import com.example.voice.VoiceInputState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MessageComposer(
  text: String,
  onTextChange: (String) -> Unit,
  attachments: List<MessageAttachment>,
  isProcessingAttachment: Boolean,
  isGenerating: Boolean,
  voiceInputState: VoiceInputState,
  voicePreviewText: String,
  onVoicePreviewEdit: (String) -> Unit,
  onApplyVoicePreview: (Boolean) -> Unit,
  onDismissVoicePreview: () -> Unit,
  onStartVoice: () -> Unit,
  onStopVoice: () -> Unit,
  onOpenVoiceSession: () -> Unit = {},
  onAttachClick: () -> Unit,
  onRemoveAttachment: (String) -> Unit,
  onSendClick: () -> Unit,
  onStopGenerationClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier =
      modifier
        .fillMaxWidth()
        .background(MaterialTheme.colorScheme.background)
        .padding(horizontal = 12.dp, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    // Editable local voice transcription preview
    AnimatedVisibility(
      visible = voiceInputState !is VoiceInputState.Idle || voicePreviewText.isNotEmpty()
    ) {
      Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier =
          Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
      ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          when (voiceInputState) {
            is VoiceInputState.Listening -> {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
              ) {
                Text(
                  text = "Listening locally...",
                  style = MaterialTheme.typography.labelLarge,
                  color = MaterialTheme.colorScheme.primary,
                )
                TextButton(onClick = onStopVoice) {
                  Icon(Icons.Outlined.StopCircle, contentDescription = null)
                  Spacer(Modifier.width(4.dp))
                  Text("Stop")
                }
              }
              if (voicePreviewText.isNotBlank()) {
                Text(
                  text = voicePreviewText,
                  style = MaterialTheme.typography.bodyMedium,
                )
              }
            }
            is VoiceInputState.Error -> {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
              ) {
                Text(
                  text = voiceInputState.message,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.error,
                  modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismissVoicePreview) {
                  Icon(Icons.Outlined.Close, contentDescription = "Dismiss voice error")
                }
              }
            }
            else -> {
              OutlinedTextField(
                value = voicePreviewText,
                onValueChange = onVoicePreviewEdit,
                label = { Text("Voice transcription (editable)") },
                modifier = Modifier.fillMaxWidth(),
                maxLines = 4,
              )
              Row(
                horizontalArrangement = Arrangement.End,
                modifier = Modifier.fillMaxWidth(),
              ) {
                TextButton(onClick = onDismissVoicePreview) { Text("Cancel") }
                TextButton(onClick = { onApplyVoicePreview(false) }) { Text("Insert") }
                TextButton(onClick = { onApplyVoicePreview(true) }) { Text("Send") }
              }
            }
          }
        }
      }
    }

    if (attachments.isNotEmpty() || isProcessingAttachment) {
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        attachments.forEach { att ->
          InputChip(
            selected = false,
            onClick = { onRemoveAttachment(att.id) },
            label = { Text(att.displayName, maxLines = 1) },
            trailingIcon = {
              Icon(
                Icons.Outlined.Close,
                contentDescription = "Remove ${att.displayName}",
                modifier = Modifier.size(16.dp),
              )
            },
          )
        }
        if (isProcessingAttachment) {
          Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(6.dp)) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(6.dp))
            Text("Extracting locally...", style = MaterialTheme.typography.labelMedium)
          }
        }
      }
    }

    Surface(
      shape = RoundedCornerShape(26.dp),
      color = MaterialTheme.colorScheme.surfaceContainer,
      modifier =
        Modifier
          .fillMaxWidth()
          .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(26.dp)),
    ) {
      Row(
        verticalAlignment = Alignment.Bottom,
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
      ) {
        IconButton(
          onClick = onAttachClick,
          modifier = Modifier.minimumInteractiveComponentSize().testTag("attach_button"),
        ) {
          Icon(
            imageVector = Icons.Outlined.Add,
            contentDescription = "Attach local file or photo",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }

        OutlinedTextField(
          value = text,
          onValueChange = onTextChange,
          placeholder = {
            Text(
              "Message Offline Chat...",
              style = MaterialTheme.typography.bodyLarge,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          },
          modifier =
            Modifier
              .weight(1f)
              .heightIn(min = 44.dp, max = 160.dp)
              .testTag("message_input"),
          maxLines = 6,
          textStyle = MaterialTheme.typography.bodyLarge,
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedBorderColor = Color.Transparent,
              unfocusedBorderColor = Color.Transparent,
              focusedContainerColor = Color.Transparent,
              unfocusedContainerColor = Color.Transparent,
            ),
        )

        IconButton(
          onClick = {
            if (voiceInputState is VoiceInputState.Listening) onStopVoice()
            else onStartVoice()
          },
          modifier = Modifier.minimumInteractiveComponentSize().testTag("voice_input_button"),
        ) {
          Icon(
            imageVector =
              if (voiceInputState is VoiceInputState.Listening) Icons.Outlined.StopCircle
              else Icons.Outlined.Mic,
            contentDescription = "Local voice input",
            tint =
              if (voiceInputState is VoiceInputState.Listening) MaterialTheme.colorScheme.error
              else MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }

        if (isGenerating) {
          FilledIconButton(
            onClick = onStopGenerationClick,
            shape = CircleShape,
            colors =
              IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.onBackground,
                contentColor = MaterialTheme.colorScheme.background,
              ),
            modifier =
              Modifier
                .padding(end = 2.dp, bottom = 2.dp)
                .size(42.dp)
                .testTag("stop_generation_button"),
          ) {
            Icon(Icons.Filled.Stop, contentDescription = "Stop generation", modifier = Modifier.size(20.dp))
          }
        } else if (text.isNotBlank() || attachments.isNotEmpty()) {
          FilledIconButton(
            onClick = onSendClick,
            shape = CircleShape,
            colors =
              IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
              ),
            modifier =
              Modifier
                .padding(end = 2.dp, bottom = 2.dp)
                .size(42.dp)
                .testTag("send_button"),
          ) {
            Icon(
              Icons.AutoMirrored.Filled.Send,
              contentDescription = "Send message",
              modifier = Modifier.size(19.dp),
            )
          }
        } else {
          FilledIconButton(
            onClick = onOpenVoiceSession,
            shape = CircleShape,
            colors =
              IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.onBackground,
                contentColor = MaterialTheme.colorScheme.background,
              ),
            modifier =
              Modifier
                .padding(end = 2.dp, bottom = 2.dp)
                .size(42.dp)
                .testTag("voice_session_button"),
          ) {
            Icon(
              Icons.Outlined.GraphicEq,
              contentDescription = "Start offline voice conversation",
              modifier = Modifier.size(20.dp),
            )
          }
        }
      }
    }
  }
}
