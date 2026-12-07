package dev.martucc.raybanclaude

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Dove si trova il telefono, cosi' Claude non deve chiedere "in che citta' sei?". */
class LocationHelper(private val context: Context) {

  data class Place(val lat: Double, val lon: Double, val city: String?, val address: String?) {
    fun describe(): String =
        buildString {
          append(address ?: city ?: "posizione sconosciuta")
          append(" (lat %.4f, lon %.4f)".format(Locale.US, lat, lon))
        }
  }

  private val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
  private val executor = Executors.newSingleThreadExecutor()
  private var cached: Place? = null
  private var cachedAt = 0L

  fun hasPermission(): Boolean =
      ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
          PackageManager.PERMISSION_GRANTED

  /** Posizione attuale (cache di 3 minuti), null se non disponibile o senza permesso. */
  suspend fun current(): Place? {
    if (!hasPermission()) return null
    val now = System.currentTimeMillis()
    cached?.let { if (now - cachedAt < CACHE_MS) return it }
    val loc = fresh() ?: lastKnown() ?: return cached
    val place = withContext(Dispatchers.IO) { geocode(loc) }
    cached = place
    cachedAt = now
    return place
  }

  /** Indirizzo leggibile di un punto qualsiasi (es. il parcheggio). */
  suspend fun reverse(lat: Double, lon: Double): String? =
      withContext(Dispatchers.IO) {
        val l = Location("x").apply {
          latitude = lat
          longitude = lon
        }
        geocode(l).address
      }

  /** Coordinate di un indirizzo ("via Roma 3 Milano"). */
  @Suppress("DEPRECATION")
  suspend fun forward(address: String): Pair<Double, Double>? =
      withContext(Dispatchers.IO) {
        runCatching { Geocoder(context, Locale.ITALIAN).getFromLocationName(address, 1) }
            .getOrNull()
            ?.firstOrNull()
            ?.let { it.latitude to it.longitude }
      }

  @SuppressLint("MissingPermission")
  private suspend fun fresh(): Location? {
    val provider =
        listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .firstOrNull { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) } ?: return null
    return withTimeoutOrNull(4_000) {
      suspendCancellableCoroutine { cont ->
        runCatching {
              lm.getCurrentLocation(provider, null, executor) { loc ->
                if (cont.isActive) cont.resume(loc)
              }
            }
            .onFailure { if (cont.isActive) cont.resume(null) }
      }
    }
  }

  @SuppressLint("MissingPermission")
  private fun lastKnown(): Location? =
      lm.getProviders(true)
          .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
          .maxByOrNull { it.time }

  @Suppress("DEPRECATION")
  private fun geocode(loc: Location): Place {
    val a =
        runCatching { Geocoder(context, Locale.ITALIAN).getFromLocation(loc.latitude, loc.longitude, 1) }
            .getOrNull()
            ?.firstOrNull()
    val city = a?.locality ?: a?.subAdminArea
    val address =
        a?.let {
          listOfNotNull(it.thoroughfare, it.subThoroughfare, it.locality ?: it.subAdminArea, it.countryName)
              .joinToString(", ")
              .ifBlank { null }
        }
    return Place(loc.latitude, loc.longitude, city, address)
  }

  companion object {
    fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
      val r = FloatArray(1)
      Location.distanceBetween(lat1, lon1, lat2, lon2, r)
      return r[0]
    }

    fun spokenDistance(m: Float): String =
        when {
          m < 30 -> "praticamente qui"
          m < 1000 -> "a circa ${((m / 10).toInt() * 10)} metri"
          else -> "a circa " + String.format(Locale.ITALIAN, "%.1f", m / 1000) + " chilometri"
        }

    private const val CACHE_MS = 3 * 60 * 1000L
  }
}
