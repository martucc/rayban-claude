package dev.martucc.raybanclaude

/**
 * Spoken words the app recognizes by itself (without asking Claude), per language.
 * English words are always accepted too, since many people say "ok" or "stop" anyway.
 */
object Phrases {
  private fun pick(map: Map<String, Set<String>>): Set<String> =
      (map[Lang.code] ?: emptySet()) + (map["en"] ?: emptySet())

  /** Whole short replies that end the conversation. */
  val stopPhrases: Set<String>
    get() = pick(STOP)

  /** Short commands that start with one of these end the conversation ("stop thanks"). */
  val stopStarts: Set<String>
    get() = pick(STOP_START)

  val yes: Set<String>
    get() = pick(YES)

  val no: Set<String>
    get() = pick(NO)

  /** Said during the call countdown: wrong contact, don't call. */
  val cancel: Set<String>
    get() = pick(CANCEL)

  /** Leaves the live translator (any language, since the other person may say it too). */
  val translatorStop: Set<String> = setOf("stop", "basta", "exit", "alto", "arrêt", "arrete", "halt", "pare", "para")

  private val STOP =
      mapOf(
          "en" to
              setOf(
                  "stop", "that's all", "thats all", "that's it", "thats it", "nothing", "never mind", "nevermind",
                  "cancel", "no thanks", "no thank you", "thanks", "thank you", "ok thanks", "okay thanks",
                  "thanks bye", "bye", "goodbye", "good night", "see you", "later", "i'm good", "im good",
                  "all good", "no", "nope", "quiet", "shut up", "be quiet", "enough", "done", "i'm done",
              ),
          "it" to
              setOf(
                  "basta", "stop", "fine", "chiudi", "ciao", "annulla", "niente", "lascia stare", "lascia perdere",
                  "non importa", "a posto", "tutto a posto", "sono a posto", "è tutto", "e tutto", "nient'altro",
                  "niente altro", "no grazie", "grazie", "ok grazie", "okay grazie", "va bene grazie", "perfetto grazie",
                  "grazie mille", "grazie ciao", "ciao grazie", "grazie basta", "ok basta", "ok ciao", "a dopo",
                  "ci sentiamo", "buonanotte", "ottimo grazie", "apposto", "ok apposto", "ok a posto", "no niente",
                  "no basta", "no", "nulla", "no nulla", "stop stop", "zitto", "silenzio", "fermati", "smettila",
              ),
          "es" to
              setOf(
                  "basta", "para", "nada", "cancela", "cancelar", "déjalo", "dejalo", "no gracias", "gracias",
                  "vale gracias", "muchas gracias", "adiós", "adios", "hasta luego", "buenas noches", "eso es todo",
                  "ya está", "ya esta", "nada más", "nada mas", "no", "silencio", "cállate", "callate",
              ),
          "fr" to
              setOf(
                  "stop", "arrête", "arrete", "rien", "annule", "laisse tomber", "non merci", "merci", "ok merci",
                  "merci beaucoup", "au revoir", "salut", "à plus", "a plus", "bonne nuit", "c'est tout",
                  "c'est bon", "rien d'autre", "non", "silence", "tais toi", "tais-toi",
              ),
          "de" to
              setOf(
                  "stopp", "stop", "halt", "nichts", "abbrechen", "vergiss es", "nein danke", "danke", "okay danke",
                  "ok danke", "vielen dank", "tschüss", "tschuess", "bis später", "bis spaeter", "gute nacht",
                  "das wars", "das war's", "das ist alles", "sonst nichts", "nein", "ruhe", "sei still",
              ),
          "pt" to
              setOf(
                  "basta", "para", "pare", "nada", "cancela", "cancelar", "deixa", "deixa pra lá", "deixa para lá",
                  "não obrigado", "nao obrigado", "não obrigada", "obrigado", "obrigada", "valeu", "tchau",
                  "até logo", "ate logo", "boa noite", "é tudo", "e tudo", "mais nada", "não", "nao", "silêncio",
                  "cala a boca",
              ),
      )

  private val STOP_START =
      mapOf(
          "en" to setOf("stop", "cancel", "never mind", "enough", "be quiet"),
          "it" to setOf("annulla", "stop", "basta", "lascia stare", "lascia perdere", "fermati", "chiudi"),
          "es" to setOf("basta", "para", "cancela", "déjalo", "dejalo"),
          "fr" to setOf("arrête", "arrete", "annule", "laisse tomber"),
          "de" to setOf("stopp", "halt", "abbrechen", "vergiss es"),
          "pt" to setOf("para", "pare", "basta", "cancela", "deixa"),
      )

  private val YES =
      mapOf(
          "en" to setOf("yes", "yeah", "yep", "ok", "okay", "sure", "send", "send it", "go", "correct", "right", "perfect"),
          "it" to setOf("si", "sì", "manda", "mandalo", "invia", "vai", "certo", "esatto", "perfetto", "giusto"),
          "es" to setOf("sí", "si", "vale", "envía", "envia", "envíalo", "envialo", "claro", "exacto", "correcto", "dale"),
          "fr" to setOf("oui", "ouais", "envoie", "envoie-le", "vas-y", "vas", "exact", "parfait", "d'accord", "daccord"),
          "de" to setOf("ja", "jawohl", "genau", "senden", "schick", "schicken", "richtig", "perfekt", "klar"),
          "pt" to setOf("sim", "manda", "envia", "pode", "claro", "isso", "exato", "certo", "perfeito"),
      )

  private val NO =
      mapOf(
          "en" to setOf("no", "nope", "cancel", "wait", "stop", "change", "wrong"),
          "it" to setOf("no", "annulla", "aspetta", "fermo", "stop", "cambia", "sbagliato"),
          "es" to setOf("no", "cancela", "espera", "para", "cambia", "mal", "incorrecto"),
          "fr" to setOf("non", "annule", "attends", "arrête", "arrete", "change", "faux"),
          "de" to setOf("nein", "abbrechen", "warte", "stopp", "halt", "ändern", "aendern", "falsch"),
          "pt" to setOf("não", "nao", "cancela", "espera", "para", "muda", "errado"),
      )

  private val CANCEL =
      mapOf(
          "en" to setOf("cancel", "no", "wait", "stop", "wrong"),
          "it" to setOf("annulla", "no", "aspetta", "fermo", "stop", "sbagliato"),
          "es" to setOf("cancela", "no", "espera", "para", "mal"),
          "fr" to setOf("annule", "non", "attends", "arrête", "arrete"),
          "de" to setOf("abbrechen", "nein", "warte", "stopp", "halt", "falsch"),
          "pt" to setOf("cancela", "não", "nao", "espera", "para", "errado"),
      )
}
