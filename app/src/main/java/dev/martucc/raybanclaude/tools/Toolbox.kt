package dev.martucc.raybanclaude.tools

import dev.martucc.raybanclaude.R
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import dev.martucc.raybanclaude.AppLauncher
import dev.martucc.raybanclaude.DeviceControls
import dev.martucc.raybanclaude.LocationHelper
import dev.martucc.raybanclaude.MemoryStore
import dev.martucc.raybanclaude.NotificationWatcher
import dev.martucc.raybanclaude.PhoneActions
import dev.martucc.raybanclaude.Reminders
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Quello che gli strumenti chiedono all'assistente: voce, ascolto, fotocamera. */
interface VoiceUi {
  suspend fun say(text: String)

  /** Ascolta una frase (null se silenzio o timeout). */
  suspend fun listen(timeoutMs: Long, language: String = dev.martucc.raybanclaude.Lang.speechTag): String?

  /** Foto JPEG dagli occhiali, o null. */
  suspend fun look(): ByteArray?

  /** Una telefonata e' partita: la conversazione si chiude. */
  fun callStarted()

  /** Dopo questa risposta parte il traduttore dal vivo. */
  fun startTranslator(languageTag: String, languageName: String)
}

/** Tutti gli strumenti che Claude puo' usare sul telefono. */
class Toolbox(
    context: Context,
    private val voice: VoiceUi,
    private val phone: PhoneActions,
    private val location: LocationHelper,
    private val memory: MemoryStore,
    private val reminders: Reminders,
    private val profile: dev.martucc.raybanclaude.Profile,
) {
  private val ctx = context.applicationContext
  private val device = DeviceControls(ctx)
  private val launcher = AppLauncher(ctx)
  private val places = ctx.getSharedPreferences("places", Context.MODE_PRIVATE)
  private val info = dev.martucc.raybanclaude.InfoSources()

  fun all(): List<AgentTool> =
      listOf(
          look,
          call,
          message,
          notifications,
          reply,
          navigate,
          savePlace,
          parking,
          music,
          timer,
          reminder,
          listReminders,
          cancelReminder,
          alarm,
          calendarAdd,
          agenda,
          torch,
          dnd,
          wifi,
          remember,
          searchMemories,
          profileTool,
          expense,
          expensesSummary,
          translator,
          weather,
          news,
          health,
      ) +
          // Integrazione opzionale: compare solo se l'app di palestra compatibile e' installata.
          listOfNotNull(gym.takeIf { gymApp.installed })

  // ---------------------------------------------------------------- Meteo e notizie

  private val weather =
      AgentTool(
          "meteo",
          "Meteo aggiornato in tempo reale (ora, prossime ore, oggi, domani, dopodomani) da Open-Meteo. " +
              "Senza 'luogo' usa la posizione GPS del telefono. Preferiscilo sempre alla ricerca web per il meteo.",
          listOf(str("luogo", "Citta' o indirizzo, solo se diverso da dove si trova")),
          status = "Guardo il meteo…",
      ) { a ->
        val where = a.str("luogo")
        val (lat, lon, label) =
            if (where != null) {
              val c = location.forward(where) ?: return@AgentTool fail("Non trovo \"$where\".")
              Triple(c.first, c.second, where)
            } else {
              val here = location.current() ?: return@AgentTool fail("Posizione del telefono non disponibile.")
              Triple(here.lat, here.lon, here.city ?: here.address)
            }
        ok(info.weather(lat, lon, label))
      }

  private val news =
      AgentTool(
          "notizie",
          "Titoli delle notizie di oggi da ANSA e Google News Italia. Con 'argomento' cerca le notizie " +
              "degli ultimi due giorni su quel tema. Preferiscilo alla ricerca web per le notizie.",
          listOf(str("argomento", "Tema, es. calcio, Ravenna, tecnologia (vuoto = prima pagina)"), int("quante", "Quante, predefinito 8")),
          status = "Leggo le notizie…",
      ) { a ->
        ok(info.news(a.str("argomento"), (a.int("quante") ?: 8).coerceIn(1, 15)))
      }

  // ---------------------------------------------------------------- Vista

  private val look =
      AgentTool(
          "guarda",
          "Scatta una foto con la fotocamera degli occhiali: mostra quello che l'utente ha davanti " +
              "in questo momento (testi, menu, cartelli, oggetti, piante, prodotti, scontrini).",
          listOf(str("motivo", "Cosa stai cercando nella foto")),
          status = "Guardo…",
      ) {
        val jpeg = voice.look()
        if (jpeg == null) {
          fail("Foto non disponibile (occhiali scollegati, piegati o permesso negato). Diglielo in breve.")
        } else {
          ToolOutput.Image(jpeg)
        }
      }

  // ---------------------------------------------------------------- Chiamate e messaggi

  private val call =
      AgentTool(
          "chiama",
          "Telefonata normale col dialer del telefono (mai WhatsApp) a un contatto della rubrica. " +
              "L'app annuncia il nome e aspetta tre secondi: se l'utente dice 'annulla' non chiama.",
          listOf(str("nome", "Nome del contatto come detto dall'utente", required = true)),
      ) { a ->
        val who = a.str("nome") ?: return@AgentTool fail("Manca il nome del contatto.")
        ok(callWithCountdown(who))
      }

  private suspend fun callWithCountdown(name: String): String {
    if (!phone.canCall()) return "Permessi rubrica/telefono non concessi: digli di aprire l'app e consentirli."
    val contact = phone.findContact(name) ?: return "Nessun contatto trovato per \"$name\"."
    voice.say(dev.martucc.raybanclaude.Lang.str(R.string.say_calling, contact.name))
    val heard = voice.listen(CALL_COUNTDOWN_MS)
    if (heard != null && words(heard).any { it in dev.martucc.raybanclaude.Phrases.cancel }) {
      return "L'utente ha detto \"annulla\": ${contact.name} era il contatto sbagliato. Chiedigli chi intendeva."
    }
    voice.callStarted()
    phone.placeCall(contact.number)
    return "Chiamata a ${contact.name} avviata."
  }

  private val message =
      AgentTool(
          "messaggio",
          "Manda un messaggio a un contatto della rubrica, su WhatsApp (predefinito) o SMS. L'app " +
              "rilegge destinatario e testo e lo manda solo se l'utente conferma a voce.",
          listOf(
              str("nome", "Destinatario come detto dall'utente", required = true),
              str("testo", "Testo del messaggio, scritto come lo scriverebbe lui", required = true),
              str("app", "Dove mandarlo", enum = listOf("whatsapp", "sms")),
          ),
      ) { a ->
        val who = a.str("nome") ?: return@AgentTool fail("Manca il destinatario.")
        val text = a.str("testo") ?: return@AgentTool fail("Manca il testo.")
        val app = a.str("app") ?: "whatsapp"
        if (!phone.canCall()) return@AgentTool fail("Permesso rubrica non concesso.")
        val contact = phone.findContact(who) ?: return@AgentTool fail("Nessun contatto trovato per \"$who\".")
        val prompt =
            if (app == "sms") dev.martucc.raybanclaude.Lang.str(R.string.confirm_sms, contact.name, text)
            else dev.martucc.raybanclaude.Lang.str(R.string.confirm_whatsapp, contact.name, text)
        if (!confirm(prompt)) {
          return@AgentTool ok("L'utente non ha confermato: messaggio NON inviato. Chiedigli cosa cambiare.")
        }
        ok(sendMessage(contact, text, app))
      }

  private fun sendMessage(contact: PhoneActions.Contact, text: String, app: String): String {
    if (app == "sms") {
      if (!device.canSms()) return "Permesso SMS non concesso: digli di consentirlo nell'app."
      device.sendSms(contact.number, text)
      return "SMS inviato a ${contact.name}."
    }
    // Se c'e' una notifica WhatsApp di quella persona, rispondo da li': nessuna app da aprire.
    val first = contact.name.lowercase().split(" ").first()
    NotificationWatcher.recent()
        .lastOrNull { it.pkg.startsWith("com.whatsapp") && it.reply != null && it.sender.lowercase().contains(first) }
        ?.let { if (NotificationWatcher.reply(ctx, it, text)) return "Inviato su WhatsApp a ${contact.name}." }
    val digits = contact.number.filter { it.isDigit() || it == '+' }.let { if (it.startsWith("+")) it.drop(1) else if (it.startsWith("00")) it.drop(2) else "39$it" }
    val intent =
        Intent(Intent.ACTION_VIEW, Uri.parse("https://api.whatsapp.com/send?phone=$digits&text=" + Uri.encode(text)))
            .setPackage("com.whatsapp")
    val r = launcher.launch(intent, "Messaggio WhatsApp per ${contact.name}")
    return when (r) {
      AppLauncher.Result.OPENED ->
          "WhatsApp aperto con il messaggio gia' scritto: deve solo premere invia sul telefono (WhatsApp non " +
              "permette l'invio automatico a chat che non hanno scritto di recente)."
      else -> launcher.describe(r, "Messaggio WhatsApp")
    }
  }

  private val notifications =
      AgentTool(
          "notifiche",
          "Legge gli ultimi messaggi arrivati sul telefono (WhatsApp, Telegram, SMS...).",
          listOf(int("quanti", "Quanti messaggi, predefinito 8")),
      ) { a ->
        if (!NotificationWatcher.isEnabled(ctx)) {
          return@AgentTool fail("Accesso alle notifiche non attivo: digli di attivarlo dall'app Claude Glasses.")
        }
        val list = NotificationWatcher.recent().takeLast(a.int("quanti") ?: 8)
        if (list.isEmpty()) return@AgentTool ok("Nessun messaggio nuovo.")
        ok(
            list.mapIndexed { i, m ->
                  "${i + 1}. ${m.app}, da ${m.sender}, ${ago(m.time)}: ${m.text.take(400)}" +
                      if (m.reply == null) " (non si puo' rispondere da qui)" else ""
                }
                .joinToString("\n")
        )
      }

  private val reply =
      AgentTool(
          "rispondi",
          "Risponde a un messaggio arrivato (dalla lista di 'notifiche' o l'ultimo letto ad alta voce), " +
              "usando il tasto Rispondi della notifica. L'app chiede conferma a voce.",
          listOf(
              str("mittente", "Nome di chi ha scritto (vuoto = l'ultimo messaggio)"),
              str("testo", "Testo della risposta", required = true),
          ),
      ) { a ->
        val text = a.str("testo") ?: return@AgentTool fail("Manca il testo.")
        val who = a.str("mittente")?.lowercase()
        val all = NotificationWatcher.recent().filter { it.reply != null }
        val target =
            (if (who == null) all.lastOrNull()
            else all.lastOrNull { it.sender.lowercase().contains(who) || who.contains(it.sender.lowercase()) })
                ?: return@AgentTool fail("Non trovo un messaggio a cui rispondere da quella persona.")
        if (!confirm(dev.martucc.raybanclaude.Lang.str(R.string.confirm_reply, target.sender, text))) {
          return@AgentTool ok("Non confermato: risposta NON inviata.")
        }
        if (NotificationWatcher.reply(ctx, target, text)) ok("Risposta inviata a ${target.sender}.")
        else fail("La notifica non c'e' piu', non riesco a rispondere da qui.")
      }

  // ---------------------------------------------------------------- Navigazione e luoghi

  private val navigate =
      AgentTool(
          "naviga",
          "Avvia la navigazione di Google Maps verso una destinazione. Per 'casa', 'lavoro' o altri " +
              "luoghi salvati passa quel nome; per la macchina parcheggiata passa 'macchina'.",
          listOf(
              str("destinazione", "Indirizzo, luogo o nome salvato", required = true),
              str("mezzo", "Come ci va", enum = listOf("auto", "piedi", "bici", "mezzi")),
          ),
      ) { a ->
        val dest = a.str("destinazione") ?: return@AgentTool fail("Manca la destinazione.")
        val mode =
            when (a.str("mezzo")) {
              "piedi" -> "w"
              "bici" -> "b"
              "mezzi" -> "r"
              else -> "d"
            }
        val key = dest.lowercase().trim()
        val q =
            when {
              key in setOf("macchina", "auto", "parcheggio", "la macchina") ->
                  memory.lastParking()?.let { "${it.lat},${it.lon}" }
                      ?: return@AgentTool fail("Non ho nessun parcheggio salvato.")
              places.contains(key) -> places.getString(key, null)!!.substringBefore('|')
              else -> dest
            }
        val intent =
            Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(q) + "&mode=$mode"))
                .setPackage("com.google.android.apps.maps")
        val r = launcher.launch(intent, "Navigazione verso $dest")
        ok(launcher.describe(r, "Navigazione verso $dest"))
      }

  private val savePlace =
      AgentTool(
          "salva_luogo",
          "Salva la posizione attuale (o un indirizzo) con un nome, es. 'casa', 'lavoro', 'palestra', " +
              "cosi' poi puo' dire 'portami a casa'.",
          listOf(
              str("nome", "Nome del luogo", required = true),
              str("indirizzo", "Indirizzo, se non e' la posizione attuale"),
          ),
      ) { a ->
        val name = a.str("nome")?.lowercase() ?: return@AgentTool fail("Manca il nome.")
        val addr = a.str("indirizzo")
        val coords =
            if (addr != null) location.forward(addr) else location.current()?.let { it.lat to it.lon }
        coords ?: return@AgentTool fail("Non riesco a trovare la posizione.")
        val label = addr ?: location.reverse(coords.first, coords.second) ?: "posizione attuale"
        places.edit().putString(name, "${coords.first},${coords.second}|$label").apply()
        ok("Salvato \"$name\": $label.")
      }

  private val parking =
      AgentTool(
          "parcheggio",
          "Salva dove ha parcheggiato la macchina (posizione attuale, con nota e foto opzionali) " +
              "oppure dice dove si trova l'ultimo parcheggio (anche quello mandato da un'app di guida compatibile, se ne usa una).",
          listOf(
              str("azione", "salva o dove", required = true, enum = listOf("salva", "dove")),
              str("nota", "Dettagli utili: piano, colonna, via"),
              bool("foto", "Scatta anche una foto con gli occhiali"),
          ),
      ) { a ->
        if (a.str("azione") == "salva") {
          val here = location.current() ?: return@AgentTool fail("Non ho la posizione del telefono.")
          val photo = if (a.bool("foto") == true) voice.look()?.let(::savePhoto) else null
          memory.addParking(
              MemoryStore.Parking(System.currentTimeMillis(), here.lat, here.lon, here.address, a.str("nota"), "voce", photo)
          )
          ok("Parcheggio salvato: ${here.address ?: "posizione attuale"}.")
        } else {
          val p = memory.lastParking() ?: return@AgentTool ok("Nessun parcheggio salvato.")
          val where = p.place ?: location.reverse(p.lat, p.lon) ?: "posizione sconosciuta"
          val here = location.current()
          val dist =
              here?.let { LocationHelper.spokenDistance(LocationHelper.distanceM(it.lat, it.lon, p.lat, p.lon)) }
          val source = if (p.source == "martucc-drive") "registrato in automatico dall'app di guida" else "salvato a voce"
          ok(
              "Ultimo parcheggio ($source) ${ago(p.time)}: $where" +
                  (dist?.let { ", $it da qui" } ?: "") +
                  (p.note?.let { ". Nota: $it" } ?: "") +
                  ". Per portarlo li' usa naviga con destinazione 'macchina' e mezzo piedi."
          )
        }
      }

  // ---------------------------------------------------------------- Musica

  private val music =
      AgentTool(
          "musica",
          "Controlla la musica (Spotify o l'app che sta suonando): play, pausa, avanti, indietro, " +
              "volume, oppure fa partire un brano/artista/playlist su Spotify.",
          listOf(
              str(
                  "azione",
                  "Cosa fare",
                  required = true,
                  enum = listOf("play", "pausa", "avanti", "indietro", "volume_su", "volume_giu", "volume", "cerca"),
              ),
              str("cosa", "Per 'cerca': brano, artista, album o playlist"),
              int("volume", "Per 'volume': percentuale 0-100"),
          ),
      ) { a ->
        when (a.str("azione")) {
          "play" -> device.mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
          "pausa" -> device.mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE)
          "avanti" -> device.mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
          "indietro" -> device.mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
          "volume_su" -> device.adjustVolume(up = true)
          "volume_giu" -> device.adjustVolume(up = false)
          "volume" -> device.setVolumePercent(a.int("volume") ?: 50)
          "cerca" -> {
            val what = a.str("cosa") ?: return@AgentTool fail("Cosa devo cercare?")
            val intent =
                Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
                    .setPackage("com.spotify.music")
                    .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                    .putExtra("query", what)
            val r = launcher.launch(intent, "Spotify: $what")
            return@AgentTool ok(launcher.describe(r, "Spotify \"$what\""))
          }
          else -> return@AgentTool fail("Azione sconosciuta.")
        }
        ok("Fatto. Volume musica ${device.volumePercent()}%.")
      }

  // ---------------------------------------------------------------- Tempo

  private val timer =
      AgentTool(
          "timer",
          "Fa partire un timer: allo scadere suona sul telefono e lo dice negli occhiali.",
          listOf(
              int("minuti", "Minuti"),
              int("secondi", "Secondi"),
              str("nome", "Per cosa, es. pasta"),
          ),
      ) { a ->
        val ms = (a.int("minuti") ?: 0) * 60_000L + (a.int("secondi") ?: 0) * 1_000L
        if (ms <= 0) return@AgentTool fail("Durata mancante.")
        val item = reminders.add(System.currentTimeMillis() + ms, a.str("nome") ?: "timer", timer = true)
        ok("Timer impostato, scade ${DeviceControls.spokenTime(item.at)}.")
      }

  private val reminder =
      AgentTool(
          "promemoria",
          "Crea un promemoria: all'ora stabilita suona sul telefono e Claude lo dice negli occhiali. " +
              "Usa 'quando' (ora locale AAAA-MM-GGTHH:MM) oppure 'tra_minuti'.",
          listOf(
              str("testo", "Cosa ricordare", required = true),
              str("quando", "Data e ora locale, es. 2026-12-07T18:30"),
              int("tra_minuti", "In alternativa: fra quanti minuti"),
          ),
      ) { a ->
        val text = a.str("testo") ?: return@AgentTool fail("Manca il testo.")
        val at =
            a.int("tra_minuti")?.let { System.currentTimeMillis() + it * 60_000L }
                ?: DeviceControls.parseLocal(a.str("quando"))
                ?: return@AgentTool fail("Manca l'ora.")
        if (at < System.currentTimeMillis()) return@AgentTool fail("Quell'ora e' gia' passata.")
        reminders.add(at, text, timer = false)
        ok("Promemoria salvato per ${DeviceControls.spokenTime(at)}.")
      }

  private val listReminders =
      AgentTool("lista_promemoria", "Elenca timer e promemoria attivi.") {
        val l = reminders.list()
        ok(if (l.isEmpty()) "Nessun timer o promemoria attivo." else l.joinToString("\n") { Reminders.describe(it) })
      }

  private val cancelReminder =
      AgentTool(
          "annulla_promemoria",
          "Annulla un timer o promemoria (per parola chiave; vuoto = il prossimo).",
          listOf(str("cosa", "Parola chiave")),
      ) { a ->
        val gone = reminders.cancel(a.str("cosa"))
        ok(if (gone.isEmpty()) "Non c'era niente da annullare." else "Annullato: " + gone.joinToString { it.text })
      }

  private val alarm =
      AgentTool(
          "sveglia",
          "Imposta una sveglia nell'app Orologio del telefono.",
          listOf(
              int("ora", "Ora 0-23", required = true),
              int("minuti", "Minuti 0-59"),
              str("etichetta", "Etichetta"),
          ),
      ) { a ->
        val h = a.int("ora") ?: return@AgentTool fail("Manca l'ora.")
        val m = a.int("minuti") ?: 0
        val intent =
            Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, h)
                .putExtra(AlarmClock.EXTRA_MINUTES, m)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                .apply { a.str("etichetta")?.let { putExtra(AlarmClock.EXTRA_MESSAGE, it) } }
        val r = launcher.launch(intent, "Sveglia alle %d:%02d".format(h, m))
        ok(launcher.describe(r, "Sveglia alle %d:%02d".format(h, m)))
      }

  private val calendarAdd =
      AgentTool(
          "evento",
          "Aggiunge un evento al calendario del telefono (con avviso 15 minuti prima).",
          listOf(
              str("titolo", "Titolo", required = true),
              str("inizio", "Data e ora locale AAAA-MM-GGTHH:MM", required = true),
              int("durata_minuti", "Durata, predefinito 60"),
              str("luogo", "Luogo"),
          ),
      ) { a ->
        val title = a.str("titolo") ?: return@AgentTool fail("Manca il titolo.")
        val begin = DeviceControls.parseLocal(a.str("inizio")) ?: return@AgentTool fail("Data non valida.")
        if (!device.canWriteCalendar()) return@AgentTool fail("Permesso calendario non concesso: digli di consentirlo nell'app.")
        if (device.addEvent(title, begin, a.int("durata_minuti") ?: 60, a.str("luogo"))) {
          ok("Evento \"$title\" aggiunto per ${DeviceControls.spokenTime(begin)}.")
        } else fail("Non trovo un calendario su cui scrivere.")
      }

  private val agenda =
      AgentTool(
          "agenda",
          "Legge gli impegni del calendario e i promemoria. Utile per il briefing del mattino.",
          listOf(
              int("giorni", "Quanti giorni guardare, predefinito 1 (oggi)"),
              bool("da_domani", "Parti da domani invece che da oggi"),
          ),
      ) { a ->
        if (!device.canReadCalendar()) return@AgentTool fail("Permesso calendario non concesso.")
        val cal = Calendar.getInstance()
        if (a.bool("da_domani") == true) cal.add(Calendar.DAY_OF_YEAR, 1)
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        val from = cal.timeInMillis
        val to = from + (a.int("giorni") ?: 1).coerceIn(1, 14) * 86_400_000L
        val df = SimpleDateFormat("EEE d MMM HH:mm", Locale.ITALIAN)
        val events = device.events(from, to)
        val rem = reminders.list().filter { it.at in from..to }
        val lines =
            events.map { e ->
              (if (e.allDay) "tutto il giorno" else df.format(Date(e.begin))) + ": " + e.title +
                  (e.location?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "")
            } + rem.map { "promemoria " + df.format(Date(it.at)) + ": " + it.text }
        ok(if (lines.isEmpty()) "Agenda vuota in quel periodo." else lines.joinToString("\n"))
      }

  // ---------------------------------------------------------------- Impostazioni rapide

  private val torch =
      AgentTool("torcia", "Accende o spegne la torcia del telefono.", listOf(bool("accesa", "true per accendere", required = true))) { a ->
        val on = a.bool("accesa") ?: true
        if (device.torch(on)) ok(if (on) "Torcia accesa." else "Torcia spenta.") else fail("Torcia non disponibile.")
      }

  private val dnd =
      AgentTool(
          "non_disturbare",
          "Attiva o disattiva la modalita' Non disturbare.",
          listOf(bool("attivo", "true per attivare", required = true)),
      ) { a ->
        val on = a.bool("attivo") ?: true
        if (!device.canDnd()) {
          launcher.launch(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS), "Consenti Non disturbare a Claude Glasses")
          return@AgentTool fail("Serve il permesso Non disturbare: ho aperto (o notificato) l'impostazione da attivare una volta.")
        }
        device.dnd(on)
        ok(if (on) "Non disturbare attivo." else "Non disturbare disattivato.")
      }

  private val wifi =
      AgentTool(
          "wifi",
          "Apre il pannello Wi-Fi del telefono (Android non permette alle app di accenderlo o spegnerlo da sole).",
      ) {
        val r = launcher.launch(Intent(Settings.Panel.ACTION_WIFI), "Pannello Wi-Fi")
        ok(launcher.describe(r, "Pannello Wi-Fi") + " Android non permette di cambiarlo senza toccare lo schermo.")
      }

  // ---------------------------------------------------------------- Salute

  private val healthData by lazy { dev.martucc.raybanclaude.Health(ctx) }

  private val health =
      AgentTool(
          "salute",
          "Legge i dati di salute dell'utente da Health Connect (Samsung Health, orologio, bilancia, app " +
              "di allenamento): passi, distanza, calorie, battito e battito a riposo, HRV, sonno con fasi, " +
              "allenamenti, peso e grasso, pressione, ossigeno, respirazione, temperatura, glicemia, VO2 max, " +
              "acqua, alimentazione. Usalo per qualsiasi domanda su salute, forma, sonno o attivita'. " +
              "Per confronti chiedi un periodo piu' lungo (es. giorni=14) e confronta tu.",
          listOf(
              str("dati", "Tipi separati da virgola, oppure riepilogo per tutto. Valori: " + dev.martucc.raybanclaude.Health.TYPES.joinToString(", ")),
              int("giorni", "Quanti giorni fino a oggi compreso (1 = solo oggi). Predefinito 1"),
              str("dal", "Data di inizio AAAA-MM-GG, al posto di giorni"),
              str("al", "Data di fine AAAA-MM-GG (predefinito oggi)"),
          ),
          status = "Guardo i dati di salute…",
      ) { a ->
        val types =
            (a.str("dati") ?: "riepilogo").lowercase().split(',', ' ', ';').map { it.trim().replace("à", "a") }.filter { it.isNotEmpty() }.toSet()
        val today = java.time.LocalDate.now()
        val to = a.str("al")?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() } ?: today
        val from =
            a.str("dal")?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
                ?: to.minusDays(((a.int("giorni") ?: 1).coerceIn(1, 365) - 1).toLong())
        runCatching { ok(healthData.report(types, if (from.isAfter(to)) to else from, to)) }.getOrElse { fail("Errore leggendo Health Connect: ${it.message}") }
      }

  // ---------------------------------------------------------------- Palestra (opzionale)

  private val gymApp by lazy { dev.martucc.raybanclaude.MartuccGym(ctx) }

  private val gym =
      AgentTool(
          "palestra",
          "Legge i dati dell'app di palestra e dieta collegata (Martucc Gym; sola lettura, risponde in JSON). Strumenti:\n" +
              "- leggi_oggi: la seduta di oggi (giorno, esercizi, serie previste e fatte, carico e ripetizioni proposti, riposo, minuti che restano, recupero muscoli, fatica)\n" +
              "- leggi_scheda: la scheda/ciclo attivo con i giorni e gli esercizi\n" +
              "- leggi_sedute: le sedute passate; input {dal, al: AAAA-MM-GG, ultime: numero}\n" +
              "- leggi_seduta: una seduta in dettaglio; input {id, confronta_con} (id da leggi_sedute)\n" +
              "- leggi_esercizio: storico e carichi di un esercizio; input {esercizio}\n" +
              "- cerca_esercizi: cerca nel catalogo; input {testo, gruppo, attrezzo}\n" +
              "- leggi_record: i record; input {dal, al, esercizio}\n" +
              "- leggi_bilancio: bilancio di volume e progressi; input {periodo: giorni, es. 7, 14, 28}\n" +
              "- leggi_salute: sonno, battito, prontezza come li vede Gym; input {giorni, aggiorna: false}\n" +
              "- leggi_profilo: profilo, obiettivi, infortuni, preferenze\n" +
              "- leggi_resoconto: il resoconto di una settimana; input {settimana: lunedi' AAAA-MM-GG}\n" +
              "- leggi_dieta: piano dei pasti, quello registrato e target; input {giorni, al}\n" +
              "Usalo per qualsiasi domanda su allenamento, scheda, carichi, progressi o dieta. Per i carichi di oggi parti da leggi_oggi.",
          listOf(
              str("strumento", "Quale lettura", required = true, enum = dev.martucc.raybanclaude.MartuccGym.TOOLS),
              str("input", "Parametri come oggetto JSON, es. {\"ultime\": 5}. Vuoto se non servono"),
          ),
          status = "Guardo l'app della palestra…",
      ) { a ->
        val name = a.str("strumento") ?: return@AgentTool fail("Manca lo strumento.")
        ok(gymApp.read(name, a.json("input")))
      }

  // ---------------------------------------------------------------- Memoria

  private val remember =
      AgentTool(
          "ricorda",
          "Salva una nota o un ricordo nella memoria del telefono, opzionalmente con foto dagli " +
              "occhiali e posizione. Le note finiscono anche in Documenti/Claude/Note.",
          listOf(
              str("testo", "Cosa ricordare, scritto in modo chiaro e completo", required = true),
              str("tipo", "ricordo o nota (nota = nota vocale da conservare)", enum = listOf("ricordo", "nota")),
              bool("foto", "Allega una foto di quello che ha davanti ('ricordati questo')"),
              bool("posizione", "Allega la posizione attuale"),
          ),
      ) { a ->
        val text = a.str("testo") ?: return@AgentTool fail("Manca il testo.")
        val kind = if (a.str("tipo") == "nota") MemoryStore.KIND_NOTE else MemoryStore.KIND_MEMORY
        val photo = if (a.bool("foto") == true) voice.look()?.let(::savePhoto) else null
        val here = if (a.bool("posizione") == true || photo != null) location.current() else null
        memory.addMemory(
            MemoryStore.Memory(
                System.currentTimeMillis(), System.currentTimeMillis(), kind, text, photo, here?.lat, here?.lon, here?.address,
            )
        )
        ok("Salvato" + (if (photo != null) " con foto" else "") + (if (here != null) " e posizione" else "") + ".")
      }

  private val profileTool =
      AgentTool(
          "profilo",
          "La memoria a lungo termine sull'utente (chi e', persone, gusti, abitudini, preferenze). " +
              "azione=nome salva come si chiama o come vuole essere chiamato (testo = solo il nome); " +
              "azione=aggiungi salva un fatto stabile su di lui; azione=dimentica toglie i fatti che " +
              "contengono il testo indicato; azione=cerca restituisce quello che sai su un argomento.",
          listOf(
              str("azione", "nome, aggiungi, dimentica o cerca", required = true, enum = listOf("nome", "aggiungi", "dimentica", "cerca")),
              str("testo", "Il fatto in terza persona (es. 'E' allergico alle noci'), o le parole da cercare/togliere", required = true),
              str(
                  "categoria",
                  "Categoria del fatto",
                  enum = dev.martucc.raybanclaude.Profile.CATEGORIES.map { it.id },
              ),
          ),
      ) { a ->
        val text = a.str("testo") ?: return@AgentTool fail("Manca il testo.")
        val words = text.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 2 }
        fun matches(f: dev.martucc.raybanclaude.Profile.Fact) = words.isNotEmpty() && words.all { f.text.lowercase().contains(it) }
        when (a.str("azione")) {
          "nome" -> {
            val clean = dev.martucc.raybanclaude.Profile.cleanName(text) ?: return@AgentTool fail("Non sembra un nome.")
            profile.setUserName(clean)
            ok("Ok, $clean.")
          }
          "dimentica" -> {
            val hits = profile.snapshot().facts.filter(::matches)
            hits.forEach { profile.deleteFact(it.id) }
            ok(if (hits.isEmpty()) "Non avevo niente del genere." else "Dimenticato: " + hits.joinToString("; ") { it.text })
          }
          "cerca" -> {
            val hits =
                profile.snapshot().facts.filter { f -> words.any { f.text.lowercase().contains(it) || f.category.contains(it) } }
            ok(if (hits.isEmpty()) "Niente su questo." else hits.take(30).joinToString("\n") { "- ${it.text}" })
          }
          else -> {
            val f = profile.addFact(a.str("categoria") ?: "altro", text, "detto da lui")
            ok(if (f == null) "Lo sapevo gia'." else "Me lo ricordo.")
          }
        }
      }

  private val searchMemories =
      AgentTool(
          "cerca_ricordi",
          "Cerca nella memoria (note, ricordi, foto salvate). Senza parole restituisce gli ultimi.",
          listOf(
              str("cerca", "Parole da cercare"),
              bool("mostra_foto", "Restituisci anche la foto del risultato migliore"),
          ),
      ) { a ->
        val found = memory.search(a.str("cerca"))
        if (found.isEmpty()) return@AgentTool ok("Nessun ricordo trovato.")
        val text =
            found.joinToString("\n") { m ->
              "- ${m.kind} ${ago(m.time)}: ${m.text}" + (m.place?.let { " (a $it)" } ?: "") + (if (m.photo != null) " [foto]" else "")
            }
        val best = found.firstOrNull { it.photo != null }
        if (a.bool("mostra_foto") == true && best != null) {
          val f = File(best.photo!!)
          if (f.isFile) return@AgentTool ToolOutput.Image(f.readBytes(), text)
        }
        ok(text)
      }

  private val expense =
      AgentTool(
          "spesa",
          "Registra una spesa (es. da uno scontrino appena guardato). Finisce anche in Documenti/Claude/spese.csv.",
          listOf(
              str("importo", "Totale in euro, es. 12.50", required = true),
              str("negozio", "Negozio o esercente", required = true),
              str(
                  "categoria",
                  "Categoria",
                  enum = listOf("spesa", "ristorante", "bar", "carburante", "trasporti", "casa", "salute", "svago", "abbigliamento", "tecnologia", "altro"),
              ),
              str("nota", "Note"),
          ),
      ) { a ->
        val amount =
            a.str("importo")?.replace("€", "")?.replace(",", ".")?.trim()?.toDoubleOrNull()
                ?: return@AgentTool fail("Importo non valido.")
        val shop = a.str("negozio") ?: "sconosciuto"
        memory.addExpense(MemoryStore.Expense(System.currentTimeMillis(), amount, shop, a.str("categoria") ?: "altro", a.str("nota")))
        val month = monthStart()
        val tot = memory.expensesSince(month).sumOf { it.amount }
        ok(String.format(Locale.ITALIAN, "Spesa di %.2f euro da %s salvata. Totale del mese: %.2f euro.", amount, shop, tot))
      }

  private val expensesSummary =
      AgentTool(
          "riepilogo_spese",
          "Riepilogo delle spese registrate (per categoria).",
          listOf(int("giorni", "Ultimi N giorni; vuoto = mese corrente")),
      ) { a ->
        val from = a.int("giorni")?.let { System.currentTimeMillis() - it * 86_400_000L } ?: monthStart()
        val list = memory.expensesSince(from)
        if (list.isEmpty()) return@AgentTool ok("Nessuna spesa registrata nel periodo.")
        val byCat = list.groupBy { it.category }.mapValues { e -> e.value.sumOf { it.amount } }
        ok(
            String.format(Locale.ITALIAN, "Totale %.2f euro in %d spese. ", list.sumOf { it.amount }, list.size) +
                byCat.entries.sortedByDescending { it.value }.joinToString("; ") { String.format(Locale.ITALIAN, "%s %.2f", it.key, it.value) }
        )
      }

  // ---------------------------------------------------------------- Traduttore

  private val translator =
      AgentTool(
          "traduttore",
          "Avvia il traduttore dal vivo: ascolta chi parla nella lingua indicata e gli dice in italiano " +
              "negli occhiali cosa sta dicendo. Si ferma quando l'utente dice 'stop' o dopo un po' di silenzio.",
          listOf(
              str("lingua", "Codice lingua BCP-47 di chi parla, es. en-US, es-ES, fr-FR, de-DE", required = true),
              str("nome_lingua", "Nome della lingua in italiano, es. inglese"),
          ),
      ) { a ->
        val tag = a.str("lingua") ?: return@AgentTool fail("Manca la lingua.")
        val name = a.str("nome_lingua") ?: tag
        voice.startTranslator(tag, name)
        ok("Traduttore in $name pronto: parte appena finisci di rispondere. Digli in una frase breve che ascolti e traduci.")
      }

  // ---------------------------------------------------------------- Utilita'

  private suspend fun confirm(prompt: String): Boolean {
    repeat(2) {
      voice.say(prompt)
      val heard = voice.listen(CONFIRM_MS) ?: return false
      val w = words(heard)
      if (w.any { it in dev.martucc.raybanclaude.Phrases.no }) return false
      if (w.any { it in dev.martucc.raybanclaude.Phrases.yes }) return true
    }
    return false
  }

  private fun savePhoto(jpeg: ByteArray): String {
    val f = File(memory.photoDir, "foto-${System.currentTimeMillis()}.jpg")
    f.writeBytes(jpeg)
    return f.absolutePath
  }

  private fun monthStart(): Long =
      Calendar.getInstance()
          .apply {
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
          }
          .timeInMillis

  companion object {
    private const val CALL_COUNTDOWN_MS = 3_500L
    private const val CONFIRM_MS = 6_000L

    fun words(s: String): List<String> = s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

    fun ago(t: Long): String {
      val min = (System.currentTimeMillis() - t) / 60_000
      return when {
        min < 1 -> "adesso"
        min < 60 -> "$min minuti fa"
        min < 120 -> "un'ora fa"
        min < 24 * 60 -> "${min / 60} ore fa"
        min < 48 * 60 -> "ieri"
        else -> SimpleDateFormat("'il' d MMMM 'alle' HH:mm", Locale.ITALIAN).format(Date(t))
      }
    }
  }
}
