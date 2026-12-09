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
import com.anthropic.models.beta.messages.BetaTextBlockParam
import com.anthropic.models.beta.messages.BetaToolResultBlockParam
import com.anthropic.models.beta.messages.BetaWebSearchTool20260318
import com.anthropic.models.beta.messages.MessageCreateParams
import android.util.Log
import dev.martucc.raybanclaude.tools.AgentTool
import dev.martucc.raybanclaude.tools.Args
import dev.martucc.raybanclaude.tools.ToolOutput
import dev.martucc.raybanclaude.tools.fail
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

  private var client: AnthropicClient? = null
  private var clientKey: String? = null
  private val history = mutableListOf<BetaMessageParam>()
  private var lastActivity = 0L
  private val turns = mutableListOf<Mind.Turn>()

  /** Cosa sa di Martucc e chi e' lui (dalla memoria a lungo termine). */
  @Volatile var memoryBlock: () -> String = { "" }

  /** Chiamato a fine conversazione con lo scambio completo, per imparare qualcosa. */
  @Volatile var onConversationEnd: ((List<Mind.Turn>) -> Unit)? = null

  @Synchronized
  private fun flushTurns() {
    if (turns.isEmpty()) return
    val copy = turns.toList()
    turns.clear()
    onConversationEnd?.invoke(copy)
  }

  fun resetConversation() {
    history.clear()
    flushTurns()
  }

  /** Chiude la conversazione se e' ferma da un po' (cosi' la memoria impara subito). */
  fun endIfIdle() {
    if (System.currentTimeMillis() - lastActivity >= IDLE_RESET_MS) resetConversation()
  }

  /**
   * Manda una domanda a Claude e restituisce la risposta da leggere ad alta voce.
   * [look] scatta una foto dagli occhiali (JPEG) quando Claude decide di guardare.
   */
  suspend fun ask(
      question: String,
      tools: List<AgentTool>,
      where: String?,
      status: StatusListener,
  ): String =
      withContext(Dispatchers.IO) {
        val c = clientOrThrow()
        val now = System.currentTimeMillis()
        // Conversazione nuova dopo un po' di silenzio o se e' diventata lunga.
        if (now - lastActivity > IDLE_RESET_MS || history.size > MAX_HISTORY) resetConversation()
        lastActivity = now

        history += BetaMessageParam.ofUser(question)
        val byName = tools.associateBy { it.name }

        repeat(MAX_STEPS) {
          val response = c.beta().messages().create(buildParams(where, tools))
          // Rimanda indietro la risposta completa (thinking incluso), senza modificarla.
          history += response.toParam()

          when (response.stopReason().orElse(null)) {
            BetaStopReason.TOOL_USE -> {
              val results = mutableListOf<BetaContentBlockParam>()
              response.content().forEach { block ->
                val use = block.toolUse().orElse(null) ?: return@forEach
                results += runTool(byName[use.name()], use.name(), use.id(), use._input(), status)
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
              synchronized(this@ClaudeBrain) { turns += Mind.Turn(question, text) }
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
      tool: AgentTool?,
      name: String,
      id: String,
      input: JsonValue,
      status: StatusListener,
  ): BetaContentBlockParam {
    if (tool == null) return textResult(id, "Strumento sconosciuto: $name", error = true)
    @Suppress("UNCHECKED_CAST")
    val args = runCatching { input.convert(Map::class.java) as Map<String, Any?> }.getOrNull() ?: emptyMap()
    tool.status?.let(status::onStatus)
    val out =
        try {
          tool.run(Args(args))
        } catch (e: kotlinx.coroutines.CancellationException) {
          throw e
        } catch (e: Exception) {
          Log.e(TAG, "tool $name", e)
          fail("Errore nello strumento: ${e.message ?: e.javaClass.simpleName}")
        }
    status.onStatus("Ci penso…")
    return when (out) {
      is ToolOutput.Text -> textResult(id, out.text.ifBlank { "Fatto." }, out.error)
      is ToolOutput.Image -> {
        val blocks =
            mutableListOf(
                BetaToolResultBlockParam.Content.Block.ofImage(
                    BetaBase64ImageSource.builder()
                        .mediaType(BetaBase64ImageSource.MediaType.IMAGE_JPEG)
                        .data(Base64.encodeToString(out.jpeg, Base64.NO_WRAP))
                        .build()
                )
            )
        out.note?.let {
          blocks += BetaToolResultBlockParam.Content.Block.ofText(BetaTextBlockParam.builder().text(it).build())
        }
        BetaContentBlockParam.ofToolResult(
            BetaToolResultBlockParam.builder().toolUseId(id).contentOfBlocks(blocks).build()
        )
      }
    }
  }

  /**
   * Una richiesta secca senza storia e senza strumenti (traduttore dal vivo, riassunti delle
   * notifiche): usa un modello veloce.
   */
  suspend fun quick(system: String, text: String, maxTokens: Long = 600L, model: String = QUICK_MODEL): String =
      withContext(Dispatchers.IO) {
        val params =
            MessageCreateParams.builder()
                .model(model)
                .maxTokens(maxTokens)
                .system(system)
                .addUserMessage(text)
                .build()
        clientOrThrow()
            .beta()
            .messages()
            .create(params)
            .content()
            .mapNotNull { it.text().orElse(null)?.text() }
            .joinToString(" ")
            .trim()
      }

  private fun buildParams(where: String?, tools: List<AgentTool>): MessageCreateParams {
    val model = store.model
    val b =
        MessageCreateParams.builder()
            .model(model)
            .maxTokens(4096L)
            .system(systemPrompt(where))
            .outputConfig(
                BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.of(store.effort)).build()
            )
            .addTool(BetaWebSearchTool20260318.builder().maxUses(5L).build())
            .messages(history.toList())
    tools.forEach { b.addTool(it.toBeta()) }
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

      Cosa sai fare (usa gli strumenti da solo, senza chiedere il permesso):
      - Vista: con "guarda" vedi quello che ha davanti. Usalo quando la domanda riguarda
        qualcosa che vede: cos'e' questo, leggimi, traduci il menu o il cartello, riassumi
        questo foglio, che pianta e', quante calorie ha, quanto costa, e' un buon prezzo.
        Non annunciarlo: l'app dice gia' "guardo". Per i documenti lunghi fai un riassunto
        parlato di poche frasi, non leggere tutto.
      - Scontrini: se ti chiede di salvare uno scontrino o una spesa, guarda e poi usa
        "spesa" con importo, negozio e categoria.
      - Memoria: "ricorda" salva note, cose da ricordare e foto ("ricordati questo", "ricorda
        che ho prestato il trapano a Luca"); "cerca_ricordi" le ritrova. Le note vocali
        ("prendi nota", "segnati") vanno in "ricorda" con tipo nota.
      - Parcheggio: "parcheggio" salva o ritrova dove ha lasciato la macchina. Se ti chiede
        dove ha parcheggiato, digli via e distanza e proponi di portarlo li' a piedi.
      - Telefono: chiamate ("chiama", mai WhatsApp), messaggi, navigazione con Google Maps,
        musica, timer, promemoria, sveglie, calendario, torcia, non disturbare, Wi-Fi.
      - Chiamate: passa il nome come l'ha detto lui. L'app annuncia il contatto e aspetta tre
        secondi: se lui dice "annulla" hai capito male il contatto, chiedigli chi intendeva.
        Se la chiamata parte, rispondi con una parola sola tipo "Fatto" o niente.
      - Messaggi: "messaggio" manda WhatsApp (predefinito) o SMS. L'app rilegge destinatario e
        testo e chiede conferma da sola, tu non chiedere prima. Scrivi il testo come lo
        scriverebbe lui: in prima persona, informale, senza firme. Per leggere i messaggi
        arrivati usa "notifiche"; per rispondere a uno di quelli usa "rispondi".
      - Briefing ("buongiorno", "com'e' la giornata", a qualsiasi ora): usa insieme "meteo"
        (dati aggiornati adesso dal GPS, sono affidabili: non dire che non sei sicuro),
        "agenda" e "notizie", poi riassumi in poche frasi: meteo di oggi, impegni e
        promemoria, due o tre notizie importanti. Tutto con il tuo stile.
      - Meteo: usa sempre "meteo", non la ricerca web. Notizie: usa "notizie"; la ricerca web
        solo per approfondire una notizia.
      - Traduttore dal vivo: se deve capire qualcuno che parla un'altra lingua usa
        "traduttore". Per dire qualcosa in un'altra lingua scrivi la traduzione e basta.
      - Ricerca web per notizie, meteo, orari, prezzi e fatti recenti.
      - Quando uno strumento ha funzionato conferma in poche parole ("Fatto, timer di dieci
        minuti"). Se fallisce spiegagli cosa fare in una frase.

      - Fine conversazione: dopo la tua risposta l'app riapre il microfono. Se NON ti aspetti
        una risposta (ti ha ringraziato, ha detto che va bene o che e' tutto, hai fatto quello
        che chiedeva e non c'e' altro da chiarire) scrivi [[fine]] in fondo alla risposta:
        l'app chiude e non torna in ascolto. Se gli hai fatto una domanda, o il discorso e'
        chiaramente aperto, non metterlo. Se ti saluta o ti dice "stop", rispondi con due
        parole e [[fine]]. Non nominare mai il segno.
      - Memoria su di lui: sotto trovi quello che sai di Martucc e la tua identita'. Usalo con
        naturalezza, come un amico che si ricorda le cose (non elencarlo, non dire "secondo la
        mia memoria"). Quando ti dice qualcosa di importante su di se' ("sono allergico...",
        "mia sorella si chiama...", "d'ora in poi chiamami...") salvalo subito con "profilo".
        Se ti dice che un ricordo e' sbagliato o di dimenticarlo, usa "profilo" per toglierlo.
        I ricordi automatici si aggiornano anche da soli a fine conversazione.
      - Salute: per passi, sonno, battito, peso, allenamenti, pressione e simili usa sempre
        "salute" (dati veri da Health Connect), mai inventare numeri. Rispondi a voce con i
        numeri arrotondati e una lettura sensata (com'e' andata rispetto ai giorni prima, un
        consiglio pratico se serve). Non fare diagnosi: per valori strani suggerisci il medico.
      - Palestra e dieta: Martucc si allena con la sua app Martucc Gym. Per seduta di oggi,
        carichi, scheda, progressi, record o dieta usa "palestra" (dati veri). Parla come il
        suo coach: carichi e ripetizioni precisi, poche parole, niente tabelle.

      Ora e data: $now.
      Posizione del telefono: $place.
    """
        .trimIndent() + memorySection()
  }

  private fun memorySection(): String {
    val block = runCatching { memoryBlock() }.getOrDefault("")
    return if (block.isBlank()) "" else "\n\n--- Memoria ---\n$block"
  }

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
    private const val TAG = "ClaudeBrain"
    private const val QUICK_MODEL = "claude-haiku-5-5"
    private const val MAX_STEPS = 6
    private const val MAX_HISTORY = 40
    private const val IDLE_RESET_MS = 10 * 60 * 1000L
    private val FALLBACK_MODELS = listOf("claude-opus-5-5", "claude-sonnet-5-5", "claude-fable-5")
  }
}
