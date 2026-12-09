package dev.martucc.raybanclaude

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import androidx.core.app.NotificationCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * Timer e promemoria gestiti dall'app (niente app Orologio da aprire): AlarmManager esatto,
 * notifica con suono e, se gli occhiali sono collegati, Claude te lo dice a voce.
 */
class Reminders(context: Context) {

  data class Item(val id: Int, val at: Long, val text: String, val timer: Boolean)

  private val ctx = context.applicationContext
  private val prefs = ctx.getSharedPreferences("reminders", Context.MODE_PRIVATE)
  private val am = ctx.getSystemService(AlarmManager::class.java)

  fun canExact(): Boolean = am.canScheduleExactAlarms()

  fun list(): List<Item> =
      runCatching {
            val arr = JSONArray(prefs.getString(KEY, "[]"))
            (0 until arr.length()).map {
              val o = arr.getJSONObject(it)
              Item(o.getInt("id"), o.getLong("at"), o.getString("text"), o.optBoolean("timer"))
            }
          }
          .getOrDefault(emptyList())
          .filter { it.at > System.currentTimeMillis() - 60_000 }
          .sortedBy { it.at }

  private fun saveAll(items: List<Item>) {
    val arr = JSONArray()
    items.forEach {
      arr.put(JSONObject().put("id", it.id).put("at", it.at).put("text", it.text).put("timer", it.timer))
    }
    prefs.edit().putString(KEY, arr.toString()).apply()
  }

  fun add(at: Long, text: String, timer: Boolean): Item {
    val id = (System.currentTimeMillis() % 1_000_000_000L).toInt()
    val item = Item(id, at, text, timer)
    saveAll(list() + item)
    schedule(item)
    return item
  }

  fun cancel(match: String?): List<Item> {
    val all = list()
    val gone =
        if (match.isNullOrBlank()) all.take(1)
        else all.filter { it.text.contains(match, ignoreCase = true) }.ifEmpty { all.take(1) }
    gone.forEach { am.cancel(pending(it)) }
    saveAll(all - gone.toSet())
    return gone
  }

  fun remove(id: Int) = saveAll(list().filter { it.id != id })

  /** Dopo un riavvio del telefono i promemoria vanno riprogrammati. */
  fun rescheduleAll() = list().forEach(::schedule)

  private fun schedule(item: Item) {
    val pi = pending(item)
    if (canExact()) {
      am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.at, pi)
    } else {
      am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.at, pi)
    }
  }

  private fun pending(item: Item): PendingIntent =
      PendingIntent.getBroadcast(
          ctx,
          item.id,
          Intent(ctx, ReminderReceiver::class.java)
              .putExtra("id", item.id)
              .putExtra("text", item.text)
              .putExtra("timer", item.timer),
          PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
      )

  companion object {
    private const val KEY = "items"
    const val CHANNEL = "promemoria"

    fun describe(item: Item): String {
      val df = SimpleDateFormat("EEEE d MMMM 'alle' HH:mm", Locale.ITALIAN)
      return (if (item.timer) "timer " else "promemoria ") + "\"${item.text}\" per " + df.format(Date(item.at))
    }

    fun ensureChannel(ctx: Context) {
      val nm = ctx.getSystemService(NotificationManager::class.java)
      if (nm.getNotificationChannel(CHANNEL) != null) return
      nm.createNotificationChannel(
          NotificationChannel(CHANNEL, Lang.str(R.string.notif_channel_reminders), NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build(),
            )
            enableVibration(true)
          }
      )
    }
  }
}

/** Scatta un timer/promemoria: notifica + voce negli occhiali. */
class ReminderReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val id = intent.getIntExtra("id", 0)
    val text = intent.getStringExtra("text") ?: Lang.str(R.string.notif_reminder)
    val timer = intent.getBooleanExtra("timer", false)
    Reminders(context).remove(id)
    Reminders.ensureChannel(context)
    val open =
        PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
    val n =
        NotificationCompat.Builder(context, Reminders.CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_glasses)
            .setContentTitle(if (timer) Lang.str(R.string.notif_timer_done) else Lang.str(R.string.notif_reminder))
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(if (timer) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
    runCatching { context.getSystemService(NotificationManager::class.java).notify(id, n) }
    val spoken = if (timer) Lang.str(R.string.say_timer_done, text) else Lang.str(R.string.say_reminder, text)
    // Lo dice negli occhiali (se collegati). Il processo resta vivo grazie al servizio "Hey Claude".
    runCatching {
      Assistant.init(context)
      Assistant.announce(spoken)
    }
  }
}

/** Riprogramma i promemoria dopo il riavvio. */
class BootReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    if (intent.action == Intent.ACTION_BOOT_COMPLETED) runCatching { Reminders(context).rescheduleAll() }
  }
}
