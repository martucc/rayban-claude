package dev.martucc.raybanclaude.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.meta.wearable.dat.core.session.DeviceSessionState
import com.meta.wearable.dat.core.types.RegistrationState
import dev.martucc.raybanclaude.Assistant
import dev.martucc.raybanclaude.Assistant.Phase
import dev.martucc.raybanclaude.GlassesManager
import dev.martucc.raybanclaude.SecureStore
import java.util.Calendar

private val SUGGESTIONS =
    listOf("Buongiorno", "Cosa ho davanti?", "Dove ho parcheggiato?", "Cosa ho domani?", "Ho messaggi?")

@Composable
fun HomeScreen(
    ui: Assistant.UiState,
    glasses: GlassesManager.State,
    contentPadding: PaddingValues,
    onOpenSettings: () -> Unit,
    onRegister: () -> Unit,
) {
  Column(
      Modifier.fillMaxSize()
          .padding(top = contentPadding.calculateTopPadding(), bottom = contentPadding.calculateBottomPadding())
          .imePadding()
  ) {
    Header(ui, glasses)

    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      val error = ui.error ?: glasses.lastError
      AnimatedVisibility(error != null) {
        ErrorBanner(error ?: "") {
          Assistant.dismissError()
          Assistant.glasses.clearError()
        }
      }
      when {
        !ui.hasApiKey ->
            ActionBanner("Manca la chiave API di Anthropic", "Mettila nelle impostazioni e sono pronto.", "Apri", onOpenSettings)
        glasses.registration != RegistrationState.REGISTERED && glasses.registration != RegistrationState.REGISTERING ->
            ActionBanner(
                "Occhiali non collegati",
                "Funziono anche col telefono, ma con gli occhiali è un'altra storia.",
                "Collega",
                onRegister,
            )
        else -> ExtrasCard()
      }
      ui.voiceDownload?.let { VoiceDownloadBanner(it) }
    }

    Box(Modifier.weight(1f).fillMaxWidth()) {
      if (ui.history.isEmpty()) {
        EmptyState(ui)
      } else {
        Conversation(ui)
      }
    }

    BottomControls(ui)
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Header(ui: Assistant.UiState, glasses: GlassesManager.State) {
  Row(
      Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(Modifier.weight(1f)) {
      Text("Claude", style = MaterialTheme.typography.headlineSmall)
      Spacer(Modifier.height(6.dp))
      FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val glassesOk = glasses.registration == RegistrationState.REGISTERED && glasses.hasDevice
        StatusChip(
            when {
              glasses.session == DeviceSessionState.STARTED -> "Occhiali pronti"
              glassesOk -> "Occhiali"
              glasses.registration == RegistrationState.REGISTERED -> "Occhiali spenti"
              else -> "Occhiali scollegati"
            },
            if (glassesOk) Palette.Good else Palette.Warn,
        )
        StatusChip(if (ui.wakeEnabled) "Hey Claude" else "Hey Claude spento", if (ui.wakeEnabled) Palette.Good else Palette.TextFaint)
        StatusChip(
            when {
              ui.voiceEngine == SecureStore.ENGINE_PIPER && ui.piperReady -> "Voce naturale"
              ui.voiceEngine == SecureStore.ENGINE_ELEVEN -> "Voce ElevenLabs"
              else -> "Voce Android"
            },
            Palette.Amber,
        )
      }
    }
    if (ui.history.isNotEmpty()) {
      IconButton(onClick = Assistant::newConversation) {
        Icon(Icons.Default.Refresh, contentDescription = "Nuova conversazione", tint = Palette.TextDim)
      }
    }
  }
}

@Composable
private fun StatusChip(label: String, dot: Color) {
  Row(
      Modifier.clip(RoundedCornerShape(50))
          .background(Palette.Surface)
          .border(1.dp, Palette.Stroke, RoundedCornerShape(50))
          .padding(horizontal = 10.dp, vertical = 5.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(Modifier.size(6.dp).clip(CircleShape).background(dot))
    Spacer(Modifier.size(6.dp))
    Text(label, style = MaterialTheme.typography.labelMedium, color = Palette.TextDim)
  }
}

@Composable
private fun ErrorBanner(text: String, onDismiss: () -> Unit) {
  Row(
      Modifier.fillMaxWidth()
          .clip(RoundedCornerShape(18.dp))
          .background(Color(0xFF2B1714))
          .border(1.dp, Palette.Bad.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
          .padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = Palette.Text)
    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, contentDescription = "Chiudi", tint = Palette.TextDim) }
  }
}

@Composable
private fun ActionBanner(title: String, body: String, action: String, onAction: () -> Unit) {
  Panel(highlight = true, padding = 14.dp) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(body, style = MaterialTheme.typography.bodySmall, color = Palette.TextDim)
      }
      TextButton(onClick = onAction) { Text(action) }
    }
  }
}

@Composable
private fun VoiceDownloadBanner(pct: Int) {
  Panel(padding = 14.dp) {
    Text("Scarico la voce naturale… $pct%", style = MaterialTheme.typography.bodySmall, color = Palette.TextDim)
    Spacer(Modifier.height(8.dp))
    Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Palette.Bg)) {
      Box(Modifier.fillMaxWidth(pct / 100f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Palette.Clay))
    }
  }
}

private fun greeting(): String {
  val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
  return when (h) {
    in 5..12 -> "Buongiorno, Martucc"
    in 13..17 -> "Buon pomeriggio, Martucc"
    in 18..22 -> "Buonasera, Martucc"
    else -> "Ancora sveglio, Martucc?"
  }
}

@Composable
private fun EmptyState(ui: Assistant.UiState) {
  Column(
      Modifier.fillMaxSize().padding(horizontal = 24.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
  ) {
    Orb(ui.phase, size = 220.dp, onClick = Assistant::toggleTalk)
    Spacer(Modifier.height(8.dp))
    Text(greeting(), style = MaterialTheme.typography.headlineSmall)
    Spacer(Modifier.height(6.dp))
    StatusLine(ui)
    Spacer(Modifier.height(20.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      SUGGESTIONS.forEach { s ->
        Text(
            s,
            Modifier.clip(RoundedCornerShape(50))
                .background(Palette.Surface)
                .border(1.dp, Palette.Stroke, RoundedCornerShape(50))
                .clickable { Assistant.askTyped(s) }
                .padding(horizontal = 14.dp, vertical = 9.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = Palette.Text,
        )
      }
    }
  }
}

@Composable
private fun StatusLine(ui: Assistant.UiState) {
  val text =
      when {
        ui.partial.isNotEmpty() -> "“${ui.partial}”"
        ui.phase == Phase.IDLE -> if (ui.wakeEnabled) ui.status else "Tocca la sfera o di' \"Hey Claude\""
        else -> ui.status
      }
  AnimatedContent(text, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "status") { t ->
    Text(t, style = MaterialTheme.typography.bodyMedium, color = Palette.TextDim, maxLines = 2)
  }
}

@Composable
private fun Conversation(ui: Assistant.UiState) {
  val listState = rememberLazyListState()
  LaunchedEffect(ui.history.size) {
    if (ui.history.isNotEmpty()) listState.animateScrollToItem(ui.history.size - 1)
  }
  LazyColumn(
      state = listState,
      modifier = Modifier.fillMaxSize(),
      contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(18.dp),
  ) {
    itemsIndexed(ui.history) { _, ex -> ExchangeItem(ex) }
  }
}

@Composable
private fun ExchangeItem(ex: Assistant.Exchange) {
  Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
      Text(
          ex.question,
          Modifier.widthIn(max = 300.dp)
              .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 6.dp))
              .background(Palette.SurfaceHigh)
              .padding(horizontal = 14.dp, vertical = 10.dp),
          style = MaterialTheme.typography.bodyMedium,
          color = Palette.Text,
      )
    }
    ex.photo?.let { bmp ->
      Image(
          bitmap = bmp.asImageBitmap(),
          contentDescription = "Foto dagli occhiali",
          contentScale = ContentScale.Crop,
          modifier = Modifier.fillMaxWidth().heightIn(max = 200.dp).clip(RoundedCornerShape(18.dp)),
      )
    }
    Row(verticalAlignment = Alignment.Top) {
      Box(
          Modifier.padding(top = 4.dp)
              .size(18.dp)
              .clip(CircleShape)
              .background(
                  androidx.compose.ui.graphics.Brush.radialGradient(listOf(Palette.Amber, Palette.Clay, Palette.ClayDeep))
              )
      )
      Spacer(Modifier.size(10.dp))
      Text(ex.answer, style = MaterialTheme.typography.bodyLarge, color = Palette.Text)
    }
  }
}

@Composable
private fun BottomControls(ui: Assistant.UiState) {
  Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    if (ui.history.isNotEmpty()) {
      Orb(ui.phase, size = 112.dp, onClick = Assistant::toggleTalk)
      StatusLine(ui)
      Spacer(Modifier.height(10.dp))
    }
    var typed by rememberSaveable { mutableStateOf("") }
    val send = {
      if (typed.isNotBlank()) {
        Assistant.askTyped(typed)
        typed = ""
      }
    }
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(Palette.Surface)
            .border(1.dp, Palette.Stroke, RoundedCornerShape(26.dp))
            .padding(start = 18.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(Modifier.weight(1f).padding(vertical = 14.dp)) {
        if (typed.isEmpty()) Text("Scrivi a Claude…", color = Palette.TextFaint, style = MaterialTheme.typography.bodyMedium)
        BasicTextField(
            value = typed,
            onValueChange = { typed = it },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = Palette.Text),
            cursorBrush = SolidColor(Palette.Clay),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { send() }),
            modifier = Modifier.fillMaxWidth(),
        )
      }
      IconButton(onClick = send, enabled = typed.isNotBlank()) {
        Icon(
            Icons.AutoMirrored.Filled.Send,
            contentDescription = "Invia",
            tint = if (typed.isNotBlank()) Palette.Clay else Palette.TextFaint,
        )
      }
    }
  }
}
