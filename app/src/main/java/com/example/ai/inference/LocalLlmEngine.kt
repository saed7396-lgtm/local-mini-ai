package com.example.ai.inference

import android.app.ActivityManager
import android.content.Context
import com.example.core.model.InferenceParams
import com.example.core.model.LocalModelInfo
import com.example.core.model.ModelCompatibilityStatus
import com.example.core.model.ModelRuntimeState
import com.example.core.model.ModelRuntimeStats
import com.llamatik.library.platform.GenStream
import com.llamatik.library.platform.LlamaBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

interface LocalLlmEngine {
  val runtimeStats: StateFlow<ModelRuntimeStats>
  suspend fun loadModel(model: LocalModelInfo, params: InferenceParams): Result<Unit>
  suspend fun unloadModel()
  fun generateStream(
    systemPrompt: String,
    contextBlock: String,
    userPrompt: String,
    params: InferenceParams,
  ): Flow<StreamChunk>
  fun cancelGeneration()
  fun refreshMemoryStats()
}

sealed class StreamChunk {
  data class Token(val text: String) : StreamChunk()
  data class Completed(val tokenCount: Int, val tokensPerSecond: Float, val durationMs: Long) :
    StreamChunk()
  data class Failed(val message: String) : StreamChunk()
}

class LlamatikLlmEngine(private val context: Context) : LocalLlmEngine {

  private val engineMutex = Mutex()
  private val cancelRequested = AtomicBoolean(false)
  private var loadedModel: LocalModelInfo? = null

  private val _runtimeStats = MutableStateFlow(ModelRuntimeStats())
  override val runtimeStats: StateFlow<ModelRuntimeStats> = _runtimeStats.asStateFlow()

  init {
    refreshMemoryStats()
  }

  override suspend fun loadModel(model: LocalModelInfo, params: InferenceParams): Result<Unit> =
    engineMutex.withLock {
      withContext(Dispatchers.IO) {
        runCatching {
          val file = File(model.localPath)
          if (!file.exists()) {
            error("Model file not found at ${model.fileName}. Please re-import the GGUF file.")
          }

          val inspection = GgufInspector.inspectFile(file, context)
          if (!inspection.isValidGguf ||
            inspection.compatibilityStatus == ModelCompatibilityStatus.INCOMPATIBLE_FORMAT
          ) {
            error(inspection.compatibilityReason)
          }

          if (loadedModel != null) {
            runCatching { LlamaBridge.shutdown() }
            loadedModel = null
          }

          _runtimeStats.update {
            it.copy(
              state = ModelRuntimeState.LOADING,
              loadedModelId = model.id,
              loadedModelName = model.displayName,
              loadingProgress = 0.25f,
              lastError = null,
            )
          }

          val startMs = System.currentTimeMillis()
          val safeContextLength = params.contextLength.coerceIn(512, model.contextLengthMax.coerceAtLeast(1024))

          LlamaBridge.updateGenerateParams(
            temperature = params.temperature,
            maxTokens = params.maxTokens,
            topP = params.topP,
            topK = params.topK,
            repeatPenalty = params.repeatPenalty,
            contextLength = safeContextLength,
            numThreads = params.threads,
            useMmap = params.useMmap,
            flashAttention = false,
            batchSize = 512,
            gpuLayers = 0,
          )

          _runtimeStats.update { it.copy(loadingProgress = 0.65f) }

          val initialized = LlamaBridge.initGenerateModel(file.absolutePath)
          if (!initialized) {
            error("llama.cpp failed to initialize '${model.displayName}'. Try reducing context length or closing background apps.")
          }

          loadedModel = model
          val elapsed = System.currentTimeMillis() - startMs
          val (availMb, totalMb) = readDeviceMemoryMb()
          _runtimeStats.update {
            it.copy(
              state = ModelRuntimeState.READY,
              loadedModelId = model.id,
              loadedModelName = model.displayName,
              loadingProgress = 1f,
              loadTimeMs = elapsed,
              estimatedRamMb = inspection.estimatedRamMb,
              availableRamMb = availMb,
              totalRamMb = totalMb,
              supportsVision = model.supportsVision,
              lastError = null,
            )
          }
        }.onFailure { throwable ->
          val msg = throwable.message ?: "Unknown model loading error"
          _runtimeStats.update {
            it.copy(
              state = ModelRuntimeState.ERROR,
              loadingProgress = 0f,
              lastError = msg,
            )
          }
        }
      }
    }

  override suspend fun unloadModel() {
    engineMutex.withLock {
      withContext(Dispatchers.IO) {
        cancelRequested.set(true)
        runCatching { LlamaBridge.nativeCancelGenerate() }
        runCatching { LlamaBridge.shutdown() }
        loadedModel = null
        val (availMb, totalMb) = readDeviceMemoryMb()
        _runtimeStats.update {
          ModelRuntimeStats(
            state = ModelRuntimeState.UNLOADED,
            availableRamMb = availMb,
            totalRamMb = totalMb,
          )
        }
      }
    }
  }

  override fun generateStream(
    systemPrompt: String,
    contextBlock: String,
    userPrompt: String,
    params: InferenceParams,
  ): Flow<StreamChunk> = callbackFlow {
    val activeModel = loadedModel
    if (activeModel == null) {
      trySend(StreamChunk.Failed("No local Gemma model is currently loaded."))
      close()
      return@callbackFlow
    }

    cancelRequested.set(false)
    val startMs = System.currentTimeMillis()
    var approxTokens = 0

    _runtimeStats.update {
      it.copy(state = ModelRuntimeState.GENERATING, lastError = null)
    }

    val safeCtx = params.contextLength.coerceIn(512, activeModel.contextLengthMax.coerceAtLeast(1024))
    LlamaBridge.updateGenerateParams(
      temperature = params.temperature,
      maxTokens = params.maxTokens,
      topP = params.topP,
      topK = params.topK,
      repeatPenalty = params.repeatPenalty,
      contextLength = safeCtx,
      numThreads = params.threads,
      useMmap = params.useMmap,
      flashAttention = false,
      batchSize = 512,
      gpuLayers = 0,
    )

    val workerThread = Thread {
      try {
        LlamaBridge.generateStreamWithContext(
          systemPrompt = systemPrompt,
          contextBlock = contextBlock,
          userPrompt = userPrompt,
          callback =
            object : GenStream {
              override fun onDelta(text: String) {
                if (cancelRequested.get()) return
                approxTokens++
                val elapsedSec = ((System.currentTimeMillis() - startMs).coerceAtLeast(1L)) / 1000f
                val tps = approxTokens / elapsedSec
                _runtimeStats.update { it.copy(tokensPerSecond = tps) }
                trySend(StreamChunk.Token(text))
              }

              override fun onComplete() {
                val durationMs = System.currentTimeMillis() - startMs
                val elapsedSec = (durationMs.coerceAtLeast(1L)) / 1000f
                val tps = approxTokens / elapsedSec
                val (availMb, totalMb) = readDeviceMemoryMb()
                _runtimeStats.update {
                  it.copy(
                    state = ModelRuntimeState.READY,
                    tokensPerSecond = tps,
                    availableRamMb = availMb,
                    totalRamMb = totalMb,
                  )
                }
                trySend(StreamChunk.Completed(approxTokens, tps, durationMs))
                close()
              }

              override fun onError(message: String) {
                if (cancelRequested.get()) {
                  _runtimeStats.update { it.copy(state = ModelRuntimeState.READY) }
                  val durationMs = System.currentTimeMillis() - startMs
                  trySend(StreamChunk.Completed(approxTokens, 0f, durationMs))
                  close()
                } else {
                  _runtimeStats.update {
                    it.copy(state = ModelRuntimeState.ERROR, lastError = message)
                  }
                  trySend(StreamChunk.Failed(message))
                  close()
                }
              }
            },
        )
      } catch (e: CancellationException) {
        _runtimeStats.update { it.copy(state = ModelRuntimeState.READY) }
        close()
      } catch (t: Throwable) {
        val msg = t.message ?: "Local inference failed"
        _runtimeStats.update { it.copy(state = ModelRuntimeState.ERROR, lastError = msg) }
        trySend(StreamChunk.Failed(msg))
        close()
      }
    }
    workerThread.name = "LlamatikInferenceThread"
    workerThread.start()

    awaitClose {
      if (_runtimeStats.value.state == ModelRuntimeState.GENERATING) {
        cancelGeneration()
      }
    }
  }

  override fun cancelGeneration() {
    cancelRequested.set(true)
    runCatching { LlamaBridge.nativeCancelGenerate() }
    _runtimeStats.update {
      if (it.state == ModelRuntimeState.GENERATING) it.copy(state = ModelRuntimeState.READY) else it
    }
  }

  override fun refreshMemoryStats() {
    val (availMb, totalMb) = readDeviceMemoryMb()
    _runtimeStats.update { it.copy(availableRamMb = availMb, totalRamMb = totalMb) }
  }

  private fun readDeviceMemoryMb(): Pair<Long, Long> {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
      ?: return 0L to 0L
    val info = ActivityManager.MemoryInfo()
    am.getMemoryInfo(info)
    return (info.availMem / (1024L * 1024L)) to (info.totalMem / (1024L * 1024L))
  }
}
