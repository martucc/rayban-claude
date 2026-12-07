package dev.martucc.raybanclaude

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * La memoria di Claude, tutta sul telefono: note vocali, cose da ricordare (anche con foto),
 * parcheggi e spese. Un file JSON nella cartella privata dell'app; le note e le spese vengono
 * anche copiate in Documenti/Claude, cosi' le vedi da "Archivio" del telefono.
 */
class MemoryStore private constructor(context: Context) {

  data class Memory(
      val id: Long,
      val time: Long,
      val kind: String,
      val text: String,
      val photo: String? = null,
      val lat: Double? = null,
      val lon: Double? = null,
      val place: String? = null,
  )

  data class Parking(
      val time: Long,
      val lat: Double,
      val lon: Double,
      val place: String?,
      val note: String?,
      val source: String,
      val photo: String? = null,
  )

  data class Expense(val time: Long, val amount: Double, val shop: String, val category: String, val note: String?)

  private val appContext = context.applicationContext
  private val file = File(appContext.filesDir, "memory.json")
  val photoDir = File(appContext.filesDir, "ricordi").apply { mkdirs() }
  private val lock = Any()

  private var memories = mutableListOf<Memory>()
  private var parkings = mutableListOf<Parking>()
  private var expenses = mutableListOf<Expense>()

  init {
    load()
  }

  // ---------- Ricordi e note ----------

  fun addMemory(m: Memory) {
    synchronized(lock) {
      memories.add(m)
      if (memories.size > MAX_MEMORIES) memories.removeAt(0)
      save()
    }
    if (m.kind == KIND_NOTE) exportNote(m)
  }

  fun allMemories(): List<Memory> = synchronized(lock) { memories.toList() }

  fun deleteMemory(id: Long): Boolean =
      synchronized(lock) { memories.removeAll { it.id == id }.also { if (it) save() } }

  /** Cerca per parole; se la ricerca e' vuota restituisce gli ultimi. */
  fun search(query: String?, limit: Int = 15): List<Memory> {
    val all = allMemories().asReversed()
    val words = query?.lowercase()?.split(Regex("\\W+"))?.filter { it.length > 2 }.orEmpty()
    if (words.isEmpty()) return all.take(limit)
    return all
        .map { m -> m to words.count { w -> (m.text + " " + (m.place ?: "")).lowercase().contains(w) } }
        .filter { it.second > 0 }
        .sortedByDescending { it.second }
        .take(limit)
        .map { it.first }
  }

  // ---------- Parcheggio ----------

  fun addParking(p: Parking) =
      synchronized(lock) {
        parkings.add(p)
        if (parkings.size > 20) parkings.removeAt(0)
        save()
      }

  fun lastParking(): Parking? = synchronized(lock) { parkings.maxByOrNull { it.time } }

  // ---------- Spese ----------

  fun addExpense(e: Expense) {
    synchronized(lock) {
      expenses.add(e)
      save()
    }
    exportExpenses()
  }

  fun expensesSince(from: Long): List<Expense> = synchronized(lock) { expenses.filter { it.time >= from } }

  // ---------- File ----------

  private fun load() {
    runCatching {
          if (!file.isFile) return
          val root = JSONObject(file.readText())
          memories =
              root.optJSONArray("memories").objects().map {
                Memory(
                    it.getLong("id"),
                    it.getLong("time"),
                    it.optString("kind", KIND_MEMORY),
                    it.getString("text"),
                    it.optStringOrNull("photo"),
                    it.optDoubleOrNull("lat"),
                    it.optDoubleOrNull("lon"),
                    it.optStringOrNull("place"),
                )
              }.toMutableList()
          parkings =
              root.optJSONArray("parkings").objects().map {
                Parking(
                    it.getLong("time"),
                    it.getDouble("lat"),
                    it.getDouble("lon"),
                    it.optStringOrNull("place"),
                    it.optStringOrNull("note"),
                    it.optString("source", "voce"),
                    it.optStringOrNull("photo"),
                )
              }.toMutableList()
          expenses =
              root.optJSONArray("expenses").objects().map {
                Expense(
                    it.getLong("time"),
                    it.getDouble("amount"),
                    it.getString("shop"),
                    it.optString("category", "altro"),
                    it.optStringOrNull("note"),
                )
              }.toMutableList()
        }
        .onFailure { Log.e(TAG, "load", it) }
  }

  private fun save() {
    val root = JSONObject()
    root.put(
        "memories",
        JSONArray(
            memories.map {
              JSONObject()
                  .put("id", it.id)
                  .put("time", it.time)
                  .put("kind", it.kind)
                  .put("text", it.text)
                  .putOpt("photo", it.photo)
                  .putOpt("lat", it.lat)
                  .putOpt("lon", it.lon)
                  .putOpt("place", it.place)
            }
        ),
    )
    root.put(
        "parkings",
        JSONArray(
            parkings.map {
              JSONObject()
                  .put("time", it.time)
                  .put("lat", it.lat)
                  .put("lon", it.lon)
                  .putOpt("place", it.place)
                  .putOpt("note", it.note)
                  .put("source", it.source)
                  .putOpt("photo", it.photo)
            }
        ),
    )
    root.put(
        "expenses",
        JSONArray(
            expenses.map {
              JSONObject()
                  .put("time", it.time)
                  .put("amount", it.amount)
                  .put("shop", it.shop)
                  .put("category", it.category)
                  .putOpt("note", it.note)
            }
        ),
    )
    runCatching {
          val tmp = File(file.parentFile, file.name + ".tmp")
          tmp.writeText(root.toString())
          if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
          }
        }
        .onFailure { Log.e(TAG, "save", it) }
  }

  // ---------- Copie visibili in Documenti/Claude ----------

  /** Ogni nota diventa un file di testo in Documenti/Claude/Note. */
  private fun exportNote(m: Memory) {
    val name = "nota-" + SimpleDateFormat("yyyy-MM-dd-HHmmss", Locale.ITALY).format(Date(m.time)) + ".txt"
    val body = buildString {
      appendLine(SimpleDateFormat("EEEE d MMMM yyyy, HH:mm", Locale.ITALIAN).format(Date(m.time)))
      m.place?.let { appendLine(it) }
      appendLine()
      appendLine(m.text)
    }
    writeDocument("Note", name, "text/plain", body)
  }

  /** Riscrive Documenti/Claude/spese.csv (si apre con Excel/Fogli). */
  private fun exportExpenses() {
    val df = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ITALY)
    val csv = buildString {
      appendLine("data;importo;negozio;categoria;note")
      synchronized(lock) { expenses.toList() }.forEach {
        appendLine(
            listOf(
                    df.format(Date(it.time)),
                    String.format(Locale.ITALY, "%.2f", it.amount),
                    it.shop,
                    it.category,
                    it.note.orEmpty(),
                )
                .joinToString(";") { v -> v.replace(";", ",").replace("\n", " ") }
        )
      }
    }
    writeDocument("", "spese.csv", "text/csv", csv, replace = true)
  }

  private fun writeDocument(sub: String, name: String, mime: String, text: String, replace: Boolean = false) {
    runCatching {
          val rel = Environment.DIRECTORY_DOCUMENTS + "/Claude" + if (sub.isEmpty()) "" else "/$sub"
          val resolver = appContext.contentResolver
          val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
          if (replace) {
            resolver.delete(
                collection,
                "${MediaStore.MediaColumns.RELATIVE_PATH}=? AND ${MediaStore.MediaColumns.DISPLAY_NAME}=?",
                arrayOf("$rel/", name),
            )
          }
          val values =
              ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, rel)
              }
          val uri = resolver.insert(collection, values) ?: return
          resolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
        }
        .onFailure { Log.w(TAG, "export $name", it) }
  }

  companion object {
    @Volatile private var instance: MemoryStore? = null

    /** Una sola istanza per processo, cosi' servizio, ricevitori e assistente vedono gli stessi dati. */
    fun get(context: Context): MemoryStore =
        instance ?: synchronized(this) { instance ?: MemoryStore(context).also { instance = it } }

    private const val TAG = "MemoryStore"
    const val KIND_MEMORY = "ricordo"
    const val KIND_NOTE = "nota"
    private const val MAX_MEMORIES = 2000

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    private fun JSONObject.optStringOrNull(k: String): String? =
        if (has(k) && !isNull(k)) optString(k).takeIf { it.isNotEmpty() } else null

    private fun JSONObject.optDoubleOrNull(k: String): Double? =
        if (has(k) && !isNull(k)) optDouble(k).takeIf { !it.isNaN() } else null
  }
}
