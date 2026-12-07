package dev.martucc.raybanclaude

import android.app.Application
import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Registra ogni crash in un file: al riavvio l'app lo mostra con un tasto "Copia", cosi' basta
 * incollarlo in chat invece di tirare fuori logcat. Dopo un crash "Hey Claude" non si riaccende
 * da solo, per evitare un loop di crash all'apertura.
 */
class App : Application() {
  override fun onCreate() {
    super.onCreate()
    CrashLog.install(this)
  }
}

object CrashLog {
  private const val FILE = "last_crash.txt"

  fun install(context: Context) {
    val previous = Thread.getDefaultUncaughtExceptionHandler()
    val app = context.applicationContext
    Thread.setDefaultUncaughtExceptionHandler { thread, error ->
      runCatching {
        val sw = StringWriter()
        error.printStackTrace(PrintWriter(sw))
        val header =
            "Claude Glasses ${BuildConfig.VERSION_NAME} · Android ${Build.VERSION.RELEASE} · " +
                "${Build.MODEL} · thread ${thread.name} · " +
                SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ITALY).format(Date())
        File(app.filesDir, FILE).writeText(header + "\n" + sw.toString().take(12_000))
        app.getSharedPreferences("settings", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("wake_word", false)
            .commit()
      }
      previous?.uncaughtException(thread, error)
    }
  }

  fun read(context: Context): String? =
      File(context.filesDir, FILE).takeIf { it.exists() }?.readText()

  fun clear(context: Context) {
    File(context.filesDir, FILE).delete()
  }
}
