package dev.martucc.raybanclaude

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Integrazione opzionale: lo strumento "palestra" compare solo se questa app e' installata.
 * Ponte in sola lettura con Martucc Gym (com.martucc.gym): usa gli stessi strumenti di lettura del coach dell'app
 * (seduta di oggi, scheda, sedute, record, bilancio, salute, profilo, resoconto) piu' la dieta.
 * Martucc Gym risponde solo a questa app e solo con la firma vista la prima volta.
 */
class MartuccGym(context: Context) {
  private val ctx = context.applicationContext

  private fun authority(): String? =
      PACKAGES.firstOrNull { p -> runCatching { ctx.packageManager.getPackageInfo(p, 0) }.isSuccess }?.let { "$it.occhiali" }

  val installed: Boolean
    get() = authority() != null

  suspend fun read(tool: String, inputJson: String?): String =
      withContext(Dispatchers.IO) {
        val auth = authority() ?: return@withContext "Martucc Gym non e' installata su questo telefono."
        try {
          val out =
              ctx.contentResolver.call(
                  Uri.parse("content://$auth"),
                  "leggi",
                  tool,
                  Bundle().apply { putString("input", inputJson?.takeIf { it.isNotBlank() } ?: "{}") },
              )
          out?.getString("json") ?: "Martucc Gym non ha risposto: va aggiornata alla 3.13 o successiva."
        } catch (e: SecurityException) {
          "Martucc Gym ha rifiutato la richiesta (${e.message})."
        } catch (e: IllegalArgumentException) {
          // Provider assente: versione di Martucc Gym senza il ponte.
          "Martucc Gym va aggiornata alla 3.13 o successiva per parlare con gli occhiali."
        } catch (e: Exception) {
          Log.w(TAG, "read $tool", e)
          "Errore parlando con Martucc Gym: ${e.message}"
        }
      }

  companion object {
    private const val TAG = "MartuccGym"
    val PACKAGES = listOf("com.martucc.gym", "com.martucc.gym.debug")
    val TOOLS =
        listOf(
            "leggi_oggi", "leggi_scheda", "leggi_sedute", "leggi_seduta", "leggi_esercizio", "cerca_esercizi", "leggi_salute",
            "leggi_bilancio", "leggi_profilo", "leggi_record", "leggi_resoconto", "leggi_dieta",
        )
  }
}
