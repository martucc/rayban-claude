package dev.martucc.raybanclaude.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.meta.wearable.dat.core.session.DeviceSessionState
import com.meta.wearable.dat.core.types.RegistrationState
import dev.martucc.raybanclaude.GlassesManager
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.ui.platform.LocalContext
import dev.martucc.raybanclaude.Assistant
import dev.martucc.raybanclaude.CrashLog
import dev.martucc.raybanclaude.Assistant.Phase

private val Clay = Color(0xFFD97757)

@Composable
fun MainScreen(
    onRegister: () -> Unit,
    onUnregister: () -> Unit,
    onRequestCamera: () -> Unit,
) {
  MaterialTheme(colorScheme = darkColorScheme(primary = Clay, secondary = Clay)) {
    val ui by Assistant.ui.collectAsStateWithLifecycle()
    val glasses by Assistant.glasses.state.collectAsStateWithLifecycle()
    var showSettings by remember { mutableStateOf(!ui.hasApiKey) }

    Content(
        ui = ui,
        glasses = glasses,
        onTalk = Assistant::toggleTalk,
        onAskTyped = Assistant::askTyped,
        onNewConversation = Assistant::newConversation,
        onWakeToggle = Assistant::setWakeEnabled,
        onOpenSettings = { showSettings = true },
        onRegister = onRegister,
        onUnregister = onUnregister,
        onRequestCamera = onRequestCamera,
        onDismissError = {
          Assistant.dismissError()
          Assistant.glasses.clearError()
        },
    )

    if (showSettings) {
      SettingsDialog(
          ui = ui,
          onDismiss = { showSettings = false },
          onSave = { s ->
            Assistant.saveSettings(
                apiKey = s.apiKey,
                elevenKey = s.elevenKey,
                clearEleven = s.clearEleven,
                elevenVoiceId = s.elevenVoiceId,
                androidVoice = s.androidVoice,
                model = s.model,
                effort = s.effort,
                conversationMode = s.conversationMode,
            )
            showSettings = false
          },
          voices = Assistant.speaker.italianVoices(),
          onPreview = { s ->
            Assistant.saveSettings(
                apiKey = s.apiKey,
                elevenKey = s.elevenKey,
                clearEleven = s.clearEleven,
                elevenVoiceId = s.elevenVoiceId,
                androidVoice = s.androidVoice,
                model = s.model,
                effort = s.effort,
                conversationMode = s.conversationMode,
            )
            Assistant.previewVoice()
          },
      )
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Content(
    ui: Assistant.UiState,
    glasses: GlassesManager.State,
    onTalk: () -> Unit,
    onAskTyped: (String) -> Unit,
    onNewConversation: () -> Unit,
    onWakeToggle: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onRegister: () -> Unit,
    onUnregister: () -> Unit,
    onRequestCamera: () -> Unit,
    onDismissError: () -> Unit,
) {
  Scaffold(
      topBar = {
        TopAppBar(
            title = { Text("Claude Glasses", fontWeight = FontWeight.SemiBold) },
            actions = {
              IconButton(onClick = onNewConversation) {
                Icon(Icons.Default.Refresh, contentDescription = "Nuova conversazione")
              }
              IconButton(onClick = onOpenSettings) {
                Icon(Icons.Default.Settings, contentDescription = "Impostazioni")
              }
            },
        )
      }
  ) { padding ->
    Column(
        Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp).imePadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      CrashCard()
      GlassesCard(glasses, onRegister, onUnregister, onRequestCamera)
      WakeCard(ui, onWakeToggle)

      val error = ui.error ?: glasses.lastError
      if (error != null) {
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF4A2222)),
            modifier = Modifier.fillMaxWidth(),
        ) {
          Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(error, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onDismissError) { Text("OK") }
          }
        }
      }

      val listState = rememberLazyListState()
      LaunchedEffect(ui.history.size) {
        if (ui.history.isNotEmpty()) listState.animateScrollToItem(ui.history.size - 1)
      }
      LazyColumn(
          state = listState,
          modifier = Modifier.weight(1f).fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        if (ui.history.isEmpty()) {
          item {
            Text(
                "Premi il microfono e parla. Prova: \"cosa ho davanti?\", \"leggimi questo " +
                    "cartello\", \"che tempo fa domani a Napoli?\". Di' \"basta\" per chiudere.",
                color = Color.Gray,
                modifier = Modifier.padding(top = 24.dp),
            )
          }
        }
        items(ui.history) { ex -> ExchangeItem(ex) }
      }

      if (ui.partial.isNotEmpty()) {
        Text("“${ui.partial}”", color = Color.LightGray, style = MaterialTheme.typography.bodyLarge)
      }

      TalkButton(ui.phase, ui.status, onTalk)

      var typed by remember { mutableStateOf("") }
      Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = typed,
            onValueChange = { typed = it },
            placeholder = { Text("…oppure scrivi") },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        IconButton(
            onClick = {
              onAskTyped(typed)
              typed = ""
            }
        ) {
          Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Invia")
        }
      }
      Spacer(Modifier.height(4.dp))
    }
  }
}

@Composable
private fun GlassesCard(
    s: GlassesManager.State,
    onRegister: () -> Unit,
    onUnregister: () -> Unit,
    onRequestCamera: () -> Unit,
) {
  Card(modifier = Modifier.fillMaxWidth()) {
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      val (label, ok) =
          when {
            s.registration != RegistrationState.REGISTERED -> "Occhiali non collegati all'app" to false
            !s.hasDevice -> "Occhiali spenti o lontani" to false
            s.session == DeviceSessionState.STARTED -> "Occhiali pronti" to true
            else -> "Collegamento in corso…" to false
          }
      Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(10.dp)
                .clip(CircleShape)
                .background(if (ok) Color(0xFF5FD068) else Color(0xFFE0A030))
        )
        Spacer(Modifier.size(8.dp))
        Text(label, fontWeight = FontWeight.Medium)
      }
      when {
        s.registration == RegistrationState.REGISTERED -> {
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (s.cameraPermission != true) {
              Button(onClick = onRequestCamera) { Text("Autorizza fotocamera") }
            }
            OutlinedButton(onClick = onUnregister) { Text("Scollega") }
          }
        }
        s.registration == RegistrationState.REGISTERING -> Text("Conferma nell'app Meta AI…")
        else ->
            Button(onClick = onRegister, enabled = s.registration == RegistrationState.AVAILABLE) {
              Text("Collega occhiali (app Meta AI)")
            }
      }
      if (s.registration == RegistrationState.UNAVAILABLE) {
        Text(
            "Serve l'app Meta AI aggiornata, con la Modalità sviluppatore attiva.",
            color = Color.Gray,
            style = MaterialTheme.typography.bodySmall,
        )
      }
    }
  }
}

@Composable
private fun ExchangeItem(ex: Assistant.Exchange) {
  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(ex.question, color = Color.Gray)
    ex.photo?.let { bmp ->
      Image(
          bitmap = bmp.asImageBitmap(),
          contentDescription = "Foto dagli occhiali",
          contentScale = ContentScale.Crop,
          modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp).clip(RoundedCornerShape(12.dp)),
      )
    }
    Text(ex.answer, style = MaterialTheme.typography.bodyLarge)
  }
}

@Composable
private fun TalkButton(phase: Phase, status: String, onClick: () -> Unit) {
  val pulse = rememberInfiniteTransition(label = "pulse")
  val scale by
      pulse.animateFloat(
          initialValue = 1f,
          targetValue = if (phase == Phase.LISTENING) 1.12f else 1f,
          animationSpec = infiniteRepeatable(tween(600), RepeatMode.Reverse),
          label = "scale",
      )
  val idle = phase == Phase.IDLE || phase == Phase.WAITING_WAKE
  Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
    Box(
        Modifier.size(88.dp)
            .scale(scale)
            .clip(CircleShape)
            .background(if (idle) Clay else Color(0xFF8A3E2A)),
        contentAlignment = Alignment.Center,
    ) {
      IconButton(onClick = onClick, modifier = Modifier.fillMaxSize()) {
        Icon(
            if (idle) Icons.Default.Mic else Icons.Default.Stop,
            contentDescription = if (idle) "Parla" else "Ferma",
            tint = Color.White,
            modifier = Modifier.size(40.dp),
        )
      }
    }
    Spacer(Modifier.height(6.dp))
    Text(status, color = Color.LightGray)
  }
}

data class SettingsInput(
    val apiKey: String?,
    val elevenKey: String?,
    val clearEleven: Boolean,
    val elevenVoiceId: String,
    val androidVoice: String?,
    val model: String,
    val effort: String,
    val conversationMode: Boolean,
)

@Composable
private fun CrashCard() {
  val context = LocalContext.current
  var crash by remember { mutableStateOf(CrashLog.read(context)) }
  val text = crash ?: return
  Card(
      colors = CardDefaults.cardColors(containerColor = Color(0xFF4A2222)),
      modifier = Modifier.fillMaxWidth(),
  ) {
    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Text("L'ultima volta l'app e' crashata", fontWeight = FontWeight.Medium)
      Text(
          "Copia il report e incollalo in chat a Claude, cosi' lo sistema.",
          style = MaterialTheme.typography.bodySmall,
      )
      Text(
          text.lineSequence().take(4).joinToString("\n"),
          style = MaterialTheme.typography.bodySmall,
          color = Color.LightGray,
      )
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = {
              val cm = context.getSystemService(ClipboardManager::class.java)
              cm.setPrimaryClip(ClipData.newPlainText("crash", text))
            }
        ) {
          Text("Copia report")
        }
        OutlinedButton(
            onClick = {
              CrashLog.clear(context)
              crash = null
            }
        ) {
          Text("Chiudi")
        }
      }
    }
  }
}

@Composable
private fun WakeCard(ui: Assistant.UiState, onToggle: (Boolean) -> Unit) {
  Card(modifier = Modifier.fillMaxWidth()) {
    Column(Modifier.padding(14.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
          Text("\"Hey Claude\" a mani libere", fontWeight = FontWeight.Medium)
          Text(
              when {
                ui.modelDownload != null -> "Scarico il riconoscitore… ${ui.modelDownload}%"
                ui.wakeEnabled -> "Ascolto anche a schermo spento"
                else -> "Spento: si parla col bottone"
              },
              color = Color.Gray,
              style = MaterialTheme.typography.bodySmall,
          )
        }
        Switch(checked = ui.wakeEnabled, onCheckedChange = onToggle)
      }
    }
  }
}

@Composable
private fun SettingsDialog(
    ui: Assistant.UiState,
    voices: List<Pair<String, String>>,
    onDismiss: () -> Unit,
    onSave: (SettingsInput) -> Unit,
    onPreview: (SettingsInput) -> Unit,
) {
  var key by remember { mutableStateOf("") }
  var model by remember { mutableStateOf(ui.model) }
  var effort by remember { mutableStateOf(ui.effort) }
  var convo by remember { mutableStateOf(ui.conversationMode) }
  var elevenKey by remember { mutableStateOf("") }
  var clearEleven by remember { mutableStateOf(false) }
  var elevenVoice by remember { mutableStateOf(ui.elevenVoiceId) }
  var androidVoice by remember { mutableStateOf(ui.androidVoice) }

  fun current() =
      SettingsInput(
          apiKey = key.takeIf { it.isNotBlank() },
          elevenKey = elevenKey.takeIf { it.isNotBlank() },
          clearEleven = clearEleven,
          elevenVoiceId = elevenVoice,
          androidVoice = androidVoice,
          model = model,
          effort = effort,
          conversationMode = convo,
      )

  AlertDialog(
      onDismissRequest = onDismiss,
      title = { Text("Impostazioni") },
      text = {
        Column(
            Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          OutlinedTextField(
              value = key,
              onValueChange = { key = it },
              label = { Text(if (ui.hasApiKey) "Chiave Anthropic (salvata)" else "Chiave API Anthropic") },
              singleLine = true,
              visualTransformation = PasswordVisualTransformation(),
              modifier = Modifier.fillMaxWidth(),
          )
          Text("Modello", style = MaterialTheme.typography.labelLarge)
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("claude-opus-5-5" to "Opus", "claude-sonnet-5-5" to "Sonnet", "claude-haiku-5-5" to "Haiku")
                .forEach { (id, label) ->
                  FilterChip(selected = model == id, onClick = { model = id }, label = { Text(label) })
                }
          }
          Text("Ragionamento", style = MaterialTheme.typography.labelLarge)
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("low" to "Veloce", "medium" to "Medio", "high" to "Profondo").forEach { (id, label) ->
              FilterChip(selected = effort == id, onClick = { effort = id }, label = { Text(label) })
            }
          }
          Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
              Text("Conversazione continua")
              Text(
                  "Dopo la risposta riascolta da solo",
                  color = Color.Gray,
                  style = MaterialTheme.typography.bodySmall,
              )
            }
            Switch(checked = convo, onCheckedChange = { convo = it })
          }

          HorizontalDivider()
          Text("Voce", style = MaterialTheme.typography.titleSmall)
          Text(
              "Con una chiave ElevenLabs la voce e' neurale e molto piu' umana. Senza, usa le " +
                  "voci di Android qui sotto.",
              color = Color.Gray,
              style = MaterialTheme.typography.bodySmall,
          )
          OutlinedTextField(
              value = elevenKey,
              onValueChange = {
                elevenKey = it
                clearEleven = false
              },
              label = {
                Text(if (ui.hasElevenKey && !clearEleven) "Chiave ElevenLabs (salvata)" else "Chiave ElevenLabs (opzionale)")
              },
              singleLine = true,
              visualTransformation = PasswordVisualTransformation(),
              modifier = Modifier.fillMaxWidth(),
          )
          if (ui.hasElevenKey && !clearEleven) {
            TextButton(onClick = { clearEleven = true }) { Text("Rimuovi chiave ElevenLabs") }
          }
          OutlinedTextField(
              value = elevenVoice,
              onValueChange = { elevenVoice = it },
              label = { Text("ID voce ElevenLabs") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
          )
          if (voices.isNotEmpty()) {
            Text("Voce Android", style = MaterialTheme.typography.labelLarge)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
              voices.take(12).forEach { (name, label) ->
                FilterChip(
                    selected = androidVoice == name,
                    onClick = { androidVoice = name },
                    label = { Text(label) },
                )
              }
            }
          }
          OutlinedButton(onClick = { onPreview(current()) }) { Text("Prova la voce") }
        }
      },
      confirmButton = { TextButton(onClick = { onSave(current()) }) { Text("Salva") } },
      dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
  )
}
