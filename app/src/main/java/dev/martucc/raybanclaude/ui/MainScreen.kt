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
import dev.martucc.raybanclaude.MainViewModel
import dev.martucc.raybanclaude.MainViewModel.Phase

private val Clay = Color(0xFFD97757)

@Composable
fun MainScreen(
    vm: MainViewModel,
    onRegister: () -> Unit,
    onUnregister: () -> Unit,
    onRequestCamera: () -> Unit,
) {
  MaterialTheme(colorScheme = darkColorScheme(primary = Clay, secondary = Clay)) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val glasses by vm.glasses.state.collectAsStateWithLifecycle()
    var showSettings by remember { mutableStateOf(!ui.hasApiKey) }

    Content(
        ui = ui,
        glasses = glasses,
        onTalk = vm::toggleTalk,
        onAskTyped = vm::askTyped,
        onNewConversation = vm::newConversation,
        onOpenSettings = { showSettings = true },
        onRegister = onRegister,
        onUnregister = onUnregister,
        onRequestCamera = onRequestCamera,
        onDismissError = {
          vm.dismissError()
          vm.glasses.clearError()
        },
    )

    if (showSettings) {
      SettingsDialog(
          ui = ui,
          onDismiss = { showSettings = false },
          onSave = { key, model, effort, convo ->
            vm.saveSettings(key, model, effort, convo)
            showSettings = false
          },
      )
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Content(
    ui: MainViewModel.UiState,
    glasses: GlassesManager.State,
    onTalk: () -> Unit,
    onAskTyped: (String) -> Unit,
    onNewConversation: () -> Unit,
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
      GlassesCard(glasses, onRegister, onUnregister, onRequestCamera)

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
private fun ExchangeItem(ex: MainViewModel.Exchange) {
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
  Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
    Box(
        Modifier.size(88.dp)
            .scale(scale)
            .clip(CircleShape)
            .background(if (phase == Phase.IDLE) Clay else Color(0xFF8A3E2A)),
        contentAlignment = Alignment.Center,
    ) {
      IconButton(onClick = onClick, modifier = Modifier.fillMaxSize()) {
        Icon(
            if (phase == Phase.IDLE) Icons.Default.Mic else Icons.Default.Stop,
            contentDescription = if (phase == Phase.IDLE) "Parla" else "Ferma",
            tint = Color.White,
            modifier = Modifier.size(40.dp),
        )
      }
    }
    Spacer(Modifier.height(6.dp))
    Text(status, color = Color.LightGray)
  }
}

@Composable
private fun SettingsDialog(
    ui: MainViewModel.UiState,
    onDismiss: () -> Unit,
    onSave: (apiKey: String?, model: String, effort: String, conversationMode: Boolean) -> Unit,
) {
  var key by remember { mutableStateOf("") }
  var model by remember { mutableStateOf(ui.model) }
  var effort by remember { mutableStateOf(ui.effort) }
  var convo by remember { mutableStateOf(ui.conversationMode) }

  AlertDialog(
      onDismissRequest = onDismiss,
      title = { Text("Impostazioni") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
          OutlinedTextField(
              value = key,
              onValueChange = { key = it },
              label = { Text(if (ui.hasApiKey) "Chiave API (salvata, lascia vuoto)" else "Chiave API Anthropic") },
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
        }
      },
      confirmButton = {
        TextButton(onClick = { onSave(key.takeIf { it.isNotBlank() }, model, effort, convo) }) {
          Text("Salva")
        }
      },
      dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
  )
}
