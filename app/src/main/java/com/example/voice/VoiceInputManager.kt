package com.example.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

enum class VoiceErrorKind {
  PERMISSION,
  ENGINE_UNAVAILABLE,
  NO_SPEECH_TIMEOUT,
  NETWORK_BLOCKED,
  BUSY_OR_TRANSIENT,
  AUDIO_ERROR,
}

sealed class VoiceInputState {
  data object Idle : VoiceInputState()
  data object Listening : VoiceInputState()
  data class Result(val text: String) : VoiceInputState()
  data class Error(
    val message: String,
    val kind: VoiceErrorKind = VoiceErrorKind.AUDIO_ERROR,
  ) : VoiceInputState()
}

sealed class VoiceInputEvent {
  data class FinalResult(val text: String) : VoiceInputEvent()
  data class Error(val message: String, val kind: VoiceErrorKind) : VoiceInputEvent()
}

data class VoiceEngineStatus(
  val isOnDeviceSupported: Boolean,
  val isAnyRecognizerAvailable: Boolean,
  val description: String,
)

class VoiceInputManager(private val context: Context) {

  private val mainHandler = Handler(Looper.getMainLooper())
  private val sessionCounter = AtomicLong(0L)

  private val _state = MutableStateFlow<VoiceInputState>(VoiceInputState.Idle)
  val state: StateFlow<VoiceInputState> = _state.asStateFlow()

  private val _transcription = MutableStateFlow("")
  val transcription: StateFlow<String> = _transcription.asStateFlow()

  private val _audioLevel = MutableStateFlow(0f)
  val audioLevel: StateFlow<Float> = _audioLevel.asStateFlow()

  private val _events = MutableSharedFlow<VoiceInputEvent>(extraBufferCapacity = 16)
  val events: SharedFlow<VoiceInputEvent> = _events.asSharedFlow()

  private var recognizer: SpeechRecognizer? = null
  private var activeSessionId: Long = 0L

  fun checkEngineStatus(): VoiceEngineStatus {
    val onDevice =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
      } else {
        false
      }
    val general = runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)
    val desc =
      when {
        onDevice -> "On-device offline speech recognition is available."
        general ->
          "System speech recognizer is installed. Offline preference will be enforced; ensure an offline language pack is downloaded in Android settings."
        else ->
          "No local speech recognition service is installed on this device. Install or enable an offline speech engine in Android System Settings."
      }
    return VoiceEngineStatus(
      isOnDeviceSupported = onDevice,
      isAnyRecognizerAvailable = general,
      description = desc,
    )
  }

  fun startListening(
    preferOfflineOnly: Boolean = true,
    continuousMode: Boolean = false,
  ) {
    runOnMainThread {
      val status = checkEngineStatus()
      if (!status.isOnDeviceSupported && !status.isAnyRecognizerAvailable) {
        _audioLevel.value = 0f
        _state.value = VoiceInputState.Error(status.description, VoiceErrorKind.ENGINE_UNAVAILABLE)
        _events.tryEmit(VoiceInputEvent.Error(status.description, VoiceErrorKind.ENGINE_UNAVAILABLE))
        return@runOnMainThread
      }
      if (preferOfflineOnly && !status.isOnDeviceSupported && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val msg =
          "On-device offline speech recognition is not installed for this device. Download an offline voice pack or disable strict on-device speech check in Voice Settings."
        _audioLevel.value = 0f
        _state.value = VoiceInputState.Error(msg, VoiceErrorKind.ENGINE_UNAVAILABLE)
        _events.tryEmit(VoiceInputEvent.Error(msg, VoiceErrorKind.ENGINE_UNAVAILABLE))
        return@runOnMainThread
      }

      destroyRecognizerLocked()
      val sessionId = sessionCounter.incrementAndGet()
      activeSessionId = sessionId

      val instance =
        runCatching {
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && status.isOnDeviceSupported) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
          } else {
            SpeechRecognizer.createSpeechRecognizer(context)
          }
        }.getOrElse { err ->
          val msg = err.message ?: "Unable to initialize local speech recognizer."
          _audioLevel.value = 0f
          _state.value = VoiceInputState.Error(msg, VoiceErrorKind.ENGINE_UNAVAILABLE)
          _events.tryEmit(VoiceInputEvent.Error(msg, VoiceErrorKind.ENGINE_UNAVAILABLE))
          return@runOnMainThread
        }

      instance.setRecognitionListener(
        object : RecognitionListener {
          override fun onReadyForSpeech(params: Bundle?) {
            if (sessionId != activeSessionId) return
            _state.value = VoiceInputState.Listening
          }

          override fun onBeginningOfSpeech() {}

          override fun onRmsChanged(rmsdB: Float) {
            if (sessionId != activeSessionId) return
            // Typical SpeechRecognizer RMS dB range is [-2f .. 10f+]; normalize smoothly to [0f .. 1f]
            val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            val prev = _audioLevel.value
            _audioLevel.value = prev * 0.55f + normalized * 0.45f
          }

          override fun onBufferReceived(buffer: ByteArray?) {}

          override fun onEndOfSpeech() {
            if (sessionId != activeSessionId) return
            _audioLevel.value = 0f
          }

          override fun onError(error: Int) {
            if (sessionId != activeSessionId) return
            _audioLevel.value = 0f
            // If partial transcription already captured words and recognizer ended with NO_MATCH/TIMEOUT,
            // deliver partial transcription cleanly in continuous mode.
            val captured = _transcription.value.trim()
            if (
              continuousMode &&
                captured.isNotBlank() &&
                (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
            ) {
              _state.value = VoiceInputState.Result(captured)
              _events.tryEmit(VoiceInputEvent.FinalResult(captured))
              return
            }

            val (msg, kind) = mapRecognizerError(error)
            _state.value = VoiceInputState.Error(msg, kind)
            _events.tryEmit(VoiceInputEvent.Error(msg, kind))
          }

          override fun onResults(results: Bundle?) {
            if (sessionId != activeSessionId) return
            _audioLevel.value = 0f
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val text = matches?.firstOrNull()?.trim().orEmpty()
            if (text.isNotBlank()) {
              _transcription.value = text
            }
            val finalText = _transcription.value.trim()
            _state.value = VoiceInputState.Result(finalText)
            _events.tryEmit(VoiceInputEvent.FinalResult(finalText))
          }

          override fun onPartialResults(partialResults: Bundle?) {
            if (sessionId != activeSessionId) return
            val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val partial = matches?.firstOrNull().orEmpty()
            if (partial.isNotBlank()) {
              _transcription.value = partial
            }
          }

          override fun onEvent(eventType: Int, params: Bundle?) {}
        }
      )

      val intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
          putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
          putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
          putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
          putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
          if (continuousMode) {
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1150L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 450L)
          }
        }

      recognizer = instance
      _transcription.value = ""
      _audioLevel.value = 0f
      _state.value = VoiceInputState.Listening
      runCatching { instance.startListening(intent) }.onFailure { err ->
        val msg = err.message ?: "Unable to start local speech recognition."
        _state.value = VoiceInputState.Error(msg, VoiceErrorKind.ENGINE_UNAVAILABLE)
        _events.tryEmit(VoiceInputEvent.Error(msg, VoiceErrorKind.ENGINE_UNAVAILABLE))
      }
    }
  }

  fun stopListening() {
    runOnMainThread {
      val currentText = _transcription.value.trim()
      runCatching { recognizer?.stopListening() }
      _audioLevel.value = 0f
      if (_state.value is VoiceInputState.Listening && currentText.isNotEmpty()) {
        // Give SpeechRecognizer a moment to emit onResults, or destroy cleanly if no speech
      } else {
        destroyRecognizerLocked()
        if (_state.value is VoiceInputState.Listening) {
          _state.value = VoiceInputState.Result(_transcription.value)
        }
      }
    }
  }

  fun cancelListening() {
    runOnMainThread {
      activeSessionId = sessionCounter.incrementAndGet()
      destroyRecognizerLocked()
      _audioLevel.value = 0f
      _transcription.value = ""
      _state.value = VoiceInputState.Idle
    }
  }

  fun updateTranscription(edited: String) {
    _transcription.value = edited
  }

  fun clearTranscription() {
    _transcription.value = ""
    _audioLevel.value = 0f
    _state.value = VoiceInputState.Idle
  }

  private fun destroyRecognizerLocked() {
    runCatching {
      recognizer?.cancel()
      recognizer?.destroy()
    }
    recognizer = null
  }

  private fun runOnMainThread(action: () -> Unit) {
    if (Looper.myLooper() == Looper.getMainLooper()) {
      action()
    } else {
      mainHandler.post(action)
    }
  }

  private fun mapRecognizerError(error: Int): Pair<String, VoiceErrorKind> =
    when (error) {
      SpeechRecognizer.ERROR_AUDIO -> "Audio recording error." to VoiceErrorKind.AUDIO_ERROR
      SpeechRecognizer.ERROR_CLIENT ->
        "Speech recognizer reset." to VoiceErrorKind.BUSY_OR_TRANSIENT
      SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
        "Microphone permission is required for voice input." to VoiceErrorKind.PERMISSION
      SpeechRecognizer.ERROR_NETWORK,
      SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
        "Offline speech pack unavailable (blocked network fallback to protect privacy)." to
          VoiceErrorKind.NETWORK_BLOCKED
      SpeechRecognizer.ERROR_NO_MATCH ->
        "No speech detected. Try speaking clearly." to VoiceErrorKind.NO_SPEECH_TIMEOUT
      SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
        "Speech recognizer is busy." to VoiceErrorKind.BUSY_OR_TRANSIENT
      SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
        "No speech input heard." to VoiceErrorKind.NO_SPEECH_TIMEOUT
      else -> "Speech recognition error ($error)." to VoiceErrorKind.AUDIO_ERROR
    }
}
