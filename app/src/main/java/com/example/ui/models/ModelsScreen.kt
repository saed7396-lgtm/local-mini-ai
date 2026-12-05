package com.example.ui.models

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.model.InferenceParams
import com.example.core.model.LocalModelInfo
import com.example.core.model.ModelCompatibilityStatus
import com.example.core.model.ModelRuntimeState

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ModelsScreen(
  uiState: ModelsUiState,
  onBack: () -> Unit,
  onImportModelUri: (android.net.Uri) -> Unit,
  onLoadModel: (LocalModelInfo) -> Unit,
  onUnloadModel: () -> Unit,
  onDeleteModel: (String) -> Unit,
  onSaveParams: (InferenceParams) -> Unit,
  onRefreshStats: () -> Unit,
  onClearStatus: () -> Unit,
) {
  val snackbarHostState = remember { SnackbarHostState() }
  val picker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) onImportModelUri(uri)
    }

  LaunchedEffect(uiState.statusMessage) {
    uiState.statusMessage?.let {
      snackbarHostState.showSnackbar(it)
      onClearStatus()
    }
  }

  var showParams by remember { mutableStateOf(false) }

  Scaffold(
    snackbarHost = { SnackbarHost(snackbarHostState) },
    topBar = {
      TopAppBar(
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
          }
        },
        title = { Text("Local Models (GGUF)") },
        actions = {
          IconButton(onClick = onRefreshStats) {
            Icon(Icons.Outlined.Refresh, contentDescription = "Refresh RAM stats")
          }
          IconButton(onClick = { showParams = !showParams }) {
            Icon(Icons.Outlined.Tune, contentDescription = "Model parameters")
          }
        },
      )
    },
  ) { innerPadding ->
    LazyColumn(
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      modifier = Modifier.fillMaxSize().padding(innerPadding),
    ) {
      item {
        RuntimeStatsCard(
          uiState = uiState,
          onUnloadModel = onUnloadModel,
          onImportClick = { picker.launch(arrayOf("*/*")) },
          modifier = Modifier.widthIn(max = 720.dp),
        )
      }

      if (showParams) {
        item {
          InferenceParametersCard(
            initial = uiState.inferenceParams,
            onSave = onSaveParams,
            modifier = Modifier.widthIn(max = 720.dp),
          )
        }
      }

      item {
        ModelSetupGuideCard(modifier = Modifier.widthIn(max = 720.dp))
      }

      if (uiState.models.isEmpty()) {
        item {
          Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth(),
          ) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Text("No GGUF models imported yet", style = MaterialTheme.typography.titleMedium)
              Text(
                "Tap 'Import GGUF Model' above to select a local Gemma .gguf file from your device.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      } else {
        items(uiState.models, key = { it.id }) { model ->
          val isLoaded = uiState.runtimeStats.loadedModelId == model.id
          val isLoading =
            uiState.runtimeStats.state == ModelRuntimeState.LOADING && isLoaded
          ModelCard(
            model = model,
            isLoaded = isLoaded && uiState.runtimeStats.state != ModelRuntimeState.UNLOADED,
            isLoading = isLoading,
            onLoad = { onLoadModel(model) },
            onUnload = onUnloadModel,
            onDelete = { onDeleteModel(model.id) },
            modifier = Modifier.widthIn(max = 720.dp),
          )
        }
      }
    }
  }
}

@Composable
private fun RuntimeStatsCard(
  uiState: ModelsUiState,
  onUnloadModel: () -> Unit,
  onImportClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val stats = uiState.runtimeStats
  Card(
    shape = RoundedCornerShape(18.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    modifier =
      modifier
        .fillMaxWidth()
        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
  ) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(Icons.Outlined.Memory, null, tint = MaterialTheme.colorScheme.primary)
          Spacer(Modifier.width(8.dp))
          Text(
            text = stats.loadedModelName.ifBlank { "Engine Idle" },
            style = MaterialTheme.typography.titleMedium,
          )
        }
        Text(
          text = stats.state.name,
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.primary,
        )
      }

      Text(
        text =
          "Device RAM: ${stats.availableRamMb} MB free / ${stats.totalRamMb} MB total" +
            if (stats.loadTimeMs > 0) " • Load: ${stats.loadTimeMs} ms" else "" +
              if (stats.tokensPerSecond > 0f) " • ${"%.1f".format(stats.tokensPerSecond)} tok/s" else "",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      if (stats.lastError != null) {
        Text(
          text = stats.lastError,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.error,
        )
      }

      if (uiState.isImporting) {
        Text("Importing GGUF model locally...", style = MaterialTheme.typography.labelMedium)
        LinearProgressIndicator(
          progress = { uiState.importProgress },
          modifier = Modifier.fillMaxWidth(),
        )
      } else if (stats.state == ModelRuntimeState.LOADING) {
        Text("Loading model weights into llama.cpp...", style = MaterialTheme.typography.labelMedium)
        LinearProgressIndicator(
          progress = { stats.loadingProgress },
          modifier = Modifier.fillMaxWidth(),
        )
      }

      Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        Button(
          onClick = onImportClick,
          modifier = Modifier.weight(1f).testTag("import_gguf_button"),
        ) {
          Icon(Icons.Outlined.FileOpen, null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(8.dp))
          Text("Import GGUF Model")
        }
        if (stats.loadedModelId != null) {
          OutlinedButton(onClick = onUnloadModel) {
            Text("Unload")
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelCard(
  model: LocalModelInfo,
  isLoaded: Boolean,
  isLoading: Boolean,
  onLoad: () -> Unit,
  onUnload: () -> Unit,
  onDelete: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val sizeMb = model.sizeBytes / (1024L * 1024L)
  Card(
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    modifier =
      modifier
        .fillMaxWidth()
        .border(
          width = if (isLoaded) 1.5.dp else 1.dp,
          color =
            if (isLoaded) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant,
          shape = RoundedCornerShape(16.dp),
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
            text = model.displayName,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
          )
          Text(
            text = model.fileName,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        IconButton(onClick = onDelete) {
          Icon(
            Icons.Outlined.DeleteOutline,
            contentDescription = "Delete model",
            tint = MaterialTheme.colorScheme.error,
          )
        }
      }

      FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        AssistChip(onClick = {}, label = { Text(model.architecture.uppercase()) })
        AssistChip(onClick = {}, label = { Text(model.quantization) })
        AssistChip(onClick = {}, label = { Text("$sizeMb MB") })
        if (model.parameterCountLabel.isNotBlank()) {
          AssistChip(onClick = {}, label = { Text(model.parameterCountLabel) })
        }
        AssistChip(
          onClick = {},
          label = { Text(if (model.supportsVision) "Vision" else "Text-only") },
        )
      }

      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          imageVector =
            if (model.compatibilityStatus == ModelCompatibilityStatus.COMPATIBLE)
              Icons.Outlined.CheckCircle
            else Icons.Outlined.WarningAmber,
          contentDescription = null,
          modifier = Modifier.size(16.dp),
          tint =
            if (model.compatibilityStatus == ModelCompatibilityStatus.COMPATIBLE)
              MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.error,
        )
        Spacer(Modifier.width(6.dp))
        Text(
          text = model.compatibilityReason,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        if (isLoaded) {
          OutlinedButton(onClick = onUnload) { Text("Unload from RAM") }
        } else {
          Button(onClick = onLoad, enabled = !isLoading) {
            Text(if (isLoading) "Loading..." else "Load Model")
          }
        }
      }
    }
  }
}

@Composable
private fun InferenceParametersCard(
  initial: InferenceParams,
  onSave: (InferenceParams) -> Unit,
  modifier: Modifier = Modifier,
) {
  var contextLength by remember(initial) { mutableIntStateOf(initial.contextLength) }
  var temperature by remember(initial) { mutableFloatStateOf(initial.temperature) }
  var topP by remember(initial) { mutableFloatStateOf(initial.topP) }
  var topK by remember(initial) { mutableIntStateOf(initial.topK) }
  var maxTokens by remember(initial) { mutableIntStateOf(initial.maxTokens) }
  var threads by remember(initial) { mutableIntStateOf(initial.threads) }
  var useMmap by remember(initial) { mutableStateOf(initial.useMmap) }

  Card(
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    modifier = modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text("Generation & Runtime Parameters", style = MaterialTheme.typography.titleMedium)

      Text("Context Length: $contextLength tokens", style = MaterialTheme.typography.bodySmall)
      Slider(
        value = contextLength.toFloat(),
        onValueChange = { contextLength = (it.toInt() / 512) * 512 },
        valueRange = 1024f..8192f,
      )

      Text("Temperature: ${"%.2f".format(temperature)}", style = MaterialTheme.typography.bodySmall)
      Slider(value = temperature, onValueChange = { temperature = it }, valueRange = 0f..1.5f)

      Text("Top-P: ${"%.2f".format(topP)}", style = MaterialTheme.typography.bodySmall)
      Slider(value = topP, onValueChange = { topP = it }, valueRange = 0.1f..1.0f)

      Text("Top-K: $topK", style = MaterialTheme.typography.bodySmall)
      Slider(value = topK.toFloat(), onValueChange = { topK = it.toInt() }, valueRange = 1f..100f)

      Text("Max Output Tokens: $maxTokens", style = MaterialTheme.typography.bodySmall)
      Slider(
        value = maxTokens.toFloat(),
        onValueChange = { maxTokens = (it.toInt() / 64) * 64 },
        valueRange = 128f..4096f,
      )

      Text("CPU Threads: $threads", style = MaterialTheme.typography.bodySmall)
      Slider(value = threads.toFloat(), onValueChange = { threads = it.toInt() }, valueRange = 1f..8f)

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text("Memory-mapped loading (mmap)", style = MaterialTheme.typography.bodyMedium)
        Switch(checked = useMmap, onCheckedChange = { useMmap = it })
      }

      Button(
        onClick = {
          onSave(
            initial.copy(
              contextLength = contextLength,
              temperature = temperature,
              topP = topP,
              topK = topK,
              maxTokens = maxTokens,
              threads = threads,
              useMmap = useMmap,
            )
          )
        },
        modifier = Modifier.align(Alignment.End),
      ) {
        Text("Apply Parameters")
      }
    }
  }
}

@Composable
private fun ModelSetupGuideCard(modifier: Modifier = Modifier) {
  Card(
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    modifier =
      modifier
        .fillMaxWidth()
        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
  ) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Text("Compatible Gemma GGUF Setup", style = MaterialTheme.typography.titleMedium)
      Text(
        "1. Obtain an authorized GGUF quantization of Gemma (recommended: Gemma 3 1B/4B Q4_K_M or Gemma 2 2B-it Q4_K_M).\n" +
          "2. Transfer the .gguf file to your phone's Downloads folder.\n" +
          "3. Tap 'Import GGUF Model' to copy and verify its GGUF header locally.\n" +
          "4. After importing, chat, agent tools, memory, and documents run 100% offline.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}
