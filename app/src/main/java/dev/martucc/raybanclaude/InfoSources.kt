package dev.martucc.raybanclaude

import android.util.Xml
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser

/**
 * Meteo e notizie da fonti gratuite e senza chiave: Open-Meteo per il meteo (dati del giorno,
 * dalla posizione del telefono) e i feed RSS di ANSA / Google News per le notizie.
 */
class InfoSources {
  private val http = OkHttpClient()

  private fun get(url: String): String {
    val req = Request.Builder().url(url).header("User-Agent", "ClaudeGlasses/1.0 (Android)").build()
    http.newCall(req).execute().use { r ->
      if (!r.isSuccessful) error("HTTP ${r.code}")
      return r.body?.string() ?: error("risposta vuota")
    }
  }

  suspend fun weather(lat: Double, lon: Double, place: String?): String =
      withContext(Dispatchers.IO) {
        val url =
            "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f".format(Locale.US, lat, lon) +
                "&current=temperature_2m,apparent_temperature,weather_code,precipitation,wind_speed_10m,relative_humidity_2m" +
                "&hourly=temperature_2m,precipitation_probability,weather_code&forecast_hours=12" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,precipitation_sum,sunrise,sunset" +
                "&timezone=auto&forecast_days=3"
        val j = JSONObject(get(url))
        val c = j.getJSONObject("current")
        val d = j.getJSONObject("daily")
        val h = j.getJSONObject("hourly")
        buildString {
          appendLine("Meteo aggiornato adesso (${c.getString("time").replace('T', ' ')}) per ${place ?: "la posizione attuale"}:")
          appendLine(
              "ora: ${describe(c.getInt("weather_code"))}, %.0f°C (percepiti %.0f°C), umidita' %d%%, vento %.0f km/h, pioggia %.1f mm"
                  .format(
                      Locale.ITALIAN,
                      c.getDouble("temperature_2m"),
                      c.getDouble("apparent_temperature"),
                      c.getInt("relative_humidity_2m"),
                      c.getDouble("wind_speed_10m"),
                      c.getDouble("precipitation"),
                  )
          )
          append("prossime ore:")
          val times = h.getJSONArray("time")
          for (i in 0 until times.length() step 3) {
            append(
                " %s %.0f°C %s (pioggia %d%%);".format(
                    Locale.ITALIAN,
                    times.getString(i).substringAfter('T'),
                    h.getJSONArray("temperature_2m").getDouble(i),
                    describe(h.getJSONArray("weather_code").getInt(i)),
                    h.getJSONArray("precipitation_probability").optInt(i),
                )
            )
          }
          appendLine()
          val days = d.getJSONArray("time")
          val names = listOf("oggi", "domani", "dopodomani")
          for (i in 0 until days.length()) {
            appendLine(
                "${names.getOrElse(i) { days.getString(i) }}: ${describe(d.getJSONArray("weather_code").getInt(i))}, " +
                    "min %.0f°C max %.0f°C, pioggia %d%% (%.1f mm), alba %s tramonto %s".format(
                        Locale.ITALIAN,
                        d.getJSONArray("temperature_2m_min").getDouble(i),
                        d.getJSONArray("temperature_2m_max").getDouble(i),
                        d.getJSONArray("precipitation_probability_max").optInt(i),
                        d.getJSONArray("precipitation_sum").optDouble(i),
                        d.getJSONArray("sunrise").getString(i).substringAfter('T'),
                        d.getJSONArray("sunset").getString(i).substringAfter('T'),
                    )
            )
          }
        }
      }

  /** Titoli di oggi. [topic] vuoto = prima pagina. */
  suspend fun news(topic: String?, max: Int): String =
      withContext(Dispatchers.IO) {
        val feeds =
            if (topic.isNullOrBlank()) {
              listOf(
                  "https://www.ansa.it/sito/notizie/topnews/topnews_rss.xml",
                  "https://news.google.com/rss?hl=it&gl=IT&ceid=IT:it",
              )
            } else {
              listOf(
                  "https://news.google.com/rss/search?q=" +
                      java.net.URLEncoder.encode(topic, "UTF-8") + "+when:2d&hl=it&gl=IT&ceid=IT:it"
              )
            }
        var lastError: Exception? = null
        for (url in feeds) {
          try {
            val items = parseRss(get(url)).take(max)
            if (items.isNotEmpty()) return@withContext items.joinToString("\n") { "- $it" }
          } catch (e: Exception) {
            lastError = e
          }
        }
        error("Notizie non disponibili: ${lastError?.message ?: "feed vuoto"}")
      }

  private fun parseRss(xml: String): List<String> {
    val p = Xml.newPullParser()
    p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
    p.setInput(xml.reader())
    val out = mutableListOf<String>()
    var inItem = false
    var title: String? = null
    var desc: String? = null
    var date: String? = null
    var tag: String? = null
    while (p.next() != XmlPullParser.END_DOCUMENT) {
      when (p.eventType) {
        XmlPullParser.START_TAG -> {
          tag = p.name
          if (tag == "item") {
            inItem = true
            title = null
            desc = null
            date = null
          }
        }
        XmlPullParser.TEXT,
        XmlPullParser.CDSECT ->
            if (inItem) {
              val t = p.text.trim()
              if (t.isNotEmpty()) {
                when (tag) {
                  "title" -> title = (title ?: "") + t
                  "description" -> desc = (desc ?: "") + t
                  "pubDate" -> date = t
                }
              }
            }
        XmlPullParser.END_TAG -> {
          if (p.name == "item") {
            inItem = false
            title?.let { t ->
              val clean = desc?.replace(Regex("<[^>]+>"), " ")?.replace(Regex("\\s+"), " ")?.trim()?.take(220)
              out +=
                  t + (if (!clean.isNullOrBlank() && !clean.startsWith(t.take(20))) ". $clean" else "") +
                      (date?.let { " ($it)" } ?: "")
            }
          }
          tag = null
        }
      }
    }
    return out
  }

  companion object {
    fun describe(code: Int): String =
        when (code) {
          0 -> "sereno"
          1 -> "quasi sereno"
          2 -> "parzialmente nuvoloso"
          3 -> "coperto"
          45, 48 -> "nebbia"
          51, 53, 55 -> "pioviggine"
          56, 57 -> "pioviggine gelata"
          61 -> "pioggia debole"
          63 -> "pioggia"
          65 -> "pioggia forte"
          66, 67 -> "pioggia gelata"
          71 -> "neve debole"
          73 -> "neve"
          75 -> "neve forte"
          77 -> "nevischio"
          80 -> "rovesci deboli"
          81 -> "rovesci"
          82 -> "rovesci violenti"
          85, 86 -> "rovesci di neve"
          95 -> "temporale"
          96, 99 -> "temporale con grandine"
          else -> "condizioni variabili"
        }
  }
}
