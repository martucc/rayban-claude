package dev.martucc.raybanclaude

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import java.io.File
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer

/**
 * "Hey Claude" sempre in ascolto, tutto offline sul telefono con Vosk.
 *
 * Il riconoscitore e' vincolato a una grammatica minuscola (solo la frase di attivazione piu'
 * "[unk]" per tutto il resto), quindi funziona da keyword spotter: consuma poco e non manda
 * audio da nessuna parte. Il modello (inglese, ~40 MB, dove "claude" esiste nel dizionario) si
 * scarica una volta sola al primo avvio.
 */
class WakeWordDetector(private val context: Context) {

  private var model: Model? = null
  private val modelDir = File(context.filesDir, "vosk-model")

  val isModelReady: Boolean
    get() = File(modelDir, MODEL_NAME).isDirectory

  /** Scarica e scompatta il modello se manca. [onProgress] riceve 0..100. */
  suspend fun ensureModel(onProgress: (Int) -> Unit = {}) =
      withContext(Dispatchers.IO) {
        if (isModelReady) return@withContext
        modelDir.mkdirs()
        val tmp = File(context.cacheDir, "vosk.zip")
        val client = OkHttpClient()
        client.newCall(Request.Builder().url(MODEL_URL).build()).execute().use { resp ->
          if (!resp.isSuccessful) error("Download modello fallito: HTTP ${resp.code}")
          val body = resp.body ?: error("Download modello vuoto")
          val total = body.contentLength().takeIf { it > 0 } ?: MODEL_SIZE_HINT
          body.byteStream().use { input ->
            tmp.outputStream().use { out ->
              val buf = ByteArray(64 * 1024)
              var done = 0L
              while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                done += n
                onProgress(((done * 100) / total).toInt().coerceIn(0, 99))
              }
            }
          }
        }
        val canonicalRoot = modelDir.canonicalPath + File.separator
        ZipInputStream(tmp.inputStream().buffered()).use { zip ->
          while (true) {
            val entry = zip.nextEntry ?: break
            val outFile = File(modelDir, entry.name)
            // Niente zip-slip: ogni file deve restare dentro la cartella del modello.
            if (!outFile.canonicalPath.startsWith(canonicalRoot)) error("Zip non valido")
            if (entry.isDirectory) outFile.mkdirs()
            else {
              outFile.parentFile?.mkdirs()
              outFile.outputStream().use { zip.copyTo(it) }
            }
          }
        }
        tmp.delete()
        if (!isModelReady) error("Modello scompattato in modo inatteso")
        onProgress(100)
      }

  private fun loadModel(): Model {
    model?.let {
      return it
    }
    LibVosk.setLogLevel(LogLevel.WARNINGS)
    return Model(File(modelDir, MODEL_NAME).absolutePath).also { model = it }
  }

  /**
   * Ascolta finche' non sente la frase di attivazione (true) o finche' la coroutine viene
   * cancellata. Se [preferredInput] e' il microfono degli occhiali (SCO), registra da li'.
   */
  @SuppressLint("MissingPermission")
  /**
   * [phoneMic]: ascolta dal microfono del telefono (usato mentre suona la musica, per non
   * aprire il canale "chiamata" verso gli occhiali che la rovinerebbe).
   */
  /** Quanto deve essere sicuro il riconoscitore per scattare (vedi [confidenceFor]). */
  @Volatile var minConfidence: Double = confidenceFor("normale")

  suspend fun awaitWakeWord(preferredInput: AudioDeviceInfo?, phoneMic: Boolean = false): Boolean =
      withContext(Dispatchers.IO) {
        val rec = Recognizer(loadModel(), SAMPLE_RATE.toFloat(), GRAMMAR)
        rec.setWords(true)
        val minBuf =
            AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
        val audio =
            AudioRecord(
                if (phoneMic) MediaRecorder.AudioSource.VOICE_RECOGNITION
                else MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, SAMPLE_RATE), // ~0.5 s di buffer
            )
        try {
          if (audio.state != AudioRecord.STATE_INITIALIZED) error("Microfono non disponibile")
          preferredInput?.let { audio.setPreferredDevice(it) }
          audio.startRecording()
          val buf = ByteArray(4096)
          while (currentCoroutineContext().isActive) {
            val n = audio.read(buf, 0, buf.size)
            if (n <= 0) continue
            // Solo a frase finita (non sui risultati parziali, che scattavano per niente) e solo se
            // "hey claude" e' detto da solo, con parole riconosciute con sicurezza.
            if (rec.acceptWaveForm(buf, n) && matches(rec.result)) return@withContext true
          }
          currentCoroutineContext().ensureActive()
          false
        } finally {
          runCatching { audio.stop() }
          audio.release()
          rec.close()
        }
      }

  private fun matches(json: String): Boolean {
    val words =
        runCatching {
              val arr = JSONObject(json).optJSONArray("result") ?: return false
              (0 until arr.length()).map { i ->
                val w = arr.getJSONObject(i)
                w.optString("word") to w.optDouble("conf", 0.0)
              }
            }
            .getOrDefault(emptyList())
    if (words.isEmpty()) return false
    val known = words.filter { it.first != "[unk]" }
    val unknown = words.size - known.size
    val phrase = known.joinToString(" ") { it.first }
    val minConf = known.minOfOrNull { it.second } ?: 0.0
    // Dentro un discorso lungo (tante parole sconosciute intorno) non e' un richiamo.
    val hit = phrase in WAKE_PHRASES && unknown <= 1 && minConf >= minConfidence
    if (phrase in WAKE_PHRASES) Log.i(TAG, "Candidato: '$phrase' conf=$minConf unk=$unknown -> $hit")
    return hit
  }

  fun close() {
    model?.close()
    model = null
  }

  companion object {
    private const val TAG = "WakeWord"
    private const val SAMPLE_RATE = 16_000
    private const val MODEL_NAME = "vosk-model-small-en-us-0.15"
    private const val MODEL_URL = "https://alphacephei.com/vosk/models/$MODEL_NAME.zip"
    private const val MODEL_SIZE_HINT = 41_000_000L
    private val WAKE_PHRASES = listOf("hey claude", "okay claude")
    // Parole "esca" simili per suono: assorbono i falsi richiami invece di forzarli su "claude".
    private const val GRAMMAR =
        """["hey claude", "okay claude", "hey", "claude", "okay", "hello", "clay", "code", "play", "day", "they", "say", "[unk]"]"""

    /** Sicurezza minima per sensibilita' (bassa = scatta meno). */
    fun confidenceFor(level: String): Double =
        when (level) {
          "bassa" -> 0.95
          "alta" -> 0.72
          else -> 0.87
        }

    fun builtinMic(context: Context): AudioDeviceInfo? =
        runCatching {
              (context.getSystemService(Context.AUDIO_SERVICE) as AudioManager)
                  .getDevices(AudioManager.GET_DEVICES_INPUTS)
                  .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
            }
            .getOrNull()

    fun scoInput(context: Context): AudioDeviceInfo? =
        runCatching {
              (context.getSystemService(Context.AUDIO_SERVICE) as AudioManager)
                  .getDevices(AudioManager.GET_DEVICES_INPUTS)
                  .filter { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
                  .let { l -> l.firstOrNull { AudioRouter.isGlasses(it) } ?: l.firstOrNull() }
            }
            .getOrNull()
  }
}
