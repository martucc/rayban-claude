package dev.martucc.raybanclaude

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat
import java.text.Normalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Azioni sul telefono: per ora rubrica e chiamate col dialer di sistema (non WhatsApp). */
class PhoneActions(private val context: Context) {

  data class Contact(val name: String, val number: String)

  private val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

  fun canCall(): Boolean =
      granted(Manifest.permission.CALL_PHONE) && granted(Manifest.permission.READ_CONTACTS)

  private fun granted(p: String) =
      ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED

  /**
   * Trova il contatto che somiglia di piu' a [spoken] ("mamma", "marco rossi", "il dentista").
   * Punteggio: nome identico > inizia con > contiene tutte le parole; a parita' vince il
   * preferito e poi il piu' chiamato. Tra piu' numeri preferisce il principale, poi il cellulare.
   */
  suspend fun findContact(spoken: String): Contact? =
      withContext(Dispatchers.IO) {
        val query = normalize(spoken).removePrefix("il ").removePrefix("la ").removePrefix("lo ").trim()
        if (query.isEmpty()) return@withContext null
        val words = query.split(" ").filter { it.isNotBlank() }
        data class Row(val c: Contact, val score: Int)
        val rows = mutableListOf<Row>()
        context.contentResolver
            .query(
                Phone.CONTENT_URI,
                arrayOf(
                    Phone.DISPLAY_NAME,
                    Phone.NUMBER,
                    Phone.TYPE,
                    Phone.IS_SUPER_PRIMARY,
                    Phone.STARRED,
                    Phone.TIMES_CONTACTED,
                ),
                null,
                null,
                null,
            )
            ?.use { c ->
              while (c.moveToNext()) {
                val name = c.getString(0) ?: continue
                val number = c.getString(1) ?: continue
                val n = normalize(name)
                val base =
                    when {
                      n == query -> 1000
                      n.startsWith(query) -> 700
                      words.all { w -> n.split(" ").any { it.startsWith(w) } } -> 500
                      n.contains(query) -> 300
                      else -> continue
                    }
                var score = base
                if (c.getInt(3) == 1) score += 40
                if (c.getInt(2) == Phone.TYPE_MOBILE) score += 20
                if (c.getInt(4) == 1) score += 60
                score += minOf(c.getInt(5), 30)
                rows += Row(Contact(name, number), score)
              }
            }
        rows.maxByOrNull { it.score }?.c
      }

  @SuppressLint("MissingPermission")
  fun placeCall(number: String) {
    val tm = context.getSystemService(TelecomManager::class.java)
    tm.placeCall(Uri.fromParts("tel", number, null), null)
  }

  /** Aspetta che la chiamata parta e poi finisca, cosi' non riapriamo il microfono in mezzo. */
  suspend fun awaitCallEnd() {
    withTimeoutOrNull(15_000) { while (am.mode != AudioManager.MODE_IN_CALL) delay(300) } ?: return
    while (am.mode == AudioManager.MODE_IN_CALL || am.mode == AudioManager.MODE_RINGTONE) delay(1_000)
  }

  private fun normalize(s: String): String =
      Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
          .replace(Regex("\\p{M}"), "")
          .replace(Regex("[^a-z0-9 ]"), " ")
          .replace(Regex("\\s+"), " ")
          .trim()
}
