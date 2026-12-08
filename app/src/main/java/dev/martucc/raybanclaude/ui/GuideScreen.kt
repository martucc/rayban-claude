package dev.martucc.raybanclaude.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

private data class Topic(
    val icon: ImageVector,
    val title: String,
    val summary: String,
    val examples: List<String>,
    val notes: List<String> = emptyList(),
)

private val TOPICS =
    listOf(
        Topic(
            Icons.Default.RocketLaunch,
            "Per iniziare",
            "Tre passaggi, una volta sola",
            emptyList(),
            listOf(
                "Nell'app Meta AI attiva la Modalità sviluppatore, poi qui tocca \"Collega occhiali\" e autorizza la fotocamera.",
                "In Impostazioni incolla la chiave API di Anthropic.",
                "Attiva \"Hey Claude\" e i permessi della card \"Da attivare una volta\". La prima volta scarica anche la voce (da 26 a 126 MB, solo in Wi-Fi).",
            ),
        ),
        Topic(
            Icons.Default.RecordVoiceOver,
            "Come parlarmi",
            "Hey Claude, il bottone, e quando smetto di ascoltare",
            listOf("Hey Claude", "Okay Claude"),
            listOf(
                "Senti la campanella: parla pure. Dopo la risposta ti riascolto da solo, quindi puoi continuare a ruota libera.",
                "Quando ho capito senti un secondo suono, e mentre penso un sottofondo leggerissimo.",
                "Per chiudere di' \"stop\", \"annulla\", \"grazie\" o \"a posto\", oppure stai zitto: non riapro il microfono. Se capisco da solo che abbiamo finito, chiudo io.",
                "Puoi anche toccare la sfera nella schermata Parla, o scrivere.",
                "Con la musica accesa ti sento dal microfono del telefono (gli occhiali la rovinerebbero): parla un filo più forte. Mentre parliamo la musica va in pausa e poi riparte da sola. Si cambia in Impostazioni.",
            ),
        ),
        Topic(
            Icons.Default.Visibility,
            "Vedo quello che vedi",
            "Testi, menu, cartelli, oggetti, prezzi",
            listOf(
                "Cosa ho davanti?",
                "Traducimi questo menu",
                "Leggimi il cartello",
                "Riassumi questo foglio",
                "Che pianta è?",
                "Quante calorie ha questo piatto?",
                "È un buon prezzo?",
            ),
            listOf("Scatto la foto da solo quando serve. Le foto le elabora il telefono, gli occhiali scattano e basta."),
        ),
        Topic(
            Icons.Default.Phone,
            "Chiamate",
            "Col telefono normale, mai WhatsApp",
            listOf("Chiama mamma", "Chiama Marco Rossi"),
            listOf("Ti dico \"Chiamo …\" e aspetto tre secondi: se ho capito male di' \"annulla\", altrimenti parte la chiamata."),
        ),
        Topic(
            Icons.Default.Chat,
            "Messaggi",
            "Ti leggo quelli in arrivo e rispondi a voce",
            listOf(
                "Scrivi a Luca su WhatsApp che arrivo tra dieci minuti",
                "Manda un SMS a papà: chiamami",
                "Ho messaggi?",
                "Rispondigli che va bene",
            ),
            listOf(
                "Prima di mandare ti rileggo destinatario e testo: rispondi \"sì\" o \"no\".",
                "Con \"Hey Claude\" attivo e l'accesso alle notifiche, ti leggo i messaggi appena arrivano (si può spegnere).",
                "WhatsApp a una chat che non ti ha scritto di recente: apro la chat col testo pronto, premi invia tu.",
            ),
        ),
        Topic(
            Icons.Default.DirectionsCar,
            "Navigazione e parcheggio",
            "Google Maps e Martucc Drive",
            listOf(
                "Portami a casa",
                "Questa è casa mia",
                "Portami in palestra in bici",
                "Ho parcheggiato qui",
                "Dove ho parcheggiato?",
                "Portami alla macchina",
            ),
            listOf(
                "Martucc Drive 2 mi manda da solo la posizione quando spegni la Mazda.",
                "Per aprire Maps col telefono in tasca serve il permesso \"Mostra sopra le altre app\".",
            ),
        ),
        Topic(
            Icons.Default.Alarm,
            "Tempo e calendario",
            "Timer, promemoria, sveglie, eventi",
            listOf(
                "Timer dieci minuti per la pasta",
                "Ricordami alle 18 di chiamare il meccanico",
                "Ricordamelo tra mezz'ora",
                "Sveglia alle 7",
                "Metti in calendario cena da Sara venerdì alle 21",
                "Cosa ho domani?",
            ),
            listOf("Timer e promemoria suonano sul telefono e te li dico negli occhiali."),
        ),
        Topic(
            Icons.Default.WbSunny,
            "La tua giornata",
            "Briefing del mattino",
            listOf("Buongiorno", "Com'è la giornata?"),
            listOf("Meteo dove sei, impegni, promemoria e due o tre notizie. Breve, promesso."),
        ),
        Topic(
            Icons.Default.Psychology,
            "Ti conosco (e cresco)",
            "La scheda Memoria: chi sei tu, chi sono io",
            listOf(
                "Ricordati che sono allergico alle noci",
                "Mia sorella si chiama Giulia",
                "D'ora in poi chiamami capo",
                "Cosa sai di me?",
                "Dimentica la storia della palestra",
            ),
            listOf(
                "Dopo ogni chiacchierata rileggo quello che ci siamo detti e mi segno le cose importanti su di te, più una riga di diario.",
                "Ogni qualche giorno mi fermo a pensare a chi sono per te e riscrivo la mia identità: la trovi in cima alla scheda Memoria, con lo storico di come sono cambiato.",
                "Hai già parlato tanto con ChatGPT o Gemini? Nella scheda Memoria copia il prompt, incollalo lì e incolla qui la risposta: imparo tutto in un colpo.",
                "Puoi correggere, fissare in alto o cancellare ogni ricordo. Resta tutto sul telefono; \"Esporta\" lo salva in Documenti/Claude.",
            ),
        ),
        Topic(
            Icons.Default.Favorite,
            "Salute",
            "I tuoi dati da Health Connect",
            listOf(
                "Quanti passi ho fatto oggi?",
                "Come ho dormito stanotte?",
                "Questa settimana ho dormito meglio della scorsa?",
                "Com'è il mio battito a riposo ultimamente?",
                "Quanto peso adesso e quanto pesavo un mese fa?",
                "Che allenamenti ho fatto questa settimana?",
            ),
            listOf(
                "Una volta sola: Impostazioni, sezione Salute, \"Collega Health Connect\" e consenti tutto.",
                "In Samsung Health attiva la sincronizzazione con Health Connect (Impostazioni di Samsung Health, Health Connect).",
                "Non sono un medico: per valori strani ti dico di sentirlo.",
            ),
        ),
        Topic(
            Icons.Default.Bookmark,
            "Note e ricordi",
            "Tutto resta sul telefono",
            listOf(
                "Prendi nota: comprare le lampadine",
                "Ricordati questo",
                "Ricorda che ho prestato il trapano a Luca",
                "A chi ho prestato il trapano?",
                "Leggimi le note di oggi",
            ),
            listOf("Le note finiscono anche in Documenti/Claude/Note, le vedi dall'app Archivio."),
        ),
        Topic(
            Icons.Default.ReceiptLong,
            "Spese",
            "Scontrini letti con la fotocamera",
            listOf("Salva questo scontrino", "Ho speso 12 euro dal benzinaio", "Quanto ho speso questo mese?"),
            listOf("Le spese finiscono in Documenti/Claude/spese.csv, si apre con Excel o Fogli."),
        ),
        Topic(
            Icons.Default.Translate,
            "Traduttore dal vivo",
            "Capire chi parla un'altra lingua",
            listOf("Traduci quello che dice, parla spagnolo", "Come si dice \"dov'è la stazione\" in inglese?"),
            listOf("Ascolto l'altra persona e ti dico in italiano cosa dice. Di' \"stop\" per uscire."),
        ),
        Topic(
            Icons.Default.Tune,
            "Comandi rapidi",
            "Musica, torcia, non disturbare",
            listOf(
                "Metti i Pink Floyd su Spotify",
                "Pausa",
                "Prossima canzone",
                "Alza il volume",
                "Accendi la torcia",
                "Attiva non disturbare",
            ),
            listOf("Il Wi-Fi Android non lo lascia cambiare alle app: ti apro il pannello."),
        ),
        Topic(
            Icons.Default.Lightbulb,
            "Consigli",
            "Per andare d'accordo",
            emptyList(),
            listOf(
                "Parla normale, non serve scandire: se capisco male una parola di solito intuisco lo stesso.",
                "Tutto il lavoro lo fa il telefono: gli occhiali fanno solo microfono, casse e fotocamera, così la batteria dura.",
                "Se qualcosa non va, la prima card in alto ti dice cosa manca.",
            ),
        ),
    )

@Composable
fun GuideScreen(contentPadding: PaddingValues) {
  LazyColumn(
      Modifier.fillMaxSize(),
      contentPadding =
          PaddingValues(
              start = 20.dp,
              end = 20.dp,
              top = contentPadding.calculateTopPadding() + 8.dp,
              bottom = contentPadding.calculateBottomPadding() + 24.dp,
          ),
      verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      Column(Modifier.padding(bottom = 8.dp, top = 8.dp)) {
        Text("Cosa so fare", style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.height(6.dp))
        Text(
            "Parlami come a un amico. Qui sotto trovi esempi da dire così come sono: tocca una sezione per aprirla.",
            style = MaterialTheme.typography.bodyMedium,
            color = Palette.TextDim,
        )
      }
    }
    items(TOPICS, key = { it.title }) { topic -> TopicCard(topic, initiallyOpen = topic === TOPICS.first()) }
  }
}

@Composable
private fun TopicCard(topic: Topic, initiallyOpen: Boolean) {
  var open by rememberSaveable(topic.title) { mutableStateOf(initiallyOpen) }
  val arrow = remember(open) { if (open) 180f else 0f }
  Panel(Modifier.animateContentSize(), padding = 0.dp) {
    Row(
        Modifier.fillMaxWidth().clickable { open = !open }.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(
          Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Palette.Clay.copy(alpha = 0.14f)),
          contentAlignment = Alignment.Center,
      ) {
        Icon(topic.icon, contentDescription = null, tint = Palette.Clay, modifier = Modifier.size(22.dp))
      }
      Spacer(Modifier.width(14.dp))
      Column(Modifier.weight(1f)) {
        Text(topic.title, style = MaterialTheme.typography.titleMedium)
        Text(topic.summary, style = MaterialTheme.typography.bodySmall, color = Palette.TextDim)
      }
      Icon(Icons.Default.ExpandMore, contentDescription = null, tint = Palette.TextFaint, modifier = Modifier.rotate(arrow))
    }
    AnimatedVisibility(open) {
      Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        topic.examples.forEach { ex -> ExampleChip(ex) }
        if (topic.examples.isNotEmpty() && topic.notes.isNotEmpty()) Spacer(Modifier.height(4.dp))
        topic.notes.forEach { n ->
          Row {
            Text("•", color = Palette.Clay, modifier = Modifier.padding(end = 8.dp))
            Text(n, style = MaterialTheme.typography.bodyMedium, color = Palette.TextDim)
          }
        }
      }
    }
  }
}

@Composable
private fun ExampleChip(text: String) {
  Row(
      Modifier.clip(RoundedCornerShape(14.dp))
          .background(Palette.Bg.copy(alpha = 0.6f))
          .padding(horizontal = 14.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Text("“", color = Palette.Clay, style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.width(4.dp))
    Text(text, style = MaterialTheme.typography.bodyMedium)
  }
}
