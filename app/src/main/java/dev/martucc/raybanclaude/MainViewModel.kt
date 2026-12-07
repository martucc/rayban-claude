package dev.martucc.raybanclaude

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class MainViewModel(app: Application) : AndroidViewModel(app) {

  enum class Phase {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
  }

  data class Exchange(val question: String, val answer: String, val photo: Bitmap? = null)

  data class UiState(
      val phase: Phase = Phase.IDLE,
      val status: String = "Pronto",
      val partial: String = "",
      val history: List<Exchange> = emptyList(),
      val hasApiKey: Boolean = false,
      val conversationMode: Boolean = true,
      val model: String = SecureStore.DEFAULT_MODEL,
      val effort: String = "low",
      val error: String? = null,
  )

  val store = SecureStore(app)
  val glasses = GlassesManager(app, viewModelScope)
  private val router = AudioRouter(app)
  private val listener = Listener(app)
  private val speaker = Speaker(app)
  private val brain = ClaudeBrain(store)

  private val _ui =
      MutableStateFlow(
          UiState(
              hasApiKey = store.apiKey != null,
              conversationMode = store.conversationMode,
              model = store.model,
              effort = store.effort,
          )
      )
  val ui: StateFlow<UiState> = _ui.asStateFlow()

  private var loopJob: Job? = null
  private var lastPhoto: Bitmap? = null

  fun onSdkReady() = glasses.start()

  fun saveSettings(apiKey: String?, model: String, effort: String, conversationMode: Boolean) {
    if (apiKey != null) store.apiKey = apiKey
    store.model = model
    store.effort = effort
    store.conversationMode = conversationMode
    _ui.update {
      it.copy(
          hasApiKey = store.apiKey != null,
          model = store.model,
          effort = store.effort,
          conversationMode = store.conversationMode,
      )
    }
  }

  fun newConversation() {
    brain.resetConversation()
    _ui.update { it.copy(history = emptyList()) }
  }

  fun dismissError() = _ui.update { it.copy(error = null) }

  /** Bottone principale: se sta lavorando lo ferma, altrimenti inizia ad ascoltare. */
  fun toggleTalk() {
    if (loopJob?.isActive == true) {
      stop()
    } else {
      loopJob = viewModelScope.launch { talkLoop() }
    }
  }

  /** Domanda scritta a mano (utile per provare senza occhiali). */
  fun askTyped(text: String) {
    if (text.isBlank() || loopJob?.isActive == true) return
    loopJob = viewModelScope.launch { handleQuestion(text.trim(), speakOverCall = false) }
  }

  fun stop() {
    loopJob?.cancel()
    loopJob = null
    speaker.stop()
    router.release()
    setPhase(Phase.IDLE, "Pronto")
  }

  private suspend fun talkLoop() {
    if (!store.hasKey()) {
      _ui.update { it.copy(error = "Prima metti la chiave API nelle impostazioni.") }
      return
    }
    try {
      val onGlasses = router.routeToGlasses()
      if (!onGlasses) {
        _ui.update {
          it.copy(error = "Occhiali non collegati come audio Bluetooth: uso microfono e casse del telefono.")
        }
      }
      var silentRounds = 0
      while (true) {
        speaker.beep()
        setPhase(Phase.LISTENING, "Ti ascolto…")
        val heard = listener.listenOnce { p -> _ui.update { it.copy(partial = p) } }
        _ui.update { it.copy(partial = "") }
        if (heard == null) {
          // In conversazione continua, due silenzi di fila chiudono la sessione.
          if (store.conversationMode && ++silentRounds < 2) continue
          break
        }
        silentRounds = 0
        if (isStopWord(heard)) {
          speaker.speak("Ok, a dopo.", overCall = router.routed)
          break
        }
        handleQuestion(heard, speakOverCall = router.routed)
        if (!store.conversationMode) break
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Log.e(TAG, "talk loop", e)
      _ui.update { it.copy(error = e.message ?: e.toString()) }
    } finally {
      router.release()
      setPhase(Phase.IDLE, "Pronto")
    }
  }

  private suspend fun handleQuestion(question: String, speakOverCall: Boolean) {
    setPhase(Phase.THINKING, "Ci penso…")
    lastPhoto = null
    val answer =
        try {
          brain.ask(
              question,
              look = {
                speaker.speak("Guardo.", overCall = speakOverCall)
                val jpeg = glasses.takePhotoJpeg()
                if (jpeg != null) lastPhoto = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
                jpeg
              },
              status = { s -> _ui.update { it.copy(status = s) } },
          )
        } catch (e: CancellationException) {
          throw e
        } catch (e: UnauthorizedException) {
          "La chiave API non funziona, controllala nelle impostazioni."
        } catch (e: RateLimitException) {
          "Troppe richieste, aspetta qualche secondo."
        } catch (e: AnthropicIoException) {
          "Non riesco a collegarmi a internet."
        } catch (e: AnthropicServiceException) {
          Log.e(TAG, "API error", e)
          "Errore dal servizio di Claude: ${e.statusCode()}."
        } catch (e: Exception) {
          Log.e(TAG, "ask failed", e)
          if (e is java.io.IOException || e.cause is java.io.IOException) "Non riesco a collegarmi a internet."
          else "Qualcosa e' andato storto: ${e.message}"
        }
    _ui.update { it.copy(history = it.history + Exchange(question, answer, lastPhoto)) }
    setPhase(Phase.SPEAKING, "Parlo…")
    speaker.speak(answer, overCall = speakOverCall)
  }

  private fun isStopWord(text: String): Boolean {
    val t = text.lowercase().trim().trimEnd('.', '!')
    return t in STOP_WORDS
  }

  private fun setPhase(phase: Phase, status: String) = _ui.update { it.copy(phase = phase, status = status) }

  override fun onCleared() {
    super.onCleared()
    router.release()
    listener.destroy()
    speaker.shutdown()
  }

  companion object {
    private const val TAG = "MainViewModel"
    private val STOP_WORDS = setOf("basta", "stop", "fine", "grazie basta", "ok basta", "chiudi", "ciao")
  }
}

private fun SecureStore.hasKey() = apiKey != null
