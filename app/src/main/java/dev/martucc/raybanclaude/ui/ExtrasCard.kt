package dev.martucc.raybanclaude.ui

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.martucc.raybanclaude.NotificationWatcher

private data class Extra(val title: String, val why: String, val intent: (Context) -> Intent)

/**
 * Permessi "speciali" che Android non chiede con un popup: si attivano una volta dalle
 * impostazioni. La card compare solo finche' ne manca qualcuno.
 */
@Composable
fun ExtrasCard() {
  val context = LocalContext.current
  var tick by remember { mutableIntStateOf(0) }
  val owner = LocalLifecycleOwner.current
  DisposableEffect(owner) {
    val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
    owner.lifecycle.addObserver(obs)
    onDispose { owner.lifecycle.removeObserver(obs) }
  }
  val missing = remember(tick) { buildList {
    if (!NotificationWatcher.isEnabled(context)) {
      add(
          Extra("Accesso alle notifiche", "per leggerti i messaggi e rispondere a voce") {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
          }
      )
    }
    if (!Settings.canDrawOverlays(context)) {
      add(
          Extra("Mostra sopra le altre app", "per aprire Maps, Spotify e la sveglia col telefono in tasca") {
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${it.packageName}"))
          }
      )
    }
    if (!context.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted) {
      add(
          Extra("Non disturbare", "per attivarlo e disattivarlo a voce") {
            Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
          }
      )
    }
  } }
  if (missing.isEmpty()) return
  Card(modifier = Modifier.fillMaxWidth()) {
    Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
      Text("Da attivare una volta", fontWeight = FontWeight.Medium)
      missing.forEach { e ->
        Row(verticalAlignment = Alignment.CenterVertically) {
          Column(Modifier.weight(1f)) {
            Text(e.title, style = MaterialTheme.typography.bodyMedium)
            Text(e.why, color = Color.Gray, style = MaterialTheme.typography.bodySmall)
          }
          TextButton(
              onClick = {
                runCatching { context.startActivity(e.intent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
              }
          ) {
            Text("Attiva")
          }
        }
      }
    }
  }
}
