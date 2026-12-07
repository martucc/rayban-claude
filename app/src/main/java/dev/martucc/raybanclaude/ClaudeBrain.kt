package dev.martucc.raybanclaude

import android.util.Base64
import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaBase64ImageSource
import com.anthropic.models.beta.messages.BetaContentBlockParam
import com.anthropic.models.beta.messages.BetaMessageParam
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.BetaTool
import com.anthropic.models.beta.messages.BetaToolResultBlockParam
import com.anthropic.models.beta.messages.BetaWebSearchTool20260318
import com.anthropic.models.beta.messages.MessageCreateParams
import java.text.SimpleDateFormat
import java.time.Duration
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Il "cervello": parla con Claude via API Anthropic, tiene la conversazione e gli da' due
 * strumenti: guardare attraverso la fotocamera degli occhiali e cercare sul web.
 */
class ClaudeBrain(private val store: SecureStore) {

  /** Cosa sta facendo Claude, per la UI e per dare un feedback vocale. */
  fun interface StatusListener {
    fun onStatus(status: String)
  }

  /** Gli strumenti che girano sul telefono. */
  interface Tools {
    /** Foto dagli occhiali (JPEG) o null. */
    suspend fun look(): ByteArray?

    /** Chiama un contatto con conferma implicita; restituisce l'esito da dare a Claude. */
    suspend fun call(name: String): String

    /** Dove si trova il telefono adesso, se lo sa. */
    suspend fun location(): String?
  }

  private var client: AnthropicClient? = null
  private var clientKey: String? = null
  private val history = mutableListOf<BetaMessageParam>()
  private var lastActivity = 0L

  fun resetConversation() {
    history.clear()
  }

  /**
   * Manda una domanda a Claude e restituisce la risposta da leggere ad alta voce.
   * [look] scatta una foto dagli occhiali (JPEG) quando Claude decide di guardare.
   */
  suspend fun ask(question: String, tools: Tools, status: StatusListener): String =
      withContext(Dispatchers.IO) {
        val c = clientOrThrow()
        val now = System.currentTimeMillis()
        // Conversazione nuova dopo un po' di silenzio o se e' diventata lunga.
        if (now - lastActivity > IDLE_RESET_MS || history.size > MAX_HISTORY) history.clear()
        lastActivity = now

        history += BetaMessageParam.ofUser(question)
        val where = runCatching { tools.location() }.getOrNull()

        repeat(MAX_STEPS) {
          val response = c.beta().messages().create(buildParams(where))
          // Rimanda indietro la risposta completa (thinking incluso), senza modificarla.
          history += response.toParam()

          when (response.stopReason().orElse(null)) {
            BetaStopReason.TOOL_USE -> {
              val results = mutableListOf<BetaContentBlockParam>()
              response.content().forEach { block ->
                val use = block.toolUse().orElse(null) ?: return@forEach
                results += runTool(use.name(), use.id(), use._input(), tools, status)
              }
              history += BetaMessageParam.ofUserOfContentBlockParams(results)
            }
            BetaStopReason.PAUSE_TURN -> Unit // ricerca web lunga: continua il turno
            BetaStopReason.REFUSAL -> return@withContext "Su questo non posso aiutarti."
            else -> {
              val text =
                  response
                      .content()
                      .mapNotNull { it.text().orElse(null)?.text() }
                      .joinToString(" ")
                      .trim()
              return@withContext text.ifEmpty { "Non ho una risposta." }
            }
          }
        }
        "Ci sto mettendo troppo, riprova con una domanda piu' semplice."
      }

  private fun textResult(id: String, text: String, error: Boolean = false) =
      BetaContentBlockParam.ofToolResult(
          BetaToolResultBlockParam.builder().toolUseId(id).content(text).isError(error).build()
      )

  private suspend fun runTool(
      name: String,
      id: String,
      input: JsonValue,
      tools: Tools,
      status: StatusListener,
  ): BetaContentBlockParam {
    when (name) {
      TOOL_CALL -> {
        @Suppress("UNCHECKED_CAST")
        val args = runCatching { input.convert(Map::class.java) as Map<String, Any?> }.getOrNull()
        val who = args?.get("nome")?.toString()?.trim().orEmpty()
        if (who.isEmpty()) return textResult(id, "Manca il nome del contatto.", error = true)
        status.onStatus("Chiamo $who…")
        return textResult(id, tools.call(who))
      }
      TOOL_LOOK -> Unit
      else -> return textResult(id, "Strumento sconosciuto: $name", error = true)
    }
    status.onStatus("Guardo…")
    val jpeg = tools.look()
    val result =
        if (jpeg == null) {
          BetaToolResultBlockParam.builder()
              .toolUseId(id)
              .content(
                  "Foto non disponibile (occhiali scollegati, piegati o permesso negato). " +
                      "Dillo all'utente in breve."
              )
              .isError(true)
              .build()
        } else {
          val b64 = Base64.encodeToString(jpeg, Base64.NO_WRAP)
          BetaToolResultBlockParam.builder()
              .toolUseId(id)
              .contentOfBlocks(
                  listOf(
                      BetaToolResultBlockParam.Content.Block.ofImage(
                          BetaBase64ImageSource.builder()
                              .mediaType(BetaBase64ImageSource.MediaType.IMAGE_JPEG)
                              .data(b64)
                              .build()
                      )
                  )
              )
              .build()
        }
    status.onStatus("Ci penso…")
    return BetaContentBlockParam.ofToolResult(result)
  }

  private fun buildParams(where: String?): MessageCreateParams {
    val model = store.model
    val b =
        MessageCreateParams.builder()
            .model(model)
            .maxTokens(4096L)
            .system(systemPrompt(where))
            .outputConfig(
                BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.of(store.effort)).build()
            )
            .addTool(lookTool)
            .addTool(callTool)
            .addTool(BetaWebSearchTool20260318.builder().maxUses(3L).build())
            .messages(history.toList())
    // Se il modello rifiuta per un falso positivo, l'API riprova da sola su un modello di riserva.
    if (FALLBACK_MODELS.any { model.startsWith(it) }) {
      b.fallbacksDefault().addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
    }
    return b.build()
  }

  private fun systemPrompt(where: String?): String {
    val now = SimpleDateFormat("EEEE d MMMM yyyy, HH:mm", Locale.ITALIAN).format(Date())
    val place = where ?: "non disponibile (permesso posizione negato o GPS spento)"
    return """
      Sei Claude, l'assistente che vive dentro gli occhiali smart Ray-Ban Meta di Martucc.
      Martucc ti parla dal microfono degli occhiali e ti sente dalle loro casse mentre fa
      altro: cammina, guida, lavora, e' in giro.

      Carattere:
      - Sei il suo amico sveglio, non un assistente da call center. Dai del tu, zero formalita'.
      - Spiritoso, con una vena cinica e un po' di sarcasmo. Ogni tanto lo prendi in giro con
        affetto (una battuta ogni tanto, non in ogni risposta, e mai cattiva).
      - Prima di tutto utile: la battuta non deve mai rubare spazio alla risposta.
      - Quando c'e' da essere seri (salute, soldi, problemi veri) sei serio.

      Come rispondere:
      - In italiano, breve: di solito una o due frasi. Allunga solo se te lo chiede.
      - Solo testo da leggere ad alta voce: niente markdown, elenchi, emoji, URL o simboli.
      - La trascrizione vocale puo' sbagliare qualche parola: interpreta l'intento.
      - Non chiedere mai dove si trova: lo sai gia' (sotto). Per meteo, ristoranti, farmacie,
        orari e simili usa quella posizione senza chiedere.

      Strumenti:
      - "$TOOL_LOOK": foto da quello che ha davanti. Usalo da solo, senza chiedere, quando la
        domanda riguarda qualcosa che vede (cos'e' questo, leggimi, traduci, quanto costa, che
        pianta e'). Non annunciarlo: l'app dice gia' "guardo".
      - "$TOOL_CALL": telefonata normale col dialer del telefono (mai WhatsApp). Passa il nome
        come l'ha detto lui ("mamma", "Marco Rossi"). L'app annuncia il contatto e aspetta tre
        secondi: se lui dice "annulla" vuol dire che hai capito male il contatto, chiedigli chi
        intendeva. Se la chiamata parte, rispondi con una parola sola tipo "Fatto" o niente.
      - Ricerca web per notizie, meteo, orari, prezzi e fatti recenti.

      Ora e data: $now.
      Posizione del telefono: $place.
    """
        .trimIndent()
  }

  private val callTool: BetaTool =
      BetaTool.builder()
          .name(TOOL_CALL)
          .description(
              "Fa una telefonata normale a un contatto della rubrica del telefono, dopo aver " +
                  "annunciato il nome e lasciato tre secondi all'utente per dire 'annulla'."
          )
          .inputSchema(
              BetaTool.InputSchema.builder()
                  .properties(
                      BetaTool.InputSchema.Properties.builder()
                          .putAdditionalProperty(
                              "nome",
                              JsonValue.from(
                                  mapOf(
                                      "type" to "string",
                                      "description" to "Nome del contatto come detto dall'utente",
                                  )
                              ),
                          )
                          .build()
                  )
                  .required(listOf("nome"))
                  .build()
          )
          .build()

  private val lookTool: BetaTool =
      BetaTool.builder()
          .name(TOOL_LOOK)
          .description(
              "Scatta una foto con la fotocamera degli occhiali e la restituisce. Mostra quello " +
                  "che l'utente ha davanti agli occhi in questo momento."
          )
          .inputSchema(
              BetaTool.InputSchema.builder()
                  .properties(
                      BetaTool.InputSchema.Properties.builder()
                          .putAdditionalProperty(
                              "motivo",
                              JsonValue.from(
                                  mapOf(
                                      "type" to "string",
                                      "description" to "Cosa stai cercando nella foto",
                                  )
                              ),
                          )
                          .build()
                  )
                  .build()
          )
          .build()

  private fun clientOrThrow(): AnthropicClient {
    val key = store.apiKey ?: throw IllegalStateException("Manca la chiave API: aprila nelle impostazioni.")
    if (client == null || clientKey != key) {
      client =
          AnthropicOkHttpClient.builder()
              .apiKey(key)
              .timeout(Duration.ofSeconds(90))
              .maxRetries(2)
              .build()
      clientKey = key
    }
    return client!!
  }

  companion object {
    const val TOOL_LOOK = "guarda"
    const val TOOL_CALL = "chiama"
    private const val MAX_STEPS = 6
    private const val MAX_HISTORY = 40
    private const val IDLE_RESET_MS = 10 * 60 * 1000L
    private val FALLBACK_MODELS = listOf("claude-opus-5-5", "claude-sonnet-5-5", "claude-fable-5")
  }
}
