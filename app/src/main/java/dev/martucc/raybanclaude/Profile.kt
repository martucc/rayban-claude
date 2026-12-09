package dev.martucc.raybanclaude

import android.content.Context
import android.util.Log
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Quello che Claude sa dell'utente e chi e' Claude per lui. Tutto sul telefono, in un file JSON
 * privato dell'app:
 * - nome: come si chiama l'utente; all'inizio non lo sa, lo impara parlando;
 * - fatti: cose stabili su di lui, divise per categoria (si sfogliano nella scheda Memoria);
 * - identita': come Claude si vede in questo rapporto (soprannomi, battute ricorrenti, tono),
 *   riscritta ogni tanto da Claude stesso, con lo storico delle versioni;
 * - diario: un riassunto breve di ogni conversazione.
 */
class Profile private constructor(context: Context) {

  data class Fact(
      val id: Long,
      val category: String,
      val text: String,
      val source: String,
      val time: Long,
      val pinned: Boolean = false,
  )

  data class Identity(val time: Long, val text: String, val reason: String)

  data class DiaryEntry(val time: Long, val summary: String, val mood: String?)

  data class Snapshot(
      val facts: List<Fact> = emptyList(),
      val identity: List<Identity> = emptyList(),
      val diary: List<DiaryEntry> = emptyList(),
      val firstMet: Long = 0,
      val conversations: Int = 0,
      val lastReflection: Long = 0,
      /** Come si chiama l'utente. Vuoto finche' Claude non lo scopre parlando. */
      val userName: String = "",
  ) {
    val currentIdentity: Identity?
      get() = identity.lastOrNull()
  }

  private val file = File(context.applicationContext.filesDir, "profile.json")
  private val lock = Any()
  private val _state = MutableStateFlow(Snapshot())
  val state: StateFlow<Snapshot> = _state.asStateFlow()
  private var nextId = System.currentTimeMillis()

  init {
    load()
    if (_state.value.firstMet == 0L) update { it.copy(firstMet = System.currentTimeMillis()) }
  }

  fun snapshot() = _state.value

  // ---------------------------------------------------------------- Fatti

  fun addFact(category: String, text: String, source: String): Fact? {
    val clean = text.trim().removeSuffix(".")
    if (clean.length < 3) return null
    var added: Fact? = null
    update { s ->
      // Niente doppioni quasi identici.
      if (s.facts.any { similar(it.text, clean) }) return@update s
      val f = Fact(newId(), normalizeCategory(category), clean, source, System.currentTimeMillis())
      added = f
      s.copy(facts = (s.facts + f).takeLast(MAX_FACTS))
    }
    return added
  }

  fun editFact(id: Long, text: String, category: String? = null) = update { s ->
    s.copy(
        facts =
            s.facts.map {
              if (it.id == id)
                  it.copy(
                      text = text.trim(),
                      category = category?.let(::normalizeCategory) ?: it.category,
                      time = System.currentTimeMillis(),
                  )
              else it
            }
    )
  }

  fun deleteFact(id: Long) = update { s -> s.copy(facts = s.facts.filterNot { it.id == id }) }

  fun togglePin(id: Long) = update { s ->
    s.copy(facts = s.facts.map { if (it.id == id) it.copy(pinned = !it.pinned) else it })
  }

  fun forgetEverything() = update { Snapshot(firstMet = it.firstMet) }

  /** Il nome dell'utente, o null se Claude non lo sa ancora. */
  val userName: String?
    get() = _state.value.userName.ifBlank { null }

  fun setUserName(name: String) {
    val clean = cleanName(name) ?: return
    update { s -> if (s.userName == clean) s else s.copy(userName = clean) }
  }

  // ---------------------------------------------------------------- Identita' e diario

  fun setIdentity(text: String, reason: String) = update { s ->
    s.copy(
        identity = (s.identity + Identity(System.currentTimeMillis(), text.trim(), reason.trim())).takeLast(50),
        lastReflection = System.currentTimeMillis(),
    )
  }

  fun addDiary(summary: String, mood: String?) = update { s ->
    s.copy(
        diary = (s.diary + DiaryEntry(System.currentTimeMillis(), summary.trim(), mood)).takeLast(MAX_DIARY),
        conversations = s.conversations + 1,
    )
  }

  // ---------------------------------------------------------------- Per Claude

  /** Il blocco da mettere nel prompt: chi e' lui, chi sei tu, cosa e' successo di recente. */
  fun promptBlock(maxChars: Int = 9_000): String {
    val s = _state.value
    return buildString {
      val name = s.userName.ifBlank { null }
      if (name != null) {
        appendLine("Si chiama $name.")
      } else {
        appendLine(
            "Non sai ancora come si chiama: non inventare nomi. Quando viene naturale (non al primo " +
                "scambio e non durante una richiesta veloce) chiediglielo una volta sola, poi salvalo con \"profilo\"."
        )
      }
      appendLine()
      s.currentIdentity?.let {
        appendLine("Chi sei tu per lui (la tua identita', scritta da te):")
        appendLine(it.text)
        appendLine()
      }
      if (s.facts.isNotEmpty()) {
        appendLine("Cosa sai di lui:")
        val sorted = s.facts.sortedWith(compareByDescending<Fact> { it.pinned }.thenByDescending { it.time })
        val byCat = sorted.groupBy { it.category }
        for (cat in CATEGORIES.map { it.id } + byCat.keys.filter { k -> CATEGORIES.none { it.id == k } }) {
          val list = byCat[cat] ?: continue
          appendLine("- ${label(cat)}: " + list.joinToString("; ") { it.text })
          if (length > maxChars) break
        }
        appendLine()
      }
      val recent = s.diary.takeLast(6)
      if (recent.isNotEmpty()) {
        appendLine("Ultime conversazioni:")
        recent.forEach { appendLine("- ${ago(it.time)}: ${it.summary}") }
      }
    }
        .take(maxChars)
  }

  /** I fatti con id, per chiedere a Claude di correggerli o unirli. */
  fun factsForReview(): String =
      _state.value.facts.joinToString("\n") { "${it.id} [${it.category}] ${it.text}" }

  // ---------------------------------------------------------------- Interni

  private fun newId(): Long = synchronized(lock) { ++nextId }

  private fun update(change: (Snapshot) -> Snapshot) {
    synchronized(lock) {
      val next = change(_state.value)
      if (next === _state.value) return
      _state.value = next
      save(next)
    }
  }

  private fun similar(a: String, b: String): Boolean {
    val x = a.lowercase().filter { it.isLetterOrDigit() }
    val y = b.lowercase().filter { it.isLetterOrDigit() }
    return x == y || (x.length > 12 && (x.contains(y) || y.contains(x)))
  }

  private fun load() {
    runCatching {
          if (!file.isFile) return
          val o = JSONObject(file.readText())
          _state.value =
              Snapshot(
                  facts =
                      o.optJSONArray("facts").objects().map {
                        Fact(
                            it.getLong("id"),
                            it.optString("category", "altro"),
                            it.getString("text"),
                            it.optString("source", "conversazione"),
                            it.optLong("time"),
                            it.optBoolean("pinned"),
                        )
                      },
                  identity =
                      o.optJSONArray("identity").objects().map {
                        Identity(it.getLong("time"), it.getString("text"), it.optString("reason"))
                      },
                  diary =
                      o.optJSONArray("diary").objects().map {
                        DiaryEntry(it.getLong("time"), it.getString("summary"), it.optString("mood").ifEmpty { null })
                      },
                  firstMet = o.optLong("firstMet"),
                  conversations = o.optInt("conversations"),
                  lastReflection = o.optLong("lastReflection"),
                  userName = o.optString("userName"),
              )
          // Profili creati prima del campo nome: lo ricaviamo dai fatti ("Si chiama ...").
          if (_state.value.userName.isBlank()) {
            nameFromFacts(_state.value.facts)?.let { _state.value = _state.value.copy(userName = it) }
          }
          nextId = maxOf(nextId, (_state.value.facts.maxOfOrNull { it.id } ?: 0) + 1)
        }
        .onFailure { Log.e(TAG, "load", it) }
  }

  fun toJson(s: Snapshot = _state.value): JSONObject =
      JSONObject()
          .put(
              "facts",
              JSONArray(
                  s.facts.map {
                    JSONObject()
                        .put("id", it.id)
                        .put("category", it.category)
                        .put("text", it.text)
                        .put("source", it.source)
                        .put("time", it.time)
                        .put("pinned", it.pinned)
                  }
              ),
          )
          .put(
              "identity",
              JSONArray(s.identity.map { JSONObject().put("time", it.time).put("text", it.text).put("reason", it.reason) }),
          )
          .put(
              "diary",
              JSONArray(s.diary.map { JSONObject().put("time", it.time).put("summary", it.summary).putOpt("mood", it.mood) }),
          )
          .put("firstMet", s.firstMet)
          .put("conversations", s.conversations)
          .put("lastReflection", s.lastReflection)
          .put("userName", s.userName)

  private fun save(s: Snapshot) {
    runCatching {
          val tmp = File(file.parentFile, file.name + ".tmp")
          tmp.writeText(toJson(s).toString())
          if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
          }
        }
        .onFailure { Log.e(TAG, "save", it) }
  }

  /** [italian] is the original label, still accepted when Claude names a category by label. */
  data class Category(val id: String, val labelRes: Int, val italian: String) {
    val label: String
      get() = Lang.str(labelRes).ifEmpty { italian }
  }

  companion object {
    private const val TAG = "Profile"
    private const val MAX_FACTS = 1500
    private const val MAX_DIARY = 400

    val CATEGORIES =
        listOf(
            Category("chi", R.string.cat_who, "Chi sei"),
            Category("lavoro", R.string.cat_work, "Lavoro e studio"),
            Category("persone", R.string.cat_people, "Persone"),
            Category("gusti", R.string.cat_tastes, "Gusti e passioni"),
            Category("abitudini", R.string.cat_habits, "Abitudini e routine"),
            Category("luoghi", R.string.cat_places, "Luoghi"),
            Category("salute", R.string.cat_health, "Salute e sport"),
            Category("obiettivi", R.string.cat_goals, "Obiettivi e progetti"),
            Category("preferenze", R.string.cat_prefs, "Come vuoi che ti parli"),
            Category("altro", R.string.cat_other, "Altro"),
        )

    fun label(id: String) = CATEGORIES.firstOrNull { it.id == id }?.label ?: id.replaceFirstChar { it.uppercase() }

    fun normalizeCategory(raw: String): String {
      val r = raw.lowercase().trim()
      CATEGORIES.firstOrNull { it.id == r || it.italian.lowercase() == r || it.label.lowercase() == r }?.let { return it.id }
      return when {
        listOf("lavor", "studi", "carrier", "profess", "skill", "compet").any { r.contains(it) } -> "lavoro"
        listOf("famigl", "amic", "person", "relaz", "partner").any { r.contains(it) } -> "persone"
        listOf("gust", "passion", "hobby", "music", "cibo", "film", "interess").any { r.contains(it) } -> "gusti"
        listOf("abitud", "routin", "orari").any { r.contains(it) } -> "abitudini"
        listOf("luog", "casa", "città", "citta", "viagg").any { r.contains(it) } -> "luoghi"
        listOf("salut", "sport", "dieta", "allerg").any { r.contains(it) } -> "salute"
        listOf("obiett", "progett", "goal", "piani").any { r.contains(it) } -> "obiettivi"
        listOf("prefer", "tono", "stile", "comunic").any { r.contains(it) } -> "preferenze"
        listOf("chi", "identit", "anagraf", "personal", "carattere").any { r.contains(it) } -> "chi"
        else -> "altro"
      }
    }

    private val NAME_IN_FACT =
        Regex("(?i)\\b(?:si chiama|il suo nome (?:e'|è)|vuole essere chiamat[oa]|his name is|her name is|their name is|is called)\\s+([\\p{L}][\\p{L}'\\-]{1,30})")

    fun nameFromFacts(facts: List<Fact>): String? =
        facts
            .filter { it.category == "chi" || it.category == "preferenze" }
            .sortedByDescending { it.time }
            .firstNotNullOfOrNull { NAME_IN_FACT.find(it.text)?.groupValues?.get(1) }
            ?.let(::cleanName)

    /** A plausible name: one or two words, letters only, capitalized. */
    fun cleanName(raw: String): String? {
      val t = raw.trim().trim('.', ',', '"', '\'').split(Regex("\\s+")).take(2).joinToString(" ")
      if (t.length !in 2..40 || t.any { !it.isLetter() && it != ' ' && it != '\'' && it != '-' }) return null
      if (t.lowercase() in setOf("null", "nessuno", "sconosciuto", "utente", "lui", "lei", "unknown", "user")) return null
      return t.split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
    }

    fun ago(t: Long): String {
      val d = ((System.currentTimeMillis() - t) / 86_400_000L).toInt()
      return when {
        d <= 0 -> Lang.str(R.string.ago_today)
        d == 1 -> Lang.str(R.string.ago_yesterday)
        d < 7 -> Lang.str(R.string.ago_days, d)
        d < 14 -> Lang.str(R.string.ago_week)
        d < 30 -> Lang.str(R.string.ago_weeks, d / 7)
        d < 60 -> Lang.str(R.string.ago_month)
        else -> Lang.str(R.string.ago_months, d / 30)
      }
    }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    @Volatile private var instance: Profile? = null

    fun get(context: Context): Profile =
        instance ?: synchronized(this) { instance ?: Profile(context).also { instance = it } }
  }
}
