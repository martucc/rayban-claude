package dev.martucc.raybanclaude

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.SystemClock
import android.provider.CalendarContract
import android.telephony.SmsManager
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Comandi del telefono che non hanno bisogno di aprire altre app. */
class DeviceControls(context: Context) {
  private val ctx = context.applicationContext
  private val am = ctx.getSystemService(AudioManager::class.java)
  private val nm = ctx.getSystemService(NotificationManager::class.java)

  fun granted(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

  // ---------- Musica ----------

  fun mediaKey(code: Int) {
    val now = SystemClock.uptimeMillis()
    am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
    am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
  }

  val musicActive: Boolean
    // Non solo "musica": qualsiasi app che riproduce media (video, giochi, podcast). La lista
    // delle riproduzioni attive e' piu' affidabile di isMusicActive col canale chiamata aperto.
    get() =
        am.isMusicActive ||
            runCatching {
                  am.activePlaybackConfigurations.any {
                    it.audioAttributes.usage in
                        setOf(
                            android.media.AudioAttributes.USAGE_MEDIA,
                            android.media.AudioAttributes.USAGE_GAME,
                            android.media.AudioAttributes.USAGE_UNKNOWN,
                        )
                  }
                }
                .getOrDefault(false)

  /** Volume musica in percentuale (0-100). */
  fun volumePercent(): Int {
    val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    return am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max.coerceAtLeast(1)
  }

  fun setVolumePercent(p: Int) {
    val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    am.setStreamVolume(AudioManager.STREAM_MUSIC, (p.coerceIn(0, 100) * max + 50) / 100, 0)
  }

  fun adjustVolume(up: Boolean, steps: Int = 2) {
    repeat(steps.coerceIn(1, 10)) {
      am.adjustStreamVolume(
          AudioManager.STREAM_MUSIC,
          if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
          0,
      )
    }
  }

  // ---------- Torcia ----------

  fun torch(on: Boolean): Boolean {
    val cm = ctx.getSystemService(CameraManager::class.java)
    val id =
        cm.cameraIdList.firstOrNull {
          val ch = cm.getCameraCharacteristics(it)
          ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
              ch.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        } ?: return false
    cm.setTorchMode(id, on)
    return true
  }

  // ---------- Non disturbare ----------

  fun canDnd(): Boolean = nm.isNotificationPolicyAccessGranted

  fun dnd(on: Boolean): Boolean {
    if (!canDnd()) return false
    nm.setInterruptionFilter(
        if (on) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL
    )
    return true
  }

  // ---------- SMS ----------

  fun canSms() = granted(Manifest.permission.SEND_SMS)

  @SuppressLint("MissingPermission")
  fun sendSms(number: String, text: String) {
    val sms = ctx.getSystemService(SmsManager::class.java)
    val parts = sms.divideMessage(text)
    sms.sendMultipartTextMessage(number, null, parts, null, null)
  }

  // ---------- Calendario ----------

  fun canReadCalendar() = granted(Manifest.permission.READ_CALENDAR)

  fun canWriteCalendar() = granted(Manifest.permission.WRITE_CALENDAR)

  data class Event(val title: String, val begin: Long, val end: Long, val allDay: Boolean, val location: String?)

  fun events(from: Long, to: Long): List<Event> {
    if (!canReadCalendar()) return emptyList()
    val uri =
        CalendarContract.Instances.CONTENT_URI.buildUpon()
            .appendPath(from.toString())
            .appendPath(to.toString())
            .build()
    val out = mutableListOf<Event>()
    ctx.contentResolver
        .query(
            uri,
            arrayOf(
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END,
                CalendarContract.Instances.ALL_DAY,
                CalendarContract.Instances.EVENT_LOCATION,
                CalendarContract.Instances.VISIBLE,
            ),
            null,
            null,
            CalendarContract.Instances.BEGIN + " ASC",
        )
        ?.use { c ->
          while (c.moveToNext()) {
            if (c.getInt(5) == 0) continue
            out += Event(c.getString(0) ?: "(senza titolo)", c.getLong(1), c.getLong(2), c.getInt(3) == 1, c.getString(4))
          }
        }
    return out
  }

  /** Calendario principale su cui scrivere (preferisce quello Google primario). */
  private fun writableCalendarId(): Long? {
    var best: Long? = null
    var bestScore = -1
    ctx.contentResolver
        .query(
            CalendarContract.Calendars.CONTENT_URI,
            arrayOf(
                CalendarContract.Calendars._ID,
                CalendarContract.Calendars.IS_PRIMARY,
                CalendarContract.Calendars.ACCOUNT_TYPE,
                CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
                CalendarContract.Calendars.VISIBLE,
            ),
            null,
            null,
            null,
        )
        ?.use { c ->
          while (c.moveToNext()) {
            if (c.getInt(3) < CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR) continue
            var score = 0
            if (c.getInt(1) == 1) score += 10
            if (c.getString(2) == "com.google") score += 5
            if (c.getInt(4) == 1) score += 1
            if (score > bestScore) {
              bestScore = score
              best = c.getLong(0)
            }
          }
        }
    return best
  }

  fun addEvent(title: String, begin: Long, minutes: Int, location: String?): Boolean {
    if (!canWriteCalendar()) return false
    val cal = writableCalendarId() ?: return false
    val v =
        ContentValues().apply {
          put(CalendarContract.Events.CALENDAR_ID, cal)
          put(CalendarContract.Events.TITLE, title)
          put(CalendarContract.Events.DTSTART, begin)
          put(CalendarContract.Events.DTEND, begin + minutes.coerceAtLeast(5) * 60_000L)
          put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
          location?.let { put(CalendarContract.Events.EVENT_LOCATION, it) }
        }
    val uri = ctx.contentResolver.insert(CalendarContract.Events.CONTENT_URI, v) ?: return false
    // Promemoria 15 minuti prima.
    val id = uri.lastPathSegment?.toLongOrNull() ?: return true
    runCatching {
      ctx.contentResolver.insert(
          CalendarContract.Reminders.CONTENT_URI,
          ContentValues().apply {
            put(CalendarContract.Reminders.EVENT_ID, id)
            put(CalendarContract.Reminders.MINUTES, 15)
            put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
          },
      )
    }
    return true
  }

  companion object {
    /** "2026-12-07T18:30" (ora locale) → millis. Accetta anche "2026-12-07 18:30" e solo data. */
    fun parseLocal(s: String?): Long? {
      if (s.isNullOrBlank()) return null
      val t = s.trim().replace(' ', 'T').removeSuffix("Z")
      val formats = listOf("yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd'T'HH:mm", "yyyy-MM-dd")
      for (f in formats) {
        val df = SimpleDateFormat(f, Locale.US).apply { isLenient = false }
        runCatching { df.parse(t.take(if (f.endsWith("ss")) 19 else if (f.endsWith("mm")) 16 else 10)) }
            .getOrNull()
            ?.let { return it.time }
      }
      return null
    }

    fun spokenTime(ms: Long): String {
      val now = System.currentTimeMillis()
      val day = SimpleDateFormat("yyyyMMdd", Locale.US)
      val today = day.format(Date(now))
      val tomorrow = day.format(Date(now + 86_400_000L))
      val d = day.format(Date(ms))
      val hm = SimpleDateFormat("HH:mm", Locale.ITALIAN).format(Date(ms))
      return when (d) {
        today -> "oggi alle $hm"
        tomorrow -> "domani alle $hm"
        else -> SimpleDateFormat("EEEE d MMMM 'alle' HH:mm", Locale.ITALIAN).format(Date(ms))
      }
    }
  }
}
