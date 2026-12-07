package dev.martucc.raybanclaude

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.delay

/**
 * Suoni dell'assistente, sintetizzati sul telefono (niente file): piu' stili da scegliere nelle
 * impostazioni, tutti con un piccolo riverbero per renderli morbidi e "di ambiente".
 */
object Chime {
  private const val RATE = 48_000

  data class Style(val id: String, val label: String)

  val STYLES =
      listOf(
          Style("soffio", "Soffio"),
          Style("cristallo", "Cristallo"),
          Style("goccia", "Goccia"),
          Style("arpa", "Arpa"),
          Style("nessuno", "Nessuno"),
      )
  const val DEFAULT = "soffio"

  /** Stile scelto; lo imposta l'app all'avvio e dalle impostazioni. */
  @Volatile var style: String = DEFAULT

  private val cache = HashMap<String, ShortArray>()

  // ---------------------------------------------------------------- Sintesi

  private fun buffer(seconds: Double) = DoubleArray((seconds * RATE).toInt())

  private fun midi(n: Double) = 440.0 * 2.0.pow((n - 69) / 12)

  /** Nota "pad": due oscillatori leggermente stonati, attacco morbido, coda lunga. */
  private fun pad(out: DoubleArray, f: Double, start: Double, attack: Double, decay: Double, gain: Double) {
    val s0 = (start * RATE).toInt()
    for (i in 0 until out.size - s0) {
      val t = i.toDouble() / RATE
      val env = min(1.0, t / attack).pow(2) * exp(-t / decay)
      if (t > attack && env < 1e-4) break
      val v =
          sin(2 * PI * f * t) * 0.6 +
              sin(2 * PI * f * 1.004 * t + 0.7) * 0.4 +
              0.15 * sin(2 * PI * f * 2 * t) * exp(-t * 6)
      out[s0 + i] += v * env * gain
    }
  }

  /** Campana FM: modulante inarmonica, brillantezza che si spegne in fretta. */
  private fun bell(out: DoubleArray, f: Double, start: Double, decay: Double, gain: Double, ratio: Double = 1.4) {
    val s0 = (start * RATE).toInt()
    for (i in 0 until out.size - s0) {
      val t = i.toDouble() / RATE
      val env = min(1.0, t / 0.002) * exp(-t / decay)
      if (t > 0.01 && env < 1e-4) break
      val index = 2.2 * exp(-t / (decay * 0.35))
      val v = sin(2 * PI * f * t + index * sin(2 * PI * f * ratio * t))
      out[s0 + i] += v * env * gain
    }
  }

  /** Goccia: sinusoide con glissando veloce. */
  private fun drop(out: DoubleArray, f0: Double, f1: Double, start: Double, len: Double, gain: Double) {
    val s0 = (start * RATE).toInt()
    var phase = 0.0
    for (i in 0 until min((len * 3 * RATE).toInt(), out.size - s0)) {
      val t = i.toDouble() / RATE
      val k = min(1.0, t / len)
      val f = f0 * (f1 / f0).pow(1 - (1 - k).pow(3))
      phase += 2 * PI * f / RATE
      val env = min(1.0, t / 0.004) * exp(-t / (len * 0.9))
      out[s0 + i] += sin(phase) * env * gain
    }
  }

  /** Corda pizzicata (Karplus-Strong). */
  private fun pluck(out: DoubleArray, f: Double, start: Double, gain: Double, rnd: Random) {
    val s0 = (start * RATE).toInt()
    val n = (RATE / f).toInt()
    val ring = DoubleArray(n) { rnd.nextDouble(-1.0, 1.0) }
    // Smussa il rumore iniziale per un attacco meno "metallico".
    for (k in 1 until n) ring[k] = 0.5 * (ring[k] + ring[k - 1])
    var idx = 0
    for (i in 0 until min((1.2 * RATE).toInt(), out.size - s0)) {
      val cur = ring[idx]
      val next = ring[(idx + 1) % n]
      ring[idx] = 0.996 * 0.5 * (cur + next)
      idx = (idx + 1) % n
      out[s0 + i] += cur * gain
    }
  }

  /** Soffio d'aria filtrato che sale. */
  private fun breath(out: DoubleArray, start: Double, len: Double, gain: Double, rnd: Random) {
    val s0 = (start * RATE).toInt()
    var lp = 0.0
    var lp2 = 0.0
    for (i in 0 until min((len * RATE).toInt(), out.size - s0)) {
      val k = i.toDouble() / (len * RATE)
      val cutoff = 0.02 + 0.10 * k
      lp += cutoff * (rnd.nextDouble(-1.0, 1.0) - lp)
      lp2 += cutoff * (lp - lp2)
      val env = sin(PI * k).pow(2)
      out[s0 + i] += (lp - lp2) * env * gain * 6
    }
  }

  /** Riverbero piccolo (Schroeder: 4 comb in parallelo + 2 allpass). */
  private fun reverb(dry: DoubleArray, wet: Double): DoubleArray {
    val combs = intArrayOf(1557, 1617, 1491, 1422).map { it * RATE / 44_100 }
    val out = DoubleArray(dry.size)
    for (d in combs) {
      val buf = DoubleArray(d)
      var j = 0
      var filt = 0.0
      for (i in dry.indices) {
        val y = buf[j]
        filt = y * 0.75 + filt * 0.25
        buf[j] = dry[i] + filt * 0.78
        out[i] += y / combs.size
        j = (j + 1) % d
      }
    }
    for (d in intArrayOf(225, 556).map { it * RATE / 44_100 }) {
      val buf = DoubleArray(d)
      var j = 0
      for (i in out.indices) {
        val b = buf[j]
        val x = out[i]
        buf[j] = x + b * 0.5
        out[i] = b - x * 0.5
        j = (j + 1) % d
      }
    }
    return DoubleArray(dry.size) { dry[it] + out[it] * wet }
  }

  private fun render(style: String, kind: String): ShortArray {
    val rnd = Random(7)
    val x: DoubleArray =
        when (style) {
          "cristallo" ->
              if (kind == "listen") buffer(1.2).also {
                bell(it, midi(88.0), 0.0, 0.55, 0.45)
                bell(it, midi(95.0), 0.085, 0.75, 0.40)
              } else buffer(1.0).also {
                bell(it, midi(95.0), 0.0, 0.40, 0.35)
                bell(it, midi(88.0), 0.07, 0.55, 0.35)
              }
          "goccia" ->
              if (kind == "listen") buffer(0.8).also {
                drop(it, 520.0, 1250.0, 0.0, 0.07, 0.6)
                drop(it, 700.0, 1650.0, 0.11, 0.06, 0.25)
              } else buffer(0.7).also { drop(it, 1300.0, 600.0, 0.0, 0.09, 0.5) }
          "arpa" ->
              if (kind == "listen") buffer(1.3).also {
                pluck(it, midi(72.0), 0.0, 0.5, rnd)
                pluck(it, midi(76.0), 0.06, 0.45, rnd)
                pluck(it, midi(79.0), 0.12, 0.45, rnd)
                pluck(it, midi(84.0), 0.18, 0.35, rnd)
              } else buffer(1.0).also {
                pluck(it, midi(79.0), 0.0, 0.45, rnd)
                pluck(it, midi(72.0), 0.07, 0.45, rnd)
              }
          "nessuno" -> DoubleArray(1)
          // "soffio": un respiro che si apre in un accordo morbido (La + Mi + Do#).
          else ->
              if (kind == "listen") buffer(1.3).also {
                breath(it, 0.0, 0.22, 0.25, rnd)
                pad(it, midi(81.0), 0.10, 0.03, 0.30, 0.38)
                pad(it, midi(88.0), 0.13, 0.03, 0.28, 0.26)
                pad(it, midi(85.0), 0.16, 0.03, 0.26, 0.18)
              } else buffer(1.0).also {
                pad(it, midi(88.0), 0.0, 0.02, 0.18, 0.28)
                pad(it, midi(81.0), 0.07, 0.02, 0.24, 0.30)
              }
        }
    val y = if (x.size > 1) reverb(x, 0.35) else x
    // Normalizza a -4 dB con dissolvenza finale.
    val peak = y.maxOf { abs(it) }.coerceAtLeast(1e-6)
    val g = 0.63 / peak
    val fade = (0.03 * RATE).toInt().coerceAtMost(y.size)
    return ShortArray(y.size) { i ->
      val f = if (i > y.size - fade) (y.size - i).toDouble() / fade else 1.0
      (y[i] * g * f * 32767).toInt().coerceIn(-32767, 32767).toShort()
    }
  }

  private fun pcm(style: String, kind: String): ShortArray =
      synchronized(cache) { cache.getOrPut("$style/$kind") { render(style, kind) } }

  private fun play(kind: String, overCall: Boolean, styleId: String = style): Long {
    if (styleId == "nessuno") return 0
    val data = pcm(styleId, kind)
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

  /** Suono "ti ascolto". Aspetta la parte principale, cosi' non finisce nel riconoscimento. */
  suspend fun listen(overCall: Boolean) {
    val ms = runCatching { play("listen", overCall) }.getOrDefault(0L)
    delay(min(ms, 450L))
  }

  fun done(overCall: Boolean = false) {
    runCatching { play("done", overCall) }
  }

  /** Anteprima dalle impostazioni. */
  fun preview(styleId: String) {
    runCatching { play("listen", overCall = false, styleId = styleId) }
  }
}
