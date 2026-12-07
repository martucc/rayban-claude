package dev.martucc.raybanclaude

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log

/**
 * Legge le notifiche dei messaggi (WhatsApp, Telegram, SMS...) per poterle leggere ad alta voce
 * e rispondere dagli occhiali usando il tasto "Rispondi" della notifica stessa.
 *
 * Tiene in memoria solo gli ultimi messaggi, niente su disco.
 */
class NotificationWatcher : NotificationListenerService() {

  data class Incoming(
      val key: String,
      val app: String,
      val pkg: String,
      val sender: String,
      val text: String,
      val time: Long,
      val reply: Notification.Action?,
  )

  override fun onListenerConnected() {
    instance = this
  }

  override fun onListenerDisconnected() {
    if (instance === this) instance = null
  }

  override fun onNotificationPosted(sbn: StatusBarNotification) {
    runCatching { handle(sbn) }.onFailure { Log.w(TAG, "notifica", it) }
  }

  private fun handle(sbn: StatusBarNotification) {
    if (sbn.packageName == packageName || sbn.isOngoing) return
    val n = sbn.notification
    if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
    val isMessage =
        n.category == Notification.CATEGORY_MESSAGE ||
            sbn.packageName in MESSAGING_APPS ||
            n.extras.containsKey(Notification.EXTRA_MESSAGES)
    if (!isMessage) return
    val extras = n.extras
    val title = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
        ?: extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        ?: return
    val text = lastMessageText(extras) ?: return
    if (text.isBlank()) return
    val reply =
        n.actions?.firstOrNull { a ->
          a.remoteInputs?.any { it.allowFreeFormInput } == true
        }
    val app = appLabel(sbn.packageName)
    val item = Incoming(sbn.key, app, sbn.packageName, title, text, sbn.postTime, reply)
    synchronized(recent) {
      // Stessa conversazione: tieni solo l'ultimo per non ripetere.
      recent.removeAll { it.key == item.key && it.text == item.text }
      recent.add(item)
      while (recent.size > MAX) recent.removeAt(0)
    }
    Assistant.onIncomingMessage(item)
  }

  private fun lastMessageText(extras: Bundle): String? {
    @Suppress("DEPRECATION")
    val msgs = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
    if (!msgs.isNullOrEmpty()) {
      val last = msgs.last() as? Bundle
      last?.getCharSequence("text")?.toString()?.let { return it }
    }
    return extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
  }

  private fun appLabel(pkg: String): String =
      when (pkg) {
        "com.whatsapp",
        "com.whatsapp.w4b" -> "WhatsApp"
        "org.telegram.messenger" -> "Telegram"
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging" -> "SMS"
        else ->
            runCatching {
                  packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
                }
                .getOrDefault(pkg)
      }

  companion object {
    private const val TAG = "NotificationWatcher"
    private const val MAX = 30
    private val MESSAGING_APPS =
        setOf(
            "com.whatsapp",
            "com.whatsapp.w4b",
            "org.telegram.messenger",
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging",
            "com.instagram.android",
            "com.facebook.orca",
        )

    @Volatile var instance: NotificationWatcher? = null
      private set

    private val recent = mutableListOf<Incoming>()

    fun recent(): List<Incoming> = synchronized(recent) { recent.toList() }

    fun clear() = synchronized(recent) { recent.clear() }

    fun isEnabled(context: Context): Boolean {
      val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: return false
      val me = ComponentName(context, NotificationWatcher::class.java).flattenToString()
      return flat.split(":").any { it == me }
    }

    /** Risponde usando il tasto "Rispondi" della notifica. */
    fun reply(context: Context, item: Incoming, text: String): Boolean {
      val action = item.reply ?: return false
      val inputs = action.remoteInputs ?: return false
      val intent = Intent()
      val results = Bundle()
      inputs.forEach { results.putCharSequence(it.resultKey, text) }
      RemoteInput.addResultsToIntent(inputs, intent, results)
      return try {
        action.actionIntent.send(context, 0, intent)
        synchronized(recent) { recent.removeAll { it.key == item.key } }
        true
      } catch (e: PendingIntent.CanceledException) {
        false
      }
    }
  }
}
