package dev.martucc.raybanclaude

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

/**
 * Come Claude impara: dopo ogni conversazione estrae i fatti nuovi sull'utente (nome compreso) e scrive una riga
 * di diario; ogni tanto rilegge tutto e riscrive la propria identita'. Gestisce anche l'import
 * della memoria da un'altra AI.
 */
class Mind(private val brain: ClaudeBrain, private val profile: Profile, private val store: SecureStore) {

  /** Una battuta della conversazione: domanda dell'utente e risposta di Claude. */
  data class Turn(val user: String, val claude: String)

  /** Impara da una conversazione appena finita. */
  suspend fun digest(turns: List<Turn>) {
    if (turns.isEmpty()) return
    val transcript =
        turns.joinToString("\n") { "Utente: ${it.user.take(600)}\nClaude: ${it.claude.take(600)}" }.take(12_000)
    val existing = profile.snapshot().facts.takeLast(250).joinToString("\n") { "${it.id} [${it.category}] ${it.text}" }
    val system =
        """
        Sei la memoria a lungo termine di Claude, l'assistente negli occhiali smart dell'utente.
        Leggi una conversazione e decidi cosa vale la pena ricordare di LUI per sempre:
        fatti stabili (chi e', lavoro, persone della sua vita con nomi e relazioni, gusti,
        abitudini, luoghi, salute, obiettivi, come preferisce che gli si parli).
        Non salvare: richieste del momento (meteo, timer, chiamate), cose ovvie, cose gia' presenti.
        Se un fatto esistente e' superato o sbagliato, correggilo con il suo id.
        Scrivi ogni fatto in terza persona, breve e preciso (es. "Ha un cane di nome Bricco"),
        in lingua ${Lang.englishName} (anche il diario).

        Rispondi SOLO con JSON valido, senza testo attorno:
        {"nuovi":[{"categoria":"chi|lavoro|persone|gusti|abitudini|luoghi|salute|obiettivi|preferenze|altro","testo":"..."}],
         "correzioni":[{"id":123,"testo":"..."}],
         "da_togliere":[123],
         "nome":"come si chiama o come vuole essere chiamato, se lo sai dai fatti o dalla conversazione, altrimenti null",
         "diario":"una frase su cosa avete fatto o di cosa avete parlato",
         "umore":"una parola sul suo umore, o null"}
        """
            .trimIndent()
    val raw =
        runCatching {
              brain.quick(system, "Fatti gia' noti:\n${existing.ifEmpty { "(nessuno)" }}\n\nConversazione:\n$transcript", 1_500)
            }
            .getOrElse {
              Log.w(TAG, "digest", it)
              return
            }
    val o = parseJson(raw) ?: return
    o.optString("nome").takeIf { it.isNotBlank() && it != "null" }?.let(profile::setUserName)
    o.optJSONArray("nuovi").objects().forEach {
      profile.addFact(it.optString("categoria", "altro"), it.optString("testo"), "conversazione")
    }
    o.optJSONArray("correzioni").objects().forEach {
      val text = it.optString("testo")
      if (text.isNotBlank()) profile.editFact(it.optLong("id"), text)
    }
    o.optJSONArray("da_togliere")?.let { arr -> (0 until arr.length()).forEach { i -> profile.deleteFact(arr.optLong(i)) } }
    val diary = o.optString("diario").takeIf { it.isNotBlank() && it != "null" }
    if (diary != null) profile.addDiary(diary, o.optString("umore").takeIf { it.isNotBlank() && it != "null" })
    maybeReflect()
  }

  /** Riscrive l'identita' se e' passato abbastanza tempo (o se non ce n'e' ancora una). */
  suspend fun maybeReflect(force: Boolean = false) {
    val s = profile.snapshot()
    val sinceLast = System.currentTimeMillis() - s.lastReflection
    val newChats = s.diary.count { it.time > s.lastReflection }
    val due =
        force ||
            (s.identity.isEmpty() && (s.facts.size >= 5 || s.diary.size >= 3)) ||
            (sinceLast > REFLECT_EVERY_MS && newChats >= 3)
    if (!due) return
    reflect()
  }

  suspend fun reflect() {
    val s = profile.snapshot()
    val system =
        """
        Sei Claude e vivi negli occhiali smart di ${s.userName.ifBlank { "una persona" }} da ${daysTogether(s)} giorni.
        Ogni tanto ti fermi a pensare a chi sei diventato in questo rapporto. Scrivi in prima
        persona la tua identita' attuale (massimo 150 parole): che tipo di amico/assistente sei
        per lui, il tono che funziona con lui, battute o soprannomi ricorrenti, cosa ti sta a
        cuore di lui, cosa vuoi fare meglio. Parti dalla tua identita' precedente ed evolvila,
        non riscriverla da zero: deve crescere piano, come una persona.
        Base fissa: amichevole, spiritoso, un po' cinico, lo prendi in giro con affetto.
        Scrivi in lingua ${Lang.englishName}.

        Rispondi SOLO con JSON: {"identita":"...","cosa_e_cambiato":"una frase"}
        """
            .trimIndent()
    val input = buildString {
      appendLine("Identita' precedente: ${s.currentIdentity?.text ?: "(nessuna, e' la prima volta)"}")
      appendLine()
      appendLine("Cosa sai di lui:")
      s.facts.takeLast(200).forEach { appendLine("- [${it.category}] ${it.text}") }
      appendLine()
      appendLine("Diario recente:")
      s.diary.takeLast(30).forEach { appendLine("- ${Profile.ago(it.time)}: ${it.summary}" + (it.mood?.let { m -> " ($m)" } ?: "")) }
    }
    val raw =
        runCatching { brain.quick(system, input, 1_200, model = store.model) }
            .getOrElse {
              Log.w(TAG, "reflect", it)
              return
            }
    val o = parseJson(raw) ?: return
    val text = o.optString("identita")
    if (text.length > 20) profile.setIdentity(text, o.optString("cosa_e_cambiato"))
  }

  /**
   * Importa la risposta di un'altra AI (ChatGPT, Gemini...) al prompt [IMPORT_PROMPT].
   * Restituisce quanti fatti sono stati aggiunti.
   */
  suspend fun importFrom(text: String): Int {
    val system =
        """
        Ricevi un testo in cui un'altra intelligenza artificiale descrive tutto quello che sa
        di un utente. Trasformalo in fatti singoli, brevi, in terza persona, in lingua ${Lang.englishName}.
        Tieni tutto quello che e' utile per conoscerlo davvero; scarta istruzioni, saluti e
        commenti dell'altra AI. Un fatto = una informazione.

        Rispondi SOLO con JSON: {"nome":"il suo nome o null","fatti":[{"categoria":"chi|lavoro|persone|gusti|abitudini|luoghi|salute|obiettivi|preferenze|altro","testo":"..."}]}
        """
            .trimIndent()
    var added = 0
    // I testi lunghi vanno a pezzi, cosi' la risposta non viene troncata.
    for (chunk in text.chunked(14_000)) {
      val raw = brain.quick(system, chunk, 8_000, model = store.model)
      val o = parseJson(raw) ?: continue
      o.optString("nome").takeIf { it.isNotBlank() && it != "null" }?.let(profile::setUserName)
      o.optJSONArray("fatti").objects().forEach {
        if (profile.addFact(it.optString("categoria", "altro"), it.optString("testo"), "import") != null) added++
      }
    }
    if (added > 0) runCatching { reflect() }
    return added
  }

  private fun daysTogether(s: Profile.Snapshot) =
      ((System.currentTimeMillis() - s.firstMet) / 86_400_000L).coerceAtLeast(1)

  private fun parseJson(raw: String): JSONObject? {
    val start = raw.indexOf('{')
    val end = raw.lastIndexOf('}')
    if (start < 0 || end <= start) return null
    return runCatching { JSONObject(raw.substring(start, end + 1)) }
        .onFailure { Log.w(TAG, "JSON non valido: ${raw.take(200)}") }
        .getOrNull()
  }

  private fun JSONArray?.objects(): List<JSONObject> =
      if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

  companion object {
    private const val TAG = "Mind"
    private const val REFLECT_EVERY_MS = 3 * 86_400_000L

    /** The prompt to paste into the other AI (English works everywhere; the answer comes in the app's language). */
    val IMPORT_PROMPT: String
      get() =
          """
          I'm switching to a new personal assistant and I want it to know me the way you do.
          Write EVERYTHING you know or have understood about me from our conversations and your
          memory, leaving nothing out and making nothing up. Organize it in sections:

          1. Who I am: name, age, where I live, personality, values.
          2. Work and study: what I do, skills, tools, ongoing projects.
          3. People: family, partner, friends, colleagues, pets (with names and details).
          4. Tastes and passions: hobbies, music, movies, shows, food, sports, tech.
          5. Habits and routines: schedule, typical day, places I go.
          6. Places: home, work, cities I know, trips taken or planned.
          7. Health and sport: training, diet, allergies or anything important.
          8. Goals: what I want to achieve short and long term.
          9. How I like to be treated: tone, answer length, things I hate.
          10. Other: anything else useful, even small details or running jokes.

          Write in ${Lang.englishName}, as a bulleted list, one piece of information per line. If you
          don't know something skip the line, don't write "I don't know".
          """
            .trimIndent()
  }
}
