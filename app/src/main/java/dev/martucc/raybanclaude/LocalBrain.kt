package dev.martucc.raybanclaude

import android.util.Log
import dev.martucc.raybanclaude.tools.AgentTool
import dev.martucc.raybanclaude.tools.Args
import dev.martucc.raybanclaude.tools.ToolOutput
import dev.martucc.raybanclaude.tools.fail
import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** Errore HTTP da un server compatibile OpenAI (Ollama, LM Studio, llama.cpp, vLLM...). */
class LocalLlmException(val status: Int, val body: String) : IOException("HTTP $status: ${body.take(300)}")

/**
 * Il cervello alternativo: un qualsiasi server con API "chat completions" compatibile OpenAI,
 * per esempio Ollama sul PC di casa (http://192.168.1.10:11434/v1).
 *
 * I modelli locali sono molto diversi tra loro, quindi si adatta da solo:
 * - se il server rifiuta gli strumenti, riprova senza (solo chiacchiera);
 * - se il modello non vede le immagini, la foto viene sostituita da una nota testuale.
 * La ricerca web lato server di Anthropic qui non esiste.
 */
class LocalBrain(
    private val config: () -> Config,
    /** Testo di stato "sto pensando" (dall'app; nei test una stringa fissa). */
    private val thinking: () -> String,
) {
  /** Indirizzo base (fino a /v1), nome del modello, chiave facoltativa. */
  data class Config(val url: String, val model: String, val key: String?)

  private val http =
      OkHttpClient.Builder()
          .connectTimeout(10, TimeUnit.SECONDS)
          // I modelli locali su hardware di casa possono metterci parecchio, soprattutto al primo
          // caricamento in memoria.
          .readTimeout(180, TimeUnit.SECONDS)
          .writeTimeout(60, TimeUnit.SECONDS)
          .build()

  private val history = mutableListOf<JSONObject>()

  /** Capacita' scoperte per l'endpoint+modello correnti. */
  private var capsFor: String? = null
  private var toolsOk = true
  private var visionOk = true

  fun reset() = history.clear()

  private fun checkCaps() {
    val c = config()
    val id = "${c.url}|${c.model}"
    if (capsFor != id) {
      capsFor = id
      toolsOk = true
      visionOk = true
    }
  }

  /** Un turno completo con strumenti; [system] e' lo stesso prompt usato per Claude. */
  suspend fun ask(
      system: String,
      question: String,
      tools: List<AgentTool>,
      status: (String) -> Unit,
      maxSteps: Int,
  ): String? {
    checkCaps()
    if (history.size > MAX_HISTORY) history.clear()
    history += JSONObject().put("role", "user").put("content", question)
    val byName = tools.associateBy { it.name }

    repeat(maxSteps) {
      val msg = chat(system, if (toolsOk) tools else emptyList())
      val calls = msg.optJSONArray("tool_calls")?.takeIf { it.length() > 0 }
      // Rimando indietro il messaggio dell'assistente cosi' com'e' (con le eventuali chiamate).
      history += JSONObject().put("role", "assistant").apply {
        put("content", msg.optString("content", ""))
        if (calls != null) put("tool_calls", calls)
      }
      if (calls == null) return cleanText(msg.optString("content", ""))

      val photos = mutableListOf<ByteArray>()
      for (i in 0 until calls.length()) {
        val call = calls.getJSONObject(i)
        val fn = call.optJSONObject("function") ?: continue
        val name = fn.optString("name")
        val callId = call.optString("id").ifEmpty { "call_$i" }
        val out = runTool(byName[name], name, fn.opt("arguments"), status)
        val text =
            when (out) {
              is ToolOutput.Text -> (if (out.error) "ERROR: " else "") + out.text.ifBlank { "Fatto." }
              is ToolOutput.Image -> {
                if (visionOk) photos += out.jpeg
                buildString {
                  append(if (visionOk) "Photo taken: it is attached in the next message." else NO_VISION_NOTE)
                  out.note?.let { append("\n").append(it) }
                }
              }
            }
        history += JSONObject().put("role", "tool").put("tool_call_id", callId).put("name", name).put("content", text)
      }
      // Le risposte "tool" dell'API OpenAI sono solo testo: la foto va in un messaggio utente.
      if (photos.isNotEmpty()) {
        val parts = JSONArray().put(JSONObject().put("type", "text").put("text", "Photo from the glasses camera:"))
        photos.forEach { jpeg ->
          parts.put(
              JSONObject()
                  .put("type", "image_url")
                  .put(
                      "image_url",
                      JSONObject().put("url", "data:image/jpeg;base64," + java.util.Base64.getEncoder().encodeToString(jpeg)),
                  )
          )
        }
        history += JSONObject().put("role", "user").put("content", parts)
      }
      status(thinking())
    }
    return null
  }

  /** Richiesta secca senza storia ne' strumenti. */
  fun quick(system: String, text: String, maxTokens: Long): String {
    val messages =
        JSONArray()
            .put(JSONObject().put("role", "system").put("content", system))
            .put(JSONObject().put("role", "user").put("content", text))
    val body = JSONObject().put("model", config().model).put("messages", messages).put("max_tokens", maxTokens).put("stream", false)
    return cleanText(post(body).optString("content", ""))
  }

  /** Prova veloce dalle impostazioni: restituisce la risposta del modello. */
  fun test(): String = quick("Reply with one short sentence.", "Say hi.", 40)

  /** Chiede una risposta; se il server non accetta strumenti o immagini, si adatta e riprova. */
  private fun chat(system: String, tools: List<AgentTool>): JSONObject {
    while (true) {
      val messages = JSONArray().put(JSONObject().put("role", "system").put("content", system))
      history.forEach { messages.put(it) }
      val body =
          JSONObject()
              .put("model", config().model)
              .put("messages", messages)
              .put("max_tokens", 4096)
              .put("stream", false)
      if (tools.isNotEmpty() && toolsOk) body.put("tools", JSONArray().apply { tools.forEach { put(it.toOpenAi()) } })
      try {
        return post(body)
      } catch (e: LocalLlmException) {
        if (e.status !in 400..499) throw e
        val err = e.body.lowercase()
        when {
          visionOk && hasImages() && (IMAGE_HINTS.any { it in err } || !toolsOk) -> {
            log("model can't see images, dropping them: ${e.body.take(200)}")
            visionOk = false
            stripImages()
          }
          toolsOk && body.has("tools") -> {
            log("server refused tools, retrying without: ${e.body.take(200)}")
            toolsOk = false
          }
          visionOk && hasImages() -> {
            visionOk = false
            stripImages()
          }
          else -> throw e
        }
      }
    }
  }

  private fun hasImages() = history.any { it.opt("content") is JSONArray }

  private fun stripImages() {
    for (i in history.indices) {
      if (history[i].opt("content") is JSONArray) {
        history[i] = JSONObject().put("role", "user").put("content", NO_VISION_NOTE)
      }
    }
  }

  /** POST /chat/completions, restituisce choices[0].message. */
  private fun post(body: JSONObject): JSONObject {
    val c = config()
    val base = c.url.trim().trimEnd('/')
    require(base.isNotEmpty()) { "Local server address not set" }
    val req =
        Request.Builder()
            .url("$base/chat/completions")
            .post(body.toString().toRequestBody(JSON))
            .apply { c.key?.takeIf { it.isNotBlank() }?.let { header("Authorization", "Bearer $it") } }
            .build()
    http.newCall(req).execute().use { res ->
      val text = res.body?.string().orEmpty()
      if (!res.isSuccessful) throw LocalLlmException(res.code, text)
      val json = JSONObject(text)
      return json.getJSONArray("choices").getJSONObject(0).getJSONObject("message")
    }
  }

  private suspend fun runTool(
      tool: AgentTool?,
      name: String,
      rawArgs: Any?,
      status: (String) -> Unit,
  ): ToolOutput {
    if (tool == null) return fail("Strumento sconosciuto: $name")
    val args =
        when (rawArgs) {
          is JSONObject -> rawArgs
          is String -> runCatching { JSONObject(rawArgs.ifBlank { "{}" }) }.getOrDefault(JSONObject())
          else -> JSONObject()
        }
    tool.status?.let(status)
    return try {
      tool.run(Args(args.toMap()))
    } catch (e: kotlinx.coroutines.CancellationException) {
      throw e
    } catch (e: Exception) {
      log("tool $name: $e")
      fail("Errore nello strumento: ${e.message ?: e.javaClass.simpleName}")
    }
  }

  /** android.util.Log non esiste nei test JVM. */
  private fun log(msg: String) {
    runCatching { Log.w(TAG, msg) }
  }

  companion object {
    private const val TAG = "LocalBrain"
    private const val MAX_HISTORY = 40
    private val JSON = "application/json".toMediaType()
    private const val NO_VISION_NOTE =
        "The photo was taken but this model cannot see images. Tell the user briefly that vision " +
            "needs a model with image support (e.g. a 'vision' model)."
    private val IMAGE_HINTS = listOf("image", "vision", "multimodal", "image_url")

    /** Tolgo il ragionamento dei modelli "thinking" (<think>...</think>) dal testo da leggere. */
    fun cleanText(s: String): String = s.replace(Regex("(?s)<think>.*?</think>"), "").trim()

    private fun JSONObject.toMap(): Map<String, Any?> =
        keys().asSequence().associateWith { k ->
          when (val v = opt(k)) {
            JSONObject.NULL -> null
            is JSONObject -> v.toMap()
            is JSONArray -> (0 until v.length()).map { v.opt(it) }
            else -> v
          }
        }

    private fun AgentTool.toOpenAi(): JSONObject {
      val props = JSONObject()
      params.forEach { p ->
        props.put(
            p.name,
            JSONObject().put("type", p.type).put("description", p.description).apply {
              p.enum?.let { put("enum", JSONArray(it)) }
            },
        )
      }
      val schema = JSONObject().put("type", "object").put("properties", props)
      val required = params.filter { it.required }.map { it.name }
      if (required.isNotEmpty()) schema.put("required", JSONArray(required))
      return JSONObject()
          .put("type", "function")
          .put("function", JSONObject().put("name", name).put("description", description).put("parameters", schema))
    }
  }
}
