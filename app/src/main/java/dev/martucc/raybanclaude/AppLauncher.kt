package dev.martucc.raybanclaude

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat

/**
 * Apre altre app (Maps, Orologio, Spotify...) anche con il telefono in tasca.
 *
 * Android blocca le app in background che aprono schermate. Con il permesso "Mostra sopra le
 * altre app" il blocco non vale; senza, mettiamo una notifica da toccare.
 */
class AppLauncher(context: Context) {
  private val ctx = context.applicationContext

  enum class Result {
    OPENED,
    NOTIFIED,
    MISSING_APP,
  }

  fun canLaunchFromBackground(): Boolean = Settings.canDrawOverlays(ctx)

  fun launch(intent: Intent, label: String): Result {
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (intent.resolveActivity(ctx.packageManager) == null && intent.`package` != null) {
      // L'app indicata non c'e': riprova senza fissare il pacchetto.
      intent.setPackage(null)
    }
    if (intent.resolveActivity(ctx.packageManager) == null) return Result.MISSING_APP
    if (Assistant.isInForeground || canLaunchFromBackground()) {
      try {
        ctx.startActivity(intent)
        return Result.OPENED
      } catch (e: ActivityNotFoundException) {
        return Result.MISSING_APP
      } catch (e: Exception) {
        Log.w(TAG, "startActivity bloccato", e)
      }
    }
    notifyToOpen(intent, label)
    return Result.NOTIFIED
  }

  /** Frase per Claude sull'esito. */
  fun describe(result: Result, what: String): String =
      when (result) {
        Result.OPENED -> "$what: aperto sul telefono."
        Result.NOTIFIED ->
            "$what: Android non mi lascia aprire app con il telefono bloccato, ho messo una notifica " +
                "da toccare. Suggerisci di attivare \"Mostra sopra le altre app\" nell'app Claude " +
                "Glasses per farlo in automatico."
        Result.MISSING_APP -> "$what: l'app necessaria non e' installata sul telefono."
      }

  private fun notifyToOpen(intent: Intent, label: String) {
    val nm = ctx.getSystemService(NotificationManager::class.java)
    nm.createNotificationChannel(
        NotificationChannel(CHANNEL, "Azioni di Claude", NotificationManager.IMPORTANCE_HIGH)
    )
    val pi =
        PendingIntent.getActivity(
            ctx,
            label.hashCode(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    val n =
        NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_glasses)
            .setContentTitle("Claude: tocca per aprire")
            .setContentText(label)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
    runCatching { nm.notify(NOTIFY_ID, n) }
  }

  companion object {
    private const val TAG = "AppLauncher"
    private const val CHANNEL = "azioni"
    private const val NOTIFY_ID = 42
  }
}
