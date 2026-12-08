package dev.martucc.raybanclaude

/**
 * Sistema il testo prima delle voci sul telefono (Piper/Kokoro usano le regole di pronuncia di
 * espeak, che leggono le parole inglesi "all'italiana" e inciampano su simboli e unita').
 * La voce Google non ne ha bisogno.
 */
object Pronuncia {

  /** Parole straniere frequenti, scritte come si dicono. */
  private val WORDS =
      mapOf(
          "claude" to "clod",
          "whatsapp" to "uotsàpp",
          "spotify" to "spòtifai",
          "google" to "gùgol",
          "youtube" to "iutùb",
          "instagram" to "ìnstagram",
          "facebook" to "feisbuk",
          "iphone" to "aifòn",
          "wifi" to "uaifai",
          "wi-fi" to "uaifai",
          "bluetooth" to "blutùt",
          "ray-ban" to "rei ben",
          "rayban" to "rei ben",
          "meta" to "mèta",
          "ok" to "okèi",
          "okay" to "okèi",
          "email" to "imèil",
          "e-mail" to "imèil",
          "mail" to "mèil",
          "online" to "onlàin",
          "offline" to "oflàin",
          "weekend" to "uikènd",
          "meeting" to "mìting",
          "call" to "col",
          "team" to "tim",
          "smartphone" to "smàrtfon",
          "computer" to "compiùter",
          "server" to "sèrver",
          "password" to "pàssuord",
          "download" to "daunlòd",
          "upload" to "aplòd",
          "update" to "apdèit",
          "feedback" to "fìdbek",
          "check" to "cec",
          "nice" to "nàis",
          "cool" to "cul",
          "sorry" to "sòri",
          "show" to "sciò",
          "shopping" to "sciòpping",
          "selfie" to "sèlfi",
          "amazon" to "àmazon",
          "netflix" to "nètflix",
          "uber" to "ùber",
          "tesla" to "tèsla",
          "samsung" to "sàmsung",
          "galaxy" to "gàlaxi",
          "windows" to "uìndous",
          "linux" to "lìnux",
          "drive" to "dràiv",
      )

  private val UNITS =
      listOf(
          Regex("(\\d)\\s?°C") to "$1 gradi",
          Regex("(\\d)\\s?°") to "$1 gradi",
          Regex("(\\d)\\s?km/h") to "$1 chilometri orari",
          Regex("(\\d)\\s?km\\b") to "$1 chilometri",
          Regex("(\\d)\\s?m\\b") to "$1 metri",
          Regex("(\\d)\\s?kg\\b") to "$1 chili",
          Regex("(\\d)\\s?g\\b") to "$1 grammi",
          Regex("(\\d)\\s?kcal\\b") to "$1 calorie",
          Regex("(\\d)\\s?%") to "$1 per cento",
          Regex("(\\d+),(\\d{2})\\s?€") to "$1 euro e $2",
          Regex("€\\s?(\\d+),(\\d{2})") to "$1 euro e $2",
          Regex("(\\d+)\\s?€") to "$1 euro",
          Regex("€\\s?(\\d+)") to "$1 euro",
          Regex("\\b(\\d{1,2}):00\\b") to "$1",
          Regex("\\b(\\d{1,2}):(\\d{2})\\b") to "$1 e $2",
          Regex("\\bnr?\\.\\s?(\\d)") to "numero $1",
          Regex("\\becc\\.") to "eccetera",
          Regex("\\bes\\.") to "ad esempio",
          Regex("\\bdott\\.") to "dottor",
          Regex("\\bsig\\.") to "signor",
          Regex("\\bvs\\.?\\b") to "contro",
      )

  private val WORD = Regex("[A-Za-zÀ-ÿ][A-Za-zÀ-ÿ'\\-]*")
  private val EMOJI = Regex("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{FE0F}\\x{200D}]")

  fun forEspeak(text: String): String {
    var t = text
    // Markdown e simboli che non vanno letti.
    t = t.replace(Regex("\\*+|#+\\s|`+|_{2,}"), "")
    t = t.replace(Regex("https?://\\S+"), "il link")
    t = EMOJI.replace(t, "")
    t = t.replace("&", " e ").replace(" / ", " o ").replace("+", " più ")
    for ((r, rep) in UNITS) t = r.replace(t, rep)
    t =
        WORD.replace(t) { m ->
          val w = m.value
          WORDS[w.lowercase()]?.let { rep -> if (w.first().isUpperCase()) rep.replaceFirstChar { it.uppercase() } else rep }
              ?: if (w.length in 2..5 && w.all { it.isUpperCase() }) spell(w) else w
        }
    return t.replace(Regex("\\s{2,}"), " ").trim()
  }

  /** Sigle tipo "GPS" lettera per lettera, all'italiana. */
  private fun spell(w: String): String =
      w.map { LETTERS[it] ?: it.toString() }.joinToString(" ")

  private val LETTERS =
      mapOf(
          'A' to "a", 'B' to "bi", 'C' to "ci", 'D' to "di", 'E' to "e", 'F' to "effe", 'G' to "gi",
          'H' to "acca", 'I' to "i", 'J' to "i lunga", 'K' to "cappa", 'L' to "elle", 'M' to "emme",
          'N' to "enne", 'O' to "o", 'P' to "pi", 'Q' to "cu", 'R' to "erre", 'S' to "esse", 'T' to "ti",
          'U' to "u", 'V' to "vu", 'W' to "doppia vu", 'X' to "ics", 'Y' to "ipsilon", 'Z' to "zeta",
      )
}
