package dev.martucc.raybanclaude

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.IBinder
import android.view.KeyEvent
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

/**
 * Servizio in primo piano: tiene vivo l'ascolto di "Hey Claude" anche con lo schermo spento o
 * l'app in background. La notifica fissa e' obbligatoria per Android (e ti ricorda che il
 * microfono e' attivo).
 */
private val TAP_KEYS =
    setOf(
        KeyEvent.KEYCODE_MEDIA_PLAY,
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
        KeyEvent.KEYCODE_HEADSETHOOK,
        KeyEvent.KEYCODE_MEDIA_PAUSE,
    )

class AssistantService : Service() {

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent?.action == ACTION_STOP) {
      Assistant.init(this)
      Assistant.setWakeEnabled(false)
      stopSelf()
      return START_NOT_STICKY
    }
    Assistant.init(this)
    try {
      ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), serviceTypes())
    } catch (e: Exception) {
      // Android puo' rifiutare il servizio (permessi, avvio da background): niente crash.
      android.util.Log.e("AssistantService", "startForeground", e)
      Assistant.setWakeEnabled(false)
      stopSelf()
      return START_NOT_STICKY
    }
    Assistant.startWakeLoop()
    startTapSession()
    return START_NOT_STICKY
  }

  // ---------------------------------------------------------------- Tocco sugli occhiali

  private var tapSession: MediaSession? = null

  /**
   * Una sessione multimediale "in pausa": quando non suona musica, il tocco sul touchpad degli
   * occhiali (play/pausa Bluetooth) arriva qui e chiama Claude, senza tenere aperto il canale
   * "chiamata" che bloccherebbe i video.
   */
  private fun startTapSession() {
    if (tapSession != null) return
    tapSession =
        runCatching {
              MediaSession(this, "ClaudeTap").apply {
                setCallback(
                    object : MediaSession.Callback() {
                      override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                        @Suppress("DEPRECATION")
                        val ev: KeyEvent =
                            mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT) ?: return false
                        if (ev.keyCode !in TAP_KEYS) return false
                        if (ev.action != KeyEvent.ACTION_DOWN || ev.repeatCount > 0) return true
                        return Assistant.onHeadsetTap()
                      }

                      override fun onPlay() {
                        Assistant.onHeadsetTap()
                      }
                    }
                )
                setPlaybackState(
                    PlaybackState.Builder()
                        .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PLAY_PAUSE)
                        .setState(PlaybackState.STATE_PAUSED, 0, 0f)
                        .build()
                )
                isActive = true
              }
            }
            .onFailure { android.util.Log.w("AssistantService", "MediaSession", it) }
            .getOrNull()
  }

  // La posizione in background vale solo se il permesso e' stato concesso.
  private fun serviceTypes(): Int {
    var types =
        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
    if (LocationHelper(this).hasPermission()) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
    return types
  }

  override fun onDestroy() {
    runCatching { tapSession?.release() }
    tapSession = null
    Assistant.stopWakeLoop()
    super.onDestroy()
  }

  private fun buildNotification(): Notification {
    val nm = getSystemService(NotificationManager::class.java)
    nm.createNotificationChannel(
        NotificationChannel(CHANNEL, "Hey Claude", NotificationManager.IMPORTANCE_LOW).apply {
          description = Lang.str(R.string.notif_channel_wake_desc)
        }
    )
    val open =
        PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
    val stop =
        PendingIntent.getService(
            this,
            1,
            Intent(this, AssistantService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
    return NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_stat_glasses)
        .setContentTitle(Lang.str(R.string.notif_wake_title))
        .setContentText(Lang.str(R.string.notif_wake_text))
        .setOngoing(true)
        .setContentIntent(open)
        .addAction(0, Lang.str(R.string.action_stop), stop)
        .build()
  }

  companion object {
    private const val CHANNEL = "wake"
    private const val NOTIFICATION_ID = 1
    private const val ACTION_STOP = "dev.martucc.raybanclaude.STOP"
  }
}
