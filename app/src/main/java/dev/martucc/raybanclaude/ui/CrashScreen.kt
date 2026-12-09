package dev.martucc.raybanclaude.ui

import dev.martucc.raybanclaude.R
import androidx.compose.ui.res.stringResource
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Schermata "modalita' sicura": si apre al posto dell'app normale se l'ultima volta e'
 * crashata, senza inizializzare niente, cosi' il report si puo' sempre copiare.
 */
@Composable
fun CrashScreen(report: String, onContinue: () -> Unit) {
  val context = LocalContext.current
  var copied by remember { mutableStateOf(false) }
  MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFD97757))) {
    Surface(Modifier.fillMaxSize()) {
      Column(
          Modifier.safeDrawingPadding().padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Text(stringResource(R.string.crash_title), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.crash_body))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Button(
              onClick = {
                context
                    .getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("Claude Glasses crash", report))
                copied = true
              }
          ) {
            Text(if (copied) stringResource(R.string.copied) else stringResource(R.string.crash_copy))
          }
          OutlinedButton(onClick = {
            dev.martucc.raybanclaude.Feedback.open(context, dev.martucc.raybanclaude.Feedback.bugUrl(report))
          }) { Text(stringResource(R.string.help_report_bug)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedButton(onClick = onContinue) { Text(stringResource(R.string.crash_retry)) }
        }
        Text(
            report,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            color = Color.LightGray,
            modifier = Modifier.verticalScroll(rememberScrollState()),
        )
      }
    }
  }
}
