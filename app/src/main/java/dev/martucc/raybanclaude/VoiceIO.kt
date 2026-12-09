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
import kotlinx.coroutines.ensureActive
import android.media.AudioTrack
import android.media.AudioFormat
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
  suspend fun listenOnce(language: String = Lang.speechTag, onPartial: (String) -> Unit = {}): String? =
      withContext(Dispatchers.Main) {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
          throw IllegalStateException(Lang.str(R.string.err_no_stt))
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
                tts.language = Lang.locale
                ready = true
                applyAndroidVoice()
              }
            },
            GOOGLE_TTS,
        )
  }

  /** Voices installed on the phone for the app's language: (technical name, label). */
  fun languageVoices(): List<Pair<String, String>> {
    if (!ready) return emptyList()
    return runCatching {
          tts.voices
              .filter { it.locale.language == Lang.code }
              .filter { Voice.QUALITY_NORMAL <= it.quality }
              .sortedWith(
                  compareByDescending<Voice> { it.isNetworkConnectionRequired }
                      .thenByDescending { it.quality }
                      .thenBy { it.name }
              )
              .mapIndexed { i, v ->
                val code = v.name.substringAfter("-x-", v.name).substringBefore("-").uppercase()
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
    val cKey = store.cartesiaKey
    val cVoice = store.cartesiaVoiceId
    if (engine == SecureStore.ENGINE_CARTESIA && cKey != null && cVoice != null) {
      val ok = runCatching { speakCartesia(text, cKey, cVoice, overCall) }
      if (ok.isSuccess) return
      if (ok.exceptionOrNull() is kotlinx.coroutines.CancellationException) throw ok.exceptionOrNull()!!
      Log.w(TAG, "Cartesia fallita, uso un'altra voce", ok.exceptionOrNull())
    }
    if (engine != SecureStore.ENGINE_ANDROID && engine != SecureStore.ENGINE_CARTESIA && neural.isDownloaded(NeuralVoice.forLanguage(store.piperVoice))) {
      val spoken = if (Lang.isItalian) Pronuncia.forEspeak(text) else text
      val ok = runCatching { neural.speak(NeuralVoice.forLanguage(store.piperVoice), spoken, attributes(overCall)) }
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

  @Volatile private var cartesiaTrack: AudioTrack? = null

  /**
   * Voce Cartesia: l'audio arriva a pezzi (PCM 16 bit) e parte appena arriva il primo, cosi' la
   * risposta inizia quasi subito anche se e' lunga.
   */
  private suspend fun speakCartesia(text: String, key: String, voiceId: String, overCall: Boolean) =
      withContext(Dispatchers.IO) {
        val body =
            JSONObject()
                .put("model_id", CARTESIA_MODEL)
                .put("transcript", text)
                .put("voice", JSONObject().put("mode", "id").put("id", voiceId))
                .put("language", Lang.code)
                .put(
                    "output_format",
                    JSONObject().put("container", "raw").put("encoding", "pcm_s16le").put("sample_rate", CARTESIA_RATE),
                )
                .toString()
                .toRequestBody("application/json".toMediaType())
        val req =
            Request.Builder()
                .url("https://api.cartesia.ai/tts/bytes")
                .header("Authorization", "Bearer $key")
                .header("Cartesia-Version", CARTESIA_VERSION)
                .post(body)
                .build()
        http.newCall(req).execute().use { resp ->
          if (!resp.isSuccessful) error("Cartesia HTTP ${resp.code}: ${resp.body?.string()?.take(200)}")
          val stream = resp.body!!.byteStream()
          val minBuf =
              AudioTrack.getMinBufferSize(CARTESIA_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
          val t =
              AudioTrack.Builder()
                  .setAudioAttributes(attributes(overCall))
                  .setAudioFormat(
                      AudioFormat.Builder()
                          .setSampleRate(CARTESIA_RATE)
                          .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                          .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                          .build()
                  )
                  .setBufferSizeInBytes(maxOf(minBuf, CARTESIA_RATE))
                  .setTransferMode(AudioTrack.MODE_STREAM)
                  .build()
          cartesiaTrack = t
          try {
            t.play()
            val buf = ByteArray(8192)
            var written = 0L
            var carry = -1
            while (true) {
              kotlinx.coroutines.currentCoroutineContext().ensureActive()
              var n = stream.read(buf, if (carry >= 0) 1 else 0, buf.size - 1)
              if (n < 0) break
              if (carry >= 0) {
                buf[0] = carry.toByte()
                n += 1
                carry = -1
              }
              // Campioni da 2 byte: un byte spaiato passa al giro dopo.
              if (n % 2 == 1) {
                carry = buf[n - 1].toInt() and 0xFF
                n -= 1
              }
              if (n > 0) {
                t.write(buf, 0, n)
                written += n / 2
              }
            }
            while (t.playbackHeadPosition < written) {
              kotlinx.coroutines.currentCoroutineContext().ensureActive()
              delay(30)
            }
          } finally {
            runCatching { t.stop() }
            t.release()
            cartesiaTrack = null
          }
        }
      }

  /** Voci italiane di Cartesia per l'elenco nelle impostazioni: (id, nome, descrizione). */
  suspend fun cartesiaVoices(key: String): List<Triple<String, String, String>> =
      withContext(Dispatchers.IO) {
        val out = mutableListOf<Triple<String, String, String>>()
        var after: String? = null
        repeat(5) {
          val url =
              "https://api.cartesia.ai/voices?language=${Lang.code}&limit=100" + (after?.let { "&starting_after=$it" } ?: "")
          val req =
              Request.Builder()
                  .url(url)
                  .header("Authorization", "Bearer ${key.trim()}")
                  .header("Cartesia-Version", CARTESIA_VERSION)
                  .build()
          val json =
              http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Cartesia HTTP ${resp.code}: ${resp.body?.string()?.take(200)}")
                JSONObject(resp.body!!.string())
              }
          val data = json.optJSONArray("data") ?: return@withContext out
          for (i in 0 until data.length()) {
            val v = data.getJSONObject(i)
            out += Triple(v.getString("id"), v.optString("name"), v.optString("description").ifEmpty { v.optString("tagline") })
          }
          if (!json.optBoolean("has_more")) return@withContext out
          after = json.optString("next_page").ifEmpty { return@withContext out }
        }
        out
      }

  private suspend fun speakEleven(text: String, key: String, overCall: Boolean) {
    val file = File(appContext.cacheDir, "voice.mp3")
    withContext(Dispatchers.IO) {
      val body =
          JSONObject()
              .put("text", text)
              .put("model_id", ELEVEN_MODEL)
              .put("language_code", Lang.code)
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
    cartesiaTrack?.let { runCatching { it.pause(); it.flush() } }
    tts.stop()
    player?.let { runCatching { it.stop() } }
  }

  fun shutdown() {
    tts.shutdown()
    tone?.release()
  }

  companion object {
    private const val GOOGLE_TTS = "com.google.android.tts"
    private const val CARTESIA_MODEL = "sonic-3.5"
    private const val CARTESIA_VERSION = "2026-03-01"
    private const val CARTESIA_RATE = 24_000
    private const val TAG = "Speaker"
    // Bassa latenza e italiano supportato.
    private const val ELEVEN_MODEL = "eleven_flash_v2_5"
  }
}
