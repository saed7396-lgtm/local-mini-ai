package com.example.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

data class TtsVoiceOption(
  val name: String,
  val localeLabel: String,
  val isOffline: Boolean,
)

enum class TtsPlaybackState {
  IDLE,
  PLAYING,
  PAUSED,
}

data class VoiceOutputStatus(
  val isReady: Boolean = false,
  val playbackState: TtsPlaybackState = TtsPlaybackState.IDLE,
  val activeMessageId: String? = null,
  val currentSentenceIndex: Int = 0,
  val totalSentences: Int = 0,
  val activeUtteranceText: String = "",
  val availableVoices: List<TtsVoiceOption> = emptyList(),
  val error: String? = null,
)

class VoiceOutputManager(context: Context) {

  private val appContext = context.applicationContext
  private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
  private val lock = Any()

  private val _status = MutableStateFlow(VoiceOutputStatus())
  val status: StateFlow<VoiceOutputStatus> = _status.asStateFlow()

  private val _speechEnergy = MutableStateFlow(0f)
  val speechEnergy: StateFlow<Float> = _speechEnergy.asStateFlow()

  private val _completionEvents = MutableSharedFlow<String>(extraBufferCapacity = 16)
  val completionEvents: SharedFlow<String> = _completionEvents.asSharedFlow()

  private var tts: TextToSpeech? = null
  private val sentenceQueue = mutableListOf<String>()
  private var currentSentenceIndex: Int = 0
  private var currentVoiceName: String = ""
  private var currentSpeechRate: Float = 1.0f
  private var currentPitch: Float = 1.0f

  private var streamingInputActive: Boolean = false
  private var streamedConsumedLength: Int = 0
  private var isUtteranceInFlight: Boolean = false
  private var activePlaybackToken: Long = 0L
  private var audioFocusRequest: AudioFocusRequest? = null

  private val audioFocusListener =
    AudioManager.OnAudioFocusChangeListener { change ->
      when (change) {
        AudioManager.AUDIOFOCUS_LOSS,
        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> pause()
      }
    }

  init {
    tts =
      TextToSpeech(appContext) { initStatus ->
        if (initStatus == TextToSpeech.SUCCESS) {
          val engine = tts
          engine?.setLanguage(Locale.getDefault())
          engine?.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {
              override fun onStart(utteranceId: String?) {
                val idx = parseUtteranceIndex(utteranceId) ?: return
                synchronized(lock) {
                  if (!isMatchingToken(utteranceId)) return
                  _speechEnergy.value = 0.72f
                  _status.value =
                    _status.value.copy(
                      currentSentenceIndex = idx,
                      activeUtteranceText = sentenceQueue.getOrNull(idx).orEmpty(),
                    )
                }
              }

              override fun onAudioAvailable(utteranceId: String?, audio: ByteArray?) {
                if (audio == null || audio.size < 4) return
                var peak = 0
                var i = 0
                val step = maxOf(2, audio.size / 32)
                while (i + 1 < audio.size) {
                  val sample = (audio[i + 1].toInt() shl 8) or (audio[i].toInt() and 0xFF)
                  val absVal = kotlin.math.abs(sample)
                  if (absVal > peak) peak = absVal
                  i += step
                }
                val normalized = (peak / 18000f).coerceIn(0.15f, 1f)
                _speechEnergy.value = _speechEnergy.value * 0.4f + normalized * 0.6f
              }

              override fun onDone(utteranceId: String?) {
                var finishedMessageId: String? = null
                synchronized(lock) {
                  if (!isMatchingToken(utteranceId)) return
                  isUtteranceInFlight = false
                  if (_status.value.playbackState != TtsPlaybackState.PLAYING) return
                  currentSentenceIndex += 1
                  if (currentSentenceIndex < sentenceQueue.size) {
                    speakCurrentSentenceLocked()
                  } else if (streamingInputActive) {
                    // Waiting for more streamed sentences from Gemma
                    _speechEnergy.value = 0.15f
                  } else {
                    finishedMessageId = _status.value.activeMessageId
                    _speechEnergy.value = 0f
                    _status.value =
                      _status.value.copy(
                        playbackState = TtsPlaybackState.IDLE,
                        activeMessageId = null,
                        currentSentenceIndex = 0,
                        totalSentences = 0,
                        activeUtteranceText = "",
                      )
                    abandonAudioFocus()
                  }
                }
                finishedMessageId?.let { _completionEvents.tryEmit(it) }
              }

              @Deprecated("Deprecated in Java")
              override fun onError(utteranceId: String?) {
                synchronized(lock) {
                  if (!isMatchingToken(utteranceId)) return
                  isUtteranceInFlight = false
                  _speechEnergy.value = 0f
                  _status.value =
                    _status.value.copy(
                      playbackState = TtsPlaybackState.IDLE,
                      activeMessageId = null,
                      error = "Local TTS synthesis error.",
                    )
                  abandonAudioFocus()
                }
              }
            }
          )
          val voices = loadVoiceOptions(engine)
          _status.value = _status.value.copy(isReady = true, availableVoices = voices, error = null)
        } else {
          _status.value =
            _status.value.copy(
              isReady = false,
              error = "Local Text-to-Speech engine unavailable on this device.",
            )
        }
      }
  }

  fun configure(voiceName: String, speechRate: Float, pitch: Float = 1.0f) {
    currentVoiceName = voiceName
    currentSpeechRate = speechRate.coerceIn(0.5f, 2.0f)
    currentPitch = pitch.coerceIn(0.5f, 2.0f)
    val engine = tts ?: return
    engine.setSpeechRate(currentSpeechRate)
    engine.setPitch(currentPitch)
    if (voiceName.isNotBlank()) {
      engine.voices?.firstOrNull { it.name == voiceName }?.let { engine.voice = it }
    }
  }

  fun speak(messageId: String, text: String, preferOfflineOnly: Boolean = true) {
    val engine = ensureReadyAndOfflineVoice(preferOfflineOnly) ?: return
    val cleaned = stripMarkdownForSpeech(text)
    val sentences = splitIntoSentences(cleaned)
    if (sentences.isEmpty()) return

    synchronized(lock) {
      resetPlaybackLocked(engine)
      streamingInputActive = false
      streamedConsumedLength = 0
      sentenceQueue.addAll(sentences)
      currentSentenceIndex = 0
      activePlaybackToken += 1L
      requestAudioFocus()
      _status.value =
        _status.value.copy(
          playbackState = TtsPlaybackState.PLAYING,
          activeMessageId = messageId,
          currentSentenceIndex = 0,
          totalSentences = sentenceQueue.size,
          activeUtteranceText = sentenceQueue.firstOrNull().orEmpty(),
          error = null,
        )
      speakCurrentSentenceLocked()
    }
  }

  /**
   * Starts a live streaming TTS session where Gemma tokens are fed via [appendStreamingText]
   * and spoken as soon as complete sentences arrive.
   */
  fun startStreamingSpeech(messageId: String, preferOfflineOnly: Boolean = true): Boolean {
    val engine = ensureReadyAndOfflineVoice(preferOfflineOnly) ?: return false
    synchronized(lock) {
      resetPlaybackLocked(engine)
      streamingInputActive = true
      streamedConsumedLength = 0
      currentSentenceIndex = 0
      activePlaybackToken += 1L
      requestAudioFocus()
      _status.value =
        _status.value.copy(
          playbackState = TtsPlaybackState.PLAYING,
          activeMessageId = messageId,
          currentSentenceIndex = 0,
          totalSentences = 0,
          activeUtteranceText = "",
          error = null,
        )
    }
    return true
  }

  fun appendStreamingText(accumulatedRawText: String) {
    if (tts == null) return
    if (accumulatedRawText.trimStart().startsWith("<tool_call>")) return

    val cleaned = stripMarkdownForSpeech(accumulatedRawText)
    synchronized(lock) {
      if (!streamingInputActive || _status.value.playbackState != TtsPlaybackState.PLAYING) return
      if (cleaned.length <= streamedConsumedLength) return

      val tail = cleaned.substring(streamedConsumedLength)
      val boundaryRegex = Regex("[.!?]\\s+|\\n+")
      val matches = boundaryRegex.findAll(tail).toList()
      if (matches.isEmpty()) return

      var localStart = 0
      var addedAny = false
      for (m in matches) {
        val sentence = tail.substring(localStart, m.range.first + 1).trim()
        localStart = m.range.last + 1
        if (sentence.isNotEmpty()) {
          sentenceQueue.add(sentence)
          addedAny = true
        }
      }
      streamedConsumedLength += localStart

      if (addedAny) {
        _status.value = _status.value.copy(totalSentences = sentenceQueue.size)
        if (!isUtteranceInFlight && currentSentenceIndex < sentenceQueue.size) {
          speakCurrentSentenceLocked()
        }
      }
    }
  }

  fun finishStreamingSpeech(finalRawText: String) {
    val cleaned = stripMarkdownForSpeech(finalRawText)
    var emitImmediateDoneId: String? = null
    synchronized(lock) {
      if (!streamingInputActive) return
      streamingInputActive = false

      if (cleaned.length > streamedConsumedLength) {
        val remainder = cleaned.substring(streamedConsumedLength).trim()
        streamedConsumedLength = cleaned.length
        if (remainder.isNotEmpty()) {
          sentenceQueue.addAll(splitIntoSentences(remainder))
        }
      }

      if (sentenceQueue.isEmpty()) {
        emitImmediateDoneId = _status.value.activeMessageId
        _speechEnergy.value = 0f
        _status.value =
          _status.value.copy(
            playbackState = TtsPlaybackState.IDLE,
            activeMessageId = null,
            currentSentenceIndex = 0,
            totalSentences = 0,
            activeUtteranceText = "",
          )
        abandonAudioFocus()
      } else {
        _status.value = _status.value.copy(totalSentences = sentenceQueue.size)
        if (
          _status.value.playbackState == TtsPlaybackState.PLAYING &&
            !isUtteranceInFlight &&
            currentSentenceIndex < sentenceQueue.size
        ) {
          speakCurrentSentenceLocked()
        }
      }
    }
    emitImmediateDoneId?.let { _completionEvents.tryEmit(it) }
  }

  fun pause() {
    synchronized(lock) {
      if (_status.value.playbackState == TtsPlaybackState.PLAYING) {
        activePlaybackToken += 1L
        isUtteranceInFlight = false
        tts?.stop()
        _speechEnergy.value = 0f
        abandonAudioFocus()
        _status.value = _status.value.copy(playbackState = TtsPlaybackState.PAUSED)
      }
    }
  }

  fun resume() {
    synchronized(lock) {
      if (
        _status.value.playbackState == TtsPlaybackState.PAUSED &&
          currentSentenceIndex < sentenceQueue.size
      ) {
        activePlaybackToken += 1L
        requestAudioFocus()
        _status.value = _status.value.copy(playbackState = TtsPlaybackState.PLAYING)
        speakCurrentSentenceLocked()
      }
    }
  }

  fun stop() {
    synchronized(lock) {
      tts?.let { resetPlaybackLocked(it) }
      streamingInputActive = false
      streamedConsumedLength = 0
      _speechEnergy.value = 0f
      abandonAudioFocus()
      _status.value =
        _status.value.copy(
          playbackState = TtsPlaybackState.IDLE,
          activeMessageId = null,
          currentSentenceIndex = 0,
          totalSentences = 0,
          activeUtteranceText = "",
        )
    }
  }

  fun shutdown() {
    stop()
    tts?.shutdown()
    tts = null
  }

  private fun ensureReadyAndOfflineVoice(preferOfflineOnly: Boolean): TextToSpeech? {
    val engine = tts
    if (engine == null || !_status.value.isReady) {
      _status.value =
        _status.value.copy(error = "Text-to-Speech engine is not ready or unavailable.")
      return null
    }
    if (preferOfflineOnly) {
      val selectedVoice: Voice? = engine.voice
      if (selectedVoice != null && selectedVoice.isNetworkConnectionRequired) {
        val offlineFallback = engine.voices?.firstOrNull { !it.isNetworkConnectionRequired }
        if (offlineFallback != null) {
          engine.voice = offlineFallback
        } else {
          _status.value =
            _status.value.copy(
              error =
                "Selected TTS voice requires internet. Download an offline TTS voice in Android settings."
            )
          return null
        }
      }
    }
    return engine
  }

  private fun resetPlaybackLocked(engine: TextToSpeech) {
    activePlaybackToken += 1L
    isUtteranceInFlight = false
    engine.stop()
    sentenceQueue.clear()
    currentSentenceIndex = 0
  }

  private fun speakCurrentSentenceLocked() {
    val sentence = sentenceQueue.getOrNull(currentSentenceIndex) ?: return
    val token = activePlaybackToken
    val idx = currentSentenceIndex
    isUtteranceInFlight = true
    tts?.setSpeechRate(currentSpeechRate)
    tts?.setPitch(currentPitch)
    val params =
      Bundle().apply {
        putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
      }
    tts?.speak(sentence, TextToSpeech.QUEUE_FLUSH, params, "${token}_$idx")
  }

  private fun isMatchingToken(utteranceId: String?): Boolean {
    if (utteranceId == null) return false
    val tokenPart = utteranceId.substringBefore('_').toLongOrNull() ?: return false
    return tokenPart == activePlaybackToken
  }

  private fun parseUtteranceIndex(utteranceId: String?): Int? =
    utteranceId?.substringAfter('_', "")?.toIntOrNull()

  private fun requestAudioFocus() {
    val manager = audioManager ?: return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val req =
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
          .setAudioAttributes(
            AudioAttributes.Builder()
              .setUsage(AudioAttributes.USAGE_ASSISTANT)
              .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
              .build()
          )
          .setOnAudioFocusChangeListener(audioFocusListener)
          .build()
      audioFocusRequest = req
      runCatching { manager.requestAudioFocus(req) }
    } else {
      @Suppress("DEPRECATION")
      runCatching {
        manager.requestAudioFocus(
          audioFocusListener,
          AudioManager.STREAM_MUSIC,
          AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
        )
      }
    }
  }

  private fun abandonAudioFocus() {
    val manager = audioManager ?: return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      audioFocusRequest?.let { req -> runCatching { manager.abandonAudioFocusRequest(req) } }
      audioFocusRequest = null
    } else {
      @Suppress("DEPRECATION")
      runCatching { manager.abandonAudioFocus(audioFocusListener) }
    }
  }

  private fun loadVoiceOptions(engine: TextToSpeech?): List<TtsVoiceOption> {
    val voices = engine?.voices ?: return emptyList()
    return voices
      .sortedWith(
        compareBy<Voice> { it.isNetworkConnectionRequired }
          .thenBy { it.locale.displayName }
          .thenBy { it.name }
      )
      .take(40)
      .map { v ->
        TtsVoiceOption(
          name = v.name,
          localeLabel = v.locale.displayName,
          isOffline = !v.isNetworkConnectionRequired,
        )
      }
  }

  internal fun splitIntoSentences(text: String): List<String> =
    text
      .split(Regex("(?<=[.!?])\\s+|\\n+"))
      .map { it.trim() }
      .filter { it.isNotEmpty() }

  internal fun stripMarkdownForSpeech(raw: String): String =
    raw
      .replace(Regex("```[\\s\\S]*?```"), " code block omitted. ")
      .replace(Regex("\\[([^\\]]+)\\]\\([^)]+\\)"), "$1")
      .replace(Regex("[`*_#>]"), "")
      .replace(Regex("\\s+"), " ")
      .trim()
}
