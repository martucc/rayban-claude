package dev.martucc.raybanclaude.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.meta.wearable.dat.core.session.DeviceSessionState
import com.meta.wearable.dat.core.types.RegistrationState
import dev.martucc.raybanclaude.Assistant
import dev.martucc.raybanclaude.BuildConfig
import dev.martucc.raybanclaude.GlassesManager
import dev.martucc.raybanclaude.NeuralVoice
import dev.martucc.raybanclaude.SecureStore

/** Applica le impostazioni cambiando un solo campo alla volta. */
private fun apply(
    ui: Assistant.UiState,
    apiKey: String? = null,
    elevenKey: String? = null,
    clearEleven: Boolean = false,
    elevenVoiceId: String = ui.elevenVoiceId,
    androidVoice: String? = ui.androidVoice,
    model: String = ui.model,
    effort: String = ui.effort,
    conversationMode: Boolean = ui.conversationMode,
) =
    Assistant.saveSettings(
        apiKey = apiKey,
        elevenKey = elevenKey,
        clearEleven = clearEleven,
        elevenVoiceId = elevenVoiceId,
        androidVoice = androidVoice,
        model = model,
        effort = effort,
        conversationMode = conversationMode,
    )

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    ui: Assistant.UiState,
    glasses: GlassesManager.State,
    contentPadding: PaddingValues,
    onRegister: () -> Unit,
    onUnregister: () -> Unit,
    onRequestCamera: () -> Unit,
) {
  Column(
      Modifier.fillMaxSize()
          .verticalScroll(rememberScrollState())
          .padding(top = contentPadding.calculateTopPadding(), bottom = contentPadding.calculateBottomPadding())
          .padding(horizontal = 20.dp, vertical = 8.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Text("Impostazioni", style = MaterialTheme.typography.displaySmall, modifier = Modifier.padding(top = 8.dp, bottom = 8.dp))

    // ---------------------------------------------------------------- Occhiali
    SectionLabel("Occhiali")
    GlassesPanel(glasses, onRegister, onUnregister, onRequestCamera)

    // ---------------------------------------------------------------- Mani libere
    SectionLabel("Mani libere")
    Panel {
      ToggleRow(
          "\"Hey Claude\"",
          when {
            ui.modelDownload != null -> "Scarico il riconoscitore… ${ui.modelDownload}%"
            ui.wakeEnabled -> "Ti ascolto anche a schermo spento"
            else -> "Spento: si parla dalla sfera"
          },
          ui.wakeEnabled,
          Assistant::setWakeEnabled,
      )
      Divider()
      Text("Quando non c'è musica", style = MaterialTheme.typography.titleSmall)
      Text(
          if (ui.idleListen == "tocco")
              "Mi chiami con un tocco sugli occhiali o con \"Hey Claude\" vicino al telefono. Foto, video e \"Hey Meta\" degli occhiali funzionano."
          else
              "Ti sento sempre dal microfono degli occhiali, ma finché ascolto Meta blocca foto e video degli occhiali.",
          style = MaterialTheme.typography.bodySmall,
          color = Palette.TextDim,
      )
      Spacer(Modifier.height(8.dp))
      Segmented(listOf("tocco" to "Tocco + telefono", "sempre" to "Occhiali sempre"), ui.idleListen, Assistant::setIdleListen)
      Divider()
      Text("Sensibilità di \"Hey Claude\"", style = MaterialTheme.typography.titleSmall)
      Text(
          when (ui.wakeSensitivity) {
            "bassa" -> "Scatta solo se lo dici chiaro e da solo."
            "alta" -> "Ti sente anche da lontano, ma a volte parte per sbaglio."
            else -> "Equilibrata: \"Hey Claude\" detto da solo, non in mezzo a un discorso."
          },
          style = MaterialTheme.typography.bodySmall,
          color = Palette.TextDim,
      )
      Spacer(Modifier.height(8.dp))
      Segmented(listOf("bassa" to "Bassa", "normale" to "Normale", "alta" to "Alta"), ui.wakeSensitivity, Assistant::setWakeSensitivity)
      Divider()
      ToggleRow(
          "Ascolto tramite Meta (sperimentale)",
          "Sento \"Hey Claude\" col riconoscimento degli occhiali. Mentre ascolto così gli occhiali sono occupati: touchpad, tasto foto/video e \"Hey Meta\" non rispondono. Con musica o video in corso lo spengo da solo.",
          ui.metaSpeech,
          Assistant::setMetaSpeech,
      )
      run {
      Divider()
      Text("Con la musica accesa", style = MaterialTheme.typography.titleSmall)
      Text(
          when (ui.musicWake) {
            SecureStore.MUSIC_WAKE_PHONE ->
                "Ti sento dal microfono del telefono, la musica resta perfetta. Meglio se il telefono non è in fondo alla tasca."
            SecureStore.MUSIC_WAKE_GLASSES ->
                "Ti sento dagli occhiali, ma la musica passa in qualità telefonata finché suona."
            else -> "Niente \"Hey Claude\" con la musica: mettila in pausa toccando gli occhiali."
          },
          style = MaterialTheme.typography.bodySmall,
          color = Palette.TextDim,
      )
      Spacer(Modifier.height(8.dp))
      Segmented(
          listOf(
              SecureStore.MUSIC_WAKE_PHONE to "Telefono",
              SecureStore.MUSIC_WAKE_GLASSES to "Occhiali (compressa)",
              SecureStore.MUSIC_WAKE_OFF to "Spento",
          ),
          ui.musicWake,
          Assistant::setMusicWake,
      )
      }
      Divider()
      ToggleRow(
          "Leggimi i messaggi in arrivo",
          "Solo con gli occhiali collegati e \"Hey Claude\" attivo",
          ui.readMessages,
          Assistant::setReadMessages,
      )
      Divider()
      ToggleRow(
          "Conversazione continua",
          "Dopo la risposta riascolto da solo",
          ui.conversationMode,
      ) {
        apply(ui, conversationMode = it)
      }
    }

    // ---------------------------------------------------------------- Voce
    SectionLabel("Voce")
    VoicePanel(ui)
    Spacer(Modifier.height(12.dp))
    CartesiaPanel(ui)

    // ---------------------------------------------------------------- Salute
    SectionLabel("Salute")
    HealthPanel(ui.health)

    // ---------------------------------------------------------------- Suono
    SectionLabel("Suoni")
    Panel {
      Text(
          "Tre suoni: quando ti ascolto, quando ho capito e un sottofondo leggero mentre penso. Tocca per sentirli.",
          style = MaterialTheme.typography.bodySmall,
          color = Palette.TextDim,
      )
      Spacer(Modifier.height(10.dp))
      FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        dev.martucc.raybanclaude.Chime.STYLES.forEach { st ->
          val on = ui.chimeStyle == st.id
          Text(
              st.label,
              Modifier.clip(RoundedCornerShape(50))
                  .background(if (on) Palette.Clay.copy(alpha = 0.2f) else Palette.Bg)
                  .border(1.dp, if (on) Palette.Clay else Palette.Stroke, RoundedCornerShape(50))
                  .clickable { Assistant.setChimeStyle(st.id) }
                  .padding(horizontal = 16.dp, vertical = 9.dp),
              style = MaterialTheme.typography.labelLarge,
          )
        }
      }
    }

    // ---------------------------------------------------------------- Claude
    SectionLabel("Cervello")
    Panel {
      var key by remember { mutableStateOf("") }
      Text("Chiave API Anthropic", style = MaterialTheme.typography.titleSmall)
      Text(
          if (ui.hasApiKey) "Salvata e cifrata sul telefono." else "Serve per parlare con Claude.",
          style = MaterialTheme.typography.bodySmall,
          color = if (ui.hasApiKey) Palette.Good else Palette.Warn,
      )
      Spacer(Modifier.height(8.dp))
      Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = key,
            onValueChange = { key = it },
            placeholder = { Text(if (ui.hasApiKey) "Sostituisci chiave" else "sk-ant-…") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Button(
            onClick = {
              apply(ui, apiKey = key.trim())
              key = ""
            },
            enabled = key.isNotBlank(),
        ) {
          Text("Salva")
        }
      }
      Divider()
      Text("Modello", style = MaterialTheme.typography.titleSmall)
      Spacer(Modifier.height(8.dp))
      Segmented(
          listOf("claude-opus-5-5" to "Opus", "claude-sonnet-5-5" to "Sonnet", "claude-haiku-5-5" to "Haiku"),
          ui.model,
      ) {
        apply(ui, model = it)
      }
      Spacer(Modifier.height(14.dp))
      Text("Ragionamento", style = MaterialTheme.typography.titleSmall)
      Text("Più profondo = risposte più curate ma più lente", style = MaterialTheme.typography.bodySmall, color = Palette.TextDim)
      Spacer(Modifier.height(8.dp))
      Segmented(listOf("low" to "Veloce", "medium" to "Medio", "high" to "Profondo"), ui.effort) { apply(ui, effort = it) }
    }

    // ---------------------------------------------------------------- Permessi
    SectionLabel("Permessi speciali")
    ExtrasCard(showAll = true)

    Text(
        "Claude Glasses ${BuildConfig.VERSION_NAME} · tutto gira sul telefono",
        style = MaterialTheme.typography.bodySmall,
        color = Palette.TextFaint,
        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
    )
  }
}

@Composable
private fun Divider() = HorizontalDivider(Modifier.padding(vertical = 12.dp), color = Palette.Stroke)

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
  Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
      Text(title, style = MaterialTheme.typography.titleSmall)
      Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Palette.TextDim)
    }
    Switch(
        checked = checked,
        onCheckedChange = onChange,
        colors =
            SwitchDefaults.colors(
                checkedTrackColor = Palette.Clay,
                checkedThumbColor = Color.White,
                uncheckedTrackColor = Palette.Bg,
                uncheckedBorderColor = Palette.Stroke,
                uncheckedThumbColor = Palette.TextFaint,
            ),
    )
  }
}

@Composable
private fun Segmented(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
  Row(
      Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Palette.Bg).padding(4.dp),
      horizontalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    options.forEach { (id, label) ->
      val on = id == selected
      Box(
          Modifier.weight(1f)
              .clip(RoundedCornerShape(10.dp))
              .background(if (on) Palette.SurfaceHigh else Color.Transparent)
              .border(1.dp, if (on) Palette.Clay.copy(alpha = 0.5f) else Color.Transparent, RoundedCornerShape(10.dp))
              .clickable { onSelect(id) }
              .padding(vertical = 10.dp),
          contentAlignment = Alignment.Center,
      ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (on) Palette.Text else Palette.TextDim)
      }
    }
  }
}

@Composable
private fun HealthPanel(health: Int) {
  Panel {
    val (label, color) =
        when (health) {
          3 -> "Collegato: chiedimi di passi, sonno, battito, peso, allenamenti…" to Palette.Good
          2 -> "Non collegato" to Palette.Warn
          1 -> "Va installato o aggiornato dal Play Store" to Palette.Warn
          else -> "Non disponibile su questo telefono" to Palette.TextDim
        }
    Row(verticalAlignment = Alignment.CenterVertically) {
      Box(Modifier.size(10.dp).clip(CircleShape).background(color))
      Spacer(Modifier.width(10.dp))
      Column(Modifier.weight(1f)) {
        Text("Health Connect", style = MaterialTheme.typography.titleSmall)
        Text(label, style = MaterialTheme.typography.bodySmall, color = Palette.TextDim)
      }
    }
    Spacer(Modifier.height(8.dp))
    Text(
        "Leggo (solo leggo) i dati che Samsung Health, l'orologio e le altre app salvano in Health Connect. Restano sul telefono: a Claude mando solo il riassunto che serve per risponderti.",
        style = MaterialTheme.typography.bodySmall,
        color = Palette.TextDim,
    )
    if (health > 0) {
      Spacer(Modifier.height(12.dp))
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (health == 3) {
          OutlinedButton(onClick = Assistant::connectHealth) { Text("Aggiungi permessi") }
          OutlinedButton(onClick = Assistant::openHealthSettings) { Text("Gestisci") }
        } else {
          Button(onClick = Assistant::connectHealth) { Text(if (health == 1) "Installa Health Connect" else "Collega Health Connect") }
        }
      }
    }
  }
}

@Composable
private fun GlassesPanel(
    s: GlassesManager.State,
    onRegister: () -> Unit,
    onUnregister: () -> Unit,
    onRequestCamera: () -> Unit,
) {
  Panel {
    val (label, color) =
        when {
          s.registration != RegistrationState.REGISTERED -> "Non collegati all'app" to Palette.Warn
          !s.hasDevice -> "Spenti, piegati o lontani" to Palette.Warn
          s.session == DeviceSessionState.STARTED -> "In uso adesso" to Palette.Good
          else -> "Pronti (li uso solo quando servono)" to Palette.Good
        }
    Row(verticalAlignment = Alignment.CenterVertically) {
      Box(Modifier.size(10.dp).clip(CircleShape).background(color))
      Spacer(Modifier.width(10.dp))
      Column(Modifier.weight(1f)) {
        Text("Ray-Ban Meta", style = MaterialTheme.typography.titleSmall)
        Text(label, style = MaterialTheme.typography.bodySmall, color = Palette.TextDim)
      }
    }
    Spacer(Modifier.height(12.dp))
    when (s.registration) {
      RegistrationState.REGISTERED ->
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (s.cameraPermission != true) Button(onClick = onRequestCamera) { Text("Autorizza fotocamera") }
            OutlinedButton(onClick = onUnregister) { Text("Scollega") }
          }
      RegistrationState.REGISTERING -> Text("Conferma nell'app Meta AI…", color = Palette.TextDim)
      else ->
          Button(onClick = onRegister, enabled = s.registration == RegistrationState.AVAILABLE) {
            Text("Collega con l'app Meta AI")
          }
    }
    if (s.registration == RegistrationState.UNAVAILABLE) {
      Spacer(Modifier.height(8.dp))
      Text(
          "Serve l'app Meta AI aggiornata con la Modalità sviluppatore attiva.",
          style = MaterialTheme.typography.bodySmall,
          color = Palette.TextDim,
      )
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VoicePanel(ui: Assistant.UiState) {
  Panel {
    Text("Scegli come parlo", style = MaterialTheme.typography.titleSmall)
    Text(
        "Le voci naturali girano sul telefono: gratis, senza account e anche offline.",
        style = MaterialTheme.typography.bodySmall,
        color = Palette.TextDim,
    )
    Spacer(Modifier.height(12.dp))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
      NeuralVoice.VOICES.forEach { v ->
        val selected = ui.voiceEngine == SecureStore.ENGINE_PIPER && ui.piperVoice == v.id
        val downloaded = runCatching { Assistant.speaker.neural.isDownloaded(v.id) }.getOrDefault(false)
        VoiceOption(
            title = v.label,
            subtitle =
                when {
                  selected && ui.voiceDownload != null -> "Scarico… ${ui.voiceDownload}%"
                  downloaded -> "${v.note} · pronta"
                  else -> "${v.note} · da scaricare (${v.sizeMb} MB, in Wi-Fi)"
                },
            selected = selected,
        ) {
          Assistant.setVoice(SecureStore.ENGINE_PIPER, v.id)
        }
      }
      VoiceOption("Voce Google", "Pronuncia molto precisa; scegli il timbro sotto (le \"online\" sono le migliori)", ui.voiceEngine == SecureStore.ENGINE_ANDROID) {
        Assistant.setVoice(SecureStore.ENGINE_ANDROID, ui.piperVoice)
      }
      VoiceOption(
          "Cartesia",
          when {
            !ui.hasCartesiaKey -> "Voci online di alta qualità: metti la chiave qui sotto"
            ui.cartesiaVoiceName == null -> "Scegli una voce qui sotto"
            else -> "Online · ${ui.cartesiaVoiceName}"
          },
          ui.voiceEngine == SecureStore.ENGINE_CARTESIA,
      ) {
        if (ui.hasCartesiaKey && ui.cartesiaVoiceName != null) Assistant.setVoice(SecureStore.ENGINE_CARTESIA, ui.piperVoice)
      }
      if (ui.hasElevenKey) {
        VoiceOption("ElevenLabs", "Con la tua chiave (a pagamento oltre la prova)", ui.voiceEngine == SecureStore.ENGINE_ELEVEN) {
          Assistant.setVoice(SecureStore.ENGINE_ELEVEN, ui.piperVoice)
        }
      }
    }
    if (ui.voiceEngine == SecureStore.ENGINE_ANDROID) {
      val voices = remember { runCatching { Assistant.speaker.italianVoices() }.getOrDefault(emptyList()) }
      if (voices.isNotEmpty()) {
        Spacer(Modifier.height(12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          voices.take(12).forEach { (name, label) ->
            val on = ui.androidVoice == name
            Text(
                label,
                Modifier.clip(RoundedCornerShape(50))
                    .background(if (on) Palette.Clay.copy(alpha = 0.2f) else Palette.Bg)
                    .border(1.dp, if (on) Palette.Clay else Palette.Stroke, RoundedCornerShape(50))
                    .clickable { apply(ui, androidVoice = name) }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                style = MaterialTheme.typography.labelMedium,
            )
          }
        }
      }
    }
    Spacer(Modifier.height(12.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
      OutlinedButton(onClick = Assistant::previewVoice) { Text("Prova la voce") }
      if (ui.hasElevenKey) {
        Spacer(Modifier.width(8.dp))
        TextButton(onClick = { apply(ui, clearEleven = true) }) { Text("Rimuovi ElevenLabs") }
      }
    }
  }
}

@Composable
private fun CartesiaPanel(ui: Assistant.UiState) {
  var key by remember { mutableStateOf("") }
  var voices by remember { mutableStateOf<List<Triple<String, String, String>>?>(null) }
  var msg by remember { mutableStateOf<String?>(null) }
  var loading by remember { mutableStateOf(false) }
  Panel {
    Text("Cartesia", style = MaterialTheme.typography.titleSmall)
    Text(
        "Voci molto naturali via internet. Chiave su play.cartesia.ai → API Keys (il piano gratuito ha un po' di caratteri al mese).",
        style = MaterialTheme.typography.bodySmall,
        color = Palette.TextDim,
    )
    Spacer(Modifier.height(10.dp))
    if (!ui.hasCartesiaKey) {
      OutlinedTextField(
          key,
          { key = it },
          Modifier.fillMaxWidth(),
          singleLine = true,
          placeholder = { Text("sk_car_…") },
          visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
      )
      Spacer(Modifier.height(8.dp))
      Button(enabled = key.trim().length > 10, onClick = {
        Assistant.setCartesiaKey(key)
        key = ""
      }) { Text("Salva chiave") }
    } else {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Button(enabled = !loading, onClick = {
          loading = true
          msg = null
          Assistant.loadCartesiaVoices { list, err ->
            loading = false
            voices = list
            msg = err
          }
        }) { Text(if (loading) "Carico…" else if (voices == null) "Mostra le voci italiane" else "Ricarica") }
        Spacer(Modifier.width(8.dp))
        TextButton(onClick = {
          Assistant.setCartesiaKey(null)
          voices = null
        }) { Text("Rimuovi chiave") }
      }
    }
    msg?.let {
      Spacer(Modifier.height(8.dp))
      Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.Warn)
    }
    voices?.let { list ->
      Spacer(Modifier.height(10.dp))
      Text("Tocca una voce per sceglierla e sentirla", style = MaterialTheme.typography.bodySmall, color = Palette.TextDim)
      Spacer(Modifier.height(6.dp))
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        list.forEach { (id, name, desc) ->
          VoiceOption(name, desc.take(90), ui.voiceEngine == SecureStore.ENGINE_CARTESIA && ui.cartesiaVoiceName == name) {
            Assistant.setCartesiaVoice(id, name)
          }
        }
      }
    }
  }
}

@Composable
private fun VoiceOption(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit) {
  Row(
      Modifier.fillMaxWidth()
          .clip(RoundedCornerShape(16.dp))
          .background(if (selected) Palette.Clay.copy(alpha = 0.12f) else Palette.Bg.copy(alpha = 0.5f))
          .border(1.dp, if (selected) Palette.Clay.copy(alpha = 0.6f) else Palette.Stroke, RoundedCornerShape(16.dp))
          .clickable(onClick = onClick)
          .padding(14.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(
        Modifier.size(18.dp)
            .clip(CircleShape)
            .border(2.dp, if (selected) Palette.Clay else Palette.TextFaint, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
      if (selected) Box(Modifier.size(8.dp).clip(CircleShape).background(Palette.Clay))
    }
    Spacer(Modifier.width(12.dp))
    Column {
      Text(title, style = MaterialTheme.typography.titleSmall)
      Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Palette.TextDim)
    }
  }
}
