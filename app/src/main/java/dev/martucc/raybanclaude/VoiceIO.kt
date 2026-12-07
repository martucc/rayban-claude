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

  suspend fun routeToGlasses(): Boolean {
    if (routed) return true
    val sco =
        runCatching {
              am.availableCommunicationDevices.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
              }
            }
            .getOrNull() ?: return false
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
  }
}

/** Riconoscimento vocale di Android (Google), in italiano. */
class Listener(private val context: Context) {
  private var recognizer: SpeechRecognizer? = null

  /** Ascolta una frase. Restituisce il testo, oppure null se non ha sentito niente. */
  suspend fun listenOnce(onPartial: (String) -> Unit = {}): String? =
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
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "it-IT")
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

  fun destroy() {
    recognizer?.destroy()
    recognizer = null
  }

  companion object {
    private const val TAG = "Listener"
  }
}

/** Sintesi vocale di Android, in italiano. */
class Speaker(context: Context) {
  @Volatile private var ready = false
  private lateinit var tts: TextToSpeech

  init {
    tts =
        TextToSpeech(context.applicationContext) { status ->
          if (status == TextToSpeech.SUCCESS) {
            tts.language = Locale.ITALIAN
            ready = true
          }
        }
  }
  private val tone = runCatching { ToneGenerator(AudioManager.STREAM_VOICE_CALL, 70) }.getOrNull()

  /** Bip breve: "ti sto ascoltando". */
  fun beep() {
    tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
  }

  suspend fun speak(text: String, overCall: Boolean) {
    if (text.isBlank()) return
    // Aspetta l'inizializzazione del motore TTS (di solito istantanea).
    withTimeoutOrNull(3_000) { while (!ready) delay(50) }
    if (!ready) return
    tts.setAudioAttributes(
        AudioAttributes.Builder()
            .setUsage(
                if (overCall) AudioAttributes.USAGE_VOICE_COMMUNICATION
                else AudioAttributes.USAGE_ASSISTANT
            )
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    )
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

  fun stop() = tts.stop()

  fun shutdown() {
    tts.shutdown()
    tone?.release()
  }
}
