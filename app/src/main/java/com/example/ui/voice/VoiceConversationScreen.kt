package com.example.ui.voice

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Hearing
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.agent.controller.PendingToolConfirmation
import com.example.ui.chat.AgentConfirmationDialog
import com.example.ui.chat.ChatUiState
import com.example.voice.VoiceSessionPhase
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceConversationScreen(
  uiState: ChatUiState,
  onPause: () -> Unit,
  onResume: () -> Unit,
  onStopTurn: () -> Unit,
  onInterruptAndSpeak: () -> Unit,
  onSendPartialNow: () -> Unit,
  onToggleAutoListen: () -> Unit,
  onRetry: () -> Unit,
  onEndSession: () -> Unit,
  onOpenModels: () -> Unit,
  onResolveToolConfirmation: (Boolean) -> Unit,
) {
  val voiceState = uiState.voiceSessionState
  val phase = voiceState.phase

  BackHandler {
    onEndSession()
  }

  Scaffold(
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    containerColor = MaterialTheme.colorScheme.background,
    topBar = {
      TopAppBar(
        colors =
          TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent,
          ),
        navigationIcon = {
          IconButton(
            onClick = onEndSession,
            modifier = Modifier.minimumInteractiveComponentSize().testTag("voice_back_button"),
          ) {
            Icon(
              Icons.AutoMirrored.Outlined.ArrowBack,
              contentDescription = "Back to text chat",
            )
          }
        },
        title = {
          Column {
            Text(
              text = "Offline Voice",
              style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(
                Icons.Outlined.Shield,
                contentDescription = null,
                modifier = Modifier.size(13.dp),
                tint = MaterialTheme.colorScheme.primary,
              )
              Spacer(Modifier.width(4.dp))
              Text(
                text = uiState.loadedModel?.displayName ?: "No model loaded",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        },
        actions = {
          Surface(
            shape = RoundedCornerShape(16.dp),
            color =
              if (voiceState.autoListenEnabled) MaterialTheme.colorScheme.primaryContainer
              else MaterialTheme.colorScheme.surfaceContainer,
            modifier =
              Modifier
                .padding(end = 10.dp)
                .clickable(onClick = onToggleAutoListen)
                .testTag("voice_auto_listen_toggle"),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Icon(
                imageVector = Icons.Outlined.Hearing,
                contentDescription = "Toggle automatic listening after reply",
                modifier = Modifier.size(15.dp),
                tint =
                  if (voiceState.autoListenEnabled) MaterialTheme.colorScheme.primary
                  else MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Text(
                text = if (voiceState.autoListenEnabled) "Auto-listen On" else "Manual",
                style = MaterialTheme.typography.labelSmall,
                color =
                  if (voiceState.autoListenEnabled) MaterialTheme.colorScheme.primary
                  else MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        },
      )
    },
    bottomBar = {
      VoiceControlDock(
        phase = phase,
        hasPartialSpeech = voiceState.livePartialTranscript.isNotBlank(),
        onPause = onPause,
        onResume = onResume,
        onStopTurn = onStopTurn,
        onInterruptOrSend = {
          if (phase == VoiceSessionPhase.LISTENING && voiceState.livePartialTranscript.isNotBlank()) {
            onSendPartialNow()
          } else {
            onInterruptAndSpeak()
          }
        },
        onEndSession = onEndSession,
      )
    },
  ) { innerPadding ->
    Column(
      modifier =
        Modifier
          .fillMaxSize()
          .padding(innerPadding)
          .windowInsetsPadding(WindowInsets.safeDrawing)
          .padding(horizontal = 20.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.SpaceBetween,
    ) {
      // Phase status pill
      Surface(
        shape = RoundedCornerShape(20.dp),
        color =
          when (phase) {
            VoiceSessionPhase.ERROR -> MaterialTheme.colorScheme.errorContainer
            VoiceSessionPhase.PAUSED -> MaterialTheme.colorScheme.surfaceContainer
            else -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
          },
        modifier = Modifier.padding(top = 6.dp).testTag("voice_phase_badge"),
      ) {
        Text(
          text = voiceState.statusHint.ifBlank { phase.label },
          style = MaterialTheme.typography.labelMedium,
          color =
            when (phase) {
              VoiceSessionPhase.ERROR -> MaterialTheme.colorScheme.onErrorContainer
              VoiceSessionPhase.PAUSED -> MaterialTheme.colorScheme.onSurfaceVariant
              else -> MaterialTheme.colorScheme.primary
            },
          modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
        )
      }

      // Animated center Voice Orb
      Box(
        contentAlignment = Alignment.Center,
        modifier =
          Modifier
            .weight(1f, fill = false)
            .padding(vertical = 12.dp),
      ) {
        VoiceOrbVisualizer(
          phase = phase,
          audioLevel = voiceState.audioLevel,
          onOrbTap = {
            when (phase) {
              VoiceSessionPhase.LISTENING ->
                if (voiceState.livePartialTranscript.isNotBlank()) onSendPartialNow()
                else onPause()
              VoiceSessionPhase.THINKING -> onStopTurn()
              VoiceSessionPhase.SPEAKING -> onInterruptAndSpeak()
              VoiceSessionPhase.PAUSED -> onResume()
              VoiceSessionPhase.ERROR -> onRetry()
              VoiceSessionPhase.IDLE -> onResume()
            }
          },
        )
      }

      // Live transcription & streaming Gemma response card
      VoiceTranscriptPanel(
        phase = phase,
        livePartial = voiceState.livePartialTranscript,
        lastUserTurn = voiceState.lastUserTranscript,
        streamingAssistant = voiceState.streamingAssistantText,
        lastAssistant = voiceState.lastAssistantText,
        activeAgentStatus = uiState.activeAgentStatus,
        errorMessage = voiceState.errorMessage,
        hasLoadedModel = uiState.loadedModel != null,
        onOpenModels = onOpenModels,
        onRetry = onRetry,
        onSendPartialNow = onSendPartialNow,
        modifier = Modifier.widthIn(max = 640.dp).padding(bottom = 12.dp),
      )
    }
  }

  uiState.pendingConfirmation?.let { pending: PendingToolConfirmation ->
    AgentConfirmationDialog(
      pending = pending,
      onApprove = { onResolveToolConfirmation(true) },
      onDeny = { onResolveToolConfirmation(false) },
    )
  }
}

@Composable
fun VoiceOrbVisualizer(
  phase: VoiceSessionPhase,
  audioLevel: Float,
  onOrbTap: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val primaryColor = MaterialTheme.colorScheme.primary
  val secondaryColor = MaterialTheme.colorScheme.tertiary
  val errorColor = MaterialTheme.colorScheme.error
  val pausedColor = MaterialTheme.colorScheme.outline

  val activeColor =
    when (phase) {
      VoiceSessionPhase.LISTENING -> primaryColor
      VoiceSessionPhase.THINKING -> secondaryColor
      VoiceSessionPhase.SPEAKING -> primaryColor
      VoiceSessionPhase.PAUSED -> pausedColor
      VoiceSessionPhase.ERROR -> errorColor
      VoiceSessionPhase.IDLE -> pausedColor
    }

  val smoothedLevel by
    animateFloatAsState(
      targetValue = audioLevel.coerceIn(0f, 1f),
      animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
      label = "voice_orb_audio_level",
    )

  val infinite = rememberInfiniteTransition(label = "voice_orb_infinite")
  val rotationDeg by
    infinite.animateFloat(
      initialValue = 0f,
      targetValue = 360f,
      animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Restart),
      label = "voice_orb_rotation",
    )
  val breath by
    infinite.animateFloat(
      initialValue = 0f,
      targetValue = 1f,
      animationSpec = infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing), RepeatMode.Reverse),
      label = "voice_orb_breath",
    )
  val rippleProgress by
    infinite.animateFloat(
      initialValue = 0f,
      targetValue = 1f,
      animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart),
      label = "voice_orb_ripple",
    )

  val orbSemanticsDesc =
    when (phase) {
      VoiceSessionPhase.LISTENING -> "Voice orb listening"
      VoiceSessionPhase.THINKING -> "Voice orb thinking"
      VoiceSessionPhase.SPEAKING -> "Voice orb speaking"
      VoiceSessionPhase.PAUSED -> "Voice orb paused"
      VoiceSessionPhase.ERROR -> "Voice orb error"
      VoiceSessionPhase.IDLE -> "Voice orb idle"
    }

  Box(
    contentAlignment = Alignment.Center,
    modifier =
      modifier
        .size(230.dp)
        .semantics { contentDescription = orbSemanticsDesc }
        .testTag("voice_orb_visualizer")
        .clickable(
          interactionSource = remember { MutableInteractionSource() },
          indication = null,
          onClick = onOrbTap,
        ),
  ) {
    Canvas(modifier = Modifier.fillMaxSize()) {
      val center = Offset(size.width / 2f, size.height / 2f)
      val maxRadius = size.minDimension / 2f
      val baseCoreRadius = maxRadius * 0.44f

      // Subtle ambient radial halo behind orb
      drawCircle(
        brush =
          Brush.radialGradient(
            colors = listOf(activeColor.copy(alpha = 0.22f), Color.Transparent),
            center = center,
            radius = maxRadius,
          ),
        radius = maxRadius,
        center = center,
      )

      when (phase) {
        VoiceSessionPhase.LISTENING -> {
          // Expanding acoustic ripples
          listOf(rippleProgress, (rippleProgress + 0.5f) % 1f).forEach { p ->
            val r = baseCoreRadius + (maxRadius * 0.48f) * p
            val alpha = (1f - p) * (0.28f + smoothedLevel * 0.35f)
            drawCircle(
              color = activeColor.copy(alpha = alpha.coerceIn(0f, 0.7f)),
              radius = r,
              center = center,
              style = Stroke(width = 3.dp.toPx()),
            )
          }

          val dynamicRadius = baseCoreRadius * (1f + smoothedLevel * 0.22f + breath * 0.04f)
          drawCircle(
            brush =
              Brush.radialGradient(
                colors =
                  listOf(
                    activeColor.copy(alpha = 0.92f),
                    activeColor.copy(alpha = 0.45f),
                    activeColor.copy(alpha = 0.14f),
                  ),
                center = center,
                radius = dynamicRadius,
              ),
            radius = dynamicRadius,
            center = center,
          )
        }

        VoiceSessionPhase.THINKING -> {
          // Orbital rotating arcs for local Gemma reasoning
          val arcRadius = baseCoreRadius * 1.24f
          val arcTopLeft = Offset(center.x - arcRadius, center.y - arcRadius)
          val arcSize = Size(arcRadius * 2f, arcRadius * 2f)

          drawArc(
            color = activeColor.copy(alpha = 0.85f),
            startAngle = rotationDeg,
            sweepAngle = 115f,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round),
          )
          drawArc(
            color = primaryColor.copy(alpha = 0.65f),
            startAngle = rotationDeg + 180f,
            sweepAngle = 95f,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round),
          )

          val corePulse = baseCoreRadius * (0.86f + breath * 0.12f)
          drawCircle(
            brush =
              Brush.radialGradient(
                colors = listOf(activeColor.copy(alpha = 0.78f), primaryColor.copy(alpha = 0.25f)),
                center = center,
                radius = corePulse,
              ),
            radius = corePulse,
            center = center,
          )
        }

        VoiceSessionPhase.SPEAKING -> {
          // Harmonic radial equalizer petals synced to offline TTS speech energy
          val barCount = 20
          val innerR = baseCoreRadius * 0.96f
          val amplitudeScale = 0.28f + smoothedLevel * 0.72f
          for (i in 0 until barCount) {
            val angleRad = (i * (360f / barCount) + rotationDeg * 0.35f) * (PI / 180.0)
            val harmonic =
              0.5f + 0.5f * sin((i * 0.8f) + (rotationDeg * PI / 60.0)).toFloat()
            val barLen = (maxRadius * 0.30f) * amplitudeScale * (0.45f + 0.55f * harmonic)
            val start =
              Offset(
                x = center.x + cos(angleRad).toFloat() * innerR,
                y = center.y + sin(angleRad).toFloat() * innerR,
              )
            val end =
              Offset(
                x = center.x + cos(angleRad).toFloat() * (innerR + barLen),
                y = center.y + sin(angleRad).toFloat() * (innerR + barLen),
              )
            drawLine(
              color = activeColor.copy(alpha = 0.80f),
              start = start,
              end = end,
              strokeWidth = 4.dp.toPx(),
              cap = StrokeCap.Round,
            )
          }

          val speakRadius = baseCoreRadius * (0.94f + smoothedLevel * 0.14f)
          drawCircle(
            brush =
              Brush.radialGradient(
                colors = listOf(activeColor.copy(alpha = 0.90f), activeColor.copy(alpha = 0.38f)),
                center = center,
                radius = speakRadius,
              ),
            radius = speakRadius,
            center = center,
          )
        }

        VoiceSessionPhase.PAUSED,
        VoiceSessionPhase.IDLE,
        VoiceSessionPhase.ERROR -> {
          drawCircle(
            color = activeColor.copy(alpha = 0.18f),
            radius = baseCoreRadius,
            center = center,
          )
          drawCircle(
            color = activeColor.copy(alpha = 0.55f),
            radius = baseCoreRadius,
            center = center,
            style = Stroke(width = 3.dp.toPx()),
          )
        }
      }
    }

    // Center glyph for non-active/tappable hint
    when (phase) {
      VoiceSessionPhase.PAUSED ->
        Icon(
          imageVector = Icons.Filled.Pause,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(34.dp),
        )
      VoiceSessionPhase.ERROR ->
        Icon(
          imageVector = Icons.Outlined.WarningAmber,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.error,
          modifier = Modifier.size(34.dp),
        )
      else -> Unit
    }
  }
}

@Composable
private fun VoiceTranscriptPanel(
  phase: VoiceSessionPhase,
  livePartial: String,
  lastUserTurn: String,
  streamingAssistant: String,
  lastAssistant: String,
  activeAgentStatus: String?,
  errorMessage: String?,
  hasLoadedModel: Boolean,
  onOpenModels: () -> Unit,
  onRetry: () -> Unit,
  onSendPartialNow: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val scrollState = rememberScrollState()

  Card(
    shape = RoundedCornerShape(20.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    modifier =
      modifier
        .fillMaxWidth()
        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp)),
  ) {
    Column(
      modifier = Modifier.padding(16.dp).heightIn(min = 110.dp, max = 210.dp).verticalScroll(scrollState),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      AnimatedVisibility(visible = !activeAgentStatus.isNullOrBlank()) {
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = MaterialTheme.colorScheme.primaryContainer,
        ) {
          Text(
            text = activeAgentStatus.orEmpty(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
          )
        }
      }

      AnimatedContent(
        targetState = phase,
        transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(150)) },
        label = "voice_transcript_phase",
      ) { targetPhase ->
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          when (targetPhase) {
            VoiceSessionPhase.LISTENING -> {
              Text(
                text = "You",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
              )
              Text(
                text =
                  livePartial.ifBlank {
                    "Listening on-device. Start speaking naturally..."
                  },
                style = MaterialTheme.typography.bodyLarge,
                color =
                  if (livePartial.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant
                  else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag("voice_live_transcript"),
              )
              if (livePartial.isNotBlank()) {
                TextButton(onClick = onSendPartialNow) {
                  Text("Send now")
                }
              }
            }

            VoiceSessionPhase.THINKING,
            VoiceSessionPhase.SPEAKING -> {
              if (lastUserTurn.isNotBlank()) {
                Text(
                  text = "You: $lastUserTurn",
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 2,
                  overflow = TextOverflow.Ellipsis,
                )
              }
              val assistantBody =
                streamingAssistant.ifBlank { lastAssistant }.ifBlank { "Generating response locally..." }
              Text(
                text = assistantBody,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag("voice_assistant_transcript"),
              )
            }

            VoiceSessionPhase.PAUSED -> {
              Text(
                text = "Conversation paused",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
              )
              val preview = lastAssistant.ifBlank { "Tap Resume to continue your offline voice chat." }
              Text(
                text = preview,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }

            VoiceSessionPhase.ERROR -> {
              Text(
                text = errorMessage ?: "Unable to continue voice session.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("voice_error_text"),
              )
              if (lastAssistant.isNotBlank()) {
                Text(
                  text = lastAssistant,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!hasLoadedModel) {
                  Button(onClick = onOpenModels, modifier = Modifier.testTag("voice_open_models_button")) {
                    Icon(Icons.Outlined.Memory, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Open Models")
                  }
                } else {
                  Button(onClick = onRetry, modifier = Modifier.testTag("voice_retry_button")) {
                    Text("Try Again")
                  }
                }
              }
            }

            VoiceSessionPhase.IDLE -> {
              Text(
                text = "Ready for offline voice conversation.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun VoiceControlDock(
  phase: VoiceSessionPhase,
  hasPartialSpeech: Boolean,
  onPause: () -> Unit,
  onResume: () -> Unit,
  onStopTurn: () -> Unit,
  onInterruptOrSend: () -> Unit,
  onEndSession: () -> Unit,
) {
  val isPausedOrError = phase == VoiceSessionPhase.PAUSED || phase == VoiceSessionPhase.ERROR
  val canStop =
    phase == VoiceSessionPhase.LISTENING ||
      phase == VoiceSessionPhase.THINKING ||
      phase == VoiceSessionPhase.SPEAKING

  Row(
    modifier =
      Modifier
        .fillMaxWidth()
        .navigationBarsPadding()
        .padding(horizontal = 20.dp, vertical = 18.dp),
    horizontalArrangement = Arrangement.SpaceEvenly,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    // 1. Pause / Resume control
    VoiceDockAction(
      icon = if (isPausedOrError) Icons.Filled.PlayArrow else Icons.Filled.Pause,
      label = if (isPausedOrError) "Resume" else "Pause",
      contentDescription = if (isPausedOrError) "Resume voice conversation" else "Pause voice conversation",
      containerColor =
        if (isPausedOrError) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.surfaceContainer,
      contentColor =
        if (isPausedOrError) MaterialTheme.colorScheme.onPrimary
        else MaterialTheme.colorScheme.onSurface,
      testTag = "voice_pause_resume_button",
      onClick = { if (isPausedOrError) onResume() else onPause() },
    )

    // 2. Stop active turn (listening / thinking / speaking)
    VoiceDockAction(
      icon = Icons.Filled.Stop,
      label = "Stop",
      contentDescription = "Stop current voice action",
      enabled = canStop,
      containerColor = MaterialTheme.colorScheme.surfaceContainer,
      contentColor = MaterialTheme.colorScheme.onSurface,
      testTag = "voice_stop_button",
      onClick = onStopTurn,
    )

    // 3. Speak / Interrupt / Send partial now
    val showSendIcon = phase == VoiceSessionPhase.LISTENING && hasPartialSpeech
    VoiceDockAction(
      icon = if (showSendIcon) Icons.AutoMirrored.Filled.Send else Icons.Outlined.Mic,
      label =
        when {
          showSendIcon -> "Send"
          phase == VoiceSessionPhase.SPEAKING -> "Interrupt"
          else -> "Speak"
        },
      contentDescription =
        when {
          showSendIcon -> "Send transcribed speech now"
          phase == VoiceSessionPhase.SPEAKING -> "Interrupt assistant and speak"
          else -> "Start listening"
        },
      containerColor = MaterialTheme.colorScheme.primaryContainer,
      contentColor = MaterialTheme.colorScheme.primary,
      testTag = "voice_speak_interrupt_button",
      onClick = onInterruptOrSend,
    )

    // 4. End session & return to text chat
    VoiceDockAction(
      icon = Icons.Outlined.Close,
      label = "End",
      contentDescription = "End voice session",
      containerColor = MaterialTheme.colorScheme.errorContainer,
      contentColor = MaterialTheme.colorScheme.onErrorContainer,
      testTag = "voice_end_session_button",
      onClick = onEndSession,
    )
  }
}

@Composable
private fun VoiceDockAction(
  icon: ImageVector,
  label: String,
  contentDescription: String,
  containerColor: Color,
  contentColor: Color,
  testTag: String,
  enabled: Boolean = true,
  onClick: () -> Unit,
) {
  Column(
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    FilledTonalIconButton(
      onClick = onClick,
      enabled = enabled,
      shape = CircleShape,
      colors =
        IconButtonDefaults.filledTonalIconButtonColors(
          containerColor = containerColor,
          contentColor = contentColor,
        ),
      modifier =
        Modifier
          .size(60.dp)
          .minimumInteractiveComponentSize()
          .testTag(testTag),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = contentDescription,
        modifier = Modifier.size(26.dp),
      )
    }
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall,
      color =
        if (enabled) MaterialTheme.colorScheme.onSurfaceVariant
        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
      textAlign = TextAlign.Center,
    )
  }
}
