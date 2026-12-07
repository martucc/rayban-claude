package dev.martucc.raybanclaude

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import java.io.BufferedInputStream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream

/**
 * Voce neurale gratis che gira tutta sul telefono (Piper, tramite sherpa-onnx). Niente account,
 * niente internet dopo il primo download del modello (~65 MB), e la voce e' molto piu' naturale
 * della sintesi standard di Android.
 */
class NeuralVoice(context: Context) {

  data class VoiceModel(val id: String, val label: String, val sizeMb: Int)

  private val ctx = context.applicationContext
  private val root = File(ctx.filesDir, "piper")
  private val http = OkHttpClient()
  private var tts: OfflineTts? = null
  private var loadedId: String? = null
  @Volatile private var track: AudioTrack? = null
  @Volatile private var stopRequested = false

  fun isDownloaded(id: String): Boolean = File(dir(id), "$id.onnx.ok").isFile

  private fun dir(id: String) = File(root, "vits-piper-$id")

  /** Scarica ed estrae il modello. [onProgress] riceve 0-100. */
  suspend fun download(id: String, onProgress: (Int) -> Unit) =
      withContext(Dispatchers.IO) {
        if (isDownloaded(id)) return@withContext
        root.mkdirs()
        val url = "$BASE/vits-piper-$id.tar.bz2"
        val req = Request.Builder().url(url).build()
        http.newCall(req).execute().use { resp ->
          if (!resp.isSuccessful) error("Download voce fallito: HTTP ${resp.code}")
          val body = resp.body ?: error("Download vuoto")
          val total = body.contentLength().takeIf { it > 0 } ?: (VOICES.first { it.id == id }.sizeMb * 1_048_576L)
          var read = 0L
          var lastPct = -1
          val counting =
              object : java.io.FilterInputStream(body.byteStream()) {
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                  val n = super.read(b, off, len)
                  if (n > 0) {
                    read += n
                    val pct = (read * 100 / total).toInt().coerceIn(0, 100)
                    if (pct != lastPct) {
                      lastPct = pct
                      onProgress(pct)
                    }
                  }
                  return n
                }
              }
          val base = root.canonicalPath + File.separator
          TarArchiveInputStream(BZip2CompressorInputStream(BufferedInputStream(counting, 1 shl 16))).use { tar ->
            while (true) {
              val e = tar.nextEntry ?: break
              val out = File(root, e.name)
              // Niente percorsi fuori dalla cartella (zip-slip).
              if (!out.canonicalPath.startsWith(base)) continue
              if (e.isDirectory) {
                out.mkdirs()
              } else {
                out.parentFile?.mkdirs()
                out.outputStream().use { tar.copyTo(it) }
              }
              ensureActive()
            }
          }
        }
        if (!File(dir(id), "$id.onnx").isFile) error("Modello voce incompleto")
        File(dir(id), "$id.onnx.ok").writeText("ok")
      }

  @Synchronized
  private fun engine(id: String): OfflineTts {
    tts?.let { if (loadedId == id) return it }
    tts?.release()
    val d = dir(id)
    val config =
        OfflineTtsConfig(
            model =
                OfflineTtsModelConfig(
                    vits =
                        OfflineTtsVitsModelConfig(
                            model = File(d, "$id.onnx").absolutePath,
                            tokens = File(d, "tokens.txt").absolutePath,
                            dataDir = File(d, "espeak-ng-data").absolutePath,
                            // Un filo piu' espressiva e scorrevole del default.
                            noiseScale = 0.6f,
                            noiseScaleW = 0.75f,
                            lengthScale = 0.95f,
                        ),
                    numThreads = 4,
                    debug = false,
                    provider = "cpu",
                ),
            maxNumSentences = 1,
        )
    return guarded { OfflineTts(config = config) }.also {
      tts = it
      loadedId = id
    }
  }

  /** Prepara il modello in memoria (la prima frase poi parte subito). */
  suspend fun warmUp(id: String) =
      withContext(Dispatchers.Default) { if (isDownloaded(id)) runCatching { engine(id) } }

  /**
   * Parla [text]. Genera frase per frase e la manda subito all'audio, cosi' la prima parola
   * arriva in fretta anche per risposte lunghe.
   */
  suspend fun speak(id: String, text: String, attributes: AudioAttributes) =
      withContext(Dispatchers.Default) {
        val engine = engine(id)
        val rate = engine.sampleRate()
        val minBuf =
            AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        val t =
            AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .build()
                )
                .setBufferSizeInBytes(maxOf(minBuf, rate * 4 / 2))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        track = t
        stopRequested = false
        var written = 0L
        // Frase per frase: genera la prossima mentre suona quella prima. Niente callback
        // nativa (con le lambda di Kotlin 2 la JNI di sherpa-onnx faceva crashare l'app).
        val sentences = splitSentences(text)
        val queue = Channel<FloatArray>(capacity = 2)
        try {
          coroutineScope {
            launch(Dispatchers.Default) {
              try {
                for (sentence in sentences) {
                  if (stopRequested) break
                  val audio = guarded { engine.generate(text = sentence, sid = 0, speed = 1.0f) }
                  if (audio.samples.isNotEmpty()) queue.send(audio.samples)
                }
              } finally {
                queue.close()
              }
            }
            t.play()
            for (samples in queue) {
              if (stopRequested) break
              t.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
              written += samples.size
            }
            // Aspetta che il buffer finisca di suonare.
            while (!stopRequested && t.playbackHeadPosition < written) {
              ensureActive()
              delay(30)
            }
          }
        } finally {
          runCatching { t.stop() }
          t.release()
          track = null
        }
      }

  /**
   * Segna su disco che stiamo dentro il codice nativo: se il processo muore li', al riavvio
   * l'app torna alla voce di Android invece di crashare a ogni frase.
   */
  private inline fun <T> guarded(block: () -> T): T {
    guard.writeText(System.currentTimeMillis().toString())
    try {
      return block()
    } finally {
      guard.delete()
    }
  }

  private val guard = File(ctx.filesDir, "piper_in_use")

  /** True se l'ultima volta il processo e' morto dentro la voce neurale. */
  fun crashedLastTime(): Boolean = guard.exists().also { if (it) guard.delete() }

  private fun splitSentences(text: String): List<String> {
    val parts = text.split(Regex("(?<=[.!?;:])\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
    // Unisce frasi troppo corte, cosi' l'intonazione resta naturale.
    val out = mutableListOf<String>()
    for (p in parts) {
      if (out.isNotEmpty() && out.last().length < 40) out[out.size - 1] = out.last() + " " + p else out += p
    }
    return out.ifEmpty { listOf(text) }
  }

  fun stop() {
    stopRequested = true
    track?.let { runCatching { it.pause(); it.flush() } }
  }

  companion object {
    private const val TAG = "NeuralVoice"
    private const val BASE = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models"
    val VOICES =
        listOf(
            VoiceModel("it_IT-paola-medium", "Paola", 65),
            VoiceModel("it_IT-riccardo-x_low", "Riccardo (leggera)", 26),
        )
    const val DEFAULT = "it_IT-paola-medium"

    init {
      Log.d(TAG, "Piper voices: ${VOICES.size}")
    }
  }
}
