package dev.martucc.raybanclaude.ui

import dev.martucc.raybanclaude.R
import androidx.compose.ui.res.stringResource
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.martucc.raybanclaude.NotificationWatcher

private data class Extra(val title: String, val why: String, val granted: Boolean, val intent: (Context) -> Intent)

private fun extras(context: Context): List<Extra> =
    runCatching { extrasUnsafe(context) }.getOrDefault(emptyList())

private fun extrasUnsafe(context: Context): List<Extra> =
    listOf(
        Extra(context.getString(R.string.extra_notif_title), context.getString(R.string.extra_notif_why), NotificationWatcher.isEnabled(context)) {
          Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        },
        Extra(
            context.getString(R.string.extra_overlay_title),
            context.getString(R.string.extra_overlay_why),
            Settings.canDrawOverlays(context),
        ) {
          Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${it.packageName}"))
        },
        Extra(
            context.getString(R.string.extra_dnd_title),
            context.getString(R.string.extra_dnd_why),
            context.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted,
        ) {
          Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
        },
    )

/** Ricalcola quando l'app torna in primo piano (l'utente e' andato nelle impostazioni). */
@Composable
private fun rememberResumeTick(): Int {
  var tick by remember { mutableIntStateOf(0) }
  val owner = LocalLifecycleOwner.current
  DisposableEffect(owner) {
    val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
    owner.lifecycle.addObserver(obs)
    onDispose { owner.lifecycle.removeObserver(obs) }
  }
  return tick
}

/**
 * Permessi "speciali" che Android non chiede con un popup. In home compare solo finche' ne
 * manca qualcuno; nelle impostazioni ([showAll]) li mostra tutti con lo stato.
 */
@Composable
fun ExtrasCard(showAll: Boolean = false) {
  val context = LocalContext.current
  val tick = rememberResumeTick()
  val items = remember(tick) { extras(context) }
  val visible = if (showAll) items else items.filter { !it.granted }
  if (visible.isEmpty()) return
  Panel(highlight = !showAll, padding = 14.dp) {
    if (!showAll) {
      Text(stringResource(R.string.extra_header), style = MaterialTheme.typography.titleSmall)
      Spacer(Modifier.size(4.dp))
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
      visible.forEach { e ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
          Box(
              Modifier.size(8.dp).clip(CircleShape).background(if (e.granted) Palette.Good else Palette.Warn)
          )
          Spacer(Modifier.width(12.dp))
          Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(e.title, style = MaterialTheme.typography.bodyMedium)
            Text(e.why, style = MaterialTheme.typography.bodySmall, color = Palette.TextDim)
          }
          TextButton(
              onClick = {
                runCatching { context.startActivity(e.intent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
              }
          ) {
            Text(if (e.granted) stringResource(R.string.action_open) else stringResource(R.string.action_enable))
          }
        }
      }
    }
  }
}
