package dev.martucc.raybanclaude

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import androidx.core.content.ContextCompat
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Il cuore dell'app, unico per tutto il processo: lo usano sia la schermata sia il servizio in
 * background che ascolta "Hey Claude". Cosi' la conversazione continua anche a schermo spento.
 */
object Assistant {

  enum class Phase {
    IDLE,
    WAITING_WAKE,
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
      val hasElevenKey: Boolean = false,
      val conversationMode: Boolean = true,
      val wakeEnabled: Boolean = false,
      val model: String = SecureStore.DEFAULT_MODEL,
      val effort: String = "low",
      val elevenVoiceId: String = SecureStore.DEFAULT_ELEVEN_VOICE,
      val androidVoice: String? = null,
      val modelDownload: Int? = null,
      val error: String? = null,
  )

  private const val TAG = "Assistant"
  private val STOP_WORDS =
      setOf("basta", "stop", "fine", "grazie basta", "ok basta", "chiudi", "ciao", "grazie ciao")

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
  private lateinit var appContext: Context
  lateinit var store: SecureStore
    private set
  lateinit var glasses: GlassesManager
    private set
  lateinit var speaker: Speaker
    private set
  private lateinit var router: AudioRouter
  private lateinit var listener: Listener
  private lateinit var brain: ClaudeBrain
  private lateinit var wake: WakeWordDetector
  private lateinit var phone: PhoneActions
  private lateinit var location: LocationHelper
  /** Dopo una telefonata la conversazione si chiude e si aspetta la fine della chiamata. */
  private var callStarted = false

  private val _ui = MutableStateFlow(UiState())
  val ui: StateFlow<UiState> = _ui.asStateFlow()

  private var sessionJob: Job? = null
  private var wakeJob: Job? = null
  private val manualTrigger = Channel<Unit>(Channel.CONFLATED)
  private var initialized = false

  fun init(context: Context) {
    if (initialized) return
    initialized = true
    appContext = context.applicationContext
    store = SecureStore(appContext)
    glasses = GlassesManager(appContext, scope)
    router = AudioRouter(appContext)
    listener = Listener(appContext)
    speaker = Speaker(appContext, store)
    brain = ClaudeBrain(store)
    wake = WakeWordDetector(appContext)
    phone = PhoneActions(appContext)
    location = LocationHelper(appContext)
    refreshSettings()
  }

  private fun refreshSettings() =
      _ui.update {
        it.copy(
            hasApiKey = store.apiKey != null,
            hasElevenKey = store.elevenKey != null,
            conversationMode = store.conversationMode,
            wakeEnabled = store.wakeWordEnabled,
            model = store.model,
            effort = store.effort,
            elevenVoiceId = store.elevenVoiceId,
            androidVoice = store.androidVoice,
        )
      }

  fun saveSettings(
      apiKey: String?,
      elevenKey: String?,
      clearEleven: Boolean,
      elevenVoiceId: String,
      androidVoice: String?,
      model: String,
      effort: String,
      conversationMode: Boolean,
  ) {
    if (apiKey != null) store.apiKey = apiKey
    if (clearEleven) store.elevenKey = null else if (elevenKey != null) store.elevenKey = elevenKey
    store.elevenVoiceId = elevenVoiceId
    store.androidVoice = androidVoice
    store.model = model
    store.effort = effort
    store.conversationMode = conversationMode
    speaker.applyAndroidVoice()
    refreshSettings()
  }

  fun newConversation() {
    brain.resetConversation()
    _ui.update { it.copy(history = emptyList()) }
  }

  fun dismissError() = _ui.update { it.copy(error = null) }

  fun previewVoice() {
    scope.launch { speaker.speak("Ciao Martucc, questa e' la mia voce.", overCall = false) }
  }

  // ---------- Bottone e domande scritte ----------

  fun toggleTalk() {
    when {
      sessionJob?.isActive == true -> stopSession()
      wakeJob?.isActive == true -> manualTrigger.trySend(Unit)
      else -> sessionJob = scope.launch { conversation() }
    }
  }

  fun askTyped(text: String) {
    if (text.isBlank() || sessionJob?.isActive == true) return
    sessionJob = scope.launch {
      try {
        handleQuestion(text.trim())
      } finally {
        if (wakeJob?.isActive != true) setPhase(Phase.IDLE, "Pronto")
      }
    }
  }

  fun stopSession() {
    sessionJob?.cancel()
    sessionJob = null
    speaker.stop()
  }

  // ---------- "Hey Claude" ----------

  /** Accende/spegne l'ascolto continuo (tramite il servizio in primo piano). */
  fun setWakeEnabled(on: Boolean) {
    store.wakeWordEnabled = on
    refreshSettings()
    val intent = Intent(appContext, AssistantService::class.java)
    runCatching {
          if (on) ContextCompat.startForegroundService(appContext, intent)
          else appContext.stopService(intent)
        }
        .onFailure { e ->
          Log.e(TAG, "service", e)
          store.wakeWordEnabled = false
          refreshSettings()
          _ui.update { it.copy(error = "Non riesco ad avviare \"Hey Claude\": ${e.message}") }
        }
  }

  /** Chiamato dal servizio. */
  fun startWakeLoop() {
    if (wakeJob?.isActive == true) return
    wakeJob = scope.launch { wakeLoop() }
  }

  fun stopWakeLoop() {
    wakeJob?.cancel()
    wakeJob = null
    stopSession()
    router.release()
    setPhase(Phase.IDLE, "Pronto")
  }

  private suspend fun wakeLoop() {
    try {
      if (!wake.isModelReady) {
        setPhase(Phase.IDLE, "Scarico il modello per \"Hey Claude\"…")
        wake.ensureModel { p -> _ui.update { it.copy(modelDownload = p) } }
        _ui.update { it.copy(modelDownload = null) }
      }
      while (true) {
        router.routeToGlasses()
        setPhase(Phase.WAITING_WAKE, "Di' \"Hey Claude\"")
        val triggered = waitForWakeOrButton()
        if (!triggered) continue
        val job = scope.launch { conversation() }
        sessionJob = job
        job.join()
        // Dopo una risposta lascia respirare il Bluetooth prima di riaprire il microfono.
        delay(300)
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Throwable) {
      Log.e(TAG, "wake loop", e)
      _ui.update { it.copy(error = "Hey Claude: ${e.message}", modelDownload = null) }
      setWakeEnabled(false)
    } finally {
      router.release()
    }
  }

  private suspend fun waitForWakeOrButton(): Boolean = coroutineScope {
    val heard = async { wake.awaitWakeWord(WakeWordDetector.scoInput(appContext)) }
    val pressed = async {
      manualTrigger.receive()
      true
    }
    val result = select {
      heard.onAwait { it }
      pressed.onAwait { it }
    }
    coroutineContext.cancelChildren()
    result
  }

  // ---------- Conversazione ----------

  private suspend fun conversation() {
    if (store.apiKey == null) {
      _ui.update { it.copy(error = "Prima metti la chiave API nelle impostazioni.") }
      return
    }
    try {
      var silentRounds = 0
      while (true) {
        val onGlasses = router.routeToGlasses()
        if (!onGlasses && silentRounds == 0 && _ui.value.history.isEmpty()) {
          _ui.update {
            it.copy(error = "Occhiali non collegati come audio Bluetooth: uso microfono e casse del telefono.")
          }
        }
        speaker.beep()
        setPhase(Phase.LISTENING, "Ti ascolto…")
        val heard = listener.listenOnce { p -> _ui.update { it.copy(partial = p) } }
        _ui.update { it.copy(partial = "") }
        if (heard == null) {
          if (store.conversationMode && ++silentRounds < 2) continue
          break
        }
        silentRounds = 0
        if (isStopWord(heard)) {
          say("Ok, a dopo.")
          break
        }
        handleQuestion(heard)
        if (callStarted) {
          callStarted = false
          router.release()
          setPhase(Phase.IDLE, "In chiamata…")
          phone.awaitCallEnd()
          break
        }
        if (!store.conversationMode) break
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Throwable) {
      Log.e(TAG, "conversation", e)
      _ui.update { it.copy(error = e.message ?: e.toString()) }
    } finally {
      if (wakeJob?.isActive != true) {
        router.release()
        setPhase(Phase.IDLE, "Pronto")
      }
    }
  }

  private suspend fun handleQuestion(question: String) {
    setPhase(Phase.THINKING, "Ci penso…")
    var photo: Bitmap? = null
    val answer =
        try {
          brain.ask(
              question,
              tools =
                  object : ClaudeBrain.Tools {
                    override suspend fun look(): ByteArray? {
                      say("Guardo.")
                      val jpeg = glasses.takePhotoJpeg()
                      if (jpeg != null) photo = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
                      return jpeg
                    }

                    override suspend fun call(name: String): String = callWithCountdown(name)

                    override suspend fun location(): String? = location.current()?.describe()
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
          "Qualcosa e' andato storto: ${e.message}"
        }
    _ui.update { it.copy(history = it.history + Exchange(question, answer, photo)) }
    setPhase(Phase.SPEAKING, "Parlo…")
    say(answer)
  }

  /**
   * "Chiamo mamma" → 3 secondi di ascolto → se non dice "annulla" parte la chiamata.
   * Niente conferma esplicita, come chiesto.
   */
  private suspend fun callWithCountdown(name: String): String {
    if (!phone.canCall()) {
      return "Permessi rubrica/telefono non concessi: digli di aprire l'app e consentirli."
    }
    val contact = phone.findContact(name) ?: return "Nessun contatto trovato per \"$name\"."
    say("Chiamo ${contact.name}.")
    router.routeToGlasses()
    setPhase(Phase.LISTENING, "Chiamo ${contact.name}… (di' \"annulla\")")
    val heard =
        withTimeoutOrNull(CALL_COUNTDOWN_MS) { listener.listenOnce { p -> _ui.update { it.copy(partial = p) } } }
    _ui.update { it.copy(partial = "") }
    listener.cancel()
    if (heard != null && heard.lowercase().split(Regex("\\W+")).any { it in CANCEL_WORDS }) {
      return "L'utente ha detto \"annulla\": ${contact.name} era il contatto sbagliato. Chiedigli chi intendeva."
    }
    router.release()
    phone.placeCall(contact.number)
    callStarted = true
    return "Chiamata a ${contact.name} avviata."
  }

  /**
   * Parla in qualita' "musica" (A2DP) invece che "telefonata" (SCO, 16 kHz mono): la voce
   * suona molto piu' naturale. Si stacca il microfono degli occhiali prima di parlare.
   */
  private suspend fun say(text: String) {
    if (router.routed) {
      router.release()
      delay(SCO_RELEASE_MS)
    }
    speaker.speak(text, overCall = false)
  }

  private fun isStopWord(text: String): Boolean =
      text.lowercase().trim().trimEnd('.', '!') in STOP_WORDS

  private fun setPhase(phase: Phase, status: String) =
      _ui.update { it.copy(phase = phase, status = status) }

  private const val SCO_RELEASE_MS = 500L
  private const val CALL_COUNTDOWN_MS = 3_500L
  private val CANCEL_WORDS = setOf("annulla", "no", "aspetta", "fermo", "stop", "sbagliato")
}
