package dev.martucc.raybanclaude

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * I suoni dell'assistente: "ti ascolto", "ho capito" e il sottofondo mentre pensa. Sono WAV
 * prodotti in alta qualita' da tools/sounds/make_sounds.py (accordi morbidi, aria e riverbero
 * vero) e si scelgono a gruppi nelle impostazioni.
 */
object Chime {
  private const val RATE = 48_000

  data class Style(val id: String, val label: String, val description: String)

  val STYLES =
      listOf(
          Style("aura", "Aura", "Luminoso e avvolgente"),
          Style("velluto", "Velluto", "Più caldo e morbido"),
          Style("nessuno", "Nessuno", "Silenzio"),
      )
  const val DEFAULT = "aura"

  @Volatile var style: String = DEFAULT
    set(value) {
      field = if (STYLES.any { it.id == value }) value else DEFAULT
    }

  private lateinit var ctx: Context
  private val cache = HashMap<String, ShortArray>()
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  private var thinkJob: Job? = null
  @Volatile private var thinkTrack: AudioTrack? = null

  fun init(context: Context) {
    ctx = context.applicationContext
  }

  private fun pcm(styleId: String, kind: String): ShortArray? =
      synchronized(cache) {
        cache["$styleId/$kind"]?.let { return it }
        if (!::ctx.isInitialized) return null
        val res = ctx.resources.getIdentifier("${styleId}_$kind", "raw", ctx.packageName)
        if (res == 0) return null
        val bytes = ctx.resources.openRawResource(res).use { it.readBytes() }
        val data = wavData(bytes) ?: return null
        val out = ShortArray(data.remaining() / 2)
        data.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(out)
        cache["$styleId/$kind"] = out
        out
      }

  /** Trova il blocco "data" del WAV (mono, 16 bit, 48 kHz). */
  private fun wavData(b: ByteArray): ByteBuffer? {
    var i = 12
    while (i + 8 <= b.size) {
      val id = String(b, i, 4, Charsets.US_ASCII)
      val len = ByteBuffer.wrap(b, i + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
      if (id == "data") return ByteBuffer.wrap(b, i + 8, min(len, b.size - i - 8))
      i += 8 + len + (len and 1)
    }
    return null
  }

  private fun track(samples: Int, overCall: Boolean, loop: Boolean): AudioTrack {
    val attrs =
        AudioAttributes.Builder()
            .setUsage(
                if (overCall) AudioAttributes.USAGE_VOICE_COMMUNICATION
                else AudioAttributes.USAGE_ASSISTANCE_SONIFICATION
            )
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
    return AudioTrack.Builder()
        .setAudioAttributes(attrs)
        .setAudioFormat(
            AudioFormat.Builder()
                .setSampleRate(RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .build()
        )
        .setBufferSizeInBytes(samples * 2)
        .setTransferMode(AudioTrack.MODE_STATIC)
        .build()
  }

  /** Suona una volta; restituisce la durata in ms. */
  private fun play(kind: String, overCall: Boolean, styleId: String = style): Long {
    if (styleId == "nessuno") return 0
    val data = pcm(styleId, kind) ?: return 0
    val t = track(data.size, overCall, loop = false)
    t.write(data, 0, data.size)
    val ms = data.size * 1000L / RATE
    t.play()
    scope.launch {
      delay(ms + 200)
      runCatching { t.stop() }
      t.release()
    }
    return ms
  }

  /** "Ti ascolto". Aspetta l'attacco, cosi' il suono non finisce nel riconoscimento vocale. */
  suspend fun listen(overCall: Boolean) {
    val ms = runCatching { play("listen", overCall) }.getOrDefault(0L)
    delay(min(ms, 420L))
  }

  /** "Ho capito": quando ha finito di ascoltare. */
  fun done(overCall: Boolean = false) {
    runCatching { play("done", overCall) }
  }

  /**
   * Sottofondo leggerissimo mentre Claude pensa. Parte dopo un attimo (le risposte rapide non
   * lo fanno sentire), entra in dissolvenza e gira in loop finche' non si chiama [stopThinking].
   */
  fun startThinking(overCall: Boolean) {
    if (style == "nessuno") return
    stopThinking()
    thinkJob =
        scope.launch {
          delay(THINK_DELAY_MS)
          val data = pcm(style, "think") ?: return@launch
          val t = runCatching { track(data.size, overCall, loop = true) }.getOrNull() ?: return@launch
          try {
            t.write(data, 0, data.size)
            t.setLoopPoints(0, data.size, -1)
            t.setVolume(0f)
            t.play()
            thinkTrack = t
            // Dissolvenza in entrata.
            var v = 0f
            while (isActive && v < 1f) {
              v = (v + 0.05f).coerceAtMost(1f)
              t.setVolume(v)
              delay(40)
            }
            while (isActive) delay(1_000)
          } finally {
            thinkTrack = null
            // Dissolvenza in uscita veloce, poi stop.
            runCatching {
              var v = 1f
              while (v > 0f) {
                v -= 0.2f
                t.setVolume(v.coerceAtLeast(0f))
                Thread.sleep(20)
              }
              t.stop()
            }
            t.release()
          }
        }
  }

  fun stopThinking() {
    thinkJob?.cancel()
    thinkJob = null
  }

  /** Anteprima dalle impostazioni: "ti ascolto", poi "ho capito". */
  fun preview(styleId: String) {
    if (styleId == "nessuno") return
    scope.launch {
      val ms = runCatching { play("listen", false, styleId) }.getOrDefault(0L)
      delay(ms.coerceAtMost(1_400L))
      runCatching { play("done", false, styleId) }
    }
  }

  private const val THINK_DELAY_MS = 900L
}
