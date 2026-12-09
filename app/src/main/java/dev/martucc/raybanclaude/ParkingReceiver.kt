package dev.martucc.raybanclaude

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Integrazione opzionale: un'app di guida compatibile (oggi Martucc Drive 2, privata) ci manda la
 * posizione quando parcheggi. Accettiamo solo broadcast firmati come provenienti da [DRIVE_PACKAGE]
 * (Android 14+ condivide l'identita' del mittente). Senza quell'app non succede niente.
 */
class ParkingReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    if (intent.action != ACTION_PARKED) return
    if (Build.VERSION.SDK_INT >= 34) {
      val from = sentFromPackage
      if (from != DRIVE_PACKAGE) {
        Log.w(TAG, "parcheggio rifiutato, mittente: $from")
        return
      }
    }
    val lat = intent.getDoubleExtra("lat", Double.NaN)
    val lon = intent.getDoubleExtra("lon", Double.NaN)
    if (lat.isNaN() || lon.isNaN() || lat !in -90.0..90.0 || lon !in -180.0..180.0) return
    val time = intent.getLongExtra("time", System.currentTimeMillis())
    val done = goAsync()
    CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
      try {
        val place = runCatching { LocationHelper(context).reverse(lat, lon) }.getOrNull()
        MemoryStore.get(context).addParking(
            MemoryStore.Parking(time, lat, lon, place, null, "martucc-drive")
        )
      } finally {
        done.finish()
      }
    }
  }

  companion object {
    private const val TAG = "ParkingReceiver"
    const val ACTION_PARKED = "dev.martucc.raybanclaude.action.PARKED"
    const val DRIVE_PACKAGE = "com.martucc.drive2"
  }
}
