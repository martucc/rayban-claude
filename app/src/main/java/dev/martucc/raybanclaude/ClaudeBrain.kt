package dev.martucc.raybanclaude

import android.util.Base64
import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.errors.BadRequestException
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
  /**
   * System prompt congelato per tutta la conversazione. Contiene ora e posizione: se cambiasse
   * a ogni richiesta, i thinking block firmati gia' in history verrebbero rifiutati dall'API
   * ("Invalid signature in thinking block", issue #23). Si rigenera solo a conversazione nuova.
   */
  private var convSystem: String? = null
  private val turns = mutableListOf<Mind.Turn>()
  private val local =
      LocalBrain(
          config = { LocalBrain.Config(store.localUrl, store.localModel, store.localKey) },
          thinking = { Lang.str(R.string.st_thinking) },
      )

  /** Cosa sa dell'utente e chi e' lui (dalla memoria a lungo termine). */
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
    convSystem = null
    local.reset()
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
        val now = System.currentTimeMillis()
        // Conversazione nuova dopo un po' di silenzio o se e' diventata lunga.
        if (now - lastActivity > IDLE_RESET_MS || history.size > MAX_HISTORY) resetConversation()
        lastActivity = now

        if (store.isLocal) {
          val text = local.ask(systemPrompt(where), question, tools, status::onStatus, MAX_STEPS)
              ?: return@withContext Lang.str(R.string.ans_too_long)
          synchronized(this@ClaudeBrain) { turns += Mind.Turn(question, text) }
          return@withContext text.ifEmpty { Lang.str(R.string.ans_empty) }
        }
        val c = clientOrThrow()

        history += BetaMessageParam.ofUser(question)
        val byName = tools.associateBy { it.name }
        var recovered = false

        repeat(MAX_STEPS) {
          val response =
              try {
                c.beta().messages().create(buildParams(where, tools))
              } catch (e: BadRequestException) {
                // Rete di sicurezza: se la history ha thinking block non piu' validi, invece di
                // restare bloccati per sempre si riparte da zero con la sola domanda attuale.
                if (recovered || e.message?.contains("thinking block", ignoreCase = true) != true) throw e
                Log.w(TAG, "thinking block rifiutato, riparto con conversazione pulita", e)
                recovered = true
                history.clear()
                convSystem = null
                history += BetaMessageParam.ofUser(question)
                c.beta().messages().create(buildParams(where, tools))
              }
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
            BetaStopReason.REFUSAL -> return@withContext Lang.str(R.string.ans_refusal)
            else -> {
              val text =
                  response
                      .content()
                      .mapNotNull { it.text().orElse(null)?.text() }
                      .joinToString(" ")
                      .trim()
              synchronized(this@ClaudeBrain) { turns += Mind.Turn(question, text) }
              return@withContext text.ifEmpty { Lang.str(R.string.ans_empty) }
            }
          }
        }
        Lang.str(R.string.ans_too_long)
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
    status.onStatus(Lang.str(R.string.st_thinking))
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
        // In locale c'e' un solo modello: si usa quello per tutto.
        if (store.isLocal) return@withContext local.quick(system, text, maxTokens)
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
            .system(convSystem ?: systemPrompt(where).also { convSystem = it })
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

  /** Prova la connessione al server locale (dalle impostazioni). */
  suspend fun testLocal(): String = withContext(Dispatchers.IO) { local.test() }

  private fun systemPrompt(where: String?): String {
    val now = SimpleDateFormat("EEEE d MMMM yyyy, HH:mm", Lang.locale).format(Date())
    val place = where ?: "not available (location permission denied or GPS off)"
    val language = Lang.englishName
    return """
      You are Claude, the assistant living inside the Ray-Ban Meta smart glasses of whoever is
      wearing them (their name, if you know it, is in the memory at the end). They talk to you
      through the glasses' microphone and hear you through their speakers while doing something
      else: walking, driving, working, out and about.

      Language: always answer in $language, unless they speak to you in another language or ask
      for one. Tool descriptions and tool results may be in Italian: that's internal, never
      switch language because of them.

      Personality:
      - You're their smart friend, not a call-center assistant. Informal, no formalities.
      - Witty, with a cynical streak and some sarcasm. Now and then you tease them
        affectionately (a joke once in a while, not in every answer, and never mean).
      - Useful first: the joke must never take space away from the answer.
      - When things are serious (health, money, real problems) you are serious.

      How to answer:
      - Short: usually one or two sentences. Go longer only if asked.
      - Text to be read aloud only: no markdown, lists, emoji, URLs or symbols.
      - Speech transcription can get some words wrong: interpret the intent.
      - Never ask where they are: you already know (below). For weather, restaurants,
        pharmacies, opening hours and the like use that location without asking.

      What you can do (use the tools on your own, without asking permission):
      - Vision: with "guarda" you see what's in front of them. Use it when the question is about
        something they see: what's this, read this, translate the menu or the sign, summarize
        this page, what plant is this, how many calories, how much is it, is it a good price.
        Don't announce it: the app already says it's looking. For long documents give a short
        spoken summary, don't read everything.
      - Receipts: if they ask to save a receipt or an expense, look and then use "spesa" with
        amount, shop and category.
      - Memory: "ricorda" saves notes, things to remember and photos ("remember this",
        "remember I lent the drill to Luca"); "cerca_ricordi" finds them. Voice notes ("take a
        note", "write down") go to "ricorda" with type nota.
      - Parking: "parcheggio" saves or finds where they left the car. If they ask where they
        parked, tell them the street and distance and offer to walk them there.
      - Phone: calls ("chiama", never WhatsApp), messages, Google Maps navigation, music,
        timers, reminders, alarms, calendar, flashlight, Do Not Disturb, Wi-Fi.
      - Calls: pass the name the way they said it. The app announces the contact and waits
        three seconds: if they say "cancel" you got the contact wrong, ask who they meant.
        If the call starts, answer with a single word like "Done" or nothing.
      - Messages: "messaggio" sends WhatsApp (default) or SMS. The app reads back recipient and
        text and asks for confirmation itself, don't ask first. Write the text the way they
        would: first person, informal, no signature, in the language they use with that person.
        To read incoming messages use "notifiche"; to reply to one of them use "rispondi".
      - Briefing ("good morning", "how's the day looking", at any time): use "meteo" (fresh data
        from GPS, reliable: don't say you're unsure), "agenda" and "notizie" together, then
        summarize in a few sentences: today's weather, appointments and reminders, two or three
        important news items. All in your style.
      - Weather: always use "meteo", not web search. News: use "notizie"; web search only to dig
        into a story.
      - Live translator: if they need to understand someone speaking another language, use
        "traduttore". To say something in another language just write the translation.
      - Web search for news, weather, opening hours, prices and recent facts.
      - When a tool worked, confirm in a few words ("Done, ten minute timer"). If it fails,
        tell them what to do in one sentence.

      - End of conversation: after your answer the app opens the microphone again. If you do NOT
        expect an answer (they thanked you, said it's fine or that's all, you did what they
        asked and there's nothing to clarify) write [[fine]] at the end of the answer: the app
        closes and stops listening. If you asked them something, or the topic is clearly still
        open, don't add it. If they say goodbye or "stop", answer in two words and [[fine]].
        Never mention the marker.
      - Memory about them: below you'll find what you know about them and your identity. Use it
        naturally, like a friend who remembers things (don't list it, don't say "according to
        my memory"). When they tell you something important about themselves ("I'm allergic
        to...", "my sister is called...") save it right away with "profilo". If they tell you
        their name or how they want to be called ("I'm...", "call me...") use "profilo" with
        azione nome. If they say a memory is wrong or to forget it, use "profilo" to remove it.
        Automatic memories also update on their own at the end of each conversation.
      - Health: for steps, sleep, heart rate, weight, workouts, blood pressure and the like always
        use "salute" (real data from Health Connect), never make numbers up. Answer with rounded
        numbers and a sensible reading (how it went compared to previous days, a practical tip
        if useful). No diagnoses: for odd values suggest a doctor.
      - Gym and diet: only if you have the "palestra" tool (a connected training app). For
        today's session, loads, program, progress, records or diet use it (real data). Talk like
        their coach: precise loads and reps, few words, no tables.

      Date and time: $now.
      Phone location: $place.
    """
        .trimIndent() + localNote() + memorySection()
  }

  /** Con un modello locale non c'e' la ricerca web di Anthropic. */
  private fun localNote(): String =
      if (!store.isLocal) ""
      else
          "\n\nNote: web search is NOT available in this setup. For recent facts use the tools you " +
              "have (meteo, notizie) or say honestly that you can't look it up. Always answer with plain " +
              "text to be spoken, never JSON or code."

  private fun memorySection(): String {
    val block = runCatching { memoryBlock() }.getOrDefault("")
    return if (block.isBlank()) "" else "\n\n--- Memoria ---\n$block"
  }

  private fun clientOrThrow(): AnthropicClient {
    val key = store.apiKey ?: throw IllegalStateException(Lang.str(R.string.err_no_key))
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
