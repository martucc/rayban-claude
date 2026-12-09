package dev.martucc.raybanclaude

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * "Help and feedback": opens a prefilled GitHub issue (the forms in .github/ISSUE_TEMPLATE),
 * the donation page or Android's per-app language settings. Nothing is sent without the user
 * seeing it first in the browser.
 */
object Feedback {
  const val REPO = "https://github.com/martucc/rayban-claude"
  const val DONATE = "https://www.paypal.me/nicolomartuccio"

  private fun device() = "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}"

  private fun language() = java.util.Locale(Lang.code).getDisplayLanguage(java.util.Locale.ENGLISH)

  /** Bug report form, with build, phone and language already filled in. [crash] goes in the logs field. */
  fun bugUrl(crash: String? = null): String =
      Uri.parse("$REPO/issues/new")
          .buildUpon()
          .appendQueryParameter("template", "bug_report.yml")
          .appendQueryParameter("build", BuildConfig.VERSION_NAME)
          .appendQueryParameter("phone", device())
          .appendQueryParameter("language", language())
          .apply { if (!crash.isNullOrBlank()) appendQueryParameter("crash", crash.take(MAX_CRASH)) }
          .build()
          .toString()

  fun featureUrl(): String =
      Uri.parse("$REPO/issues/new")
          .buildUpon()
          .appendQueryParameter("template", "feature_request.yml")
          .appendQueryParameter("build", BuildConfig.VERSION_NAME)
          .build()
          .toString()

  fun open(context: Context, url: String) {
    runCatching {
      context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
  }

  /** Android 13+: the system page where the user picks this app's language. */
  fun openLanguageSettings(context: Context) {
    val intent =
        if (Build.VERSION.SDK_INT >= 33)
            Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.parse("package:${context.packageName}"))
        else Intent(Settings.ACTION_LOCALE_SETTINGS)
    runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_LOCALE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
  }

  /** Keeps the issue URL well under browser and GitHub limits. */
  private const val MAX_CRASH = 3_000
}
