package dev.martucc.raybanclaude.ui

import dev.martucc.raybanclaude.R
import androidx.compose.ui.res.stringResource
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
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
import com.meta.wearable.dat.core.types.RegistrationState
import dev.martucc.raybanclaude.Assistant
import dev.martucc.raybanclaude.Assistant.Phase
import dev.martucc.raybanclaude.GlassesManager
import dev.martucc.raybanclaude.SecureStore
import java.util.Calendar

private val SUGGESTIONS =
    listOf(R.string.sugg_morning, R.string.sugg_look, R.string.sugg_parking, R.string.sugg_tomorrow, R.string.sugg_messages)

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
            ActionBanner(stringResource(R.string.home_no_key), stringResource(R.string.home_no_key_sub), stringResource(R.string.action_open), onOpenSettings)
        glasses.registration != RegistrationState.REGISTERED && glasses.registration != RegistrationState.REGISTERING ->
            ActionBanner(
                stringResource(R.string.home_glasses_not_linked),
                stringResource(R.string.home_glasses_not_linked_sub),
                stringResource(R.string.action_connect),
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
              glassesOk -> stringResource(R.string.chip_glasses_ready)
              glasses.registration == RegistrationState.REGISTERED -> stringResource(R.string.chip_glasses_off)
              else -> stringResource(R.string.chip_glasses_unlinked)
            },
            if (glassesOk) Palette.Good else Palette.Warn,
        )
        StatusChip(if (ui.wakeEnabled) "Hey Claude" else stringResource(R.string.chip_wake_off), if (ui.wakeEnabled) Palette.Good else Palette.TextFaint)
        StatusChip(
            when {
              ui.voiceEngine == SecureStore.ENGINE_PIPER && ui.piperReady -> stringResource(R.string.chip_voice_natural)
              ui.voiceEngine == SecureStore.ENGINE_ELEVEN -> stringResource(R.string.chip_voice_eleven)
              else -> stringResource(R.string.chip_voice_android)
            },
            Palette.Amber,
        )
      }
    }
    if (ui.history.isNotEmpty()) {
      IconButton(onClick = Assistant::newConversation) {
        Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.cd_new_conversation), tint = Palette.TextDim)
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
    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_close), tint = Palette.TextDim) }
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
    Text(stringResource(R.string.home_voice_download, pct), style = MaterialTheme.typography.bodySmall, color = Palette.TextDim)
    Spacer(Modifier.height(8.dp))
    Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Palette.Bg)) {
      Box(Modifier.fillMaxWidth(pct / 100f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Palette.Clay))
    }
  }
}

/** Greets by name only once Claude has learned it in conversation; until then, anonymous. */
@Composable
private fun greeting(name: String?): String {
  val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
  return when (h) {
    in 5..12 -> if (name != null) stringResource(R.string.greet_morning_name, name) else stringResource(R.string.greet_morning)
    in 13..17 -> if (name != null) stringResource(R.string.greet_afternoon_name, name) else stringResource(R.string.greet_afternoon)
    in 18..22 -> if (name != null) stringResource(R.string.greet_evening_name, name) else stringResource(R.string.greet_evening)
    else -> if (name != null) stringResource(R.string.greet_night_name, name) else stringResource(R.string.greet_night)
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
    // Nei test di anteprima Assistant non e' inizializzato: niente nome.
    val profileState = remember { runCatching { Assistant.profile.state }.getOrNull() }
    val name = profileState?.collectAsState()?.value?.userName?.ifBlank { null }
    Text(greeting(name), style = MaterialTheme.typography.headlineSmall)
    Spacer(Modifier.height(6.dp))
    StatusLine(ui)
    Spacer(Modifier.height(20.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      SUGGESTIONS.forEach { id ->
        val s = stringResource(id)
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
        ui.phase == Phase.IDLE -> if (ui.wakeEnabled) ui.status else stringResource(R.string.home_tap_or_say)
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
          contentDescription = stringResource(R.string.cd_glasses_photo),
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
        if (typed.isEmpty()) Text(stringResource(R.string.home_type_hint), color = Palette.TextFaint, style = MaterialTheme.typography.bodyMedium)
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
            contentDescription = stringResource(R.string.cd_send),
            tint = if (typed.isNotBlank()) Palette.Clay else Palette.TextFaint,
        )
      }
    }
  }
}
