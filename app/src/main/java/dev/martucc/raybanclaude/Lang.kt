package dev.martucc.raybanclaude

import android.content.Context
import androidx.annotation.StringRes
import java.util.Locale

/**
 * The app's language. It follows the phone's language (or the per-app language chosen in
 * Android settings) when the app has a translation for it, otherwise English.
 *
 * To add a language: add it to [SUPPORTED], to res/xml/locales_config.xml and add
 * res/values-xx/strings.xml.
 */
object Lang {
  /** Languages with a full translation. English is the default (res/values). */
  val SUPPORTED = listOf("en", "it", "es", "fr", "de", "pt")

  private var app: Context? = null

  fun init(context: Context) {
    app = context.applicationContext
  }

  private fun systemLocale(): Locale =
      app?.resources?.configuration?.locales?.get(0) ?: Locale.getDefault()

  /** Two-letter code of the language in use: one of [SUPPORTED]. */
  val code: String
    get() = systemLocale().language.takeIf { it in SUPPORTED } ?: "en"

  /** Locale for dates, numbers and speech: the phone's own (e.g. pt-BR) if it is supported. */
  val locale: Locale
    get() {
      val sys = systemLocale()
      return if (sys.language in SUPPORTED) sys else Locale.US
    }

  /** BCP-47 tag for speech recognition, e.g. "en-US", "it-IT", "pt-BR". */
  val speechTag: String
    get() {
      val l = locale
      if (l.country.isNotEmpty()) return l.toLanguageTag()
      return when (l.language) {
        "en" -> "en-US"
        "pt" -> "pt-BR"
        else -> "${l.language}-${l.language.uppercase()}"
      }
    }

  /** Name of the language in English, for Claude's instructions. */
  val englishName: String
    get() = Locale(code).getDisplayLanguage(Locale.ENGLISH)

  val isItalian: Boolean
    get() = code == "it"

  fun str(@StringRes id: Int, vararg args: Any): String {
    val ctx = app ?: return ""
    return if (args.isEmpty()) ctx.getString(id) else ctx.getString(id, *args)
  }

  /** Words to recognize in spoken answers, per language (stored as "a|b|c" in strings.xml). */
  fun words(@StringRes id: Int): List<String> = str(id).split('|').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
}
