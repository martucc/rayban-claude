package dev.martucc.raybanclaude

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.media.MediaPlayer
import java.io.File
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import android.util.Log
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Porta l'audio del telefono sugli occhiali in modalita' "chiamata" (Bluetooth HFP/SCO), cosi'
 * il microfono usato per il riconoscimento vocale e' quello degli occhiali e la voce di Claude
 * esce dalle loro casse.
 */
class AudioRouter(context: Context) {
  private val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
  private var previousMode = AudioManager.MODE_NORMAL
  var routed = false
    private set

  /** True se gli occhiali sono collegati come dispositivo Bluetooth audio (SCO). */
  fun glassesAvailable(): Boolean =
      runCatching {
            am.availableCommunicationDevices.any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
          }
          .getOrDefault(false)

  /**
   * Gli occhiali tra i dispositivi Bluetooth: con l'auto collegata ce ne sono due, e senza
   * scegliere per nome l'audio finirebbe nelle casse della macchina.
   */
  private fun glassesSco(): AudioDeviceInfo? =
      runCatching {
            val all = am.availableCommunicationDevices.filter { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
            all.firstOrNull { isGlasses(it) } ?: all.singleOrNull()
          }
          .getOrNull()

  /**
   * True se c'e' un altro dispositivo Bluetooth per la musica (auto, cuffie): la voce in
   * qualita' "musica" potrebbe uscire li', quindi parliamo sul canale degli occhiali.
   */
  fun otherBluetoothMedia(): Boolean =
      runCatching {
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
              it.type in
                  setOf(
                      AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                      AudioDeviceInfo.TYPE_BLE_HEADSET,
                      AudioDeviceInfo.TYPE_BLE_SPEAKER,
                      AudioDeviceInfo.TYPE_BUS,
                  ) && !isGlasses(it)
            }
          }
          .getOrDefault(false)

  suspend fun routeToGlasses(): Boolean {
    if (routed) return true
    val sco = glassesSco() ?: return false
    return try {
      previousMode = am.mode
      am.mode = AudioManager.MODE_IN_COMMUNICATION
      routed = true
      val ok =
          am.setCommunicationDevice(sco) &&
              withTimeoutOrNull(3_000) {
                while (am.communicationDevice?.type != AudioDeviceInfo.TYPE_BLUETOOTH_SCO) delay(100)
                true
              } == true
      if (!ok) release()
      ok
    } catch (e: Exception) {
      Log.w(TAG, "SCO routing failed", e)
      release()
      false
    }
  }

  fun release() {
    if (!routed) return
    runCatching { am.clearCommunicationDevice() }
    runCatching { am.mode = previousMode }
    routed = false
  }

  companion object {
    private const val TAG = "AudioRouter"
    private val GLASSES_NAMES = listOf("ray-ban", "rayban", "ray ban", "meta", "wayfarer", "oakley", "skyler", "headliner")

    fun isGlasses(d: AudioDeviceInfo): Boolean {
      val n = d.productName?.toString()?.lowercase() ?: return false
      return GLASSES_NAMES.any { n.contains(it) }
    }
  }
}

/** Riconoscimento vocale di Android (Google), in italiano. */
class Listener(private val context: Context) {
  private var recognizer: SpeechRecognizer? = null

  /** Ascolta una frase. Restituisce il testo, oppure null se non ha sentito niente. */
  suspend fun listenOnce(language: String = "it-IT", onPartial: (String) -> Unit = {}): String? =
      withContext(Dispatchers.Main) {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
          throw IllegalStateException("Riconoscimento vocale non disponibile sul telefono")
        }
        val sr = recognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also { recognizer = it }
        suspendCancellableCoroutine { cont ->
          sr.setRecognitionListener(
              object : RecognitionListener {
                override fun onResults(results: Bundle?) {
                  val text =
                      results
                          ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                          ?.firstOrNull()
                          ?.takeIf { it.isNotBlank() }
                  if (cont.isActive) cont.resume(text)
                }

                override fun onPartialResults(partialResults: Bundle?) {
                  partialResults
                      ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                      ?.firstOrNull()
                      ?.let(onPartial)
                }

                override fun onError(error: Int) {
                  Log.d(TAG, "SpeechRecognizer error $error")
                  if (cont.isActive) cont.resume(null)
                }

                override fun onReadyForSpeech(params: Bundle?) {}

                override fun onBeginningOfSpeech() {}

                override fun onRmsChanged(rmsdB: Float) {}

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {}

                override fun onEvent(eventType: Int, params: Bundle?) {}
              }
          )
          val intent =
              Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                // Concedi una pausa per pensare prima di chiudere la frase.
                putExtra(
                    RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                    1_500L,
                )
              }
          sr.startListening(intent)
          cont.invokeOnCancellation { runCatching { sr.cancel() } }
        }
      }

  fun cancel() {
    recognizer?.let { r -> android.os.Handler(android.os.Looper.getMainLooper()).post { runCatching { r.cancel() } } }
  }

  fun destroy() {
    recognizer?.destroy()
    recognizer = null
  }

  companion object {
    private const val TAG = "Listener"
  }
}

/**
 * Voce di Claude. Con una chiave ElevenLabs usa le loro voci neurali (molto piu' umane),
 * altrimenti la sintesi vocale di Android con la voce italiana scelta nelle impostazioni.
 */
class Speaker(context: Context, private val store: SecureStore) {
  private val appContext = context.applicationContext
  @Volatile private var ready = false
  private lateinit var tts: TextToSpeech
  private val tone = runCatching { ToneGenerator(AudioManager.STREAM_VOICE_CALL, 70) }.getOrNull()
  private val http = OkHttpClient()
  @Volatile private var player: MediaPlayer? = null
  val neural = NeuralVoice(appContext)

  init {
    tts =
        // Il motore Google ha la pronuncia italiana migliore; se manca Android usa quello di sistema.
        TextToSpeech(
            appContext,
            { status ->
              if (status == TextToSpeech.SUCCESS) {
                tts.language = Locale.ITALIAN
                ready = true
                applyAndroidVoice()
              }
            },
            GOOGLE_TTS,
        )
  }

  /** Voci italiane installate sul telefono: (nome tecnico, etichetta). */
  fun italianVoices(): List<Pair<String, String>> {
    if (!ready) return emptyList()
    return runCatching {
          tts.voices
              .filter { it.locale.language == "it" }
              .filter { Voice.QUALITY_NORMAL <= it.quality }
              .sortedWith(
                  compareByDescending<Voice> { it.isNetworkConnectionRequired }
                      .thenByDescending { it.quality }
                      .thenBy { it.name }
              )
              .mapIndexed { i, v ->
                val code = v.name.substringAfter("it-it-x-", v.name).substringBefore("-").uppercase()
                val net = if (v.isNetworkConnectionRequired) "online" else "offline"
                v.name to "${code.take(4)} · $net"
              }
        }
        .getOrDefault(emptyList())
  }

  fun applyAndroidVoice() {
    if (!ready) return
    val wanted = store.androidVoice ?: return
    runCatching { tts.voices.firstOrNull { it.name == wanted }?.let { tts.voice = it } }
  }

  /** Suono "ti ascolto" (campanella morbida, non il bip di sistema). */
  suspend fun beep(overCall: Boolean = true) = Chime.listen(overCall)

  suspend fun speak(text: String, overCall: Boolean) {
    if (text.isBlank()) return
    val engine = store.voiceEngine
    val key = store.elevenKey
    if (engine == SecureStore.ENGINE_ELEVEN && key != null) {
      val ok = runCatching { speakEleven(text, key, overCall) }
      if (ok.isSuccess) return
      Log.w(TAG, "ElevenLabs fallito, uso un'altra voce", ok.exceptionOrNull())
    }
    if (engine != SecureStore.ENGINE_ANDROID && neural.isDownloaded(store.piperVoice)) {
      val ok = runCatching { neural.speak(store.piperVoice, Pronuncia.forEspeak(text), attributes(overCall)) }
      if (ok.isSuccess) return
      if (ok.exceptionOrNull() is kotlinx.coroutines.CancellationException) throw ok.exceptionOrNull()!!
      Log.w(TAG, "Voce neurale fallita, uso la voce Android", ok.exceptionOrNull())
    }
    speakAndroid(text, overCall)
  }

  private fun attributes(overCall: Boolean) =
      AudioAttributes.Builder()
          .setUsage(
              if (overCall) AudioAttributes.USAGE_VOICE_COMMUNICATION
              else AudioAttributes.USAGE_ASSISTANT
          )
          .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
          .build()

  private suspend fun speakEleven(text: String, key: String, overCall: Boolean) {
    val file = File(appContext.cacheDir, "voice.mp3")
    withContext(Dispatchers.IO) {
      val body =
          JSONObject()
              .put("text", text)
              .put("model_id", ELEVEN_MODEL)
              .put("language_code", "it")
              .toString()
              .toRequestBody("application/json".toMediaType())
      val req =
          Request.Builder()
              .url(
                  "https://api.elevenlabs.io/v1/text-to-speech/${store.elevenVoiceId}/stream" +
                      "?output_format=mp3_44100_128"
              )
              .header("xi-api-key", key)
              .post(body)
              .build()
      http.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) error("ElevenLabs HTTP ${resp.code}: ${resp.body?.string()?.take(200)}")
        file.outputStream().use { out -> resp.body!!.byteStream().copyTo(out) }
      }
    }
    withContext(Dispatchers.Main) {
      suspendCancellableCoroutine { cont ->
        val mp = MediaPlayer()
        player = mp
        mp.setAudioAttributes(attributes(overCall))
        mp.setDataSource(file.absolutePath)
        mp.setOnCompletionListener {
          it.release()
          player = null
          if (cont.isActive) cont.resume(Unit)
        }
        mp.setOnErrorListener { p, _, _ ->
          p.release()
          player = null
          if (cont.isActive) cont.resume(Unit)
          true
        }
        mp.prepare()
        mp.start()
        cont.invokeOnCancellation {
          runCatching { mp.stop() }
          runCatching { mp.release() }
          player = null
        }
      }
    }
  }

  private suspend fun speakAndroid(text: String, overCall: Boolean) {
    // Aspetta l'inizializzazione del motore TTS (di solito istantanea).
    withTimeoutOrNull(3_000) { while (!ready) delay(50) }
    if (!ready) return
    tts.setAudioAttributes(attributes(overCall))
    suspendCancellableCoroutine { cont ->
      val id = UUID.randomUUID().toString()
      tts.setOnUtteranceProgressListener(
          object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}

            override fun onDone(utteranceId: String?) {
              if (utteranceId == id && cont.isActive) cont.resume(Unit)
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
              if (utteranceId == id && cont.isActive) cont.resume(Unit)
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) {
              if (utteranceId == id && cont.isActive) cont.resume(Unit)
            }
          }
      )
      tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
      cont.invokeOnCancellation { tts.stop() }
    }
  }

  fun stop() {
    neural.stop()
    tts.stop()
    player?.let { runCatching { it.stop() } }
  }

  fun shutdown() {
    tts.shutdown()
    tone?.release()
  }

  companion object {
    private const val GOOGLE_TTS = "com.google.android.tts"
    private const val TAG = "Speaker"
    // Bassa latenza e italiano supportato.
    private const val ELEVEN_MODEL = "eleven_flash_v2_5"
  }
}
