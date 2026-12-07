package dev.martucc.raybanclaude

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.delay

/**
 * Suoni dell'assistente, sintetizzati al volo: due note morbide tipo campanella di vetro
 * (fondamentale + armoniche che si spengono in fretta), con attacco dolce per non "cliccare".
 * Niente bip da centralino.
 */
object Chime {
  private const val RATE = 48_000

  /** Note: frequenza (Hz), inizio (s), durata (s), volume. */
  private data class Note(val f: Double, val start: Double, val dur: Double, val gain: Double)

  // "Ti ascolto": quinta ascendente, luminosa ma discreta (Mi5 → Si5).
  private val LISTEN = listOf(Note(659.25, 0.0, 0.32, 0.55), Note(987.77, 0.075, 0.42, 0.5))
  // "Fatto / a dopo": discendente e piu' corta (Si5 → Mi5).
  private val DONE = listOf(Note(987.77, 0.0, 0.25, 0.4), Note(659.25, 0.07, 0.34, 0.42))
  // "Ho capito, ci penso": una nota sola, leggerissima.
  private val ACK = listOf(Note(880.0, 0.0, 0.22, 0.3))

  private val cache = HashMap<String, ShortArray>()

  private fun render(notes: List<Note>): ShortArray {
    val total = notes.maxOf { it.start + it.dur } + 0.02
    val n = (total * RATE).toInt()
    val buf = DoubleArray(n)
    for (note in notes) {
      val s0 = (note.start * RATE).toInt()
      val len = (note.dur * RATE).toInt()
      for (i in 0 until min(len, n - s0)) {
        val t = i.toDouble() / RATE
        val attack = min(1.0, t / 0.006)
        val env = attack * exp(-t * 7.5)
        // Armoniche "di vetro": la 2a e la 3a si spengono prima della fondamentale.
        val v =
            sin(2 * PI * note.f * t) +
                0.28 * exp(-t * 14) * sin(2 * PI * note.f * 2 * t) +
                0.12 * exp(-t * 22) * sin(2 * PI * note.f * 3.01 * t) +
                // leggerissimo battimento per calore
                0.18 * sin(2 * PI * (note.f * 1.003) * t)
        buf[s0 + i] += v * env * note.gain / 1.6
      }
    }
    // Dissolvenza finale e conversione a 16 bit.
    val fade = (0.015 * RATE).toInt()
    return ShortArray(n) { i ->
      val f = if (i > n - fade) (n - i).toDouble() / fade else 1.0
      (buf[i].coerceIn(-1.0, 1.0) * f * 32767 * 0.8).toInt().toShort()
    }
  }

  private fun pcm(name: String): ShortArray =
      synchronized(cache) {
        cache.getOrPut(name) {
          render(
              when (name) {
                "listen" -> LISTEN
                "done" -> DONE
                else -> ACK
              }
          )
        }
      }

  private fun play(name: String, overCall: Boolean): Long {
    val data = pcm(name)
    val attrs =
        AudioAttributes.Builder()
            .setUsage(
                if (overCall) AudioAttributes.USAGE_VOICE_COMMUNICATION
                else AudioAttributes.USAGE_ASSISTANCE_SONIFICATION
            )
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
    val track =
        AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()
            )
            .setBufferSizeInBytes(data.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
    track.write(data, 0, data.size)
    track.setNotificationMarkerPosition(data.size - 1)
    track.setPlaybackPositionUpdateListener(
        object : AudioTrack.OnPlaybackPositionUpdateListener {
          override fun onMarkerReached(t: AudioTrack) {
            runCatching { t.release() }
          }

          override fun onPeriodicNotification(t: AudioTrack) {}
        }
    )
    track.play()
    return data.size * 1000L / RATE
  }

  /** Suono "ti ascolto"; aspetta che finisca, cosi' non entra nel riconoscimento vocale. */
  suspend fun listen(overCall: Boolean) {
    val ms = runCatching { play("listen", overCall) }.getOrDefault(0L)
    delay(ms)
  }

  fun done(overCall: Boolean = false) {
    runCatching { play("done", overCall) }
  }

  fun ack(overCall: Boolean) {
    runCatching { play("ack", overCall) }
  }
}
